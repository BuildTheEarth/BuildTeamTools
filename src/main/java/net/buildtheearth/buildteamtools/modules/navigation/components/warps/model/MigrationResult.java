package net.buildtheearth.buildteamtools.modules.navigation.components.warps.model;

import org.jetbrains.annotations.Contract;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

public record MigrationResult(
        int migratedCount,
        int failedCount,
        int skippedCount,
        boolean success,
        @Nullable String errorMessage
) {

    @Contract("_, _, _ -> new")
    public static @NonNull MigrationResult success(int migratedCount, int failedCount, int skippedCount) {
        return new MigrationResult(migratedCount, failedCount, skippedCount, true, null);
    }

    @Contract("_ -> new")
    public static @NonNull MigrationResult failure(String errorMessage) {
        return new MigrationResult(0, 0, 0, false, errorMessage);
    }
}
