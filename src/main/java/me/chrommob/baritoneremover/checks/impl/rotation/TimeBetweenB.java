package me.chrommob.baritoneremover.checks.impl.rotation;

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
import java.util.List;
import java.util.Set;

@CheckData(name = "TimeBetween", identifier = "B",
        description = "Checks for repeated inhumanly fast large rotations between block placements",
        checkType = CheckType.PLACE)
public class TimeBetweenB extends Check {
    private static final int RECENT_SCAN_LIMIT = 32;
    private static final int WINDOW_SIZE = 10;
    private static final long WINDOW_MILLIS = 30_000L;
    private static final long MAX_TICK_DELTA = 60L;
    private static final long MAX_ROTATION_AGE_TICKS = 5L;
    private static final float MIN_DISTANCE = 35.0f;
    private static final float MAX_DISTANCE = 260.0f;
    private static final double MAX_TIME_PER_DEGREE = 1.35;
    private static final int MIN_FAST_IN_WINDOW = 4;
    private static final int MIN_DISTINCT_COLUMNS = 3;
    private static final int FLAG_AMOUNT = 2;

    private final Deque<Sample> lastRotates = new ArrayDeque<>(WINDOW_SIZE);
    private int lastProcessedIndex = -1;

    public TimeBetweenB(PlayerData playerData) {
        super(playerData);
    }

    @Override
    public synchronized void run() {
        PacketDatas packetDatas = playerData.packetDataList();
        List<PacketData> recent = packetDatas.getRecent(RECENT_SCAN_LIMIT);
        for (int i = 0; i < recent.size(); i++) {
            PacketData latest = recent.get(i);
            if (latest == null || latest.index() <= lastProcessedIndex || latest.checkType() != checkType()) {
                continue;
            }
            lastProcessedIndex = latest.index();
            processPlacement(packetDatas, latest);
        }
    }

    private void processPlacement(PacketDatas packetDatas, PacketData latest) {
        if (playerData.isBedrock() || playerData.isSpectator() || playerData.isRecentTeleport(10)
                || playerData.isInVehicle() || playerData.isGliding()) {
            return;
        }
        PacketData previous = packetDatas.getPrevious(latest, checkType());
        if (previous == null) {
            return;
        }
        BlockTargetData latestTarget = latest.blockTargetData();
        BlockTargetData prevTarget = previous.blockTargetData();
        if (latestTarget != null && prevTarget != null
                && latestTarget.x() == prevTarget.x()
                && latestTarget.y() == prevTarget.y()
                && latestTarget.z() == prevTarget.z()
                && latestTarget.faceX() == prevTarget.faceX()
                && latestTarget.faceY() == prevTarget.faceY()
                && latestTarget.faceZ() == prevTarget.faceZ()) {
            return;
        }

        long tickDelta = latest.tick() - previous.tick();
        if (tickDelta <= 0L || tickDelta > MAX_TICK_DELTA) {
            return;
        }

        PacketData latestRotationInfo = packetDatas.getPrevious(latest, CheckType.ROTATION, CheckType.FLYING);
        PacketData previousRotationInfo = packetDatas.getPrevious(previous, CheckType.ROTATION, CheckType.FLYING);
        if (latestRotationInfo == null || latestRotationInfo.rotationData() == null
                || previousRotationInfo == null || previousRotationInfo.rotationData() == null) {
            return;
        }
        if (latest.tick() - latestRotationInfo.tick() > MAX_ROTATION_AGE_TICKS
                || previous.tick() - previousRotationInfo.tick() > MAX_ROTATION_AGE_TICKS) {
            return;
        }

        float distance = latestRotationInfo.rotationData().distance(previousRotationInfo.rotationData());
        if (distance < MIN_DISTANCE || distance > MAX_DISTANCE) {
            return;
        }

        long now = latest.timeStamp();
        int placedX = latestTarget != null ? (latestTarget.x() + latestTarget.faceX()) : 0;
        int placedZ = latestTarget != null ? (latestTarget.z() + latestTarget.faceZ()) : 0;
        double timeToRotate = (tickDelta * 50.0) / distance;
        lastRotates.addLast(new Sample(now, timeToRotate, placedX, placedZ));
        while (lastRotates.size() > WINDOW_SIZE
                || (!lastRotates.isEmpty() && (now - lastRotates.peekFirst().timestamp) > WINDOW_MILLIS)) {
            lastRotates.pollFirst();
        }

        int fastCount = 0;
        Set<Long> columns = new HashSet<>();
        for (Sample sample : lastRotates) {
            if (sample.value <= MAX_TIME_PER_DEGREE) {
                fastCount++;
                columns.add((((long) sample.placedX) << 32) ^ (sample.placedZ & 0xffffffffL));
            }
        }
        debug("timeToRotateB=" + timeToRotate + " tickDelta=" + tickDelta + " distanceB=" + distance
                + " fastCount=" + fastCount + " cols=" + columns.size());
        if (timeToRotate > MAX_TIME_PER_DEGREE || fastCount < MIN_FAST_IN_WINDOW
                || columns.size() < MIN_DISTINCT_COLUMNS) {
            return;
        }
        increaseVl(FLAG_AMOUNT);
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        lastRotates.clear();
        lastProcessedIndex = -1;
    }

    private static final class Sample {
        private final long timestamp;
        private final double value;
        private final int placedX;
        private final int placedZ;

        private Sample(long timestamp, double value, int placedX, int placedZ) {
            this.timestamp = timestamp;
            this.value = value;
            this.placedX = placedX;
            this.placedZ = placedZ;
        }
    }
}
