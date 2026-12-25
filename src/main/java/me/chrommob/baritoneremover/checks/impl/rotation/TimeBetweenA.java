package me.chrommob.baritoneremover.checks.impl.rotation;

import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.data.PacketDatas;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.PacketData;

import java.util.ArrayDeque;
import java.util.Deque;

@CheckData(name = "TimeBetween", identifier = "A",
        description = "Checks for repeated inhumanly fast large rotations between non-instant block breaks",
        checkType = CheckType.MINING)
public class TimeBetweenA extends Check {
    private static final int WINDOW_SIZE = 10;
    private static final long WINDOW_MILLIS = 30_000L;
    private static final long MIN_PREV_BREAK_MILLIS = 100L;
    private static final long MAX_TICK_DELTA = 60L;
    private static final long MAX_ROTATION_AGE_TICKS = 5L;
    private static final float MIN_DISTANCE = 35.0f;
    private static final double MAX_TIME_PER_DEGREE = 1.35;
    private static final double MAX_STD_DEV = 25.0;
    private static final int MIN_FAST_IN_WINDOW = 4;
    private static final int FLAG_AMOUNT = 2;

    private final Deque<Sample> lastRotates = new ArrayDeque<>(WINDOW_SIZE);

    public TimeBetweenA(PlayerData playerData) {
        super(playerData);
    }

    @Override
    public synchronized void run() {
        if (playerData.isBedrock() || playerData.isCreativeMode() || playerData.isSpectator()
                || playerData.isRecentTeleport(10)
                || playerData.isInVehicle() || playerData.isGliding()) {
            return;
        }
        PacketDatas packetDatas = playerData.packetDataList();
        PacketData latest = packetDatas.getLatest(CheckType.MINING);
        if (latest == null) {
            return;
        }
        PacketData previous = packetDatas.getPrevious(latest, CheckType.MINED);
        if (previous == null) {
            return;
        }
        PacketData prevStart = packetDatas.getPrevious(previous, CheckType.MINING);
        if (prevStart == null || (previous.timeStamp() - prevStart.timeStamp()) < MIN_PREV_BREAK_MILLIS) {
            return;
        }
        if (latest.blockTargetData() != null && previous.blockTargetData() != null
                && latest.blockTargetData().key().equals(previous.blockTargetData().key())) {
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
        if (distance < MIN_DISTANCE) {
            return;
        }

        long now = latest.timeStamp();
        double timeToRotate = (tickDelta * 50.0) / distance;
        lastRotates.addLast(new Sample(now, timeToRotate));
        while (lastRotates.size() > WINDOW_SIZE
                || (!lastRotates.isEmpty() && (now - lastRotates.peekFirst().timestamp) > WINDOW_MILLIS)) {
            lastRotates.pollFirst();
        }
        if (lastRotates.size() < MIN_FAST_IN_WINDOW) {
            return;
        }

        double sum = 0.0;
        int fastCount = 0;
        for (Sample sample : lastRotates) {
            sum += sample.value;
            if (sample.value <= MAX_TIME_PER_DEGREE) {
                fastCount++;
            }
        }
        double mean = sum / lastRotates.size();
        double squaredDiffSum = 0.0;
        for (Sample sample : lastRotates) {
            double diff = sample.value - mean;
            squaredDiffSum += diff * diff;
        }
        double standardDeviation = Math.sqrt(squaredDiffSum / lastRotates.size());

        debug("timeToRotateA=" + timeToRotate + " tickDelta=" + tickDelta + " dist=" + distance
                + " stdDev=" + standardDeviation + " fastCount=" + fastCount);
        if (standardDeviation > MAX_STD_DEV || timeToRotate > MAX_TIME_PER_DEGREE || fastCount < MIN_FAST_IN_WINDOW) {
            return;
        }
        increaseVl(FLAG_AMOUNT);
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        lastRotates.clear();
    }

    private static final class Sample {
        private final long timestamp;
        private final double value;

        private Sample(long timestamp, double value) {
            this.timestamp = timestamp;
            this.value = value;
        }
    }
}
