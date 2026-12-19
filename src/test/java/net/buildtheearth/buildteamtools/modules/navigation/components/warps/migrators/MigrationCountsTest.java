package net.buildtheearth.buildteamtools.modules.navigation.components.warps.migrators;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MigrationCountsTest {

    @Test
    void tracksMigratedFailedAndSkippedWarpsSeparately() {
        MigrationCounts counts = new MigrationCounts(0, 0, 0)
                .add(MigrationCounts.Outcome.MIGRATED)
                .add(MigrationCounts.Outcome.FAILED)
                .add(MigrationCounts.Outcome.SKIPPED)
                .add(MigrationCounts.Outcome.SKIPPED);

        assertEquals(1, counts.migratedCount());
        assertEquals(1, counts.failedCount());
        assertEquals(2, counts.skippedCount());
    }
}