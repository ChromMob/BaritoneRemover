package me.chrommob.baritoneremover.listener;

import com.github.retrooper.packetevents.event.SimplePacketListenerAbstract;
import com.github.retrooper.packetevents.event.simple.PacketPlayReceiveEvent;
import com.github.retrooper.packetevents.event.simple.PacketPlaySendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientEntityAction;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientHeldItemChange;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerInput;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientSteerVehicle;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerHeldItemChange;
import me.chrommob.baritoneremover.BaritoneRemover;
import me.chrommob.baritoneremover.data.DataHolder;
import me.chrommob.baritoneremover.data.PlayerData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;

public class PlayerActionListener extends SimplePacketListenerAbstract implements Listener {
    private final DataHolder dataHolder;

    public PlayerActionListener(BaritoneRemover pl) {
        this.dataHolder = pl.dataHolder();
    }

    @Override
    public void onPacketPlayReceive(PacketPlayReceiveEvent event) {
        User user = event.getUser();
        if (user == null || user.getName() == null) {
            return;
        }
        Object type = event.getPacketType();
        if (PacketType.Play.Client.HELD_ITEM_CHANGE.equals(type)) {
            PlayerData pd = dataHolder.getPlayerData(user.getName(), user.getUUID());
            if (pd != null) {
                WrapperPlayClientHeldItemChange packet = new WrapperPlayClientHeldItemChange(event);
                pd.updateHotbarSlot(packet.getSlot());
            }
            return;
        }
        if (PacketType.Play.Client.ENTITY_ACTION.equals(type)) {
            PlayerData pd = dataHolder.getPlayerData(user.getName(), user.getUUID());
            if (pd == null) {
                return;
            }
            WrapperPlayClientEntityAction packet = new WrapperPlayClientEntityAction(event);
            WrapperPlayClientEntityAction.Action action = packet.getAction();
            if (action == null) {
                return;
            }
            switch (action) {
                case START_SNEAKING:
                    pd.setSneaking(true);
                    break;
                case STOP_SNEAKING:
                    pd.setSneaking(false);
                    break;
                case START_SPRINTING:
                    pd.setSprinting(true);
                    break;
                case STOP_SPRINTING:
                    pd.setSprinting(false);
                    break;
                case START_FLYING_WITH_ELYTRA:
                    pd.setGliding(true);
                    break;
                default:
                    break;
            }
            return;
        }
        if (PacketType.Play.Client.PLAYER_INPUT.equals(type)) {
            PlayerData pd = dataHolder.getPlayerData(user.getName(), user.getUUID());
            if (pd != null) {
                WrapperPlayClientPlayerInput packet = new WrapperPlayClientPlayerInput(event);
                pd.setSneaking(packet.isShift());
            }
            return;
        }
        if (PacketType.Play.Client.TELEPORT_CONFIRM.equals(type)) {
            PlayerData pd = dataHolder.getPlayerData(user.getName(), user.getUUID());
            if (pd != null) {
                pd.markTeleport();
            }
            return;
        }
        if (PacketType.Play.Client.STEER_VEHICLE.equals(type)) {
            PlayerData pd = dataHolder.getPlayerData(user.getName(), user.getUUID());
            if (pd != null) {
                WrapperPlayClientSteerVehicle packet = new WrapperPlayClientSteerVehicle(event);
                pd.setInVehicle(!packet.isUnmount());
            }
            return;
        }
        if (PacketType.Play.Client.VEHICLE_MOVE.equals(type) || PacketType.Play.Client.STEER_BOAT.equals(type)) {
            PlayerData pd = dataHolder.getPlayerData(user.getName(), user.getUUID());
            if (pd != null) {
                pd.setInVehicle(true);
            }
        }
    }

    @Override
    public void onPacketPlaySend(PacketPlaySendEvent event) {
        User user = event.getUser();
        if (user == null || user.getName() == null) {
            return;
        }
        Object type = event.getPacketType();
        if (PacketType.Play.Server.PLAYER_POSITION_AND_LOOK.equals(type)) {
            PlayerData pd = dataHolder.getPlayerData(user.getName(), user.getUUID());
            if (pd != null) {
                pd.markTeleport();
            }
            return;
        }
        if (PacketType.Play.Server.HELD_ITEM_CHANGE.equals(type)) {
            PlayerData pd = dataHolder.getPlayerData(user.getName(), user.getUUID());
            if (pd != null) {
                WrapperPlayServerHeldItemChange packet = new WrapperPlayServerHeldItemChange(event);
                pd.setServerHotbarSlot(packet.getSlot());
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVehicleEnter(VehicleEnterEvent event) {
        if (event.getEntered() instanceof Player) {
            Player player = (Player) event.getEntered();
            PlayerData pd = dataHolder.getPlayerData(player.getName(), player.getUniqueId());
            if (pd != null) {
                pd.setInVehicle(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVehicleExit(VehicleExitEvent event) {
        if (event.getExited() instanceof Player) {
            Player player = (Player) event.getExited();
            PlayerData pd = dataHolder.getPlayerData(player.getName(), player.getUniqueId());
            if (pd != null) {
                pd.setInVehicle(false);
            }
        }
    }
}
