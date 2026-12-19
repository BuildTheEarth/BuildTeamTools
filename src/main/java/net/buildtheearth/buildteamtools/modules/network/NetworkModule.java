package net.buildtheearth.buildteamtools.modules.network;

import com.alpsbte.alpslib.utils.ChatHelper;
import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import lombok.Getter;
import lombok.Setter;
import net.buildtheearth.buildteamtools.BuildTeamTools;
import net.buildtheearth.buildteamtools.modules.Module;
import net.buildtheearth.buildteamtools.modules.navigation.NavigationModule;
import net.buildtheearth.buildteamtools.modules.network.api.NetworkAPI;
import net.buildtheearth.buildteamtools.modules.network.listeners.NetworkJoinListener;
import net.buildtheearth.buildteamtools.modules.network.listeners.NetworkQuitListener;
import net.buildtheearth.buildteamtools.modules.network.model.BuildTeam;
import net.buildtheearth.buildteamtools.modules.network.model.Region;
import net.buildtheearth.buildteamtools.modules.network.model.RegionType;
import net.buildtheearth.buildteamtools.modules.stats.StatsModule;
import net.buildtheearth.buildteamtools.utils.WikiLinks;
import net.buildtheearth.buildteamtools.utils.io.MainConfig;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

@Getter
public class NetworkModule extends Module {

    public static final int CACHE_UPLOAD_SPEED = 20 * 60 * 10 + 20;
    private static final String DEFAULT_API_KEY = "00000000-0000-0000-0000-000000000000";

    /**
     * Information about the build team of this server
     * Nullable if build team is not loaded yet
     */
    @Setter
    private @Nullable BuildTeam buildTeam;

    /**
     * A list of players that are communicating with this server.
     */
    private final List<UUID> communicators = new ArrayList<>();

    /**
     * A list of all build teams of BuildTheEarth.
     */
    private final List<BuildTeam> buildTeams = new ArrayList<>();

    /**
     * A list of all regions of BuildTheEarth.
     */
    private final List<Region> regions = new ArrayList<>();


    @Getter
    private static NetworkModule instance = null;
    private final MainConfig config;

    public NetworkModule(MainConfig config) {
        super("Network", WikiLinks.ENTRY);
        this.config = config;
        instance = this;
    }

    @Override
    public void enable() {
        String apiKey = config.apiKey();
        if (apiKey == null || apiKey.isEmpty() || apiKey.equals(DEFAULT_API_KEY)) {
            shutdown("The API Key was not configured in the config.yml file.");
            return;
        }

        pingAllOnlinePlayers();

        try {
            // Updates the network cache and waits for it to complete
            updateCache().join();

            // After completion check if the build team is loaded
            if (getBuildTeam() == null) {
                shutdown("Failed to load the Build Team!");
                return;
            }
        } catch (CompletionException e) {
            shutdown("Failed to load the Build Team!" + " " + e.getCause().getMessage());
        }

        super.enable();
    }

    @Override
    public void registerListeners() {
        super.registerListeners(new NetworkJoinListener(), new NetworkQuitListener());
    }


    /**
     * Updates the cache of the proxy.
     */
    public CompletableFuture<Boolean> updateCache() {
        CompletableFuture<Boolean> future = new CompletableFuture<>();

        try {

            NetworkAPI.getBuildTeamInformation().thenRun(() -> NetworkAPI.setupCurrentServerData()
                    .thenRun(() ->
                            future.complete(null))
                    .exceptionally(e -> {
                        future.completeExceptionally(e);
                        return null;
                    })).exceptionally(e -> {
                future.completeExceptionally(e);
                return null;
            });

        } catch (Exception e) {
            future.completeExceptionally(e);
        }

        return future;
    }

    public CompletableFuture<Boolean> updateCacheAfterWarpMigration() {
        return NetworkAPI.getBuildTeamInformationForWarpMigration()
                .thenCompose(ignored -> NetworkAPI.setupCurrentServerDataForWarpMigration())
                .thenApply(ignored -> true);
    }

    public void enableDisabledModules() {
        if (!StatsModule.getInstance().isEnabled()) StatsModule.getInstance().enable();
        if (!NavigationModule.getInstance().isEnabled()) NavigationModule.getInstance().enable();
    }

    /**
     * Sends a ping to the network.
     * If the player is playing on a server connected to the network the proxy will answer with another ping message.
     * Afterwards the player will be added to the communicators list.
     *
     * @param p: Player to ping.
     */
    public void ping(Player p) {
        ByteArrayDataOutput out = ByteStreams.newDataOutput();
        out.writeUTF("Ping");
        out.writeUTF(p.getUniqueId().toString());
        out.writeUTF("Version: " + BuildTeamTools.getInstance().getPluginMeta().getVersion());
        p.sendPluginMessage(BuildTeamTools.getInstance(), "btt:buildteam", out.toByteArray());
    }

    /**
     * Sends a network ping for every player currently connected to the server.
     * {@link #ping(Player)}
     */
    public void pingAllOnlinePlayers() {
        Bukkit.getOnlinePlayers().forEach(this::ping);
    }

    /**
     * Sends a player server switch request to the proxy. The player will then be sent to the target server.
     *
     * @param player       The player aiming to switch server
     * @param targetServer The name of the server the player must switch to
     */
    public void switchServer(Player player, String targetServer) {
        ByteArrayDataOutput out = ByteStreams.newDataOutput();
        out.writeUTF("Connect");
        out.writeUTF(targetServer);
        player.sendPluginMessage(BuildTeamTools.getInstance(), "BungeeCord", out.toByteArray());
    }

    /**
     * Returns all regions of the given region type.
     *
     * @param regionType The region type to get the regions of
     * @return A list of all regions of the given region type
     */
    public static @NotNull List<Region> getRegionsByRegionType(RegionType regionType) {
        ArrayList<Region> regions = new ArrayList<>();
        for (Region region : NetworkModule.getInstance().getRegions())
            if (region.getType().equals(regionType))
                regions.add(region);

        return regions;
    }

    public boolean ownsRegion(String regionName, String countryCodeCca2) {
        if (buildTeam == null || buildTeam.getRegions() == null) {
            return false;
        }

        for (Region region : buildTeam.getRegions()) {
            ChatHelper.logDebug("Checking region: %s against %s, %s", region.toString(), regionName, countryCodeCca2);
            if (region.getName().equals(regionName)) {
                return true;
            }
            if (region.getType() == RegionType.COUNTRY
                    && countryCodeCca2 != null
                    && !countryCodeCca2.isBlank()
                    && countryCodeCca2.equalsIgnoreCase(region.getCountryCodeCca2())) {
                return true;
            }
        }

        return false;
    }


    // Getters & Setters

    /**
     * Returns the BuildTeam of the given teamID.
     *
     * @param teamID The ID of the BuildTeam
     * @return The BuildTeam with the given ID
     */
    public BuildTeam getBuildTeamByID(String teamID) {
        for (BuildTeam team : buildTeams)
            if (team.getID() != null && team.getID().equals(teamID))
                return team;

        return null;
    }
}
