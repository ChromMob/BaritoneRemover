package me.chrommob.baritoneremover.listener;

import com.github.retrooper.packetevents.event.SimplePacketListenerAbstract;
import com.github.retrooper.packetevents.event.simple.PacketPlayReceiveEvent;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import me.chrommob.baritoneremover.BaritoneRemover;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.data.DataHolder;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.PacketData;

public class RotationListener extends SimplePacketListenerAbstract {
    private final DataHolder dataHolder;

    public RotationListener(BaritoneRemover pl) {
        this.dataHolder = pl.dataHolder();
    }

    @Override
    public void onPacketPlayReceive(final PacketPlayReceiveEvent event) {
        boolean flying = WrapperPlayClientPlayerFlying.isFlying(event.getPacketType());
        if (!flying) {
            return;
        }
        User user = event.getUser();
        if (user == null || user.getName() == null) {
            return;
        }
        PlayerData pd = dataHolder.getPlayerData(user.getName(), user.getUUID());
        if (pd == null) {
            return;
        }
        WrapperPlayClientPlayerFlying packet = new WrapperPlayClientPlayerFlying(event);
        pd.onFlyingTick(packet.isOnGround());

        if (packet.hasPositionChanged() && packet.hasRotationChanged()) {
            pd.updateBoth(packet.getLocation().getPosition(), packet.getLocation().getPitch(),
                    packet.getLocation().getYaw());
            return;
        }
        if (packet.hasPositionChanged()) {
            PacketData latestPosition = pd.packetDataList().getLatest(CheckType.POSITION, CheckType.FLYING);
            if (latestPosition == null || latestPosition.positionData() == null
                    || latestPosition.positionData().distance(packet.getLocation().getPosition()) > 0.0) {
                pd.updatePosition(packet.getLocation().getPosition());
            } else {
                pd.recordTick();
            }
            return;
        }
        if (packet.hasRotationChanged()) {
            pd.updateRotation(packet.getLocation().getPitch(), packet.getLocation().getYaw());
            return;
        }
        pd.recordTick();
    }
}
