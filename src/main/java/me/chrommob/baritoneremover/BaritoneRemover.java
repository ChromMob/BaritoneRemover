package me.chrommob.baritoneremover;

import co.aikar.commands.PaperCommandManager;
import com.github.retrooper.packetevents.PacketEvents;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.Checks;
import me.chrommob.baritoneremover.commands.DebugCommand;
import me.chrommob.baritoneremover.commands.ReloadCommand;
import me.chrommob.baritoneremover.config.ConfigManager;
import me.chrommob.baritoneremover.data.DataHolder;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.Scheduler;
import me.chrommob.baritoneremover.listener.BlockPlaceListener;
import me.chrommob.baritoneremover.listener.BlockPlacementPacketListener;
import me.chrommob.baritoneremover.listener.DisconnectListener;
import me.chrommob.baritoneremover.listener.MiningListener;
import me.chrommob.baritoneremover.listener.PlayerActionListener;
import me.chrommob.baritoneremover.listener.RotationListener;
import org.bstats.bukkit.Metrics;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;

public final class BaritoneRemover extends JavaPlugin {
    private static volatile BaritoneRemover instance;
    private static Scheduler scheduler;

    private DataHolder dataHolder;
    private Checks checks;
    private ConfigManager configManager;
    private File configFile;
    private File debugFolder;

    private final AtomicBoolean lowTps = new AtomicBoolean(false);
    private volatile double currentTps = 20.0;
    private volatile long lastTpsCheck = System.currentTimeMillis();
    private volatile int tpsTaskId = -1;
    private volatile int vlDecayTaskId = -1;

    public static BaritoneRemover getInstance() {
        return instance;
    }

    public static Scheduler scheduler() {
        return scheduler;
    }

    @Override
    public void onLoad() {
        instance = this;
        scheduler = new Scheduler(this);
        File dataFolder = getDataFolder();
        configFile = new File(dataFolder, "config.yml");
        debugFolder = new File(dataFolder, "debug");
        if (!dataFolder.exists()) {
            dataFolder.mkdirs();
        }
        if (!debugFolder.exists()) {
            debugFolder.mkdirs();
        }
        PacketEvents.setAPI(SpigotPacketEventsBuilder.build(this));
        PacketEvents.getAPI().getSettings().reEncodeByDefault(false)
                .checkForUpdates(false)
                .bStats(true);
        PacketEvents.getAPI().load();
    }

    @Override
    public void onEnable() {
        instance = this;
        PaperCommandManager commandManager = new PaperCommandManager(this);

        new Metrics(this, 19704);
        dataHolder = new DataHolder(this);
        checks = new Checks(this);
        configManager = new ConfigManager(this);

        commandManager.registerCommand(new DebugCommand(this));
        commandManager.registerCommand(new ReloadCommand(this));

        DisconnectListener disconnectListener = new DisconnectListener(this);
        PlayerActionListener playerActionListener = new PlayerActionListener(this);

        getServer().getPluginManager().registerEvents(new BlockPlaceListener(this), this);
        getServer().getPluginManager().registerEvents(disconnectListener, this);
        getServer().getPluginManager().registerEvents(playerActionListener, this);

        PacketEvents.getAPI().getEventManager().registerListener(new RotationListener(this));
        PacketEvents.getAPI().getEventManager().registerListener(disconnectListener);
        PacketEvents.getAPI().getEventManager().registerListener(new MiningListener(this));
        PacketEvents.getAPI().getEventManager().registerListener(new BlockPlacementPacketListener(this));
        PacketEvents.getAPI().getEventManager().registerListener(playerActionListener);
        PacketEvents.getAPI().init();

        lastTpsCheck = System.currentTimeMillis();
        tpsTaskId = scheduler.runTimer(this::updateTps, 20L, 20L);
        vlDecayTaskId = scheduler.runTimer(this::decayAllVls, 200L, 200L);
    }

    private void updateTps() {
        long now = System.currentTimeMillis();
        long elapsed = now - lastTpsCheck;
        lastTpsCheck = now;
        if (elapsed > 0L) {
            double tps = Math.min(20.0, 20_000.0 / elapsed);
            currentTps = tps;
            ConfigManager cm = configManager;
            if (cm != null) {
                lowTps.set(tps < cm.minTps());
            }
        }
    }

    private void decayAllVls() {
        if (dataHolder == null) {
            return;
        }
        long now = System.currentTimeMillis();
        for (PlayerData pd : dataHolder.allPlayerData()) {
            for (Check check : pd.checks()) {
                check.decayVl(now);
            }
        }
    }

    public boolean isLowTps() {
        return lowTps.get();
    }

    public double currentTps() {
        return currentTps;
    }

    public void reload() {
        if (configManager != null) {
            configManager.loadConfig();
            lowTps.set(currentTps < configManager.minTps());
        }
        if (dataHolder != null) {
            dataHolder.clear();
        }
    }

    @Override
    public void onDisable() {
        if (scheduler != null) {
            if (tpsTaskId != -1) {
                scheduler.cancel(tpsTaskId);
                tpsTaskId = -1;
            }
            if (vlDecayTaskId != -1) {
                scheduler.cancel(vlDecayTaskId);
                vlDecayTaskId = -1;
            }
        }
        if (PacketEvents.getAPI() != null) {
            PacketEvents.getAPI().terminate();
        }
        if (dataHolder != null) {
            dataHolder.clear();
        }
        if (configManager != null) {
            configManager.sender().shutdown();
            configManager.shutdown();
        }
        instance = null;
    }

    public DataHolder dataHolder() {
        return dataHolder;
    }

    public Checks checks() {
        return checks;
    }

    public ConfigManager configManager() {
        return configManager;
    }

    public File configFile() {
        return configFile;
    }

    public File debugFolder() {
        return debugFolder;
    }
}
