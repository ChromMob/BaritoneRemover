package me.chrommob.baritoneremover.checks.impl.interaction;

import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.data.PacketDatas;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.BlockTargetData;
import me.chrommob.baritoneremover.data.types.PacketData;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

@CheckData(name = "PlacementCursor", identifier = "A", checkType = CheckType.PLACE,
        description = "Checks for Baritone sub-block placement cursor coordinate clustering")
public class PlacementCursorA extends Check {
    private static final int WINDOW_SIZE = 16;
    private static final long WINDOW_EXPIRY_MILLIS = 60_000L;
    private static final int TELEPORT_GRACE_TICKS = 10;
    private static final int EVALUATE_INTERVAL_PLACEMENTS = 5;
    private static final float MIN_PITCH_SPREAD = 3.0f;
    private static final int FLAG_VL = 4;

    private static final float SIDE_QUARTER_TOLERANCE = 0.03f;
    private static final float CENTER_TOLERANCE = 0.06f;

    private final Deque<PlacementSample> window = new ArrayDeque<>();
    private final Set<String> seenPlacedBlocks = new HashSet<>();
    private int placementsSinceFlag = 0;
    private int nextPacketIndex = 0;

    public PlacementCursorA(PlayerData playerData) {
        super(playerData);
    }

    @Override
    public void run() {
        if (playerData.isBedrock() || playerData.isSpectator() || playerData.isRecentTeleport(TELEPORT_GRACE_TICKS)) {
            return;
        }
        PacketDatas packets = playerData.packetDataList();
        PacketData latest = packets.getLatest();
        if (latest == null) {
            return;
        }

        int oldestIdx = packets.oldestIndex();
        int startIdx;
        int endIdx = latest.index();
        synchronized (this) {
            startIdx = oldestIdx >= 0 ? Math.max(oldestIdx, nextPacketIndex) : endIdx + 1;
            if (startIdx > endIdx) {
                return;
            }
            nextPacketIndex = endIdx + 1;
        }

        for (int idx = startIdx; idx <= endIdx; idx++) {
            PacketData pkt = packets.get(idx);
            if (pkt == null || pkt.checkType() != CheckType.PLACE || pkt.blockTargetData() == null) {
                continue;
            }
            processPlacement(packets, pkt);
        }
    }

    private void processPlacement(PacketDatas packets, PacketData placementPacket) {
        BlockTargetData target = placementPacket.blockTargetData();
        if (!target.hasCursor() || !target.hasValidFace()) {
            return;
        }

        PacketData rotPkt = packets.getPrevious(placementPacket, CheckType.ROTATION, CheckType.FLYING);
        if (rotPkt == null || rotPkt.rotationData() == null) {
            return;
        }
        float pitch = rotPkt.rotationData().pitch();

        int placedX = target.x() + target.faceX();
        int placedY = target.y() + target.faceY();
        int placedZ = target.z() + target.faceZ();
        String placedKey = placedX + ":" + placedY + ":" + placedZ;
        long now = placementPacket.timeStamp();
        boolean sneaking = playerData.isSneaking();

        String flagReason = null;
        synchronized (this) {
            if (seenPlacedBlocks.contains(placedKey)) {
                return;
            }
            seenPlacedBlocks.add(placedKey);
            if (seenPlacedBlocks.size() > 128) {
                seenPlacedBlocks.clear();
                for (PlacementSample sample : window) {
                    seenPlacedBlocks.add(sample.placedKey);
                }
                seenPlacedBlocks.add(placedKey);
            }

            window.addLast(new PlacementSample(now, placedKey, placedX, placedZ,
                    target.faceX(), target.faceY(), target.faceZ(),
                    target.cursorX(), target.cursorY(), target.cursorZ(), sneaking, pitch));

            while (window.size() > WINDOW_SIZE
                    || (!window.isEmpty() && now - window.peekFirst().timestamp > WINDOW_EXPIRY_MILLIS)) {
                window.pollFirst();
            }

            placementsSinceFlag++;
            if (placementsSinceFlag < EVALUATE_INTERVAL_PLACEMENTS || window.size() < 6) {
                return;
            }

            int sideCount = 0;
            int sideQuarterCount = 0;
            int exactCenterCount = 0;
            int nearHalfCount = 0;
            int builderGridCount = 0;
            int sneakingCount = 0;
            float minPitch = Float.MAX_VALUE;
            float maxPitch = -Float.MAX_VALUE;
            float minSidePitch = Float.MAX_VALUE;
            float maxSidePitch = -Float.MAX_VALUE;
            Set<Long> distinctColumns = new HashSet<>();
            Set<Integer> distinctCursors = new HashSet<>();

            for (PlacementSample sample : window) {
                minPitch = Math.min(minPitch, sample.pitch);
                maxPitch = Math.max(maxPitch, sample.pitch);
                distinctColumns.add((((long) sample.placedX) << 32) ^ (sample.placedZ & 0xffffffffL));
                int cursorHash = (Math.round(sample.cursorX * 100.0f) * 31 + Math.round(sample.cursorY * 100.0f)) * 31
                        + Math.round(sample.cursorZ * 100.0f);
                distinctCursors.add(cursorHash);
                if (sample.sneaking) {
                    sneakingCount++;
                }

                if (sample.faceY == 0) {
                    sideCount++;
                    minSidePitch = Math.min(minSidePitch, sample.pitch);
                    maxSidePitch = Math.max(maxSidePitch, sample.pitch);
                    float u = sample.faceX == 0 ? sample.cursorX : sample.cursorZ;
                    float v = sample.cursorY;
                    if (near(u, 0.5f, 0.002f) && near(v, 0.5f, 0.002f)) {
                        exactCenterCount++;
                    }
                    if (near(v, 0.25f, SIDE_QUARTER_TOLERANCE) && near(u, 0.5f, CENTER_TOLERANCE)) {
                        sideQuarterCount++;
                    }
                    boolean vHelperOrCenter = near(v, 0.5f, CENTER_TOLERANCE)
                            || near(v, 0.25f, SIDE_QUARTER_TOLERANCE)
                            || near(v, 0.75f, SIDE_QUARTER_TOLERANCE);
                    if (near(u, 0.5f, CENTER_TOLERANCE) && vHelperOrCenter) {
                        nearHalfCount++;
                    }
                    boolean uGrid = near(u, 0.5f, CENTER_TOLERANCE)
                            || near(u, 0.1f, CENTER_TOLERANCE)
                            || near(u, 0.9f, CENTER_TOLERANCE);
                    if (uGrid && vHelperOrCenter) {
                        builderGridCount++;
                    }
                } else {
                    float u = sample.cursorX;
                    float v = sample.cursorZ;
                    if (near(u, 0.5f, 0.002f) && near(v, 0.5f, 0.002f)) {
                        exactCenterCount++;
                    }
                    if (near(u, 0.5f, CENTER_TOLERANCE) && near(v, 0.5f, CENTER_TOLERANCE)) {
                        nearHalfCount++;
                    }
                    boolean uHalf = near(u, 0.5f, CENTER_TOLERANCE);
                    boolean vHalf = near(v, 0.5f, CENTER_TOLERANCE);
                    boolean uEdge = near(u, 0.1f, CENTER_TOLERANCE) || near(u, 0.9f, CENTER_TOLERANCE);
                    boolean vEdge = near(v, 0.1f, CENTER_TOLERANCE) || near(v, 0.9f, CENTER_TOLERANCE);
                    if ((uHalf && vHalf) || (uHalf && vEdge) || (vHalf && uEdge)) {
                        builderGridCount++;
                    }
                }
            }

            int distinctXZ = distinctColumns.size();
            int uniqueCursorCount = distinctCursors.size();
            float pitchSpread = maxPitch - minPitch;
            float sidePitchSpread = sideCount > 0 ? (maxSidePitch - minSidePitch) : 0.0f;

            boolean movementHelperSideMatch = sideCount >= 5 && sideQuarterCount >= 5
                    && distinctXZ >= 3 && sidePitchSpread >= MIN_PITCH_SPREAD;
            boolean exactCenterLock = exactCenterCount >= 5 && distinctXZ >= 3
                    && pitchSpread >= MIN_PITCH_SPREAD;
            boolean builderCenterCluster = window.size() >= 10 && nearHalfCount >= 6
                    && distinctXZ >= 3 && uniqueCursorCount >= 4 && pitchSpread >= MIN_PITCH_SPREAD;
            boolean builderGridSneakCluster = window.size() >= 10 && builderGridCount >= 9
                    && sneakingCount >= 8 && distinctXZ >= 3 && uniqueCursorCount >= 4
                    && pitchSpread >= MIN_PITCH_SPREAD;

            if (movementHelperSideMatch || exactCenterLock || builderCenterCluster || builderGridSneakCluster) {
                placementsSinceFlag = 0;
                flagReason = "size=" + window.size() + " sideQuarter=" + sideQuarterCount + "/" + sideCount
                        + " exactCenter=" + exactCenterCount + " nearHalf=" + nearHalfCount
                        + " grid=" + builderGridCount + " sneak=" + sneakingCount + " cols=" + distinctXZ
                        + " cur=" + uniqueCursorCount + " pitchSpread=" + pitchSpread;
            }
        }

        if (flagReason != null) {
            debug(flagReason);
            increaseVl(FLAG_VL);
        }
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        window.clear();
        seenPlacedBlocks.clear();
        placementsSinceFlag = 0;
        nextPacketIndex = 0;
    }

    private static boolean near(float value, float target, float tolerance) {
        return Math.abs(value - target) <= tolerance;
    }

    private static final class PlacementSample {
        private final long timestamp;
        private final String placedKey;
        private final int placedX;
        private final int placedZ;
        private final int faceX;
        private final int faceY;
        private final int faceZ;
        private final float cursorX;
        private final float cursorY;
        private final float cursorZ;
        private final boolean sneaking;
        private final float pitch;

        private PlacementSample(long timestamp, String placedKey, int placedX, int placedZ,
                int faceX, int faceY, int faceZ, float cursorX, float cursorY, float cursorZ,
                boolean sneaking, float pitch) {
            this.timestamp = timestamp;
            this.placedKey = placedKey;
            this.placedX = placedX;
            this.placedZ = placedZ;
            this.faceX = faceX;
            this.faceY = faceY;
            this.faceZ = faceZ;
            this.cursorX = cursorX;
            this.cursorY = cursorY;
            this.cursorZ = cursorZ;
            this.sneaking = sneaking;
            this.pitch = pitch;
        }
    }
}
