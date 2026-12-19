package net.buildtheearth.buildteamtools.modules.navigation.components.warps.migrators;

record MigrationCounts(int migratedCount, int failedCount, int skippedCount) {

    MigrationCounts add(Outcome outcome) {
        return switch (outcome) {
            case MIGRATED -> new MigrationCounts(migratedCount + 1, failedCount, skippedCount);
            case FAILED -> new MigrationCounts(migratedCount, failedCount + 1, skippedCount);
            case SKIPPED -> new MigrationCounts(migratedCount, failedCount, skippedCount + 1);
        };
    }

    enum Outcome {
        MIGRATED,
        FAILED,
        SKIPPED
    }
}