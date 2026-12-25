package me.chrommob.baritoneremover.commands;

import co.aikar.commands.BaseCommand;
import co.aikar.commands.annotation.CommandAlias;
import co.aikar.commands.annotation.CommandCompletion;
import co.aikar.commands.annotation.CommandPermission;
import co.aikar.commands.annotation.Optional;
import co.aikar.commands.annotation.Subcommand;
import co.aikar.commands.annotation.Syntax;
import me.chrommob.baritoneremover.BaritoneRemover;
import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.config.ConfigManager;
import me.chrommob.baritoneremover.data.DataHolder;
import me.chrommob.baritoneremover.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@CommandAlias("br|baritoneremover")
@CommandPermission("br.debug")
public class DebugCommand extends BaseCommand {
    public final DataHolder dataHolder;

    public DebugCommand(BaritoneRemover pl) {
        this.dataHolder = pl.dataHolder();
    }

    @Subcommand("debug")
    @CommandCompletion("@players")
    @Syntax("[player]")
    public void onDebug(CommandSender sender, @Optional String playerName) {
        Player target = resolveTarget(sender, playerName, "Usage: /br debug <player>");
        if (target == null) {
            return;
        }
        PlayerData pd = dataHolder.getPlayerData(target.getName(), target.getUniqueId());
        boolean enabled = pd.toggleDebug(sender);
        ConfigManager cm = ConfigManager.getInstance();
        cm.adventure().sender(sender).sendMessage(cm.prefix()
                .append(Component.text("Debug mode for " + target.getName() + " "
                        + (enabled ? "enabled!" : "disabled!"))
                        .color(enabled ? NamedTextColor.GREEN : NamedTextColor.RED)));
        if (enabled && target.hasPermission("br.bypass")) {
            cm.adventure().sender(sender).sendMessage(cm.prefix()
                    .append(Component.text(target.getName()
                            + " has br.bypass; debug mode will temporarily run checks anyway.")
                            .color(NamedTextColor.YELLOW)));
        }
    }

    @Subcommand("status")
    @CommandCompletion("@players")
    @Syntax("[player]")
    public void onStatus(CommandSender sender, @Optional String playerName) {
        Player target = resolveTarget(sender, playerName, "Usage: /br status <player>");
        if (target == null) {
            return;
        }
        PlayerData pd = dataHolder.getPlayerData(target.getName(), target.getUniqueId());
        ConfigManager cm = ConfigManager.getInstance();

        cm.adventure().sender(sender).sendMessage(cm.prefix()
                .append(Component.text("Status for " + target.getName() + ":").color(NamedTextColor.GOLD)));

        BaritoneRemover plugin = BaritoneRemover.getInstance();
        String tpsText = plugin != null ? String.format("%.1f", plugin.currentTps()) : "n/a";
        String stateSummary = "State: ticks=" + pd.clientTicks()
                + " slot=" + pd.currentHotbarSlot()
                + " onGround=" + pd.isOnGround()
                + " sneaking=" + pd.isSneaking()
                + " sprinting=" + pd.isSprinting()
                + " gliding=" + pd.isGliding()
                + " creativeFly=" + pd.isCreativeFlying()
                + " spectator=" + pd.isSpectator()
                + " vehicle=" + pd.isInVehicle()
                + " bedrock=" + pd.isBedrock()
                + " cinematic=" + pd.isCinematic()
                + " recentTp=" + pd.isRecentTeleport(20)
                + " (tpTick=" + pd.lastTeleportTick() + ")"
                + " recentVel=" + pd.isRecentVelocity(20)
                + " tps=" + tpsText
                + " packets=" + pd.packetDataList().size();
        cm.adventure().sender(sender).sendMessage(Component.text(stateSummary).color(NamedTextColor.GRAY));

        List<Check> activeChecks = new ArrayList<>();
        for (Check check : pd.checks()) {
            if (check.isEnabled() && !check.isHidden()) {
                activeChecks.add(check);
            }
        }
        activeChecks.sort(Comparator.comparing(Check::name).thenComparing(Check::identifier));

        cm.adventure().sender(sender).sendMessage(
                Component.text("Active checks (" + activeChecks.size() + "):").color(NamedTextColor.AQUA));
        for (Check check : activeChecks) {
            int vl = check.currentVl();
            int punishVl = check.punishVl();
            NamedTextColor lineColor = vl > 0 ? NamedTextColor.RED : NamedTextColor.GREEN;
            String line = " - " + check.name() + " (" + check.identifier() + "): VL="
                    + vl + "/" + punishVl + " flags=" + check.totalFlags();
            cm.adventure().sender(sender).sendMessage(Component.text(line).color(lineColor));
        }
    }

    @Subcommand("reset")
    @CommandCompletion("@players")
    @Syntax("[player]")
    public void onReset(CommandSender sender, @Optional String playerName) {
        Player target = resolveTarget(sender, playerName, "Usage: /br reset <player>");
        if (target == null) {
            return;
        }
        PlayerData pd = dataHolder.getPlayerData(target.getName(), target.getUniqueId());
        pd.resetChecks();
        ConfigManager cm = ConfigManager.getInstance();
        cm.adventure().sender(sender).sendMessage(cm.prefix()
                .append(Component.text("Reset all VLs and check state for " + target.getName() + ".")
                        .color(NamedTextColor.GREEN)));
    }

    private Player resolveTarget(CommandSender sender, String playerName, String usage) {
        if (playerName == null || playerName.isEmpty()) {
            if (!(sender instanceof Player)) {
                sender.sendMessage(usage);
                return null;
            }
            return (Player) sender;
        }
        Player target = Bukkit.getPlayerExact(playerName);
        if (target == null) {
            sender.sendMessage("Player '" + playerName + "' is not online.");
            return null;
        }
        return target;
    }
}
