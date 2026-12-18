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

@CheckData(name = "FreeLookSnap", identifier = "A", checkType = CheckType.TICK,
        description = "Checks for Baritone Mode.SERVER silent snap-out and snap-back rotation artifacts")
public final class FreeLookSnapA extends Check {
    private static final int HISTORY_LIMIT = 6;
    private static final long MAX_RETURN_TICKS = 5L;
    private static final double MIN_EXCURSION_DEGREES = 5.0;
    private static final double MAX_RETURN_ERROR_DEGREES = 1.5;
    private static final long WINDOW_MILLIS = 60_000L;
    private static final int REQUIRED_EVENTS = 2;
    private static final int FLAG_AMOUNT = 4;

    private final Deque<RotationSample> history = new ArrayDeque<>(HISTORY_LIMIT);
    private final Deque<Long> snapTimestamps = new ArrayDeque<>();
    private int lastProcessedIndex = -1;
    private RotationData lastRotation = null;
    private long lastTick = -1L;
    private long lastMatchTick = -100L;

    public FreeLookSnapA(PlayerData playerData) {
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
        RotationData current = packet.rotationData() != null ? packet.rotationData() : lastRotation;
        long tick = packet.tick();
        if (current == null) {
            lastTick = tick;
            return;
        }
        if (playerData.isRecentTeleport(10) || (lastTick >= 0L && tick - lastTick > 5L)) {
            history.clear();
            lastRotation = current;
            lastTick = tick;
            return;
        }
        if (history.size() >= HISTORY_LIMIT) {
            history.pollFirst();
        }
        history.addLast(new RotationSample(tick, current.yaw(), current.pitch()));
        lastRotation = current;
        lastTick = tick;

        if (history.size() < 3 || (tick - lastMatchTick) <= 2L) {
            return;
        }
        RotationSample[] samples = history.toArray(new RotationSample[0]);
        RotationSample c = samples[samples.length - 1];
        for (int ai = 0; ai < samples.length - 2; ai++) {
            RotationSample a = samples[ai];
            if (c.tick - a.tick > MAX_RETURN_TICKS) {
                continue;
            }
            double returnError = distance(a, c);
            if (returnError > MAX_RETURN_ERROR_DEGREES) {
                continue;
            }
            double maxExcursion = 0.0;
            for (int bi = ai + 1; bi < samples.length - 1; bi++) {
                maxExcursion = Math.max(maxExcursion, distance(a, samples[bi]));
            }
            if (maxExcursion >= MIN_EXCURSION_DEGREES) {
                lastMatchTick = tick;
                long now = packet.timeStamp();
                while (!snapTimestamps.isEmpty() && now - snapTimestamps.peekFirst() > WINDOW_MILLIS) {
                    snapTimestamps.pollFirst();
                }
                snapTimestamps.addLast(now);
                debug("excursion=" + maxExcursion + " returnError=" + returnError
                        + " spanTicks=" + (c.tick - a.tick) + " events=" + snapTimestamps.size());
                if (snapTimestamps.size() >= REQUIRED_EVENTS) {
                    increaseVl(FLAG_AMOUNT);
                    snapTimestamps.clear();
                }
                break;
            }
        }
    }

    private static double distance(RotationSample a, RotationSample b) {
        return Math.hypot(RotationMath.absDeltaYaw(a.yaw, b.yaw), Math.abs(a.pitch - b.pitch));
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        history.clear();
        snapTimestamps.clear();
        lastProcessedIndex = -1;
        lastRotation = null;
        lastTick = -1L;
        lastMatchTick = -100L;
    }

    private static final class RotationSample {
        private final long tick;
        private final float yaw;
        private final float pitch;

        private RotationSample(long tick, float yaw, float pitch) {
            this.tick = tick;
            this.yaw = yaw;
            this.pitch = pitch;
        }
    }
}
