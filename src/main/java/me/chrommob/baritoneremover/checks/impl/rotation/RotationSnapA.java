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
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

@CheckData(name = "RotationSnap", identifier = "A", checkType = CheckType.TICK,
        description = "Checks for repeated 1-tick large angular snaps followed by dead-stop pitch velocity")
public final class RotationSnapA extends Check {
    private static final double MIN_SNAP_TURN = 10.0;
    private static final double MAX_PREV_TURN = 5.0;
    private static final double MAX_DEAD_PITCH_DELTA = 0.01;
    private static final int REQUIRED_DEAD_PITCH_TICKS = 2;
    private static final long WINDOW_MILLIS = 60_000L;
    private static final int REQUIRED_SNAPS_IN_WINDOW = 4;
    private static final int REQUIRED_DISTINCT_DIRECTIONS = 2;
    private static final double DISTINCT_DIRECTION_DEGREES = 10.0;
    private static final int COOLDOWN_TICKS = 10;
    private static final int FLAG_AMOUNT = 3;

    private final Deque<SnapEvent> snapEvents = new ArrayDeque<>();
    private int lastProcessedIndex = -1;
    private RotationData lastRotation = null;
    private long lastTick = -1L;
    private double prevTurn = 0.0;
    private SnapEvent pendingSnap = null;
    private int pendingDeadPitchTicks = 0;
    private int cooldown = 0;

    public RotationSnapA(PlayerData playerData) {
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
        if (playerData.isRecentTeleport(10) || (lastTick >= 0L && tick - lastTick > 3L)) {
            pendingSnap = null;
            pendingDeadPitchTicks = 0;
            prevTurn = 0.0;
            lastRotation = current;
            lastTick = tick;
            return;
        }
        if (lastRotation != null) {
            double dYaw = RotationMath.absDeltaYaw(lastRotation.yaw(), current.yaw());
            double dPitch = Math.abs(current.pitch() - lastRotation.pitch());
            double turn = Math.hypot(dYaw, dPitch);
            if (cooldown > 0) {
                cooldown--;
            }

            if (pendingSnap != null) {
                if (dPitch < MAX_DEAD_PITCH_DELTA) {
                    pendingDeadPitchTicks++;
                    if (pendingDeadPitchTicks >= REQUIRED_DEAD_PITCH_TICKS) {
                        recordSnap(pendingSnap, packet.timeStamp());
                        pendingSnap = null;
                        pendingDeadPitchTicks = 0;
                    }
                } else {
                    pendingSnap = null;
                    pendingDeadPitchTicks = 0;
                }
            }

            if (turn >= MIN_SNAP_TURN && prevTurn < MAX_PREV_TURN) {
                pendingSnap = new SnapEvent(packet.timeStamp(), current.yaw(), current.pitch(), turn);
                pendingDeadPitchTicks = 0;
            }
            prevTurn = turn;
        }
        lastRotation = current;
        lastTick = tick;
    }

    private void recordSnap(SnapEvent snap, long now) {
        while (!snapEvents.isEmpty() && now - snapEvents.peekFirst().timestamp > WINDOW_MILLIS) {
            snapEvents.pollFirst();
        }
        snapEvents.addLast(snap);
        if (snapEvents.size() < REQUIRED_SNAPS_IN_WINDOW || cooldown > 0) {
            return;
        }
        List<SnapEvent> distinctDirs = new ArrayList<>();
        for (SnapEvent event : snapEvents) {
            boolean seen = false;
            for (int i = 0; i < distinctDirs.size(); i++) {
                SnapEvent dir = distinctDirs.get(i);
                if (RotationMath.absDeltaYaw(event.yaw, dir.yaw) < DISTINCT_DIRECTION_DEGREES
                        && Math.abs(event.pitch - dir.pitch) < DISTINCT_DIRECTION_DEGREES) {
                    seen = true;
                    break;
                }
            }
            if (!seen) {
                distinctDirs.add(event);
            }
        }
        if (distinctDirs.size() >= REQUIRED_DISTINCT_DIRECTIONS) {
            debug("snaps=" + snapEvents.size() + " distinctDirs=" + distinctDirs.size() + " turn=" + snap.turn);
            increaseVl(FLAG_AMOUNT);
            snapEvents.clear();
            cooldown = COOLDOWN_TICKS;
        }
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        snapEvents.clear();
        lastProcessedIndex = -1;
        lastRotation = null;
        lastTick = -1L;
        prevTurn = 0.0;
        pendingSnap = null;
        pendingDeadPitchTicks = 0;
        cooldown = 0;
    }

    private static final class SnapEvent {
        private final long timestamp;
        private final float yaw;
        private final float pitch;
        private final double turn;

        private SnapEvent(long timestamp, float yaw, float pitch, double turn) {
            this.timestamp = timestamp;
            this.yaw = yaw;
            this.pitch = pitch;
            this.turn = turn;
        }
    }
}
