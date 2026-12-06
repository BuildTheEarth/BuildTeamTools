package net.buildtheearth.buildteamtools.modules.navigation.components.warps.migrators;

import com.earth2me.essentials.Essentials;
import com.earth2me.essentials.Warps;
import net.buildtheearth.Projection;
import net.buildtheearth.buildteamtools.BuildTeamTools;
import net.buildtheearth.buildteamtools.i18n.MessageKeys;
import net.buildtheearth.buildteamtools.i18n.Messages;
import net.buildtheearth.buildteamtools.modules.navigation.NavUtils;
import net.buildtheearth.buildteamtools.modules.navigation.components.warps.WarpsComponent;
import net.buildtheearth.buildteamtools.modules.navigation.components.warps.model.MigrationResult;
import net.buildtheearth.buildteamtools.modules.navigation.components.warps.model.Warp;
import net.buildtheearth.buildteamtools.modules.navigation.components.warps.model.WarpGroup;
import net.buildtheearth.buildteamtools.modules.network.NetworkModule;
import net.buildtheearth.buildteamtools.modules.network.api.NetworkAPI;
import net.buildtheearth.buildteamtools.modules.network.model.BuildTeam;
import net.buildtheearth.model.GeographicalCoordinate;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

public class EssentialsWarpMigrator implements IWarpMigrator {
    @Override
    public CompletableFuture<MigrationResult> migrate(Player player) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                Essentials essentials = JavaPlugin.getPlugin(Essentials.class);
                Warps warps = essentials.getWarps();
                return new EssentialsWarps(warps, new ArrayList<>(warps.getList()));
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }).thenCompose(essentialsWarps -> migrateWarps(essentialsWarps, player))
                .exceptionally(error -> {
                    Throwable cause = unwrapCompletionException(error);
                    logFailure(
                            "An error occurred while migrating the essentials warps! (this probably means essentials isn't installed)",
                            error);
                    return MigrationResult.failure(Messages.plain(
                            MessageKeys.Warp.MIGRATE_ESSENTIALS_ACCESS_FAILED,
                            Component.text(String.valueOf(cause.getMessage()))));
                });
    }

    private CompletableFuture<MigrationResult> migrateWarps(EssentialsWarps essentialsWarps, Player player) {
        NetworkModule networkModule = Objects.requireNonNull(NetworkModule.getInstance());
        BuildTeam buildTeam = Objects.requireNonNull(networkModule.getBuildTeam());

        CompletableFuture<MigrationCounts> migration =
                CompletableFuture.completedFuture(new MigrationCounts(0, 0));
        for (String warpName : essentialsWarps.names()) {
            migration = migration.thenCompose(counts -> migrateIndividualWarp(
                            essentialsWarps.warps(), warpName, player, buildTeam)
                    .handle((migrated, error) -> counts.add(error == null && Boolean.TRUE.equals(migrated))));
        }

        return migration.thenCompose(counts -> {
            if (counts.migratedCount() == 0) {
                return CompletableFuture.completedFuture(
                        MigrationResult.success(counts.migratedCount(), counts.failedCount()));
            }

            return networkModule.updateCacheAfterWarpMigration().handle((ignored, error) -> {
                if (error != null) {
                    logCacheRefreshFailure("Failed to refresh the network cache after warp migration.", error);
                }
                BuildTeam currentBuildTeam = networkModule.getBuildTeam();
                if (currentBuildTeam != null) {
                    currentBuildTeam.refreshWarpMarkers();
                }
                return MigrationResult.success(counts.migratedCount(), counts.failedCount());
            });
        });
    }

    private CompletableFuture<Boolean> migrateIndividualWarp(
            Warps warps,
            String warpName,
            Player player,
            BuildTeam buildTeam
    ) {
        Location location;
        GeographicalCoordinate coordinate;
        synchronized (buildTeam) {
            WarpGroup group = WarpsComponent.getOtherWarpGroup(buildTeam.getWarpGroups());
            if (containsWarp(group, warpName)) {
                sendAlreadyExists(player, warpName);
                return CompletableFuture.completedFuture(false);
            }
        }

        try {
            location = warps.getWarp(warpName);
            coordinate = Projection.toGeo(location.getX(), location.getZ());
        } catch (Exception e) {
            logFailure("Failed to migrate warp '" + warpName + "'", e);
            return CompletableFuture.completedFuture(false);
        }

        return WarpsComponent.getOwnedRegionFromLocation(coordinate, player)
                .thenCompose(result -> {
                    Warp warp;
                    synchronized (buildTeam) {
                        WarpGroup group = WarpsComponent.getOtherWarpGroup(buildTeam.getWarpGroups());
                        if (containsWarp(group, warpName)) {
                            sendAlreadyExists(player, warpName);
                            return CompletableFuture.completedFuture(false);
                        }

                        if (group == null) {
                            group = NavUtils.createOtherWarpGroup(buildTeam);
                            buildTeam.getWarpGroups().add(group);
                        }

                        warp = new Warp(group, warpName, result.countryCodeCCA2(), "cca2", null, null, null,
                                location.getWorld().getName(), coordinate, location.getY(), location.getYaw(),
                                location.getPitch(), false);
                        group.getWarps().add(warp);
                    }

                    WarpGroup group = warp.getWarpGroup();
                    return NetworkAPI.createWarpForMigration(warp).handle((ignored, error) -> {
                        if (error != null) {
                            synchronized (buildTeam) {
                                group.getWarps().remove(warp);
                            }
                            logFailure("Failed to migrate warp '" + warpName + "'", error);
                            return false;
                        }
                        return true;
                    });
                })
                .exceptionally(error -> {
                    logFailure("Failed to migrate warp '" + warpName + "'", error);
                    return false;
                });
    }

    private static void logFailure(String message, Throwable error) {
        Throwable cause = unwrapCompletionException(error);
        if (cause instanceof IOException) {
            BuildTeamTools.getInstance().getComponentLogger().error(message + ": " + cause.getMessage());
        } else {
            BuildTeamTools.getInstance().getComponentLogger().error(message, error);
        }
    }

    private static void logCacheRefreshFailure(String message, Throwable error) {
        Throwable cause = unwrapCompletionException(error);
        if (cause instanceof IOException) {
            BuildTeamTools.getInstance().getComponentLogger().warn(message + ": " + cause.getMessage());
        } else {
            BuildTeamTools.getInstance().getComponentLogger().warn(message, error);
        }
    }

    private static Throwable unwrapCompletionException(Throwable error) {
        while ((error instanceof CompletionException || error instanceof ExecutionException)
                && error.getCause() != null) {
            error = error.getCause();
        }
        return error;
    }

    private boolean containsWarp(WarpGroup group, String warpName) {
        return group != null && group.getWarps().stream()
                .anyMatch(warp -> warp.getName().equalsIgnoreCase(warpName));
    }

    private void sendAlreadyExists(Player player, String warpName) {
        player.sendMessage(Messages.component(
                MessageKeys.Warp.MIGRATE_ALREADY_EXISTS,
                Component.text(warpName)));
    }

    private record EssentialsWarps(Warps warps, List<String> names) {}

    private record MigrationCounts(int migratedCount, int failedCount) {
        private MigrationCounts add(boolean migrated) {
            return migrated
                    ? new MigrationCounts(migratedCount + 1, failedCount)
                    : new MigrationCounts(migratedCount, failedCount + 1);
        }
    }
}
