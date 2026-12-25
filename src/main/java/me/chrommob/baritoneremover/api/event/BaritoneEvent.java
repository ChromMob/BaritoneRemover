package me.chrommob.baritoneremover.api.event;

import me.chrommob.baritoneremover.checks.inter.CheckType;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;

import java.util.UUID;

/**
 * Base class for cancellable BaritoneRemover events.
 * <p>
 * Events are fired inline on the thread executing the check, so {@link #isAsynchronous()} may be
 * {@code true} on packet/async threads and on Folia. {@link #getPlayer()} and {@link #getPlayerUuid()}
 * may be {@code null} when the player is offline or unavailable.
 */
public abstract class BaritoneEvent extends Event implements Cancellable {
    private final Player player;
    private final String playerName;
    private final UUID playerUuid;
    private final String checkName;
    private final String checkIdentifier;
    private final String checkDescription;
    private final CheckType checkType;
    private final int vl;
    private final int punishVl;
    private final int totalFlags;
    private final long timestamp;
    private boolean cancelled;

    protected BaritoneEvent(
            boolean async,
            Player player,
            String playerName,
            UUID playerUuid,
            String checkName,
            String checkIdentifier,
            String checkDescription,
            CheckType checkType,
            int vl,
            int punishVl,
            int totalFlags,
            long timestamp
    ) {
        super(async);
        this.player = player;
        this.playerName = playerName;
        this.playerUuid = playerUuid;
        this.checkName = checkName;
        this.checkIdentifier = checkIdentifier;
        this.checkDescription = checkDescription;
        this.checkType = checkType;
        this.vl = vl;
        this.punishVl = punishVl;
        this.totalFlags = totalFlags;
        this.timestamp = timestamp;
    }

    public Player getPlayer() {
        return player;
    }

    public String getPlayerName() {
        return playerName;
    }

    public UUID getPlayerUuid() {
        return playerUuid;
    }

    public String getCheckName() {
        return checkName;
    }

    public String getCheckIdentifier() {
        return checkIdentifier;
    }

    public String getCheckDescription() {
        return checkDescription;
    }

    public CheckType getCheckType() {
        return checkType;
    }

    public int getVl() {
        return vl;
    }

    public int getPunishVl() {
        return punishVl;
    }

    public int getTotalFlags() {
        return totalFlags;
    }

    public long getTimestamp() {
        return timestamp;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
