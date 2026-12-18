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
    private static final int MIN_DISTINCT_BLOCKS = 4;
    private static final int MIN_DISTINCT_SLOTS = 2;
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
    public void run() {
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

        if (playerData.isBedrock() || playerData.isRecentTeleport(TELEPORT_GRACE_TICKS)) {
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

        PacketData previousSlotChange = packets.getPrevious(slotChange, CheckType.SLOT_CHANGE);
        int prevSlot = previousSlotChange != null ? previousSlotChange.hotbarSlot() : -1;
        if (prevSlot == slotChange.hotbarSlot()) {
            return;
        }

        String blockKey = type == CheckType.PLACE
                ? (target.x() + target.faceX()) + ":" + (target.y() + target.faceY()) + ":" + (target.z() + target.faceZ())
                : target.key();
        boolean zeroTick = tickDelta == 0L && timeDelta <= 25L;
        long now = action.timeStamp();

        String flagDetails = null;
        synchronized (this) {
            if (slotChange.index() == lastMatchedSlotIndex || blockKey.equals(lastMatchedBlockKey)) {
                return;
            }
            lastMatchedSlotIndex = slotChange.index();
            lastMatchedBlockKey = blockKey;

            window.addLast(new SwapSample(now, blockKey, slotChange.hotbarSlot(), prevSlot, zeroTick));
            while (window.size() > WINDOW_SIZE
                    || (!window.isEmpty() && now - window.peekFirst().timestamp > WINDOW_EXPIRY_MILLIS)) {
                window.pollFirst();
            }

            eventsSinceFlag++;
            if (eventsSinceFlag < MIN_EVENTS_BETWEEN_FLAGS || window.size() < MIN_DISTINCT_BLOCKS) {
                return;
            }

            Set<String> distinctBlocks = new HashSet<>();
            Set<Integer> distinctSlots = new HashSet<>();
            int zeroTickCount = 0;
            int nonAdjacentJumpCount = 0;
            for (SwapSample sample : window) {
                distinctBlocks.add(sample.blockKey);
                distinctSlots.add(sample.newSlot);
                if (sample.zeroTick) {
                    zeroTickCount++;
                }
                if (sample.prevSlot >= 0 && Math.abs(sample.newSlot - sample.prevSlot) > 1) {
                    nonAdjacentJumpCount++;
                }
            }

            if (distinctBlocks.size() >= MIN_DISTINCT_BLOCKS && distinctSlots.size() >= MIN_DISTINCT_SLOTS
                    && (zeroTickCount >= 2 || (window.size() >= 5 && nonAdjacentJumpCount >= 3))) {
                eventsSinceFlag = 0;
                flagDetails = "blocks=" + distinctBlocks.size() + " slots=" + distinctSlots.size()
                        + " zeroTick=" + zeroTickCount + " jumps=" + nonAdjacentJumpCount
                        + " lastAction=" + type + " dtTick=" + tickDelta + " dtMs=" + timeDelta;
            }
        }

        if (flagDetails != null) {
            debug(flagDetails);
            increaseVl(FLAG_VL);
        }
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

        private SwapSample(long timestamp, String blockKey, int newSlot, int prevSlot, boolean zeroTick) {
            this.timestamp = timestamp;
            this.blockKey = blockKey;
            this.newSlot = newSlot;
            this.prevSlot = prevSlot;
            this.zeroTick = zeroTick;
        }
    }
}
