package com.project.backend_api.service;

import com.project.backend_api.domain.community.CommunityCategory;
import com.project.backend_api.domain.community.CommunityPost;
import com.project.backend_api.repository.CommunityPostRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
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
    private final TechRetrievalService service = new TechRetrievalService(keyword, posts, provider, transactions, "keyword");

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

    private static CommunityPost tech(int id, String errorCode) {
        var post = CommunityPost.createTechLog("title", "body", null, false,
                null, null, null, null, errorCode, null);
        ReflectionTestUtils.setField(post, "id", id);
        return post;
    }
}
