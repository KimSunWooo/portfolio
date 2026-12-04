package com.project.backend_api.service;

import com.project.backend_api.domain.community.CommunityCategory;
import com.project.backend_api.domain.community.CommunityPost;
import com.project.backend_api.repository.CommunityPostRepository;
import com.project.backend_api.service.TechPostSearchService.Reference;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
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
    private static final Pattern IDENTIFIER = Pattern.compile(
            "(?<![a-z0-9_.-])(?:[a-z][a-z0-9]*-\\d+|(?:[a-z][a-z0-9]*\\.)+[a-z][a-z0-9]*|\\d{3})(?![a-z0-9_.-])");
    private final TechPostSearchService keyword;
    private final CommunityPostRepository posts;
    private final ObjectProvider<TechVectorClient> vectors;
    private final TransactionTemplate read;
    private final String mode;

    public TechRetrievalService(TechPostSearchService keyword, CommunityPostRepository posts,
                                ObjectProvider<TechVectorClient> vectors, PlatformTransactionManager transactions,
                                @Value("${app.ai.search.mode:keyword}") String mode) {
        this.keyword = keyword;
        this.posts = posts;
        this.vectors = vectors;
        this.mode = mode;
        this.read = new TransactionTemplate(transactions);
        read.setReadOnly(true);
        read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        read.setTimeout(1);
    }

    public List<Reference> search(String query) { return evaluate(query, mode).sources(); }

    public Evaluation evaluate(String query, String requestedMode) {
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
        try {
            List<Reference> result;
            if (actualMode.equals("keyword")) {
                long started = System.nanoTime();
                result = keyword.search(text);
                timings.put("keyword", TechVectorClient.elapsed(started));
            } else {
                result = read.execute(status -> retrieve(text, actualMode, supplied, timings));
            }
            return new Evaluation(requestedMode, effective, result, timings, reason, "tech-e5-v1");
        } catch (DataAccessException | TransactionException e) {
            throw unavailable();
        }
    }

    private List<Reference> retrieve(String text, String actualMode, List<TechVectorClient.Candidate> candidates,
                                     Map<String, Double> timings) {
        long start = System.nanoTime();
        List<Reference> keywords = actualMode.equals("vector") ? List.of() : keyword.search(text);
        timings.put("keyword", TechVectorClient.elapsed(start));
        if (actualMode.equals("keyword")) return keywords;
        start = System.nanoTime();
        Set<Integer> ids = candidates.stream().map(TechVectorClient.Candidate::id).collect(Collectors.toSet());
        keywords.forEach(ref -> ids.add(ref.id()));
        Map<Integer, CommunityPost> current = posts.findAllById(ids).stream()
                .filter(post -> post.getCategory() == CommunityCategory.TECH)
                .collect(Collectors.toMap(CommunityPost::getId, post -> post));
        Map<Integer, Double> scores = new HashMap<>();
        for (var candidate : candidates) {
            CommunityPost post = current.get(candidate.id());
            if (post != null && candidate.score() >= 0.8470636 && candidate.hash().equals(hash(post))) {
                scores.merge(candidate.id(), candidate.score(), Math::max);
            }
        }
        List<Integer> vectorIds = ranked(scores);
        timings.put("sourceValidation", TechVectorClient.elapsed(start));
        List<Integer> result = vectorIds;
        start = System.nanoTime();
        if (actualMode.equals("hybrid")) {
            var matcher = IDENTIFIER.matcher(text.toLowerCase(Locale.ROOT));
            String identifier = matcher.find() ? matcher.group() : null;
            Map<Integer, Double> combined = new HashMap<>();
            for (List<Integer> ranking : List.of(keywords.stream().map(Reference::id).toList(), vectorIds)) {
                for (int index = 0; index < ranking.size(); index++) {
                    int id = ranking.get(index);
                    CommunityPost post = current.get(id);
                    if (post != null && matches(post, identifier)) combined.merge(id, 1.0 / (61 + index), Double::sum);
                }
            }
            result = ranked(combined);
        }
        timings.put("fusion", TechVectorClient.elapsed(start));
        return result.stream().map(current::get).map(Reference::from).toList();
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
                             Map<String, Double> timingsMs, String fallbackReason, String indexGeneration) { }
}
