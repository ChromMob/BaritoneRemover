package me.chrommob.baritoneremover.checks.inter;

import me.chrommob.baritoneremover.BaritoneRemover;
import me.chrommob.baritoneremover.config.ConfigData;
import me.chrommob.baritoneremover.config.ConfigManager;
import me.chrommob.baritoneremover.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;

import java.util.concurrent.atomic.AtomicInteger;

public abstract class Check {
    private static final long VL_DECAY_GRACE_MILLIS = 20_000L;

    private CheckType checkType;
    private final String name;
    private final String identifier;
    private final String description;
    private final int punishVl;
    public final PlayerData playerData;
    private final String playerName;
    private final boolean punish;
    private final String punishment;
    private final boolean hidden;
    private final boolean enabled;

    private final AtomicInteger currentVl = new AtomicInteger(0);
    private final AtomicInteger totalFlags = new AtomicInteger(0);
    private volatile long latestFlag = 0L;

    public Check(PlayerData playerData) {
        CheckData checkData = this.getClass().getAnnotation(CheckData.class);
        boolean annotationPresent = checkData != null;
        this.name = annotationPresent ? checkData.name() : "Unknown";
        this.identifier = annotationPresent ? checkData.identifier() : "Unknown";
        this.description = annotationPresent ? checkData.description() : "Unknown";
        CheckType annotatedType = annotationPresent ? checkData.checkType() : CheckType.NONE;
        this.hidden = annotationPresent && checkData.hidden();

        ConfigManager cm = ConfigManager.getInstance();
        ConfigData configData = cm != null ? cm.getConfigData(this.getClass()) : null;
        boolean cfgEnabled = configData == null || configData.enable();
        this.enabled = cfgEnabled && annotatedType != CheckType.NONE;
        this.checkType = cfgEnabled ? annotatedType : CheckType.NONE;
        this.punishVl = configData != null ? configData.punishVl() : 20;
        String rawPunishCmd = configData != null && configData.punishCommand() != null
                ? configData.punishCommand()
                : "kick %player%";
        this.punishment = rawPunishCmd.replace("%player%", playerData.name());
        this.punish = configData != null && configData.punish();
        this.playerData = playerData;
        this.playerName = playerData.name();
    }

    public abstract void run();

    public void increaseVl(int amount) {
        if (hidden) {
            return;
        }
        long now = playerData.packetDataList().currentTimeMillis();
        latestFlag = now;
        totalFlags.incrementAndGet();
        int vl = currentVl.addAndGet(amount);
        if (vl <= 0) {
            if (vl < 0) {
                currentVl.set(0);
            }
            return;
        }
        alert(vl);
        if (vl >= punishVl) {
            currentVl.set(0);
            punish();
        }
    }

    public void decayVl(long now) {
        if (currentVl.get() > 0 && now - latestFlag > VL_DECAY_GRACE_MILLIS) {
            currentVl.updateAndGet(vl -> vl > 0 ? vl - 1 : 0);
        }
    }

    public void resetVl() {
        currentVl.set(0);
    }

    public void resetState() {
        currentVl.set(0);
        totalFlags.set(0);
        latestFlag = 0L;
    }

    private void alert(int vl) {
        ConfigManager cm = ConfigManager.getInstance();
        if (cm == null) {
            return;
        }
        Component message = cm.punishmentMessage()
                .replaceText(TextReplacementConfig.builder().matchLiteral("{prefix}").replacement(cm.prefix()).build())
                .replaceText(TextReplacementConfig.builder().matchLiteral("{player}").replacement(playerName).build())
                .replaceText(TextReplacementConfig.builder().matchLiteral("{check}").replacement(name + " (" + identifier + ")").build())
                .replaceText(TextReplacementConfig.builder().matchLiteral("{vl}").replacement(String.valueOf(vl)).build())
                .replaceText(TextReplacementConfig.builder().matchLiteral("{punish-vl}").replacement(String.valueOf(punishVl)).build())
                .hoverEvent(Component.text(description).color(NamedTextColor.AQUA));
        if (cm.isAdventureAvailable()) {
            cm.adventure().permission("br.alert").sendMessage(message);
        }
        String messageString = PlainTextComponentSerializer.plainText().serialize(message);
        cm.appendDebug(messageString);
        String alertText = "Player " + playerName + " has been flagged for " + name + " (" + identifier + ") (VL: " + vl + "/" + punishVl + ")";
        cm.sender().add(alertText, playerName, vl >= punishVl);
    }

    public void debug(String text) {
        ConfigManager cm = ConfigManager.getInstance();
        String message = "Debug: " + playerName + " " + name + " (" + identifier + ") " + text;
        if (cm != null && (playerData.isDebug() || cm.logDebugToFile())) {
            cm.appendDebug(message);
        }
        if (playerData.isDebug() && cm != null) {
            playerData.sendDebug(cm.prefix()
                    .append(Component.text("Debug: ").color(NamedTextColor.WHITE))
                    .append(Component.text(playerName + " " + name + " (" + identifier + ") " + text)
                            .color(NamedTextColor.RED)));
        }
    }

    private void punish() {
        if (!punish || punishment == null || punishment.trim().isEmpty()) {
            return;
        }
        if (BaritoneRemover.scheduler() != null && Bukkit.getServer() != null) {
            BaritoneRemover.scheduler().run(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), punishment));
        }
    }

    public CheckType checkType() {
        return checkType;
    }

    public int currentVl() {
        return currentVl.get();
    }

    public int punishVl() {
        return punishVl;
    }

    public String name() {
        return name;
    }

    public String identifier() {
        return identifier;
    }

    public String description() {
        return description;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isHidden() {
        return hidden;
    }

    public long latestFlagTime() {
        return latestFlag;
    }

    public int totalFlags() {
        return totalFlags.get();
    }
}

