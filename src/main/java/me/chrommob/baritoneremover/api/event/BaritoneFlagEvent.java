package me.chrommob.baritoneremover.api.event;

import me.chrommob.baritoneremover.checks.inter.CheckType;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Fired when a check increases a player's violation level.
 * <p>
 * Cancelling this event prevents the flag from updating VL, total flags, alerts, webhooks, or punishment.
 */
public class BaritoneFlagEvent extends BaritoneEvent {
    private static final HandlerList HANDLERS = new HandlerList();

    private final int previousVl;
    private final int vlAmount;
    private final boolean willPunish;

    public BaritoneFlagEvent(
            boolean async,
            Player player,
            String playerName,
            UUID playerUuid,
            String checkName,
            String checkIdentifier,
            String checkDescription,
            CheckType checkType,
            int previousVl,
            int vlAmount,
            int vl,
            int punishVl,
            int totalFlags,
            long timestamp,
            boolean willPunish
    ) {
        super(
                async,
                player,
                playerName,
                playerUuid,
                checkName,
                checkIdentifier,
                checkDescription,
                checkType,
                vl,
                punishVl,
                totalFlags,
                timestamp
        );
        this.previousVl = previousVl;
        this.vlAmount = vlAmount;
        this.willPunish = willPunish;
    }

    public int getPreviousVl() {
        return previousVl;
    }

    public int getVlAmount() {
        return vlAmount;
    }

    public boolean willPunish() {
        return willPunish;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
