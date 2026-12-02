package com.project.backend_api.service;

import com.project.backend_api.domain.community.CommunityCategory;
import com.project.backend_api.domain.community.CommunityPost;
import com.project.backend_api.dto.community.CommunityPostCreateRequest;
import com.project.backend_api.dto.community.CommunityPostListResponse;
import com.project.backend_api.dto.community.CommunityPostUpdateRequest;
import com.project.backend_api.repository.CommunityPostRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CommunityServiceTest {
    private final CommunityPostRepository repository = mock(CommunityPostRepository.class);
    private final CommunityService service = new CommunityService(repository);

    @Test
    void numbersUnpinnedPostsByPublicationOrderAcrossCategoryFilters() {
        var recent = post(12, CommunityCategory.TECH, false);
        var pinned = post(4, CommunityCategory.TECH, true);
        var notice = post(2, CommunityCategory.NOTICE, false);
        var backdated = post(99, CommunityCategory.TECH, false);
        when(repository.findAllByOrderByCreatedAtDescIdDesc()).thenReturn(List.of(recent, pinned, notice, backdated));

        assertThat(service.getPosts(null)).extracting(CommunityPostListResponse::id).containsExactly(12, 4, 2, 99);
        assertThat(service.getPosts(null)).extracting(CommunityPostListResponse::displayNumber)
                .containsExactly(3, null, 2, 1);
        assertThat(service.getPosts("TECH")).extracting(CommunityPostListResponse::displayNumber)
                .containsExactly(3, null, 1);
    }

    @Test
    void createAndEditSetPublicationDayIndependentlyOfOccurrenceAndId() {
        LocalDate occurrence = LocalDate.of(2026, 9, 7);
        LocalDate publication = occurrence.plusDays(2);
        when(repository.save(any(CommunityPost.class))).thenAnswer(invocation -> {
            CommunityPost post = invocation.getArgument(0);
            ReflectionTestUtils.setField(post, "id", 42);
            return post;
        });

        var created = service.createPost(new CommunityPostCreateRequest(
                "TECH", "Incident", "Resolved", "ADMIN", false, publication,
                occurrence, "RESOLVED", "MEDIUM", "Spring", null, null));
        assertThat(created.createdAt()).isEqualTo(publication.atStartOfDay());
        assertThat(created.occurrenceDate()).isEqualTo(occurrence);
        assertThat(created.id()).isEqualTo(42);

        var post = post(42, CommunityCategory.TECH, false);
        when(repository.findById(42)).thenReturn(Optional.of(post));
        var edited = service.updatePost(42, new CommunityPostUpdateRequest(
                "TECH", "Incident", "Resolved", "ADMIN", false, publication,
                occurrence, "RESOLVED", "MEDIUM", "Spring", null, null));
        assertThat(edited.createdAt()).isEqualTo(publication.atStartOfDay());
        assertThat(edited.occurrenceDate()).isEqualTo(occurrence);
        assertThat(edited.id()).isEqualTo(42);
    }

    @Test
    void keepsOriginalTimestampWhenPublicationDateIsOmittedOrUnchanged() {
        var post = post(7, CommunityCategory.TECH, false);
        var timestamp = LocalDateTime.of(2026, 9, 7, 11, 42);
        ReflectionTestUtils.setField(post, "createdAt", timestamp);
        post.changePublicationDate(null);
        post.changePublicationDate(timestamp.toLocalDate());
        assertThat(post.getCreatedAt()).isEqualTo(timestamp);
    }

    private static CommunityPost post(int id, CommunityCategory category, boolean pinned) {
        var post = CommunityPost.create(category, "Post " + id, "Resolution", "ADMIN", pinned);
        ReflectionTestUtils.setField(post, "id", id);
        return post;
    }
}
