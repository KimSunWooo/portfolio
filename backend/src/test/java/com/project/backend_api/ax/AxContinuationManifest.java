package com.project.backend_api.ax;

import com.project.backend_api.ax.model.LiveSalesEvaluation.Goal;
import com.project.backend_api.ax.model.LiveSalesEvaluation.Source;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.project.backend_api.ax.AxTypes.MoneySummary;

record AxContinuationManifest(AxPairedSalesManifest paired, List<Case> cases) {
    static final int CASES = 8;
    static final String SMOKE = "holdout-01";
    static final String FROZEN_SHA256 = "071e18fb544b1eb3afe3f99c4211df6dc5d84359562bbb8946ac342d629e13a1";
    private static final String PATH = "/ax/m2-continuation/";
    private static final String PROTOCOL = "protocol-v1.txt";
    private static final String HOLDOUT = "holdout-cases-v1.csv";

    static AxContinuationManifest load() throws IOException {
        var paired = AxPairedSalesManifest.load();
        String checksums = resource("SHA256SUMS");
        String protocol = resource(PROTOCOL);
        String data = resource(HOLDOUT);
        String actual = checksum(PROTOCOL, protocol) + checksum(HOLDOUT, data);
        if (!FROZEN_SHA256.equals(AxJson.hash(checksums)) || !checksums.equals(actual)
                || !protocol.lines().toList().contains("paired_fixture_sha256=" + AxPairedSalesManifest.FROZEN_SHA256)) {
            throw new IllegalStateException("Changed AX continuation fixture");
        }
        var cases = data.lines().skip(1).map(AxContinuationManifest::parseCase).toList();
        var manifest = new AxContinuationManifest(paired, cases);
        var goals = manifest.goals().values();
        if (cases.size() != CASES || !SMOKE.equals(cases.getFirst().id())
                || goals.stream().distinct().count() != CASES || !Collections.disjoint(goals, paired.goals().values())) {
            throw new IllegalStateException("Invalid AX continuation holdout");
        }
        return manifest;
    }

    Map<String, Goal> goals() {
        Map<String, Goal> goals = new LinkedHashMap<>();
        for (var sample : cases) {
            if (goals.putIfAbsent(sample.id(), sample.goal()) != null) {
                throw new IllegalStateException("Duplicate AX continuation case ID");
            }
        }
        return Collections.unmodifiableMap(goals);
    }

    private static Case parseCase(String row) {
        String[] fields = row.split(",", -1);
        return new Case(fields[0], new Goal(Source.valueOf(fields[1]), LocalDate.parse(fields[2]),
                LocalDate.parse(fields[3])), new MoneySummary(Long.parseLong(fields[4]), Long.parseLong(fields[5]),
                fields[6], Long.parseLong(fields[7]), fields[8], Long.parseLong(fields[9]), fields[10]));
    }

    private static String checksum(String file, String contents) {
        return AxJson.hash(contents) + "  " + file + "\n";
    }

    private static String resource(String file) throws IOException {
        try (var stream = AxContinuationManifest.class.getResourceAsStream(PATH + file)) {
            if (stream == null) {
                throw new IOException("Missing AX continuation fixture " + file);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    record Case(String id, Goal goal, MoneySummary expected) {}
}
