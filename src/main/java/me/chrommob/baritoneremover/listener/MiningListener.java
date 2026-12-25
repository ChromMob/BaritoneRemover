package me.chrommob.baritoneremover.listener;

import com.github.retrooper.packetevents.event.SimplePacketListenerAbstract;
import com.github.retrooper.packetevents.event.simple.PacketPlayReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.DiggingAction;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerDigging;
import me.chrommob.baritoneremover.BaritoneRemover;
import me.chrommob.baritoneremover.data.DataHolder;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.BlockTargetData;

public class MiningListener extends SimplePacketListenerAbstract {
    private final DataHolder dataHolder;

    public MiningListener(BaritoneRemover pl) {
        this.dataHolder = pl.dataHolder();
    }

    @Override
    public void onPacketPlayReceive(PacketPlayReceiveEvent event) {
        if (!event.getPacketType().equals(PacketType.Play.Client.PLAYER_DIGGING)) {
            return;
        }
        User user = event.getUser();
        if (user == null || user.getName() == null) {
            return;
        }
        WrapperPlayClientPlayerDigging packet = new WrapperPlayClientPlayerDigging(event);
        DiggingAction action = packet.getAction();
        if (action != DiggingAction.START_DIGGING
                && action != DiggingAction.FINISHED_DIGGING
                && action != DiggingAction.CANCELLED_DIGGING) {
            return;
        }
        PlayerData pd = dataHolder.getPlayerData(user.getName(), user.getUUID());
        if (pd == null) {
            return;
        }
        Vector3i position = packet.getBlockPosition();
        BlockFace face = packet.getBlockFace();
        Object playerObj = event.getPlayer();
        double eyeHeight = PlayerData.resolveEyeHeight(playerObj, pd);

        if (action == DiggingAction.START_DIGGING) {
            if (position == null || face == null) {
                return;
            }
            pd.startMining(BlockTargetData.mining(position.x, position.y, position.z,
                    face.getModX(), face.getModY(), face.getModZ(), eyeHeight));
            return;
        }
        BlockTargetData targetData = null;
        if (position != null) {
            int fx = face != null ? face.getModX() : 0;
            int fy = face != null ? face.getModY() : 0;
            int fz = face != null ? face.getModZ() : 0;
            targetData = BlockTargetData.mining(position.x, position.y, position.z, fx, fy, fz, eyeHeight);
        }
        if (action == DiggingAction.FINISHED_DIGGING) {
            pd.finishMining(targetData);
            return;
        }
        pd.cancelMining(targetData);
    }
}
