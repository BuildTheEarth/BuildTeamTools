package net.buildtheearth.buildteamtools.modules.navigation.components.warps;

import com.alpsbte.alpslib.utils.ChatHelper;
import com.google.common.io.ByteArrayDataInput;
import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import net.buildtheearth.OutOfProjectionBoundsException;
import net.buildtheearth.Projection;
import net.buildtheearth.buildteamtools.BuildTeamTools;
import net.buildtheearth.buildteamtools.i18n.MessageKeys;
import net.buildtheearth.buildteamtools.i18n.Messages;
import net.buildtheearth.buildteamtools.modules.ModuleComponent;
import net.buildtheearth.buildteamtools.modules.common.metrics.FeatureUsage;
import net.buildtheearth.buildteamtools.modules.common.metrics.UsageDetail;
import net.buildtheearth.buildteamtools.modules.navigation.NavUtils;
import net.buildtheearth.buildteamtools.modules.navigation.components.warps.menu.WarpEditMenu;
import net.buildtheearth.buildteamtools.modules.navigation.components.warps.menu.WarpGroupEditMenu;
import net.buildtheearth.buildteamtools.modules.navigation.components.warps.menu.WarpGroupMenu;
import net.buildtheearth.buildteamtools.modules.navigation.components.warps.menu.WarpMenu;
import net.buildtheearth.buildteamtools.modules.navigation.components.warps.model.Warp;
import net.buildtheearth.buildteamtools.modules.navigation.components.warps.model.WarpGroup;
import net.buildtheearth.buildteamtools.modules.network.NetworkModule;
import net.buildtheearth.buildteamtools.modules.network.api.OpenStreetMapAPI;
import net.buildtheearth.buildteamtools.modules.network.api.RegionLookupResult;
import net.buildtheearth.buildteamtools.modules.network.model.BuildTeam;
import net.buildtheearth.buildteamtools.utils.menus.AbstractMenu;
import net.buildtheearth.model.GeographicalCoordinate;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jspecify.annotations.NonNull;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

public class WarpsComponent extends ModuleComponent {

    public static final NamespacedKey WARP_COOKIE_KEY = NamespacedKey.minecraft("btt_warp");

    public WarpsComponent() {
        super("Warps");
    }

    /**
     * Stores a List of the warp operations that need to happen on join
     */
    private final HashMap<UUID, Location> warpQueue = new HashMap<>();

    /**
     * Adds a warp operation to the queue
     *
     * @param in     The ByteArray received through the PluginMessageChannel
     * @param player The player to whom the warp operation belongs
     */
    public void addWarpToQueue(@NotNull ByteArrayDataInput in, Player player) {
        // Extracts the warp key from the plugin message
        String warpKey = in.readUTF();
        Warp warp = getWarpByKey(warpKey);

        if (warp == null) {
            player.sendMessage(Messages.component(MessageKeys.Warp.GONE));
            return;
        }

        Location targetWarpLocation = NavUtils.getLocationFromCoordinatesYawPitch(warp.getCoordinate(), warp.getYaw(),
                warp.getPitch());
        targetWarpLocation.setY(warp.getY());
        targetWarpLocation.setWorld(Bukkit.getWorld(warp.getWorldName()));

        // Adds the event to the list, to be dealt with by the join listener
        warpQueue.put(player.getUniqueId(), targetWarpLocation);
    }

    /**
     * Checks if there is a warp in the queue of the current server and teleports the player if this is the case
     *
     * @param player the player to check the queue for
     */
    public void processQueueForPlayer(Player player) {
        Location targetWarpLocation = warpQueue.get(player.getUniqueId());

        if (targetWarpLocation == null) {
            return;
        }

        if (player.teleport(targetWarpLocation)) {
            player.sendMessage(Messages.component(MessageKeys.Warp.TELEPORT_SUCCESS));
        } else {
            player.sendMessage(Messages.component(MessageKeys.Warp.TELEPORT_FAILED));
        }

        warpQueue.remove(player.getUniqueId());
    }


    /**
     * Sends a plugin message to add the warp to the queue of the target server
     * Then switches the player to that server
     *
     * @param player The player to warp
     * @param warp   The warp to teleport the player to
     */
    public void warpPlayer(Player player, @NotNull Warp warp) {
        // If the warp is in the same team, just teleport the player
        BuildTeam currentTeam = NetworkModule.getInstance().getBuildTeam();
        if (currentTeam != null && warp.getWarpGroup().getBuildTeam().getID().equals(currentTeam.getID())) {
            ChatHelper.logDebug("Warping player %s to warp %s", player.getName(), warp.getName());
            Location loc = NavUtils.getLocationFromCoordinatesYawPitch(warp.getCoordinate(), warp.getYaw(), warp.getPitch());

            if (loc.getWorld() == null) {
                World world = Bukkit.getWorld(warp.getWorldName()) == null ? player.getWorld() : Bukkit.getWorld(warp.getWorldName());
                loc.setWorld(world);
            }

            loc.setY(warp.getY());

            FeatureUsage.record(UsageDetail.WARPS_TELEPORT);
            player.teleportAsync(loc);
            player.sendMessage(Messages.component(MessageKeys.Warp.TELEPORT_SUCCESS_NAMED, Component.text(warp.getName())));
            return;
        }

        ChatHelper.logDebug("Determining switch possibility for warp %s, because it's the wrong server...", warp.getName());

        var type = NavUtils.determineSwitchPossibilityOrMsgPlayerIfNone(player, warp.getWarpGroup().getBuildTeam());

        if (type == NavUtils.NavSwitchType.NETWORK) {
            FeatureUsage.record(UsageDetail.WARPS_TELEPORT);
            // Send a plugin message to that server which adds the warp to the queue
            ByteArrayDataOutput out = ByteStreams.newDataOutput();
            out.writeUTF("UniversalWarps");
            out.writeUTF(warp.getId().toString());

            player.sendPluginMessage(BuildTeamTools.getInstance(), "btt:buildteam", out.toByteArray());

            // Switch the player to the target server
            NetworkModule.getInstance().switchServer(player, warp.getWarpGroup().getBuildTeam().getServerName());
        } else if (type == NavUtils.NavSwitchType.TRANSFER) {
            FeatureUsage.record(UsageDetail.WARPS_TELEPORT);
            ByteArrayDataOutput out = ByteStreams.newDataOutput();
            out.writeUTF(String.valueOf(warp.getId()));
            player.storeCookie(WARP_COOKIE_KEY, out.toByteArray());
            NavUtils.transferPlayer(player, warp.getWarpGroup().getBuildTeam().getIP());
        }
    }

    public static WarpGroup getOtherWarpGroup(@NonNull List<WarpGroup> groups) {
        return groups.stream().filter(warpGroup -> warpGroup.getName().equalsIgnoreCase("Other")).findFirst().orElse(null);
    }

    public static void createWarp(Player creator) {
        BuildTeam buildTeam = NetworkModule.getInstance().getBuildTeam();
        if (buildTeam == null || buildTeam.getWarpGroups() == null) return;

        WarpGroup group = getOtherWarpGroup(buildTeam.getWarpGroups());
        if (group == null) {
            group = NavUtils.createOtherWarpGroup(NetworkModule.getInstance().getBuildTeam());
        }
        createWarp(creator, group);
    }

    /**
     * Creates a warp at the player's location and opens the warp edit menu.
     *
     * @param creator The player that is creating the warp
     */
    public static void createWarp(@NonNull Player creator, WarpGroup group) {
        FeatureUsage.record(UsageDetail.WARPS_CREATE);
        // Get the geographic coordinates of the player's location.
        Location location = creator.getLocation();
        try {
            GeographicalCoordinate coordinate = Projection.toGeo(location.getX(), location.getZ());

            WarpsComponent.getOwnedRegionFromLocation(coordinate, creator)
                    .thenAccept(result -> {
                // Create a default name for the warp
                String name = Messages.plain(creator, MessageKeys.Warp.DEFAULT_NAME, Component.text(creator.getName()));

                // Create an instance of the warp POJO
                        Warp warp = new Warp(group, name, result.countryCodeCCA2(), "cca2", null, null, null,
                                location.getWorld().getName(),
                        coordinate, location.getY(), location.getYaw(), location.getPitch(), false);

                Bukkit.getScheduler().runTask(BuildTeamTools.getInstance(), () ->
                        new WarpEditMenu(creator, warp, false, true));

            }).exceptionally(e -> {
                Throwable cause = unwrapCompletionException(e);
                creator.sendMessage(Messages.component(MessageKeys.Warp.CREATE_FAILED, Component.text(String.valueOf(cause.getMessage()))));
                logWarpFailure("An error occurred while creating the warp!", e);
                return null;
            });
        } catch (OutOfProjectionBoundsException e) {
            creator.sendMessage(Messages.component(MessageKeys.Warp.CREATE_HERE_FAILED, Component.text(String.valueOf(e.getMessage()))));
        }
    }

    /**
     * Creates a warp at the given location.
     */
    public static void createWarp(@NonNull Location location, String name, WarpGroup group, Player creator) throws OutOfProjectionBoundsException {
        GeographicalCoordinate coordinate = Projection.toGeo(location.getX(), location.getZ());

        getOwnedRegionFromLocation(coordinate, creator)
                .thenAccept(result -> {

            // Create an instance of the warp POJO
                    Warp warp = new Warp(group, name, result.countryCodeCCA2(), "cca2", null, null, null,
                            location.getWorld().getName(),
                            coordinate, location.getY(), location.getYaw(), location.getPitch(), false);

            Objects.requireNonNull(NetworkModule.getInstance().getBuildTeam()).createWarp(creator, warp, true);
        }).exceptionally(e -> {
            Throwable cause = unwrapCompletionException(e);
            logWarpFailure("An error occurred while creating the warp!", e);
            creator.sendMessage(Messages.component(MessageKeys.Warp.CREATE_NAMED_FAILED, Component.text(name), Component.text(String.valueOf(cause.getMessage()))));
            return null;
        });
    }


    public void createWarpGroup(@NotNull Player creator) {
        // Create a default name for the warp
        String name = Messages.plain(creator, MessageKeys.Warp.DEFAULT_GROUP_NAME, Component.text(creator.getName()));
        String description = Messages.plain(creator, MessageKeys.Warp.DEFAULT_GROUP_DESCRIPTION);
        int slot = -1;

        WarpGroup warpGroup = new WarpGroup(NetworkModule.getInstance().getBuildTeam(), name, description, slot, null);

        new WarpGroupEditMenu(creator, warpGroup, false, true);
    }


    // ------------------------- //
    //          GETTER           //
    // ------------------------- //

    public Warp getWarpByName(String name) {
        BuildTeam buildTeam = NetworkModule.getInstance().getBuildTeam();
        if (buildTeam == null) return null;
        return getWarpByName(buildTeam, name);
    }

    public Warp getWarpByName(@NotNull BuildTeam buildTeam, String name) {
        if (buildTeam.getWarpGroups() == null) return null;
        return buildTeam.getWarpGroups().stream().flatMap(warpGroup -> warpGroup.getWarps().stream())
                .filter(warp1 -> warp1.getName() != null && warp1.getName().equalsIgnoreCase(name)).findFirst().orElse(null);
    }

    public void processCookie(@NotNull Player player, byte[] cookie) {
        ByteArrayDataInput in = ByteStreams.newDataInput(cookie);
        Warp warp = getWarpByKey(in.readUTF());
        ChatHelper.logDebug("Processing cookie for warp %s", warp.getName());
        warpPlayer(player, warp);
    }

    public Warp getWarpByKey(String key) {
        ChatHelper.logDebug("Retrieving warp with key %s", key);
        BuildTeam buildTeam = NetworkModule.getInstance().getBuildTeam();
        if (buildTeam == null || buildTeam.getWarpGroups() == null) return null;
        return buildTeam.getWarpGroups().stream().flatMap(warpGroup -> warpGroup.getWarps().stream())
                .filter(warp1 -> warp1.getId().toString().equals(key)).findFirst().orElse(null);
    }

    public static void openWarpMenu(@NotNull Player player) {
        BuildTeam buildTeam = NetworkModule.getInstance().getBuildTeam();
        if (buildTeam == null) return;
        openWarpMenu(player, buildTeam, null);
    }

    public static void openWarpMenu(@NotNull Player player, @NotNull BuildTeam buildTeam, @Nullable AbstractMenu menu) {
        if (buildTeam.getWarpGroups() == null) return;
        FeatureUsage.record(UsageDetail.WARPS_MENU);
        int warpGroupCount = buildTeam.getWarpGroups().size();

        switch (warpGroupCount) {
            case 0 -> player.sendMessage(Messages.component(MessageKeys.Warp.NO_WARPS_YET));
            case 1 -> new WarpMenu(player, buildTeam.getWarpGroups().getFirst(), null, true);
            default -> new WarpGroupMenu(player, buildTeam, menu != null, true, menu);
        }
    }

    public static @NotNull CompletableFuture<RegionLookupResult> getOwnedRegionFromLocation(
            GeographicalCoordinate coordinate,
            Player player
    ) {
        return getRegionLookupResult(coordinate, false)
                .thenCompose(result -> {
                    if (ownsRegion(result)) {
                        return CompletableFuture.completedFuture(result);
                    }

                    return getRegionLookupResult(coordinate, true)
                            .thenApply(fallbackResult -> {
                                if (!ownsRegion(fallbackResult)) {
                                    throw new CompletionException(new IllegalStateException(
                                            Messages.plain(player, MessageKeys.Warp.TEAM_DOES_NOT_OWN_COUNTRY,
                                                    Component.text(fallbackResult.regionName()))
                                    ));
                                }

                                return fallbackResult;
                            });
                });
    }

    private static @NotNull CompletableFuture<RegionLookupResult> getRegionLookupResult(
            GeographicalCoordinate coordinate,
            boolean fallbackLookup
    ) {
        return OpenStreetMapAPI.getCountryFromLocationAsync(coordinate, fallbackLookup)
                .thenApply(result -> {
                    String countryCode = result.countryCodeCCA2();
                    if (countryCode == null || countryCode.isBlank()) {
                        return new RegionLookupResult(
                                result.regionName(),
                                NavUtils.getCCA2FromCountryName(result.regionName()));
                    }
                    return result;
                });
    }

    private static boolean ownsRegion(@NonNull RegionLookupResult result) {
        return NetworkModule.getInstance().ownsRegion(
                result.regionName(),
                result.countryCodeCCA2()
        );
    }

    private static void logWarpFailure(String message, Throwable error) {
        Throwable cause = unwrapCompletionException(error);
        if (cause instanceof IOException) {
            BuildTeamTools.getInstance().getComponentLogger().error("{}: {}", message, cause.getMessage());
        } else {
            BuildTeamTools.getInstance().getComponentLogger().error(message, error);
        }
    }

    private static Throwable unwrapCompletionException(Throwable error) {
        while ((error instanceof CompletionException || error instanceof ExecutionException)
                && error.getCause() != null) {
            error = error.getCause();
        }
        return error;
    }
}
