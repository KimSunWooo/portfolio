package com.project.backend_api.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
@Profile("verify & !prod")
public class TechVectorClient {
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(300)).build();
    private final URI embeddings;
    private final URI query;

    public TechVectorClient(@Value("${app.ai.search.embedding-url:http://localhost:8091/embed}") URI embeddings,
                            @Value("${app.ai.search.qdrant-url:http://localhost:6333}") String qdrant,
                            @Value("${app.ai.search.collection:tech_verify_v1}") String collection) {
        if (!collection.matches("[a-zA-Z0-9_-]+")) throw new IllegalArgumentException("Invalid collection");
        this.embeddings = embeddings;
        this.query = URI.create(qdrant + "/collections/" + collection + "/points/query");
    }

    public List<Candidate> search(String text, Map<String, Double> timings) throws IOException, InterruptedException {
        long started = System.nanoTime();
        long deadline = started + Duration.ofSeconds(1).toNanos();
        JsonNode vector = post(embeddings, Map.of("text", text), deadline).path("vector");
        if (!vector.isArray() || vector.size() != 384) throw new IOException("EMBEDDING_DIMENSION");
        for (JsonNode number : vector) {
            if (!number.isNumber() || !Double.isFinite(number.asDouble())) throw new IOException("EMBEDDING_VALUE");
        }
        timings.put("embedding", elapsed(started));
        long searched = System.nanoTime();
        JsonNode points = post(query, Map.of("query", vector, "limit", 10000,
                "with_payload", true, "params", Map.of("exact", true)), deadline).path("result").path("points");
        if (!points.isArray() || points.size() >= 10000) throw new IOException("INVALID_OR_OVERSIZED_INDEX");
        List<Candidate> result = new ArrayList<>();
        for (JsonNode point : points) {
            JsonNode payload = point.path("payload");
            double score = point.path("score").asDouble(Double.NaN);
            if (!payload.path("post_id").canConvertToInt() || !Double.isFinite(score)
                    || !payload.path("hash").asText().matches("[a-f0-9]{64}")) {
                throw new IOException("INVALID_PAYLOAD");
            }
            result.add(new Candidate(payload.path("post_id").asInt(), payload.path("hash").asText(), score));
        }
        timings.put("vector", elapsed(searched));
        return result;
    }

    private JsonNode post(URI uri, Object body, long deadline) throws IOException, InterruptedException {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) throw new IOException("VECTOR_TIMEOUT");
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofNanos(remaining))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body))).build();
        var pending = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> response;
        try {
            remaining = deadline - System.nanoTime();
            if (remaining <= 0) throw new TimeoutException();
            response = pending.get(remaining, TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            throw new IOException("VECTOR_TIMEOUT", e);
        } catch (ExecutionException e) {
            throw new IOException("VECTOR_CONNECTION", e);
        } finally {
            if (!pending.isDone()) pending.cancel(true);
        }
        if (response.statusCode() != 200) throw new IOException("VECTOR_HTTP_" + response.statusCode());
        return mapper.readTree(response.body());
    }

    static double elapsed(long start) { return (System.nanoTime() - start) / 1_000_000.0; }

    public record Candidate(int id, String hash, double score) { }
}
