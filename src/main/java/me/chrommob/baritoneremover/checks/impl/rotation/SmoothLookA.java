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
        description = "Checks for unquantized non-GCD yaw or pitch rotation smoothing (Baritone smoothLook, aimbots, bots)")
public final class SmoothLookA extends Check {
    private static final int YAW_WINDOW = 12;
    private static final int YAW_SLIDE_DROP = 4;
    private static final double MIN_YAW_SUM = 3.0;
    private static final double MIN_GRID = 0.0040;
    private static final double BASE_YAW_EPS = 3.0e-4;
    private static final float MAX_SAFE_YAW_ULP = 1.5e-4f;
    private static final long YAW_COOLDOWN_TICKS = 15L;
    private static final int YAW_FLAG_AMOUNT = 2;

    private static final int PITCH_WINDOW = 15;
    private static final int PITCH_SLIDE_DROP = 5;
    private static final double MIN_PITCH_SUM = 5.0;
    private static final double MIN_PITCH_MAX_DELTA = 0.6;
    private static final double BASE_PITCH_EPS = 2.5e-4;
    private static final long PITCH_FAIL_WINDOW_MILLIS = 30_000L;
    private static final int REQUIRED_PITCH_FAILS = 2;
    private static final long PITCH_COOLDOWN_TICKS = 20L;
    private static final int PITCH_FLAG_AMOUNT = 3;

    private final Deque<YawSample> yawBuf = new ArrayDeque<>(YAW_WINDOW);
    private final Deque<Double> pitchBuf = new ArrayDeque<>(PITCH_WINDOW);
    private final Deque<Long> recentPitchFails = new ArrayDeque<>();
    private int lastProcessedIndex = -1;
    private RotationData lastRotation = null;
    private long lastRotationTick = -1L;
    private double prevActiveDp = 0.0;
    private double knownPitchGcd = 0.0;
    private long lastYawFlagTick = -100L;
    private long lastPitchFlagTick = -100L;

    public SmoothLookA(PlayerData playerData) {
        super(playerData);
    }

    @Override
    public synchronized void run() {
        if (playerData.isBedrock() || playerData.isCinematic()
                || playerData.isInVehicle() || playerData.isGliding() || playerData.isSpectator()) {
            if (playerData.isCinematic()) {
                pitchBuf.clear();
                yawBuf.clear();
            }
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
            if (dt == 1L) {
                double dYaw = RotationMath.absDeltaYaw(lastRotation.yaw(), current.yaw());
                double dPitch = Math.abs(current.pitch() - lastRotation.pitch());
                updatePitchGcd(dPitch);
                float yawUlp = Math.ulp(Math.max(Math.abs(lastRotation.yaw()), Math.abs(current.yaw())));
                boolean ulpSafe = yawUlp <= MAX_SAFE_YAW_ULP
                        || (knownPitchGcd >= 0.009 && knownPitchGcd >= yawUlp * 40.0);
                if (ulpSafe) {
                    checkYawLattice(tick, dYaw, dPitch, yawUlp);
                }
                checkPitchLattice(tick, packet.timeStamp(), lastRotation.pitch(), current.pitch(), dPitch);
            } else if (dt > 3L || dt < 0L) {
                resetTracking();
            }
        }
        lastRotation = current;
        lastRotationTick = tick;
    }

    private void updatePitchGcd(double dPitch) {
        if (dPitch >= 0.01 && dPitch < 20.0) {
            if (prevActiveDp >= 0.01) {
                double g = RotationMath.euclideanGcd(dPitch, prevActiveDp, 0.0015);
                if (g >= 0.009 && g <= 1.25) {
                    knownPitchGcd = g;
                }
            }
            prevActiveDp = dPitch;
        }
    }

    private void checkYawLattice(long tick, double dYaw, double dPitch, float yawUlp) {
        if (dYaw >= 0.10 && dYaw < 30.0 && dPitch < 0.005) {
            yawBuf.addLast(new YawSample(dYaw, yawUlp));
            if (yawBuf.size() == YAW_WINDOW) {
                double[] arr = new double[YAW_WINDOW];
                double yawSum = 0.0;
                float maxUlp = 0.0f;
                int idx = 0;
                for (YawSample sample : yawBuf) {
                    arr[idx++] = sample.dYaw;
                    yawSum += sample.dYaw;
                    if (sample.ulp > maxUlp) {
                        maxUlp = sample.ulp;
                    }
                }
                double eps = Math.max(BASE_YAW_EPS, maxUlp * 4.0);
                if (yawSum >= MIN_YAW_SUM && (tick - lastYawFlagTick) > YAW_COOLDOWN_TICKS
                        && !RotationMath.hasValidSensitivityGrid(arr, YAW_WINDOW, MIN_GRID, eps)) {
                    lastYawFlagTick = tick;
                    debug("smooth_yaw_nongrid yawSum=" + yawSum + " eps=" + eps);
                    increaseVl(YAW_FLAG_AMOUNT);
                }
                for (int i = 0; i < YAW_SLIDE_DROP && !yawBuf.isEmpty(); i++) {
                    yawBuf.pollFirst();
                }
            }
        } else if (dPitch >= 0.05) {
            yawBuf.clear();
        }
    }

    private void checkPitchLattice(long tick, long now, float prevPitch, float currPitch, double dPitch) {
        if (Math.abs(currPitch) >= 89.5f || Math.abs(prevPitch) >= 89.5f) {
            return;
        }
        if (dPitch >= 0.05 && dPitch < 30.0) {
            pitchBuf.addLast(dPitch);
            if (pitchBuf.size() == PITCH_WINDOW) {
                double[] arr = new double[PITCH_WINDOW];
                double pitchSum = 0.0;
                double maxDp = 0.0;
                int idx = 0;
                for (Double dp : pitchBuf) {
                    arr[idx++] = dp;
                    pitchSum += dp;
                    if (dp > maxDp) {
                        maxDp = dp;
                    }
                }
                if (pitchSum >= MIN_PITCH_SUM && maxDp >= MIN_PITCH_MAX_DELTA
                        && !RotationMath.hasValidSensitivityGrid(arr, PITCH_WINDOW, MIN_GRID, BASE_PITCH_EPS)) {
                    while (!recentPitchFails.isEmpty() && now - recentPitchFails.peekFirst() > PITCH_FAIL_WINDOW_MILLIS) {
                        recentPitchFails.pollFirst();
                    }
                    recentPitchFails.addLast(now);
                    if (recentPitchFails.size() >= REQUIRED_PITCH_FAILS
                            && (tick - lastPitchFlagTick) > PITCH_COOLDOWN_TICKS) {
                        lastPitchFlagTick = tick;
                        debug("smooth_pitch_nongrid pitchSum=" + pitchSum + " maxDp=" + maxDp
                                + " fails=" + recentPitchFails.size());
                        increaseVl(PITCH_FLAG_AMOUNT);
                    }
                }
                for (int i = 0; i < PITCH_SLIDE_DROP && !pitchBuf.isEmpty(); i++) {
                    pitchBuf.pollFirst();
                }
            }
        }
    }

    private void resetTracking() {
        yawBuf.clear();
        pitchBuf.clear();
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        resetTracking();
        recentPitchFails.clear();
        lastProcessedIndex = -1;
        lastRotation = null;
        lastRotationTick = -1L;
        prevActiveDp = 0.0;
        knownPitchGcd = 0.0;
        lastYawFlagTick = -100L;
        lastPitchFlagTick = -100L;
    }

    private static final class YawSample {
        private final double dYaw;
        private final float ulp;

        private YawSample(double dYaw, float ulp) {
            this.dYaw = dYaw;
            this.ulp = ulp;
        }
    }
}
