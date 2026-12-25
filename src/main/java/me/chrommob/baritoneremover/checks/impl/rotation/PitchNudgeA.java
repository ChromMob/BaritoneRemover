package me.chrommob.baritoneremover.checks.impl.rotation;

import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.checks.inter.RotationMath;
import me.chrommob.baritoneremover.data.PacketDatas;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.PacketData;
import me.chrommob.baritoneremover.data.types.RotationData;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

@CheckData(name = "PitchNudge", identifier = "A", checkType = CheckType.TICK,
        description = "Checks for Baritone nudgeToLevel constant 1-degree/tick pitch ramps toward [-20, 10]")
public final class PitchNudgeA extends Check {
    private static final double MIN_STEP = 0.85;
    private static final double MAX_STEP = 1.15;
    private static final double STEP_TOLERANCE = 0.02;
    private static final int MIN_CLAMPED_RUN_LENGTH = 3;
    private static final int MIN_MULTI_RUN_LENGTH = 4;
    private static final int IMMEDIATE_FLAG_LENGTH = 5;
    private static final long RUN_WINDOW_MILLIS = 60_000L;
    private static final int FLAG_AMOUNT = 3;

    private final Deque<Long> recentRuns = new ArrayDeque<>();
    private int lastProcessedIndex = -1;
    private RotationData lastRotation = null;
    private long lastTick = -1L;
    private int runLength = 0;
    private double runStep = 0.0;

    public PitchNudgeA(PlayerData playerData) {
        super(playerData);
    }

    @Override
    public synchronized void run() {
        if (playerData.isBedrock() || playerData.isCinematic()
                || playerData.isInVehicle() || playerData.isGliding() || playerData.isSpectator()) {
            return;
        }
        PacketDatas packets = playerData.packetDataList();
        List<PacketData> recent = packets.getRecent(8);
        for (int i = 0; i < recent.size(); i++) {
            PacketData packet = recent.get(i);
            if (packet == null || packet.index() <= lastProcessedIndex || !RotationMath.isTickPacket(packet)) {
                continue;
            }
            lastProcessedIndex = packet.index();
            processTick(packet);
        }
    }

    private void processTick(PacketData packet) {
        RotationData current = packet.rotationData() != null ? packet.rotationData() : lastRotation;
        long tick = packet.tick();
        if (current == null) {
            lastTick = tick;
            return;
        }
        if (playerData.isRecentTeleport(10) || (lastTick >= 0L && tick - lastTick > 5L)) {
            runLength = 0;
            lastRotation = current;
            lastTick = tick;
            return;
        }
        if (lastRotation != null) {
            long dt = tick - lastTick;
            double prevPitch = lastRotation.pitch();
            double dPitch = current.pitch() - prevPitch;
            double absDp = Math.abs(dPitch);
            boolean towardBand = (prevPitch > 10.0 && dPitch < 0.0) || (prevPitch < -20.0 && dPitch > 0.0);
            if (dt == 1L && absDp >= MIN_STEP && absDp <= MAX_STEP && towardBand) {
                if (runLength == 0 || (Math.abs(dPitch - runStep) <= STEP_TOLERANCE && dPitch * runStep > 0.0)) {
                    runLength++;
                    runStep = dPitch;
                } else {
                    finalizeRun(packet.timeStamp(), prevPitch, false);
                    runLength = 1;
                    runStep = dPitch;
                }
            } else {
                boolean clampedInsideBand = dt == 1L && absDp < 0.01 && prevPitch >= -20.0 && prevPitch <= 10.0;
                finalizeRun(packet.timeStamp(), prevPitch, clampedInsideBand);
                runLength = 0;
            }
        }
        lastRotation = current;
        lastTick = tick;
    }

    private void finalizeRun(long now, double endPitch, boolean clampedInsideBand) {
        boolean qualified = runLength >= IMMEDIATE_FLAG_LENGTH
                || runLength >= MIN_MULTI_RUN_LENGTH
                || (runLength >= MIN_CLAMPED_RUN_LENGTH && clampedInsideBand);
        if (!qualified) {
            return;
        }
        while (!recentRuns.isEmpty() && now - recentRuns.peekFirst() > RUN_WINDOW_MILLIS) {
            recentRuns.pollFirst();
        }
        recentRuns.addLast(now);
        debug("runLength=" + runLength + " step=" + runStep + " endPitch=" + endPitch
                + " clamped=" + clampedInsideBand + " recentRuns=" + recentRuns.size());
        if (runLength >= IMMEDIATE_FLAG_LENGTH || recentRuns.size() >= 2) {
            increaseVl(FLAG_AMOUNT);
        }
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        recentRuns.clear();
        lastProcessedIndex = -1;
        lastRotation = null;
        lastTick = -1L;
        runLength = 0;
        runStep = 0.0;
    }
}
