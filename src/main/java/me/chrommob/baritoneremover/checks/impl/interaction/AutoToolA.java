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

@CheckData(name = "AutoTool", identifier = "A", checkType = CheckType.ANY,
        description = "Checks for instant Baritone hotbar slot swaps synchronized with block mining or placement")
public class AutoToolA extends Check {
    private static final int WINDOW_SIZE = 24;
    private static final long WINDOW_EXPIRY_MILLIS = 60_000L;
    private static final int TELEPORT_GRACE_TICKS = 10;
    private static final int MIN_DISTINCT_BLOCKS_THREE_SLOTS = 6;
    private static final int MIN_DISTINCT_SLOTS = 3;
    private static final int MIN_DISTINCT_BLOCKS_SNAP_ZERO_TICK = 5;
    private static final int MIN_SLOTS_SNAP_ZERO_TICK = 2;
    private static final int MIN_ZERO_TICK_SNAP_SWAPS = 4;
    private static final double MIN_SNAP_TURN_DEGREES = 15.0;
    private static final int MIN_EVENTS_BETWEEN_FLAGS = 2;
    private static final int FLAG_VL = 4;

    private final Deque<SwapSample> window = new ArrayDeque<>();
    private int nextPacketIndex = 0;
    private int lastMatchedSlotIndex = -1;
    private String lastMatchedBlockKey = null;
    private int eventsSinceFlag = 0;

    public AutoToolA(PlayerData playerData) {
        super(playerData);
    }

    @Override
    public synchronized void run() {
        PacketDatas packets = playerData.packetDataList();
        PacketData latest = packets.getLatest();
        if (latest == null) {
            return;
        }
        int oldestIdx = packets.oldestIndex();
        int startIdx;
        int endIdx = latest.index();
        startIdx = oldestIdx >= 0 ? Math.max(oldestIdx, nextPacketIndex) : endIdx + 1;
        if (startIdx > endIdx) {
            return;
        }
        nextPacketIndex = endIdx + 1;

        if (playerData.isBedrock() || playerData.isCreativeMode() || playerData.isSpectator()
                || playerData.isRecentTeleport(TELEPORT_GRACE_TICKS)) {
            return;
        }

        for (int idx = startIdx; idx <= endIdx; idx++) {
            PacketData action = packets.get(idx);
            if (action == null) {
                continue;
            }
            CheckType type = action.checkType();
            if (type == CheckType.MINING || type == CheckType.PLACE) {
                processAction(packets, action, type);
            }
        }
    }

    private void processAction(PacketDatas packets, PacketData action, CheckType type) {
        BlockTargetData target = action.blockTargetData();
        if (target == null) {
            return;
        }

        PacketData slotChange = packets.getPrevious(action, CheckType.SLOT_CHANGE);
        if (slotChange == null || slotChange.hotbarSlot() < 0) {
            return;
        }

        long tickDelta = action.tick() - slotChange.tick();
        long timeDelta = action.timeStamp() - slotChange.timeStamp();
        boolean withinTiming = type == CheckType.MINING
                ? (tickDelta >= 0L && tickDelta <= 1L && timeDelta >= 0L && timeDelta <= 80L)
                : (tickDelta >= 0L && tickDelta <= 2L && timeDelta >= 0L && timeDelta <= 90L);
        if (!withinTiming) {
            return;
        }

        String blockKey = type == CheckType.PLACE
                ? (target.x() + target.faceX()) + ":" + (target.y() + target.faceY()) + ":" + (target.z() + target.faceZ())
                : target.key();

        // Exempt manual wrong-tool retries: CANCELLED_DIGGING on same block within 5 ticks before swap+dig
        if (type == CheckType.MINING && hasRecentCancelledDig(packets, action, blockKey)) {
            return;
        }

        PacketData previousSlotChange = packets.getPrevious(slotChange, CheckType.SLOT_CHANGE);
        int prevSlot = previousSlotChange != null ? previousSlotChange.hotbarSlot() : -1;
        if (prevSlot == slotChange.hotbarSlot()) {
            return;
        }

        boolean zeroTick = tickDelta == 0L && timeDelta <= 25L;
        boolean precededBySnap = hasRecentAimSnap(packets, action);
        // Fast block-palette texturing builders routinely swap slots while placing blocks;
        // only count PLACE swaps that happen on the same tick as an aim snap.
        if (type == CheckType.PLACE && !(zeroTick && precededBySnap)) {
            return;
        }
        long now = action.timeStamp();

        String flagDetails = null;
        if (slotChange.index() == lastMatchedSlotIndex || blockKey.equals(lastMatchedBlockKey)) {
            return;
        }
        lastMatchedSlotIndex = slotChange.index();
        lastMatchedBlockKey = blockKey;

        window.addLast(new SwapSample(now, blockKey, slotChange.hotbarSlot(), prevSlot,
                zeroTick, zeroTick && precededBySnap));
        while (window.size() > WINDOW_SIZE
                || (!window.isEmpty() && now - window.peekFirst().timestamp > WINDOW_EXPIRY_MILLIS)) {
            window.pollFirst();
        }

        eventsSinceFlag++;
        if (eventsSinceFlag < MIN_EVENTS_BETWEEN_FLAGS || window.size() < MIN_DISTINCT_BLOCKS_SNAP_ZERO_TICK) {
            return;
        }

        Set<String> distinctBlocks = new HashSet<>();
        Set<Integer> distinctSlots = new HashSet<>();
        int zeroTickCount = 0;
        int zeroTickSnapCount = 0;
        int nonAdjacentJumpCount = 0;
        for (SwapSample sample : window) {
            distinctBlocks.add(sample.blockKey);
            distinctSlots.add(sample.newSlot);
            if (sample.zeroTick) {
                zeroTickCount++;
            }
            if (sample.zeroTickWithSnap) {
                zeroTickSnapCount++;
            }
            if (sample.prevSlot >= 0 && Math.abs(sample.newSlot - sample.prevSlot) > 1) {
                nonAdjacentJumpCount++;
            }
        }

        boolean threeSlotAutoTool = distinctBlocks.size() >= MIN_DISTINCT_BLOCKS_THREE_SLOTS
                && distinctSlots.size() >= MIN_DISTINCT_SLOTS
                && (zeroTickCount >= 2 || nonAdjacentJumpCount >= 3);
        boolean snapZeroTickAutoTool = distinctBlocks.size() >= MIN_DISTINCT_BLOCKS_SNAP_ZERO_TICK
                && distinctSlots.size() >= MIN_SLOTS_SNAP_ZERO_TICK
                && zeroTickSnapCount >= MIN_ZERO_TICK_SNAP_SWAPS;

        if (threeSlotAutoTool || snapZeroTickAutoTool) {
            eventsSinceFlag = 0;
            flagDetails = "blocks=" + distinctBlocks.size() + " slots=" + distinctSlots.size()
                    + " zeroTick=" + zeroTickCount + " zeroTickSnap=" + zeroTickSnapCount
                    + " jumps=" + nonAdjacentJumpCount
                    + " lastAction=" + type + " dtTick=" + tickDelta + " dtMs=" + timeDelta;
        }

        if (flagDetails != null) {
            debug(flagDetails);
            increaseVl(FLAG_VL);
        }
    }

    private static boolean hasRecentCancelledDig(PacketDatas packets, PacketData action, String blockKey) {
        PacketData cursor = action;
        while (true) {
            PacketData prev = packets.getPrevious(cursor);
            if (prev == null || (action.tick() - prev.tick()) > 5L) {
                break;
            }
            if (prev.cancelledMining() && prev.blockTargetData() != null
                    && blockKey.equals(prev.blockTargetData().key())) {
                return true;
            }
            cursor = prev;
        }
        return false;
    }

    private static boolean hasRecentAimSnap(PacketDatas packets, PacketData action) {
        PacketData rot = packets.getPrevious(action, CheckType.ROTATION, CheckType.FLYING);
        while (rot != null && (action.tick() - rot.tick()) <= 2L) {
            PacketData prevRot = packets.getPrevious(rot, CheckType.ROTATION, CheckType.FLYING);
            if (prevRot == null || prevRot.rotationData() == null || rot.rotationData() == null) {
                break;
            }
            if ((rot.tick() - prevRot.tick()) <= 2L
                    && rot.rotationData().distance(prevRot.rotationData()) >= MIN_SNAP_TURN_DEGREES) {
                return true;
            }
            rot = prevRot;
        }
        return false;
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        window.clear();
        nextPacketIndex = 0;
        lastMatchedSlotIndex = -1;
        lastMatchedBlockKey = null;
        eventsSinceFlag = 0;
    }

    private static final class SwapSample {
        private final long timestamp;
        private final String blockKey;
        private final int newSlot;
        private final int prevSlot;
        private final boolean zeroTick;
        private final boolean zeroTickWithSnap;

        private SwapSample(long timestamp, String blockKey, int newSlot, int prevSlot,
                boolean zeroTick, boolean zeroTickWithSnap) {
            this.timestamp = timestamp;
            this.blockKey = blockKey;
            this.newSlot = newSlot;
            this.prevSlot = prevSlot;
            this.zeroTick = zeroTick;
            this.zeroTickWithSnap = zeroTickWithSnap;
        }
    }
}
