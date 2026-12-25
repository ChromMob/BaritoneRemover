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

@CheckData(name = "Cinematic", identifier = "A", checkType = CheckType.TICK, hidden = true,
        description = "Detects client F8 cinematic camera smoothing")
public class Cinematic extends Check {
    private static final int SAMPLE_WINDOW = 12;
    private static final int MIN_SAMPLES = 8;
    private static final long CINEMATIC_HOLD_TICKS = 60L;
    private static final long CINEMATIC_SNAP_COOLDOWN_TICKS = 100L;

    private final Deque<double[]> dualAxisSamples = new ArrayDeque<>(SAMPLE_WINDOW);
    private int lastProcessedIndex = -1;
    private RotationData lastRotation = null;
    private long lastTick = -1L;
    private long lastCinematicTick = -1L;
    private long lastSnapTick = -1000L;

    public Cinematic(PlayerData playerData) {
        super(playerData);
    }

    @Override
    public synchronized void run() {
        if (playerData.isBedrock() || playerData.isInVehicle() || playerData.isGliding() || playerData.isSpectator()) {
            playerData.setCinematic(false);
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
        long tick = packet.tick();
        if (playerData.isRecentAttack(60)) {
            dualAxisSamples.clear();
            lastCinematicTick = -1L;
            lastTick = tick;
            playerData.setCinematic(false);
            if (packet.rotationData() != null) {
                lastRotation = packet.rotationData();
            }
            return;
        }
        if (packet.rotationData() != null) {
            RotationData current = packet.rotationData();
            if (playerData.isRecentTeleport(5) || (lastTick >= 0L && tick - lastTick > 5L)) {
                dualAxisSamples.clear();
                lastCinematicTick = -1L;
            } else if (lastRotation != null) {
                double dYaw = RotationMath.signedDeltaYaw(lastRotation.yaw(), current.yaw());
                double dPitch = current.pitch() - lastRotation.pitch();
                if (Math.abs(dYaw) > 15.0 || Math.abs(dPitch) > 15.0) {
                    dualAxisSamples.clear();
                    lastCinematicTick = -1L;
                    lastSnapTick = tick;
                } else if ((tick - lastSnapTick) > CINEMATIC_SNAP_COOLDOWN_TICKS
                        && Math.abs(dYaw) > 0.005 && Math.abs(dPitch) > 0.002) {
                    if (dualAxisSamples.size() >= SAMPLE_WINDOW) {
                        dualAxisSamples.pollFirst();
                    }
                    dualAxisSamples.addLast(new double[]{dYaw, dPitch});
                    if (dualAxisSamples.size() >= MIN_SAMPLES && isSmoothF8Window()) {
                        lastCinematicTick = tick;
                    }
                }
            }
            lastRotation = current;
        } else if (playerData.isRecentTeleport(5)) {
            dualAxisSamples.clear();
            lastCinematicTick = -1L;
        }
        lastTick = tick;
        boolean cinematic = lastCinematicTick >= 0L && (tick - lastCinematicTick) <= CINEMATIC_HOLD_TICKS;
        playerData.setCinematic(cinematic);
    }

    private boolean isSmoothF8Window() {
        double[][] samples = dualAxisSamples.toArray(new double[0][]);
        int pairs = samples.length - 1;
        if (pairs <= 0) {
            return false;
        }
        int smoothYaw = 0;
        int smoothPitch = 0;
        double[] absPitchDeltas = new double[samples.length];
        absPitchDeltas[0] = Math.abs(samples[0][1]);
        for (int i = 1; i < samples.length; i++) {
            double y0 = samples[i - 1][0];
            double p0 = samples[i - 1][1];
            double y1 = samples[i][0];
            double p1 = samples[i][1];
            absPitchDeltas[i] = Math.abs(p1);
            double ddYaw = Math.abs(y1 - y0);
            double ddPitch = Math.abs(p1 - p0);
            if (y0 * y1 > 0.0 && ddYaw > 1.0e-4 && ddYaw <= Math.max(0.8, 0.55 * Math.abs(y0))) {
                smoothYaw++;
            }
            if (p0 * p1 > 0.0 && ddPitch > 1.0e-4 && ddPitch <= Math.max(0.3, 0.55 * Math.abs(p0))) {
                smoothPitch++;
            }
        }
        if (smoothYaw < pairs * 0.6 || smoothPitch < pairs * 0.6) {
            return false;
        }
        return !RotationMath.hasValidSensitivityGrid(absPitchDeltas, samples.length, 0.0045, 2.5e-4);
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        dualAxisSamples.clear();
        lastProcessedIndex = -1;
        lastRotation = null;
        lastTick = -1L;
        lastCinematicTick = -1L;
        lastSnapTick = -1000L;
        playerData.setCinematic(false);
    }
}
