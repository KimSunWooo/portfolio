package com.project.backend_api.service;

import com.project.backend_api.domain.community.CommunityCategory;
import com.project.backend_api.domain.community.CommunityPost;
import com.project.backend_api.repository.CommunityPostRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;
import java.util.stream.IntStream;
import static com.project.backend_api.service.TechRetrievalService.CandidateStatus.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TechRetrievalServiceTest {
    private final TechPostSearchService keyword = mock(TechPostSearchService.class);
    private final CommunityPostRepository posts = mock(CommunityPostRepository.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<TechVectorClient> provider = mock(ObjectProvider.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final TechRetrievalService service = new TechRetrievalService(
            keyword, posts, provider, transactions, "keyword", false, new MockEnvironment());

    @Test
    void keywordKeepsExistingTransactionBoundary() {
        when(keyword.search("403")).thenReturn(List.of());
        var response = service.evaluate("403", "keyword");
        assertEquals("keyword", response.effectiveMode());
        assertNull(response.diagnostics());
        verifyNoInteractions(transactions, provider, posts);
    }

    @Test
    void invalidInputDoesNotCallProviders() {
        for (String text : List.of(" ", "x".repeat(4001), "password=example")) {
            assertEquals(HttpStatus.BAD_REQUEST,
                    assertThrows(ResponseStatusException.class, () -> service.evaluate(text, "hybrid")).getStatusCode());
        }
        verifyNoInteractions(keyword, posts, provider);
    }

    @Test
    void unavailableVectorFallsBackOnlyInHybridMode() throws Exception {
        var client = mock(TechVectorClient.class);
        when(provider.getIfAvailable()).thenReturn(client);
        when(client.search(anyString(), anyMap())).thenThrow(new IOException("VECTOR_TIMEOUT"));
        when(keyword.search("403")).thenReturn(List.of(TechPostSearchService.Reference.from(tech(1, "403"))));
        var response = service.evaluate("403", "hybrid", true);
        assertEquals("keyword", response.effectiveMode());
        assertEquals("VECTOR_TIMEOUT", response.fallbackReason());
        assertEquals(List.of(new TechRetrievalService.CandidateDiagnostic(1, 1, SELECTED)),
                response.diagnostics().keywordRanking());
        assertTrue(response.diagnostics().vectorRanking().isEmpty());
        assertEquals(0, response.diagnostics().vectorCandidateCount());
        verifyNoInteractions(transactions, posts);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,
                assertThrows(ResponseStatusException.class, () -> service.evaluate("403", "vector", true)).getStatusCode());
    }

    @Test
    void transactionCreationFailureReturnsUnavailable() throws Exception {
        var client = mock(TechVectorClient.class);
        when(provider.getIfAvailable()).thenReturn(client);
        when(client.search(anyString(), anyMap())).thenReturn(List.of());
        when(transactions.getTransaction(any())).thenThrow(new CannotCreateTransactionException("db unavailable"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,
                assertThrows(ResponseStatusException.class, () -> service.evaluate("403", "hybrid")).getStatusCode());
    }

    @Test
    void hybridDiagnosticsExplainFilteringWithoutChangingRankings() throws Exception {
        var matching = tech(1, "403");
        var differentCode = tech(2, "401");
        var lowScore = tech(3, "403");
        var stale = tech(4, "403");
        var nonTech = CommunityPost.create(CommunityCategory.QNA, "title", "body", null, false);
        ReflectionTestUtils.setField(nonTech, "id", 5);
        var client = mock(TechVectorClient.class);
        when(provider.getIfAvailable()).thenReturn(client);
        when(transactions.getTransaction(any())).thenAnswer(invocation -> new SimpleTransactionStatus());
        when(keyword.search("403")).thenReturn(List.of(TechPostSearchService.Reference.from(differentCode),
                TechPostSearchService.Reference.from(matching)));
        when(posts.findAllById(any())).thenReturn(List.of(matching, differentCode, lowScore, stale, nonTech));
        when(client.search(anyString(), anyMap())).thenReturn(List.of(
                new TechVectorClient.Candidate(2, TechRetrievalService.hash(differentCode), 0.98),
                new TechVectorClient.Candidate(1, TechRetrievalService.hash(matching), 0.97),
                new TechVectorClient.Candidate(4, "0".repeat(64), 0.96),
                new TechVectorClient.Candidate(5, "0".repeat(64), 0.95),
                new TechVectorClient.Candidate(6, "0".repeat(64), 0.94),
                new TechVectorClient.Candidate(3, TechRetrievalService.hash(lowScore), 0.80)));

        var baseline = service.evaluate("403", "hybrid");
        var response = service.evaluate("403", "hybrid", true);

        assertEquals(List.of(1), response.sources().stream().map(TechPostSearchService.Reference::id).toList());
        assertEquals(baseline.sources(), response.sources());
        assertEquals(baseline.effectiveMode(), response.effectiveMode());
        assertNull(baseline.diagnostics());
        var diagnostics = response.diagnostics();
        var ranking = List.of(new TechRetrievalService.CandidateDiagnostic(2, 1, IDENTIFIER_MISMATCH),
                new TechRetrievalService.CandidateDiagnostic(1, 2, SELECTED));
        assertEquals(ranking, diagnostics.keywordRanking());
        assertEquals(ranking, diagnostics.vectorRanking());
        assertEquals(List.of(new TechRetrievalService.CandidateDiagnostic(2, 1, ELIGIBLE),
                new TechRetrievalService.CandidateDiagnostic(1, 2, ELIGIBLE),
                new TechRetrievalService.CandidateDiagnostic(4, 3, STALE_VECTOR_SOURCE),
                new TechRetrievalService.CandidateDiagnostic(5, 4, SOURCE_NOT_TECH),
                new TechRetrievalService.CandidateDiagnostic(6, 5, SOURCE_MISSING),
                new TechRetrievalService.CandidateDiagnostic(3, 6, BELOW_VECTOR_THRESHOLD)), diagnostics.vectorCandidates());
    }

    @Test
    void limitsRawVectorDiagnosticsWhileRankingTheFullSet() throws Exception {
        var last = tech(21, "403");
        var client = mock(TechVectorClient.class);
        when(provider.getIfAvailable()).thenReturn(client);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(posts.findAllById(any())).thenReturn(List.of(last));
        when(client.search(anyString(), anyMap())).thenReturn(IntStream.rangeClosed(1, 21)
                .mapToObj(id -> new TechVectorClient.Candidate(id, TechRetrievalService.hash(last), 0.90)).toList());

        var response = service.evaluate("403", "vector", true);
        var diagnostics = response.diagnostics();

        assertEquals(List.of(21), response.sources().stream().map(TechPostSearchService.Reference::id).toList());
        assertEquals(21, diagnostics.vectorCandidateCount());
        assertEquals(1, diagnostics.omittedVectorCandidates());
        assertEquals(20, diagnostics.vectorCandidates().size());
        assertEquals(new TechRetrievalService.CandidateDiagnostic(20, 20, SOURCE_MISSING),
                diagnostics.vectorCandidates().getLast());
        assertEquals(List.of(new TechRetrievalService.CandidateDiagnostic(21, 1, SELECTED)), diagnostics.vectorRanking());
        assertTrue(diagnostics.keywordRanking().isEmpty());
        verifyNoInteractions(keyword);
    }

    @ParameterizedTest
    @ValueSource(strings = {"verify", "prod", "verify,prod"})
    void corroboratesWeakKeywordEvidenceOnlyInVerifyWithoutProd(String profiles) throws Exception {
        var correct = CommunityPost.createTechLog("소비자 재수신으로 적립 금액이 두 번 기록됨",
                "안정적인 이벤트 ID를 유일 키로 기록하고 적립과 처리 이력 저장을 하나의 트랜잭션에서 실행했다.",
                null, false, null, null, null, "RabbitMQ Spring AMQP MySQL", "AckReplay-496",
                "RabbitMQ 소비자가 적립 값을 커밋한 직후 메시지 확인을 보내기 전에 종료되자 같은 이벤트가 다시 배달됐다.");
        ReflectionTestUtils.setField(correct, "id", 303);
        var uncorroborated = CommunityPost.createTechLog("이벤트 다시 수신", "본문", null, false,
                null, null, null, "Kafka", "SchemaRead-164", null);
        ReflectionTestUtils.setField(uncorroborated, "id", 309);
        var unrelated = List.of(tech(306, "Alpha-451"), tech(308, "Beta-572"), tech(310, "Gamma-683"));
        when(posts.findByCategoryOrderByIsPinnedDescCreatedAtDesc(CommunityCategory.TECH))
                .thenReturn(List.of(correct, uncorroborated));
        var client = mock(TechVectorClient.class);
        when(provider.getIfAvailable()).thenReturn(client);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(posts.findAllById(any())).thenReturn(List.of(
                correct, uncorroborated, unrelated.get(0), unrelated.get(1), unrelated.get(2)));
        var vectorResults = List.of(vector(unrelated.get(0), 0.90), vector(unrelated.get(1), 0.89),
                vector(unrelated.get(2), 0.88), vector(correct, 0.87));
        String question = "포인트는 이미 들어갔는데 처리 완료를 전달하기 직전에 작업기가 내려가면 "
                + "다시 올라온 같은 알림이 한 번 더 더해져요.";
        when(client.search(eq(question), anyMap())).thenReturn(vectorResults);
        var environment = new MockEnvironment();
        environment.setActiveProfiles(profiles.split(","));
        var experimental = new TechRetrievalService(new TechPostSearchService(posts), posts, provider,
                transactions, "keyword", true, environment);

        var result = experimental.evaluate(question, "hybrid", true);

        boolean verifyOnly = profiles.equals("verify");
        assertEquals(verifyOnly ? List.of(306, 303, 308) : List.of(306, 303, 309),
                result.sources().stream().map(TechPostSearchService.Reference::id).toList());
        assertEquals(verifyOnly ? List.of(303) : List.of(303, 309),
                result.diagnostics().keywordRanking().stream().map(TechRetrievalService.CandidateDiagnostic::postId).toList());
        assertEquals(List.of(306, 308, 310),
                result.diagnostics().vectorRanking().stream().map(TechRetrievalService.CandidateDiagnostic::postId).toList());
        assertEquals(List.of(303, 309), experimental.evaluate(question, "keyword").sources().stream()
                .map(TechPostSearchService.Reference::id).toList());
        if (verifyOnly) {
            when(client.search(eq(question), anyMap())).thenReturn(List.of(vectorResults.getFirst(),
                    new TechVectorClient.Candidate(303, "0".repeat(64), 0.87)));
            assertEquals(List.of(306), experimental.evaluate(question, "hybrid").sources().stream()
                    .map(TechPostSearchService.Reference::id).toList());
            when(client.search(eq(question), anyMap())).thenReturn(List.of());
            assertEquals(List.of(303, 309), experimental.evaluate(question, "hybrid").sources().stream()
                    .map(TechPostSearchService.Reference::id).toList());
        }
    }

    private static TechVectorClient.Candidate vector(CommunityPost post, double score) {
        return new TechVectorClient.Candidate(post.getId(), TechRetrievalService.hash(post), score);
    }

    private static CommunityPost tech(int id, String errorCode) {
        var post = CommunityPost.createTechLog("title", "body", null, false,
                null, null, null, null, errorCode, null);
        ReflectionTestUtils.setField(post, "id", id);
        return post;
    }
}
