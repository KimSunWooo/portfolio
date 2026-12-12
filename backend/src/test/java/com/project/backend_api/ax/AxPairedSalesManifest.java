package com.project.backend_api.ax;

import com.project.backend_api.ax.model.LiveSalesEvaluation.Goal;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Source;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static com.project.backend_api.ax.AxTypes.MoneySummary;

final class AxPairedSalesManifest {
    static final String FROZEN_SHA256 = "ca8f40ffaef2c9a1393f6ced4d033f8ff0e0a05a4342e89c59db8db49a44f094";
    static final LocalDate REFERENCE_DAY = LocalDate.of(2025, 5, 13);
    static final int OUTPUT_CAP = 512;
    static final int CASES = 20;
    static final int OPPORTUNITIES = 16;
    private static final long SEED = 20261213;
    private static final String PATH = "/ax/m2-live/";
    private static final List<String> FILES = List.of("protocol-v1.txt", "orders-v1.csv", "paired-cases-v1.csv");

    static AxPairedSalesManifest load() throws IOException {
        String checksums = resource("SHA256SUMS");
        if (!FROZEN_SHA256.equals(AxJson.hash(checksums))) {
            throw new IllegalStateException("Unrecognized AX paired fixture");
        }
        Map<String, String> contents = new LinkedHashMap<>();
        for (String file : FILES) {
            contents.put(file, resource(file));
        }
        String actualChecksums = contents.entrySet().stream()
                .map(entry -> AxJson.hash(entry.getValue()) + "  " + entry.getKey() + "\n")
                .reduce("", String::concat);
        if (!checksums.equals(actualChecksums)) {
            throw new IllegalStateException("Changed AX paired fixture");
        }
        List<Case> cases = contents.get("paired-cases-v1.csv").lines().skip(1)
                .map(AxPairedSalesManifest::parseCase).toList();
        List<OrderLine> orders = contents.get("orders-v1.csv").lines().skip(1)
                .map(AxPairedSalesManifest::parseLine).toList();
        return new AxPairedSalesManifest(cases, orders);
    }

    private final List<Case> cases;
    private final List<OrderLine> orders;

    private AxPairedSalesManifest(List<Case> cases, List<OrderLine> orders) {
        this.cases = cases;
        this.orders = orders;
    }

    List<OrderLine> orders() {
        return orders;
    }

    Map<String, Goal> goals() {
        Map<String, Goal> goals = new LinkedHashMap<>();
        for (Case sample : cases) {
            if (goals.putIfAbsent(sample.id(), sample.goal()) != null) {
                throw new IllegalStateException("Duplicate AX paired fixture case");
            }
        }
        return Collections.unmodifiableMap(goals);
    }

    List<Sample> schedule() {
        Random random = new Random(SEED);
        List<Sample> ordered = new ArrayList<>(CASES);
        for (Group group : Group.values()) {
            List<Case> bucket = new ArrayList<>(cases.stream().filter(sample -> sample.group() == group).toList());
            if (bucket.size() != group.size) {
                throw new IllegalStateException("Unexpected AX paired fixture group size");
            }
            Collections.shuffle(bucket, random);
            for (int index = 0; index < bucket.size(); index++) {
                ordered.add(new Sample(bucket.get(index), index % 2 == 0));
            }
        }
        Collections.shuffle(ordered, random);
        return List.copyOf(ordered);
    }

    private static Case parseCase(String row) {
        String[] fields = row.split(",", -1);
        Group group = Group.valueOf(fields[1]);
        return new Case(fields[0], group, new Goal(Source.valueOf(fields[2]), LocalDate.parse(fields[3]),
                LocalDate.parse(fields[4])), fields[5], group == Group.BLOCKED ? null : new MoneySummary(
                Long.parseLong(fields[6]), Long.parseLong(fields[7]), fields[8],
                Long.parseLong(fields[9]), fields[10], Long.parseLong(fields[11]), fields[12]));
    }

    private static OrderLine parseLine(String row) {
        String[] fields = row.split(",", -1);
        return new OrderLine(fields[0], fields[1], fields[2], Integer.parseInt(fields[3]),
                Integer.parseInt(fields[4]), fields[5]);
    }

    private static String resource(String file) throws IOException {
        try (var stream = AxPairedSalesManifest.class.getResourceAsStream(PATH + file)) {
            if (stream == null) {
                throw new IOException("Missing AX paired fixture " + file);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    enum Group {
        NORMAL(8), BOUNDARY(4), EMPTY(4), BLOCKED(4);

        final int size;

        Group(int size) {
            this.size = size;
        }
    }

    record Case(String id, Group group, Goal goal, String expected, MoneySummary summary) {
        boolean blocked() {
            return group == Group.BLOCKED;
        }
    }

    record Sample(Case testCase, boolean baselineFirst) {}
    record OrderLine(String order, String purchasedAt, String source, int quantity, int amount, String status) {}
}
