package cn.orwoe.antientityxray;

import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Prevents entity-ESP by refusing entity tracking when blocks obstruct the viewer's line of sight.
 * All Bukkit/Paper API calls are intentionally performed on the main server thread.
 */
public final class AntiEntityXrayPlugin extends JavaPlugin implements Listener, CommandExecutor {
    private static final String ADMIN_PERMISSION = "antientityxray.admin";
    private static final String DEFAULT_BYPASS_PERMISSION = "antientityxray.bypass";

    /** viewer UUID -> (hidden entity UUID -> entity handle) */
    private final Map<UUID, Map<UUID, Entity>> hiddenEntities = new HashMap<>();
    private final Set<EntityType> excludedTypes = new HashSet<>();

    private double maxDistance;
    private double maxDistanceSquared;
    private int scanIntervalTicks;
    private boolean includePlayers;
    private boolean ignoreSpectators;
    private String bypassPermission;
    private BukkitTask scanTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();
        getServer().getPluginManager().registerEvents(this, this);
        if (getCommand("aex") != null) getCommand("aex").setExecutor(this);
        startScanner();
        getLogger().info("AntiEntityXray enabled. Entity tracking is filtered by block line of sight.");
    }

    @Override
    public void onDisable() {
        stopScanner();
        restoreAllHiddenEntities();
        getLogger().info("AntiEntityXray disabled; entities hidden by this plugin have been restored.");
    }

    private void loadSettings() {
        reloadConfig();
        maxDistance = Math.max(8.0, getConfig().getDouble("max-distance", 128.0));
        maxDistanceSquared = maxDistance * maxDistance;
        scanIntervalTicks = Math.max(1, getConfig().getInt("scan-interval-ticks", 1));
        includePlayers = getConfig().getBoolean("include-players", true);
        ignoreSpectators = getConfig().getBoolean("ignore-spectators", true);
        bypassPermission = getConfig().getString("bypass-permission", DEFAULT_BYPASS_PERMISSION);
        if (bypassPermission == null || bypassPermission.isBlank()) bypassPermission = DEFAULT_BYPASS_PERMISSION;

        excludedTypes.clear();
        for (String type : getConfig().getStringList("excluded-entity-types")) {
            try {
                excludedTypes.add(EntityType.valueOf(type.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException exception) {
                getLogger().warning("Unknown entity type in excluded-entity-types: " + type);
            }
        }
    }

    private void startScanner() {
        stopScanner();
        scanTask = Bukkit.getScheduler().runTaskTimer(this, this::scanOnlinePlayers, 1L, scanIntervalTicks);
    }

    private void stopScanner() {
        if (scanTask != null) {
            scanTask.cancel();
            scanTask = null;
        }
    }

    /** Cancelling this event prevents the initial entity tracking packet from being sent. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerTrackEntity(PlayerTrackEntityEvent event) {
        Player viewer = event.getPlayer();
        Entity entity = event.getEntity();
        if (isViewerExempt(viewer) || !shouldManage(viewer, entity)) return;
        if (!viewer.hasLineOfSight(entity)) {
            hideEntity(viewer, entity);
            event.setCancelled(true);
        }
    }

    private void scanOnlinePlayers() {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            if (isViewerExempt(viewer)) {
                restoreHiddenEntities(viewer);
                continue;
            }
            scanViewer(viewer);
        }
    }

    private boolean isViewerExempt(Player viewer) {
        return viewer.hasPermission(bypassPermission)
                || (ignoreSpectators && viewer.getGameMode() == GameMode.SPECTATOR);
    }

    private void scanViewer(Player viewer) {
        Map<UUID, Entity> hiddenForViewer = hiddenEntities.get(viewer.getUniqueId());
        Set<UUID> foundInScan = new HashSet<>();

        for (Entity entity : viewer.getNearbyEntities(maxDistance, maxDistance, maxDistance)) {
            if (!shouldManage(viewer, entity)) continue;
            if (viewer.getLocation().distanceSquared(entity.getLocation()) > maxDistanceSquared) continue;

            UUID entityId = entity.getUniqueId();
            foundInScan.add(entityId);
            if (viewer.hasLineOfSight(entity)) showEntity(viewer, entity);
            else hideEntity(viewer, entity);
        }

        if (hiddenForViewer == null || hiddenForViewer.isEmpty()) return;
        Iterator<Map.Entry<UUID, Entity>> iterator = hiddenForViewer.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Entity> entry = iterator.next();
            if (foundInScan.contains(entry.getKey())) continue;

            Entity entity = entry.getValue();
            if (entity.isValid() && entity.getWorld().equals(viewer.getWorld())) {
                if (!shouldManage(viewer, entity)) {
                    viewer.showEntity(this, entity);
                    iterator.remove();
                    continue;
                }
                double distanceSquared = viewer.getLocation().distanceSquared(entity.getLocation());
                if (distanceSquared <= maxDistanceSquared) continue;
                if (entity.getTrackedBy().contains(viewer)) continue;
            }
            if (entity.isValid()) viewer.showEntity(this, entity);
            iterator.remove();
        }
        if (hiddenForViewer.isEmpty()) hiddenEntities.remove(viewer.getUniqueId());
    }

    private boolean shouldManage(Player viewer, Entity entity) {
        if (!entity.isValid() || viewer.equals(entity)) return false;
        if (!viewer.getWorld().equals(entity.getWorld())) return false;
        if (entity instanceof Player && !includePlayers) return false;
        return !excludedTypes.contains(entity.getType());
    }

    private void hideEntity(Player viewer, Entity entity) {
        Map<UUID, Entity> hiddenForViewer = hiddenEntities.computeIfAbsent(
                viewer.getUniqueId(), ignored -> new HashMap<>());
        UUID entityId = entity.getUniqueId();
        if (hiddenForViewer.containsKey(entityId)) return;
        viewer.hideEntity(this, entity);
        hiddenForViewer.put(entityId, entity);
    }

    private void showEntity(Player viewer, Entity entity) {
        Map<UUID, Entity> hiddenForViewer = hiddenEntities.get(viewer.getUniqueId());
        if (hiddenForViewer == null) return;
        Entity hiddenEntity = hiddenForViewer.remove(entity.getUniqueId());
        if (hiddenEntity != null && hiddenEntity.isValid()) viewer.showEntity(this, hiddenEntity);
        if (hiddenForViewer.isEmpty()) hiddenEntities.remove(viewer.getUniqueId());
    }

    private void restoreHiddenEntities(Player viewer) {
        Map<UUID, Entity> hiddenForViewer = hiddenEntities.remove(viewer.getUniqueId());
        if (hiddenForViewer == null) return;
        for (Entity entity : hiddenForViewer.values()) {
            if (entity.isValid()) viewer.showEntity(this, entity);
        }
    }

    private void restoreAllHiddenEntities() {
        for (Player viewer : Bukkit.getOnlinePlayers()) restoreHiddenEntities(viewer);
        hiddenEntities.clear();
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        hiddenEntities.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
        restoreHiddenEntities(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerGameModeChange(PlayerGameModeChangeEvent event) {
        if (ignoreSpectators && event.getNewGameMode() == GameMode.SPECTATOR) {
            Bukkit.getScheduler().runTask(this, () -> restoreHiddenEntities(event.getPlayer()));
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission(ADMIN_PERMISSION)) {
            sender.sendMessage(ChatColor.RED + "You do not have permission to use this command.");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            loadSettings();
            startScanner();
            sender.sendMessage(ChatColor.GREEN + "AntiEntityXray configuration reloaded.");
            return true;
        }
        sender.sendMessage(ChatColor.YELLOW + "Usage: /aex reload");
        return true;
    }
}
