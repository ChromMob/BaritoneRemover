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

@CheckData(name = "YawJitter", identifier = "A", checkType = CheckType.TICK,
        description = "Checks for Baritone AimProcessor yaw-only oscillation across active rotation windows")
public final class YawJitterA extends Check {
    private static final int WINDOW_SIZE = 30;
    private static final long MAX_ROTATION_GAP_TICKS = 5L;
    private static final double MAX_AC1 = 0.20;
    private static final double MIN_SIGN_FLIP_RATE = 0.30;
    private static final double MAX_NET_YAW_RATIO = 0.65;
    private static final double MIN_PURE_YAW_FRAC = 0.65;
    private static final int COOLDOWN_ACTIVE_TICKS = 15;
    private static final int FLAG_AMOUNT = 2;

    private final Deque<double[]> activeSamples = new ArrayDeque<>(WINDOW_SIZE);
    private int lastProcessedIndex = -1;
    private RotationData lastRotation = null;
    private long lastRotationTick = -1L;
    private int cooldown = 0;

    public YawJitterA(PlayerData playerData) {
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
            activeSamples.clear();
            lastRotation = packet.rotationData();
            lastRotationTick = packet.rotationData() != null ? packet.tick() : -1L;
            cooldown = 0;
            return;
        }
        RotationData current = packet.rotationData();
        if (current == null) {
            return;
        }
        long tick = packet.tick();
        if (lastRotation != null && lastRotationTick >= 0L) {
            long dt = tick - lastRotationTick;
            if (dt >= 1L && dt <= MAX_ROTATION_GAP_TICKS) {
                double dYaw = RotationMath.signedDeltaYaw(lastRotation.yaw(), current.yaw());
                double dPitch = current.pitch() - lastRotation.pitch();
                if (Math.abs(dYaw) > 0.01) {
                    if (activeSamples.size() >= WINDOW_SIZE) {
                        activeSamples.pollFirst();
                    }
                    activeSamples.addLast(new double[]{dYaw, dPitch});
                    if (cooldown > 0) {
                        cooldown--;
                    }
                    if (activeSamples.size() == WINDOW_SIZE && cooldown == 0) {
                        evaluateWindow();
                    }
                }
            }
        }
        lastRotation = current;
        lastRotationTick = tick;
    }

    private void evaluateWindow() {
        double[][] window = activeSamples.toArray(new double[0][]);
        int n = window.length;
        double sum0 = 0.0;
        double sum1 = 0.0;
        for (int i = 0; i < n - 1; i++) {
            sum0 += window[i][0];
            sum1 += window[i + 1][0];
        }
        double mean0 = sum0 / (n - 1);
        double mean1 = sum1 / (n - 1);
        double num = 0.0;
        double den0 = 0.0;
        double den1 = 0.0;
        int signFlips = 0;
        for (int i = 0; i < n - 1; i++) {
            double a = window[i][0];
            double b = window[i + 1][0];
            double da = a - mean0;
            double db = b - mean1;
            num += da * db;
            den0 += da * da;
            den1 += db * db;
            if (a * b < 0.0 && Math.abs(a) > 0.02 && Math.abs(b) > 0.02) {
                signFlips++;
            }
        }
        if (den0 < 1.0e-12 || den1 < 1.0e-12) {
            return;
        }
        double ac1 = num / Math.sqrt(den0 * den1);
        double flipRate = (double) signFlips / (n - 1);
        double netYaw = 0.0;
        double absYawSum = 0.0;
        int pureYawTicks = 0;
        for (int i = 0; i < n; i++) {
            double dy = window[i][0];
            double dp = window[i][1];
            netYaw += dy;
            absYawSum += Math.abs(dy);
            if (Math.abs(dy) > 0.05 && Math.abs(dp) < 0.01) {
                pureYawTicks++;
            }
        }
        if (absYawSum < 1.0e-6) {
            return;
        }
        double netRatio = Math.abs(netYaw) / absYawSum;
        double pureYawFrac = (double) pureYawTicks / n;
        if (ac1 <= MAX_AC1 && flipRate >= MIN_SIGN_FLIP_RATE
                && netRatio <= MAX_NET_YAW_RATIO && pureYawFrac >= MIN_PURE_YAW_FRAC) {
            debug("ac1=" + ac1 + " flipRate=" + flipRate + " netRatio=" + netRatio + " pureYaw=" + pureYawFrac);
            increaseVl(FLAG_AMOUNT);
            cooldown = COOLDOWN_ACTIVE_TICKS;
        }
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        activeSamples.clear();
        lastProcessedIndex = -1;
        lastRotation = null;
        lastRotationTick = -1L;
        cooldown = 0;
    }
}
