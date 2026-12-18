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

@CheckData(name = "SmoothLook", identifier = "A", checkType = CheckType.TICK,
        description = "Checks for Baritone smoothLook yaw-ramp/pitch-snap divergence and non-GCD yaw smoothing")
public final class SmoothLookA extends Check {
    private static final int ROT_BUF_LIMIT = 8;
    private static final int NON_GCD_WINDOW = 12;
    private static final double MIN_PITCH_SNAP = 3.0;
    private static final double MAX_FOLLOW_PITCH = 0.05;
    private static final double MIN_RAMP_YAW_STEP = 0.5;
    private static final double MIN_RAMP_YAW_SPAN = 5.0;
    private static final int MIN_RAMP_ACTIVE_TICKS = 3;
    private static final long PSNAP_WINDOW_MILLIS = 60_000L;
    private static final int REQUIRED_PSNAP_EVENTS = 2;
    private static final int PSNAP_FLAG_AMOUNT = 3;
    private static final int NONGCD_FLAG_AMOUNT = 2;

    private final Deque<DeltaSample> rotBuf = new ArrayDeque<>(ROT_BUF_LIMIT);
    private final Deque<Long> psnapEvents = new ArrayDeque<>();
    private final Deque<NonGcdSample> nonGcdBuf = new ArrayDeque<>(NON_GCD_WINDOW);
    private int lastProcessedIndex = -1;
    private RotationData lastRotation = null;
    private long lastRotationTick = -1L;
    private double prevActiveDy = 0.0;
    private long lastPsnapTick = -100L;
    private long lastNonGcdTick = -100L;

    public SmoothLookA(PlayerData playerData) {
        super(playerData);
    }

    @Override
    public synchronized void run() {
        if (playerData.isBedrock() || playerData.isCinematic()
                || playerData.isInVehicle() || playerData.isGliding()) {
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
        if (playerData.isRecentTeleport(10)) {
            resetTracking();
            lastRotation = packet.rotationData();
            lastRotationTick = packet.rotationData() != null ? packet.tick() : -1L;
            return;
        }
        RotationData current = packet.rotationData();
        if (current == null) {
            return;
        }
        long tick = packet.tick();
        if (lastRotation != null && lastRotationTick >= 0L) {
            long dt = tick - lastRotationTick;
            if (dt >= 1L && dt <= 3L) {
                double dYaw = RotationMath.absDeltaYaw(lastRotation.yaw(), current.yaw());
                double dPitch = Math.abs(current.pitch() - lastRotation.pitch());
                if (rotBuf.size() >= ROT_BUF_LIMIT) {
                    rotBuf.pollFirst();
                }
                rotBuf.addLast(new DeltaSample(dYaw, dPitch));
                checkPitchSnapYawRamp(tick, packet.timeStamp());
                checkNonGcdYaw(tick, dYaw, dPitch);
                if (dYaw >= 0.10) {
                    prevActiveDy = dYaw;
                }
            } else if (dt > 3L) {
                resetTracking();
            }
        }
        lastRotation = current;
        lastRotationTick = tick;
    }

    private void checkPitchSnapYawRamp(long tick, long now) {
        if (rotBuf.size() < 5 || (tick - lastPsnapTick) <= 4L) {
            return;
        }
        DeltaSample[] b = rotBuf.toArray(new DeltaSample[0]);
        int len = b.length;
        if (b[len - 3].dPitch >= MIN_PITCH_SNAP
                && b[len - 2].dPitch < MAX_FOLLOW_PITCH
                && b[len - 2].dYaw > MIN_RAMP_YAW_STEP) {
            double yawSpan = 0.0;
            int activeYawTicks = 0;
            for (int k = len - 4; k < len; k++) {
                yawSpan += b[k].dYaw;
                if (b[k].dYaw > MIN_RAMP_YAW_STEP) {
                    activeYawTicks++;
                }
            }
            if (yawSpan >= MIN_RAMP_YAW_SPAN && activeYawTicks >= MIN_RAMP_ACTIVE_TICKS) {
                lastPsnapTick = tick;
                while (!psnapEvents.isEmpty() && now - psnapEvents.peekFirst() > PSNAP_WINDOW_MILLIS) {
                    psnapEvents.pollFirst();
                }
                psnapEvents.addLast(now);
                debug("psnap_yramp pitchSnap=" + b[len - 3].dPitch + " yawSpan=" + yawSpan
                        + " activeYaw=" + activeYawTicks + " events=" + psnapEvents.size());
                if (psnapEvents.size() >= REQUIRED_PSNAP_EVENTS) {
                    increaseVl(PSNAP_FLAG_AMOUNT);
                    psnapEvents.clear();
                }
            }
        }
    }

    private void checkNonGcdYaw(long tick, double dYaw, double dPitch) {
        if (dYaw >= 0.10 && dYaw < 30.0 && prevActiveDy >= 0.10 && dPitch < 0.005) {
            boolean nonGcd = RotationMath.euclideanGcd(dYaw, prevActiveDy) < 0.007;
            if (nonGcdBuf.size() >= NON_GCD_WINDOW) {
                nonGcdBuf.pollFirst();
            }
            nonGcdBuf.addLast(new NonGcdSample(nonGcd, dYaw));
        } else if (dPitch >= 0.05) {
            if (nonGcdBuf.size() >= NON_GCD_WINDOW) {
                nonGcdBuf.pollFirst();
            }
            nonGcdBuf.addLast(new NonGcdSample(false, 0.0));
        }

        if (nonGcdBuf.size() == NON_GCD_WINDOW && (tick - lastNonGcdTick) > 15L) {
            int nonGcdHits = 0;
            double yawSum = 0.0;
            for (NonGcdSample sample : nonGcdBuf) {
                if (sample.nonGcd) {
                    nonGcdHits++;
                }
                yawSum += sample.dYaw;
            }
            if (nonGcdHits >= 8 && yawSum >= 3.0) {
                lastNonGcdTick = tick;
                debug("smooth_yaw_nongcd hits=" + nonGcdHits + " yawSum=" + yawSum);
                increaseVl(NONGCD_FLAG_AMOUNT);
            }
        }
    }

    private void resetTracking() {
        rotBuf.clear();
        nonGcdBuf.clear();
        prevActiveDy = 0.0;
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        resetTracking();
        psnapEvents.clear();
        lastProcessedIndex = -1;
        lastRotation = null;
        lastRotationTick = -1L;
        lastPsnapTick = -100L;
        lastNonGcdTick = -100L;
    }

    private static final class DeltaSample {
        private final double dYaw;
        private final double dPitch;

        private DeltaSample(double dYaw, double dPitch) {
            this.dYaw = dYaw;
            this.dPitch = dPitch;
        }
    }

    private static final class NonGcdSample {
        private final boolean nonGcd;
        private final double dYaw;

        private NonGcdSample(boolean nonGcd, double dYaw) {
            this.nonGcd = nonGcd;
            this.dYaw = dYaw;
        }
    }
}
