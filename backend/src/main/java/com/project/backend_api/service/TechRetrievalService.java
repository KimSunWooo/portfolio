package com.project.backend_api.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.project.backend_api.domain.community.CommunityCategory;
import com.project.backend_api.domain.community.CommunityPost;
import com.project.backend_api.repository.CommunityPostRepository;
import com.project.backend_api.service.TechPostSearchService.Reference;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class TechRetrievalService {
    private static final int DIAGNOSTIC_VECTOR_LIMIT = 20;
    private static final Pattern IDENTIFIER = Pattern.compile(
            "(?<![a-z0-9_.-])(?:[a-z][a-z0-9]*-\\d+|(?:[a-z][a-z0-9]*\\.)+[a-z][a-z0-9]*|\\d{3})(?![a-z0-9_.-])");
    private final TechPostSearchService keyword;
    private final CommunityPostRepository posts;
    private final ObjectProvider<TechVectorClient> vectors;
    private final TransactionTemplate read;
    private final String mode;
    private final boolean experimentalKeywordEvidence;

    public TechRetrievalService(TechPostSearchService keyword, CommunityPostRepository posts,
                                ObjectProvider<TechVectorClient> vectors, PlatformTransactionManager transactions,
                                @Value("${app.ai.search.mode:keyword}") String mode,
                                @Value("${app.ai.search.experimental-keyword-evidence:false}") boolean experimentalKeywordEvidence,
                                Environment environment) {
        this.keyword = keyword;
        this.posts = posts;
        this.vectors = vectors;
        this.mode = mode;
        this.experimentalKeywordEvidence = experimentalKeywordEvidence && environment.matchesProfiles("verify & !prod");
        this.read = new TransactionTemplate(transactions);
        read.setReadOnly(true);
        read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        read.setTimeout(1);
    }

    public List<Reference> search(String query) { return evaluate(query, mode).sources(); }

    public Evaluation evaluate(String query, String requestedMode) {
        return evaluate(query, requestedMode, false);
    }

    public Evaluation evaluate(String query, String requestedMode, boolean includeDiagnostics) {
        if (query == null || query.isBlank() || query.length() > 4000
                || !Set.of("keyword", "vector", "hybrid").contains(requestedMode == null ? "" : requestedMode)
                || !query.equals(AiInputRedactor.redact(query))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "검색 입력을 확인하세요.");
        }
        String text = query.trim();
        Map<String, Double> timings = new LinkedHashMap<>();
        List<TechVectorClient.Candidate> candidates = List.of();
        String effective = requestedMode;
        String reason = null;
        if (!requestedMode.equals("keyword")) {
            try {
                TechVectorClient client = vectors.getIfAvailable();
                if (client == null) throw new IOException("VECTOR_DISABLED");
                candidates = client.search(text, timings);
            } catch (IOException e) {
                if (requestedMode.equals("vector")) throw unavailable();
                effective = "keyword";
                reason = e.getMessage() != null && e.getMessage().matches("[A-Z_0-9]+")
                        ? e.getMessage() : "VECTOR_UNAVAILABLE";
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw unavailable();
            }
        }
        var supplied = candidates;
        String actualMode = effective;
        var diagnostics = includeDiagnostics ? new DiagnosticsBuilder(supplied.size()) : null;
        try {
            List<Reference> result;
            if (actualMode.equals("keyword")) {
                long started = System.nanoTime();
                result = keyword.search(text);
                timings.put("keyword", TechVectorClient.elapsed(started));
                if (diagnostics != null) {
                    var keywordIds = result.stream().map(Reference::id).toList();
                    diagnostics.keywordRanking = diagnoseRanking(keywordIds, keywordIds, Map.of(), null);
                }
            } else {
                result = read.execute(status -> retrieve(text, actualMode, supplied, timings, diagnostics));
            }
            return new Evaluation(requestedMode, effective, result, timings, reason, "tech-e5-v1",
                    diagnostics == null ? null : diagnostics.build());
        } catch (DataAccessException | TransactionException e) {
            throw unavailable();
        }
    }

    private List<Reference> retrieve(String text, String actualMode, List<TechVectorClient.Candidate> candidates,
                                     Map<String, Double> timings, DiagnosticsBuilder diagnostics) {
        long start = System.nanoTime();
        boolean hybrid = actualMode.equals("hybrid");
        var matcher = IDENTIFIER.matcher(text.toLowerCase(Locale.ROOT));
        String identifier = hybrid && matcher.find() ? matcher.group() : null;
        boolean filterKeywords = hybrid && identifier == null && experimentalKeywordEvidence;
        List<Reference> keywords = hybrid && !filterKeywords ? keyword.search(text) : List.of();
        timings.put("keyword", TechVectorClient.elapsed(start));
        start = System.nanoTime();
        Set<Integer> ids = candidates.stream().map(TechVectorClient.Candidate::id).collect(Collectors.toSet());
        keywords.forEach(ref -> ids.add(ref.id()));
        Map<Integer, CommunityPost> current = posts.findAllById(ids).stream()
                .collect(Collectors.toMap(CommunityPost::getId, post -> post));
        Map<Integer, Double> scores = new HashMap<>();
        for (int index = 0; index < candidates.size(); index++) {
            var candidate = candidates.get(index);
            CommunityPost post = current.get(candidate.id());
            CandidateStatus status = vectorStatus(candidate, post);
            if (status == CandidateStatus.ELIGIBLE) {
                scores.merge(candidate.id(), candidate.score(), Math::max);
            }
            if (diagnostics != null && index < DIAGNOSTIC_VECTOR_LIMIT) {
                diagnostics.vectorCandidates.add(new CandidateDiagnostic(candidate.id(), index + 1, status));
            }
        }
        List<Integer> vectorIds = ranked(scores);
        timings.put("sourceValidation", TechVectorClient.elapsed(start));
        if (filterKeywords) {
            start = System.nanoTime();
            keywords = scores.isEmpty() ? keyword.search(text) : keyword.search(text, scores.keySet());
            timings.put("keyword", TechVectorClient.elapsed(start));
            Set<Integer> missing = keywords.stream().map(Reference::id)
                    .filter(id -> !current.containsKey(id)).collect(Collectors.toSet());
            if (!missing.isEmpty()) {
                start = System.nanoTime();
                posts.findAllById(missing).forEach(post -> current.put(post.getId(), post));
                timings.merge("sourceValidation", TechVectorClient.elapsed(start), Double::sum);
            }
        }
        List<Integer> result = vectorIds;
        start = System.nanoTime();
        if (hybrid) {
            Map<Integer, Double> combined = new HashMap<>();
            for (List<Integer> ranking : List.of(keywords.stream().map(Reference::id).toList(), vectorIds)) {
                for (int index = 0; index < ranking.size(); index++) {
                    int id = ranking.get(index);
                    CommunityPost post = current.get(id);
                    if (fusionStatus(post, identifier) == CandidateStatus.ELIGIBLE) {
                        combined.merge(id, 1.0 / (61 + index), Double::sum);
                    }
                }
            }
            result = ranked(combined);
        }
        timings.put("fusion", TechVectorClient.elapsed(start));
        if (diagnostics != null) {
            diagnostics.keywordRanking = diagnoseRanking(
                    keywords.stream().map(Reference::id).toList(), result, current, identifier);
            diagnostics.vectorRanking = diagnoseRanking(vectorIds, result, current, identifier);
        }
        return result.stream().map(current::get).map(Reference::from).toList();
    }

    private static CandidateStatus vectorStatus(TechVectorClient.Candidate candidate, CommunityPost post) {
        CandidateStatus status = sourceStatus(post);
        if (status != CandidateStatus.ELIGIBLE) return status;
        if (!(candidate.score() >= 0.8470636)) return CandidateStatus.BELOW_VECTOR_THRESHOLD;
        return candidate.hash().equals(hash(post)) ? CandidateStatus.ELIGIBLE : CandidateStatus.STALE_VECTOR_SOURCE;
    }

    private static CandidateStatus sourceStatus(CommunityPost post) {
        if (post == null) return CandidateStatus.SOURCE_MISSING;
        return post.getCategory() == CommunityCategory.TECH ? CandidateStatus.ELIGIBLE : CandidateStatus.SOURCE_NOT_TECH;
    }

    private static CandidateStatus fusionStatus(CommunityPost post, String identifier) {
        CandidateStatus status = sourceStatus(post);
        if (status != CandidateStatus.ELIGIBLE) return status;
        return matches(post, identifier) ? CandidateStatus.ELIGIBLE : CandidateStatus.IDENTIFIER_MISMATCH;
    }

    private static List<CandidateDiagnostic> diagnoseRanking(List<Integer> ranking, List<Integer> result,
                                                              Map<Integer, CommunityPost> current, String identifier) {
        List<CandidateDiagnostic> diagnostics = new ArrayList<>(ranking.size());
        for (int index = 0; index < ranking.size(); index++) {
            int id = ranking.get(index);
            CandidateStatus status = CandidateStatus.SELECTED;
            if (!result.contains(id)) {
                status = fusionStatus(current.get(id), identifier);
                if (status == CandidateStatus.ELIGIBLE) status = CandidateStatus.OUTSIDE_RESULT_TOP_K;
            }
            diagnostics.add(new CandidateDiagnostic(id, index + 1, status));
        }
        return List.copyOf(diagnostics);
    }

    private static boolean matches(CommunityPost post, String identifier) {
        return identifier == null || Arrays.asList(Objects.toString(post.getErrorMessage(), "")
                .toLowerCase(Locale.ROOT).split("\\s+")).contains(identifier);
    }

    private static List<Integer> ranked(Map<Integer, Double> scores) {
        return scores.keySet().stream().sorted(Comparator.<Integer>comparingDouble(scores::get).reversed()
                .thenComparing(Comparator.reverseOrder())).limit(3).toList();
    }

    static String hash(CommunityPost post) {
        String body = String.join("\n", Objects.toString(post.getTitle(), ""), Objects.toString(post.getErrorMessage(), ""),
                Objects.toString(post.getTechStack(), ""), Objects.toString(post.getSituation(), ""), Objects.toString(post.getContent(), ""));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "검색 서비스에 연결할 수 없습니다.");
    }

    public record Evaluation(String requestedMode, String effectiveMode, List<Reference> sources,
                             Map<String, Double> timingsMs, String fallbackReason, String indexGeneration,
                             @JsonInclude(JsonInclude.Include.NON_NULL) Diagnostics diagnostics) { }

    public record Diagnostics(List<CandidateDiagnostic> keywordRanking, List<CandidateDiagnostic> vectorRanking,
                              List<CandidateDiagnostic> vectorCandidates, int vectorCandidateCount,
                              int omittedVectorCandidates) { }

    public record CandidateDiagnostic(int postId, int rank, CandidateStatus status) { }

    public enum CandidateStatus {
        ELIGIBLE, SOURCE_MISSING, SOURCE_NOT_TECH, BELOW_VECTOR_THRESHOLD, STALE_VECTOR_SOURCE,
        IDENTIFIER_MISMATCH, OUTSIDE_RESULT_TOP_K, SELECTED
    }

    private static class DiagnosticsBuilder {
        private final int vectorCandidateCount;
        private final List<CandidateDiagnostic> vectorCandidates = new ArrayList<>();
        private List<CandidateDiagnostic> keywordRanking = List.of();
        private List<CandidateDiagnostic> vectorRanking = List.of();

        private DiagnosticsBuilder(int vectorCandidateCount) {
            this.vectorCandidateCount = vectorCandidateCount;
        }

        private Diagnostics build() {
            return new Diagnostics(keywordRanking, vectorRanking, List.copyOf(vectorCandidates),
                    vectorCandidateCount, vectorCandidateCount - vectorCandidates.size());
        }
    }
}
