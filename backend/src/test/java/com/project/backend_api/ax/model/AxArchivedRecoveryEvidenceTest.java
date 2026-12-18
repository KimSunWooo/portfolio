package com.project.backend_api.ax.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.IOException;
import java.nio.file.Files;

import static com.project.backend_api.ax.model.AxMetadataRecoveryEvidence.*;
import static com.project.backend_api.ax.model.AxMetadataRecoveryTest.ROOT;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Read-only verification for an explicitly restored archive. */
@EnabledIfEnvironmentVariable(named = "AX_M2_VERIFY_HISTORICAL_EVIDENCE", matches = "true")
class AxArchivedRecoveryEvidenceTest {
    @Test
    void archivedRecoveryEvidenceMatchesPinnedAncestry() throws IOException {
        var pinned = pinnedAncestors();
        assertEquals(26, pinned.size());
        pinned.forEach((name, sha) -> assertEquals(sha, fileSha(ROOT.resolve(name)), name));
        var originalSources = checksums(Files.readString(ROOT.resolve(OLD + "source.sha256")));
        assertEquals(101, originalSources.size());
        assertEquals(121, sourcePaths(originalSources.keySet()).size());
    }
}
