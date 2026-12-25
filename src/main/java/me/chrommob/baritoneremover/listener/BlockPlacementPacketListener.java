package me.chrommob.baritoneremover.listener;

import com.github.retrooper.packetevents.event.SimplePacketListenerAbstract;
import com.github.retrooper.packetevents.event.simple.PacketPlayReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.world.BlockFace;
import com.github.retrooper.packetevents.util.Vector3f;
import com.github.retrooper.packetevents.util.Vector3i;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerBlockPlacement;
import me.chrommob.baritoneremover.BaritoneRemover;
import me.chrommob.baritoneremover.data.DataHolder;
import me.chrommob.baritoneremover.data.PlayerData;

public class BlockPlacementPacketListener extends SimplePacketListenerAbstract {
    private final DataHolder dataHolder;

    public BlockPlacementPacketListener(BaritoneRemover pl) {
        this.dataHolder = pl.dataHolder();
    }

    @Override
    public void onPacketPlayReceive(PacketPlayReceiveEvent event) {
        if (!event.getPacketType().equals(PacketType.Play.Client.PLAYER_BLOCK_PLACEMENT)) {
            return;
        }
        User user = event.getUser();
        if (user == null || user.getName() == null) {
            return;
        }
        WrapperPlayClientPlayerBlockPlacement packet = new WrapperPlayClientPlayerBlockPlacement(event);
        BlockFace face = packet.getFace();
        Vector3i blockPosition = packet.getBlockPosition();
        if (blockPosition == null || face == null || face == BlockFace.OTHER) {
            return;
        }
        int faceX = face.getModX();
        int faceY = face.getModY();
        int faceZ = face.getModZ();
        if (Math.abs(faceX) + Math.abs(faceY) + Math.abs(faceZ) != 1) {
            return;
        }
        PlayerData pd = dataHolder.getPlayerData(user.getName(), user.getUUID());
        if (pd == null) {
            return;
        }
        Vector3f cursor = packet.getCursorPosition();
        boolean hasCursor = cursor != null;
        float cursorX = hasCursor ? cursor.getX() : 0.0f;
        float cursorY = hasCursor ? cursor.getY() : 0.0f;
        float cursorZ = hasCursor ? cursor.getZ() : 0.0f;
        double eyeHeight = PlayerData.resolveEyeHeight(event.getPlayer(), pd);

        pd.recordPendingBlockPlacement(blockPosition.x, blockPosition.y, blockPosition.z,
                faceX, faceY, faceZ, cursorX, cursorY, cursorZ, hasCursor, eyeHeight);
    }
}
