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
import java.util.List;

@CheckData(name = "TimeBetween", identifier = "B",
        description = "Checks the time it took to place a block after placing the previous block",
        checkType = CheckType.PLACE)
public class TimeBetweenB extends Check {
    private static final int RECENT_SCAN_LIMIT = 32;
    private static final int WINDOW_SIZE = 10;
    private static final long MAX_TICK_DELTA = 60L;
    private static final long MAX_ROTATION_AGE_TICKS = 5L;
    private static final float MIN_DISTANCE = 15.0f;
    private static final float MAX_DISTANCE = 260.0f;
    private static final double MAX_TIME_PER_DEGREE = 2.15;
    private static final int MIN_FAST_IN_WINDOW = 2;
    private static final int FLAG_AMOUNT = 2;

    private final Deque<Double> lastRotates = new ArrayDeque<>(WINDOW_SIZE);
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
        if (playerData.isBedrock() || playerData.isRecentTeleport(10)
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

        double timeToRotate = (tickDelta * 50.0) / distance;
        if (lastRotates.size() >= WINDOW_SIZE) {
            lastRotates.pollFirst();
        }
        lastRotates.addLast(timeToRotate);

        int fastCount = 0;
        for (double sample : lastRotates) {
            if (sample <= MAX_TIME_PER_DEGREE) {
                fastCount++;
            }
        }
        debug("timeToRotateB=" + timeToRotate + " tickDelta=" + tickDelta + " distanceB=" + distance
                + " fastCount=" + fastCount);
        if (timeToRotate > MAX_TIME_PER_DEGREE || fastCount < MIN_FAST_IN_WINDOW) {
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
}
