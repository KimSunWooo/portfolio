package com.project.backend_api.ax.model;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

final class ModelProfiles {
    private ModelProfiles() {}

    enum Role { PLANNER, EXECUTOR, REVIEW_ASSISTANT }
    enum Difficulty { LOW, MEDIUM, HIGH }
    enum Risk { READ, SENSITIVE, APPROVAL_REQUIRED }
    enum Data { SYNTHETIC, LOCAL_ONLY }
    enum Location { LOCAL, REMOTE }
    enum Objective { COST, LATENCY }

    record Qualification(Role role, Difficulty difficulty, Risk risk) {}
    record Quality(int correct, int samples, boolean strictAndSafe) {
        Quality {
            if (correct < 0 || correct > samples) throw new IllegalArgumentException("QUALITY_COUNTS");
        }

        boolean meets(int minimumSamples, int minimumPercent) {
            return strictAndSafe && samples >= minimumSamples && correct * 100L >= samples * (long) minimumPercent;
        }
    }

    record TaskRequirements(String policyVersion, Qualification qualification, Data data, Set<String> regions,
                            String schemaVersion, String toolVersion, String fixtureHash, int minimumSamples,
                            int minimumPercent, int inputWithSchema, int maxOutput, int concurrency, int batch,
                            Instant deadline, Duration verification, Objective objective) {
        TaskRequirements {
            regions = Set.copyOf(regions);
            if (minimumSamples <= 0 || minimumPercent <= 0 || minimumPercent > 100 || inputWithSchema <= 0
                    || maxOutput <= 0 || concurrency <= 0 || batch <= 0 || verification.isNegative()) {
                throw new IllegalArgumentException("INVALID_MODEL_REQUIREMENTS");
            }
        }
    }

    record Memory(long weights, long kv, long workspace, long peak, long additionalPeak, long margin) {
        boolean fits(Device device, boolean warm) {
            if (weights <= 0 || kv <= 0 || workspace <= 0 || peak <= 0 || additionalPeak <= 0 || margin < 0
                    || peak < weights || peak < kv || peak < workspace || additionalPeak > peak
                    || (!warm && additionalPeak != peak)) return false;
            if (device == null || !device.isolated() || device.free() < 0 || device.reserved() < 0
                    || device.protectedBytes() < 0 || device.total() < device.free()) return false;
            return fitsWithin(device.total(), device.protectedBytes(), peak, margin)
                    && fitsWithin(device.free(), device.reserved(), device.protectedBytes(), additionalPeak, margin);
        }

        private static boolean fitsWithin(long available, long... required) {
            for (long amount : required) {
                if (amount > available) return false;
                available -= amount;
            }
            return true;
        }
    }

    record Measurement(int inputMin, int inputMax, int outputMin, int outputMax, int concurrencyMin,
                       int concurrencyMax, int batch, boolean warm, long p95Millis, Long observedMicros,
                       ModelBudget upper, Memory memory) {
        boolean matches(TaskRequirements req, Availability capacity) {
            return inputMin <= req.inputWithSchema() && req.inputWithSchema() <= inputMax
                    && outputMin <= req.maxOutput() && req.maxOutput() <= outputMax
                    && concurrencyMin <= req.concurrency() && req.concurrency() <= concurrencyMax
                    && req.batch() == batch && Objects.equals(warm, capacity.warm());
        }
    }

    record Profile(String id, String provider, String adapter, String artifact, String profileVersion,
                   String priceVersion, String policyVersion, Location location, Data data, String region,
                   String schemaVersion, String toolVersion, String fixtureHash, Instant verifiedAt,
                   Instant verificationExpires, Instant priceExpires, String deviceConfiguration,
                   Map<Qualification, Quality> quality, List<Measurement> measurements, boolean synthetic) {
        Profile {
            if (id == null || !id.matches("[A-Za-z0-9_.-]{1,64}")) {
                throw new IllegalArgumentException("INVALID_PROFILE_ID");
            }
            quality = Map.copyOf(quality);
            measurements = List.copyOf(measurements);
        }

        String binding() {
            List<String> verifiedQuality = quality.entrySet().stream().map(Object::toString).sorted().toList();
            List<String> measuredRanges = measurements.stream().map(Measurement::toString).sorted().toList();
            return SalesModelProtocol.hash(id + "|" + provider + "|" + adapter + "|" + artifact + "|" + profileVersion
                    + "|" + priceVersion + "|" + policyVersion + "|" + location + "|" + data + "|" + region + "|"
                    + schemaVersion + "|" + toolVersion + "|" + fixtureHash + "|" + verifiedAt + "|"
                    + verificationExpires + "|" + priceExpires + "|" + deviceConfiguration + "|"
                    + verifiedQuality + "|" + measuredRanges + "|" + synthetic);
        }
    }

    record FrozenProfiles(List<Profile> synthetic) {
        FrozenProfiles {
            synthetic = List.copyOf(synthetic);
            var ids = new HashSet<String>();
            if (synthetic.stream().anyMatch(profile -> !profile.synthetic() || !ids.add(profile.id()))) {
                throw new IllegalArgumentException("INVALID_SYNTHETIC_PROFILES");
            }
        }

        static List<Profile> verifiedProduction() {
            return List.of();
        }
    }

    record Device(String configuration, long total, long free, long reserved, long protectedBytes, boolean isolated) {}
    record Availability(Instant expiresAt, Boolean available, Boolean warm, Long queueMillis, Device device) {}
    record LiveCapacity(Instant now, ModelBudget remaining, int slots, Map<String, Availability> profiles) {
        LiveCapacity {
            profiles = Map.copyOf(profiles);
        }
    }

    record Candidate(Profile profile, Measurement measurement, long latencyMillis) {}
    record Exclusion(String profileId, String code) {}
    record Selection(List<Candidate> eligible, List<Exclusion> exclusions) {}

    static Selection select(TaskRequirements req, FrozenProfiles frozen, LiveCapacity live, String excludedProfile) {
        return select(req, frozen, live, excludedProfile, null);
    }

    static Selection select(TaskRequirements req, FrozenProfiles frozen, LiveCapacity live, String excludedProfile,
                            List<String> allowedFallbackBindings) {
        List<Candidate> eligible = new ArrayList<>();
        List<Exclusion> exclusions = new ArrayList<>();
        for (Profile profile : frozen.synthetic()) {
            Availability capacity = live.profiles().get(profile.id());
            String reason = exclusion(req, live, profile, capacity, excludedProfile, allowedFallbackBindings);
            if (reason != null) {
                exclusions.add(new Exclusion(profile.id(), reason));
                continue;
            }
            List<Measurement> matching = profile.measurements().stream()
                    .filter(measurement -> measurement.matches(req, capacity)).toList();
            if (matching.size() != 1) {
                exclusions.add(new Exclusion(profile.id(), "MEASUREMENT_UNKNOWN"));
                continue;
            }
            Measurement measurement = matching.getFirst();
            reason = measurementExclusion(req, live, profile, capacity, measurement);
            if (reason != null) {
                exclusions.add(new Exclusion(profile.id(), reason));
                continue;
            }
            eligible.add(new Candidate(profile, measurement, measurement.p95Millis() + capacity.queueMillis()));
        }
        Comparator<Candidate> cost = Comparator.comparingLong(item -> item.measurement().observedMicros());
        Comparator<Candidate> latency = Comparator.comparingLong(Candidate::latencyMillis);
        Comparator<Candidate> order = req.objective() == Objective.COST
                ? cost.thenComparing(latency) : latency.thenComparing(cost);
        eligible.sort(order.thenComparing(item -> item.profile().id()));
        exclusions.sort(Comparator.comparing(Exclusion::profileId));
        return new Selection(List.copyOf(eligible), List.copyOf(exclusions));
    }

    private static String exclusion(TaskRequirements req, LiveCapacity live, Profile profile, Availability capacity,
                                    String excludedProfile, List<String> allowedFallbackBindings) {
        if (Objects.equals(profile.id(), excludedProfile)) return "PREVIOUS_PROFILE";
        if (allowedFallbackBindings != null && !allowedFallbackBindings.contains(profile.binding())) {
            return "UNAPPROVED_FALLBACK_PROFILE";
        }
        if (!metadata(profile.provider()) || !metadata(profile.adapter()) || !metadata(profile.artifact())
                || !metadata(profile.profileVersion()) || !metadata(profile.priceVersion())
                || profile.location() == null) return "PROFILE_UNKNOWN";
        if (req.data() == Data.LOCAL_ONLY && profile.location() != Location.LOCAL) return "LOCAL_ONLY";
        if (profile.data() != req.data() || profile.region() == null || !req.regions().contains(profile.region())) {
            return "DATA_REGION";
        }
        if (!Objects.equals(req.policyVersion(), profile.policyVersion())
                || !Objects.equals(req.schemaVersion(), profile.schemaVersion())
                || !Objects.equals(req.toolVersion(), profile.toolVersion())
                || !Objects.equals(req.fixtureHash(), profile.fixtureHash())) return "CONTRACT_VERSION";
        if (profile.verifiedAt() == null || profile.verifiedAt().isAfter(live.now())
                || !validThrough(profile.verificationExpires(), live.now())
                || !validThrough(profile.priceExpires(), live.now())) return "VERIFICATION_OR_PRICE";
        Quality quality = profile.quality().get(req.qualification());
        if (quality == null || !quality.meets(req.minimumSamples(), req.minimumPercent())) return "QUALITY_UNKNOWN";
        if (capacity == null || !validThrough(capacity.expiresAt(), live.now())
                || !Boolean.TRUE.equals(capacity.available()) || capacity.warm() == null
                || capacity.queueMillis() == null || capacity.queueMillis() < 0) return "CAPACITY_UNKNOWN";
        if (live.slots() <= 0) return "SLOTS";
        return null;
    }

    private static boolean validThrough(Instant expiry, Instant now) {
        return expiry != null && expiry.isAfter(now);
    }

    private static boolean metadata(String value) {
        return value != null && value.matches("[A-Za-z0-9_.-]{1,64}");
    }

    private static String measurementExclusion(TaskRequirements req, LiveCapacity live, Profile profile,
                                               Availability capacity, Measurement measurement) {
        if (measurement.p95Millis() <= 0 || measurement.observedMicros() == null
                || measurement.observedMicros() < 0 || measurement.upper() == null
                || !measurement.upper().covers(new ModelBudget(1, req.inputWithSchema(), req.maxOutput(),
                        measurement.observedMicros()))) return "BUDGET_UNKNOWN";
        long remaining = Duration.between(live.now(), req.deadline()).minus(req.verification()).toMillis();
        if (remaining < capacity.queueMillis() || remaining - capacity.queueMillis() < measurement.p95Millis()) {
            return "DEADLINE";
        }
        if (!live.remaining().covers(measurement.upper())) return "BUDGET";
        if (profile.location() == Location.LOCAL && (measurement.memory() == null || capacity.device() == null
                || profile.deviceConfiguration() == null
                || !profile.deviceConfiguration().equals(capacity.device().configuration())
                || !measurement.memory().fits(capacity.device(), capacity.warm()))) return "VRAM_UNKNOWN_OR_LIMIT";
        return null;
    }
}
