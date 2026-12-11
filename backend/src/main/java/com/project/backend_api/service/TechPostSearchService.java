package com.project.backend_api.service;

import com.project.backend_api.domain.community.CommunityCategory;
import com.project.backend_api.domain.community.CommunityPost;
import com.project.backend_api.repository.CommunityPostRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class TechPostSearchService {
    private static final int MAX_REFERENCES = 3;
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}_./:-]{2,}");
    private static final Pattern IDENTIFIER_PARTICLE = Pattern.compile(
            "(?<=[a-z0-9_./:-])(에서|으로|에게|까지|부터|[은는이가을를에도])$");
    private static final Set<String> STOP_WORDS = Set.of(
            "api", "http", "https", "error", "server", "log", "code",
            "오류", "에러", "로그", "장애", "원인", "확인", "문제", "분석", "해주세요", "어떻게", "발생",
            "연결", "테스트", "질문", "답변", "현상", "해결", "방법", "안녕하세요", "관련"
    );

    private final CommunityPostRepository repository;

    public TechPostSearchService(CommunityPostRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public List<Reference> search(String question) {
        return search(question, Set.of());
    }

    List<Reference> search(String question, Set<Integer> verifiedVectorIds) {
        Set<String> terms = terms(question);
        if (terms.isEmpty()) {
            return List.of();
        }
        return repository.findByCategoryOrderByIsPinnedDescCreatedAtDesc(CommunityCategory.TECH)
                .stream()
                .map(post -> new ScoredPost(post, score(post, terms)))
                .filter(candidate -> candidate.score() >= 5 && candidate.post().getId() != null)
                .filter(candidate -> verifiedVectorIds.isEmpty()
                        || verifiedVectorIds.contains(candidate.post().getId())
                        || hasKeywordEvidence(candidate, terms))
                .sorted(Comparator.comparingInt(ScoredPost::score).reversed()
                        .thenComparing(candidate -> candidate.post().getId(), Comparator.reverseOrder()))
                .limit(MAX_REFERENCES)
                .map(candidate -> Reference.from(candidate.post()))
                .toList();
    }

    private static boolean hasKeywordEvidence(ScoredPost candidate, Set<String> terms) {
        CommunityPost post = candidate.post();
        int shortMatches = 0;
        for (String term : terms) {
            if (contains(post.getTitle(), term) || contains(post.getErrorMessage(), term)
                    || contains(post.getSituation(), term) || contains(post.getTechStack(), term)
                    || contains(post.getContent(), term)) {
                if (term.length() >= 3) return true;
                if (++shortMatches >= 2 && candidate.score() >= 8) return true;
            }
        }
        return false;
    }

    private static Set<String> terms(String question) {
        Set<String> terms = new LinkedHashSet<>();
        Matcher matcher = WORD.matcher(question.toLowerCase(Locale.ROOT));
        while (matcher.find() && terms.size() < 32) {
            String term = IDENTIFIER_PARTICLE.matcher(matcher.group()).replaceFirst("");
            if (term.matches("[가-힣]{3,}")) {
                term = term.replaceFirst("(에서|으로|에게|까지|부터|[은는이가을를에도])$", "");
            }
            if (!STOP_WORDS.contains(term) && term.length() >= 2 && term.length() <= 50) {
                terms.add(term);
            }
        }
        return terms;
    }

    private static int score(CommunityPost post, Set<String> terms) {
        int score = 0;
        for (String term : terms) {
            if (contains(post.getTitle(), term)) score += 5;
            if (contains(post.getErrorMessage(), term)) score += 5;
            if (contains(post.getSituation(), term)) score += 3;
            if (contains(post.getTechStack(), term)) score += 2;
            if (contains(post.getContent(), term)) score += 1;
        }
        return score;
    }

    private static boolean contains(String value, String term) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(term);
    }

    private record ScoredPost(CommunityPost post, int score) {
    }

    public record Reference(Integer id, String title, String status, String techStack,
                            String errorMessage, String situation, String resolution) {
        static Reference from(CommunityPost post) {
            return new Reference(post.getId(), post.getTitle(), post.getStatus(), post.getTechStack(),
                    post.getErrorMessage(), post.getSituation(), post.getContent());
        }
    }
}
