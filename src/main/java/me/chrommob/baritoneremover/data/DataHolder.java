package me.chrommob.baritoneremover.data;

import me.chrommob.baritoneremover.BaritoneRemover;

import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class DataHolder {
    private final Map<String, PlayerData> playerDataMap = new ConcurrentHashMap<>();
    private final BaritoneRemover plugin;

    public DataHolder(BaritoneRemover plugin) {
        this.plugin = plugin;
    }

    public PlayerData getPlayerData(String name) {
        return getPlayerData(name, null);
    }

    public PlayerData getPlayerData(String name, UUID uuid) {
        if (name == null) {
            return null;
        }
        return playerDataMap.computeIfAbsent(name, s -> new PlayerData(s, uuid, plugin != null ? plugin.checks() : null));
    }

    public PlayerData getIfPresent(String name) {
        if (name == null) {
            return null;
        }
        return playerDataMap.get(name);
    }

    public void removePlayerData(String name) {
        if (name == null) {
            return;
        }
        PlayerData removed = playerDataMap.remove(name);
        if (removed != null) {
            removed.clearDebug();
        }
    }

    public Collection<PlayerData> allPlayerData() {
        return Collections.unmodifiableCollection(playerDataMap.values());
    }

    public void clear() {
        for (PlayerData pd : playerDataMap.values()) {
            pd.clearDebug();
        }
        playerDataMap.clear();
    }
}
