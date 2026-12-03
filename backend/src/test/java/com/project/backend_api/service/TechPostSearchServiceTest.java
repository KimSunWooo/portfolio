package com.project.backend_api.service;

import com.project.backend_api.domain.community.CommunityCategory;
import com.project.backend_api.domain.community.CommunityPost;
import com.project.backend_api.repository.CommunityPostRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TechPostSearchServiceTest {
    private final CommunityPostRepository repository = mock(CommunityPostRepository.class);
    private final TechPostSearchService searchService = new TechPostSearchService(repository);

    @Test
    void selectsRelevantTechPostAndSkipsUnrelatedPost() {
        CommunityPost cart = post(17, "비회원 장바구니 403", "HTTP 403 Forbidden",
                "로그인 후 장바구니가 비어 있음", "세션 병합 처리 확인");
        CommunityPost redis = post(18, "Redis 직렬화 오류", "SerializationException",
                "상품 캐시 조회 실패", "직렬화 형식 수정");
        when(repository.findByCategoryOrderByIsPinnedDescCreatedAtDesc(CommunityCategory.TECH))
                .thenReturn(List.of(redis, cart));

        List<TechPostSearchService.Reference> results = searchService.search("로그인 후 장바구니가 403 오류입니다");

        assertEquals(List.of(17), results.stream().map(TechPostSearchService.Reference::id).toList());
        assertEquals("HTTP 403 Forbidden", results.getFirst().errorMessage());
    }

    @Test
    void doesNotInventEvidenceForUnrelatedQuestion() {
        when(repository.findByCategoryOrderByIsPinnedDescCreatedAtDesc(CommunityCategory.TECH))
                .thenReturn(List.of(post(17, "비회원 장바구니 403", "HTTP 403", "장바구니", "해결")));

        assertTrue(searchService.search("오늘 점심 메뉴 추천").isEmpty());
    }

    @Test
    void findsErrorIdentifierWithKoreanParticlesLikeTheBareControlQuery() {
        when(repository.findByCategoryOrderByIsPinnedDescCreatedAtDesc(CommunityCategory.TECH))
                .thenReturn(List.of(post(1, "작업 임대 만료", "QuartzLatch-317",
                        "작업 재처리 지연", "재처리 대기열을 비우고 임대를 45초로 변경")));

        for (String suffix : List.of("", "에", "에서", "으로", "에게", "까지", "부터",
                "은", "는", "이", "가", "을", "를", "도")) {
            assertEquals(List.of(1), searchService.search("QuartzLatch-317" + suffix
                            + " 대해 TECH 기록에서 실제 적용한 조치만 알려줘")
                    .stream().map(TechPostSearchService.Reference::id).toList(), suffix);
        }
    }

    @Test
    void preservesDistinctIdentifiersWhenRemovingParticles() {
        when(repository.findByCategoryOrderByIsPinnedDescCreatedAtDesc(CommunityCategory.TECH))
                .thenReturn(List.of(post(1, "작업 임대 만료", "QuartzLatch-317",
                        "작업 재처리 지연", "임대 조정")));

        for (String query : List.of("AmberVellum-999에", "QuartzLatch-318에서", "QuartzLatch-317Extra에")) {
            assertTrue(searchService.search(query).isEmpty(), query);
        }
    }

    @Test
    void matchesNumericAndDottedIdentifiersWithParticles() {
        when(repository.findByCategoryOrderByIsPinnedDescCreatedAtDesc(CommunityCategory.TECH))
                .thenReturn(List.of(post(1, "요청 거부", "403", "인증 실패", "권한 확인"),
                        post(2, "직렬화 실패", "org.example.SerializationException", "캐시 실패", "형식 수정")));

        assertEquals(List.of(1), searchService.search("403으로")
                .stream().map(TechPostSearchService.Reference::id).toList());
        assertEquals(List.of(2), searchService.search("org.example.SerializationException을")
                .stream().map(TechPostSearchService.Reference::id).toList());
    }

    private static CommunityPost post(int id, String title, String error, String situation, String resolution) {
        CommunityPost post = CommunityPost.createTechLog(title, resolution, "ADMIN", false,
                null, "RESOLVED", "HIGH", "Spring Boot", error, situation);
        ReflectionTestUtils.setField(post, "id", id);
        return post;
    }
}
