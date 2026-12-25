package me.chrommob.baritoneremover.api.event;

import me.chrommob.baritoneremover.checks.inter.CheckType;
import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Fired when a check reaches its punishment threshold and punishment is enabled with a non-empty command.
 * <p>
 * Cancelling this event prevents the punishment command from executing; the check's current VL is still reset to 0.
 */
public class BaritonePunishEvent extends BaritoneEvent {
    private static final HandlerList HANDLERS = new HandlerList();

    private final String punishCommand;

    public BaritonePunishEvent(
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
            long timestamp,
            String punishCommand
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
        this.punishCommand = punishCommand;
    }

    public String getPunishCommand() {
        return punishCommand;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
