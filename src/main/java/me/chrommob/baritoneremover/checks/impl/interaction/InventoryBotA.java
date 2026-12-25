package me.chrommob.baritoneremover.checks.impl.interaction;

import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.checks.inter.RotationMath;
import me.chrommob.baritoneremover.data.PacketDatas;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.PacketData;
import me.chrommob.baritoneremover.data.types.PositionData;
import me.chrommob.baritoneremover.data.types.RotationData;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

@CheckData(name = "InventoryBot", identifier = "A", checkType = CheckType.INVENTORY,
        description = "Checks for camera rotation or sustained flat-ground sprinting inside an open inventory/container")
public class InventoryBotA extends Check {
    private static final int RECENT_SCAN_LIMIT = 16;
    private static final int TELEPORT_GRACE_TICKS = 10;
    private static final int VELOCITY_GRACE_TICKS = 20;
    private static final long WINDOW_EXPIRY_MILLIS = 30_000L;
    private static final long FLAG_COOLDOWN_MILLIS = 5_000L;

    private static final double MIN_OPEN_ROTATION_DEG = 3.0;
    private static final int REQUIRED_ROT_CLICKS = 4;

    private static final double MAX_FLAT_DY = 1.0e-4;
    private static final double MIN_SPRINT_HDIST = 0.24;
    private static final double MAX_SPRINT_HDIST = 0.45;
    private static final int MIN_SPRINT_STREAK = 8;
    private static final double MAX_DECEL_ALLOWANCE = 0.02;
    private static final int REQUIRED_SPRINT_CLICKS = 2;

    private static final int FLAG_VL = 4;

    private final Deque<Long> rotClickTimes = new ArrayDeque<>();
    private final Deque<Long> sprintClickTimes = new ArrayDeque<>();
    private int lastProcessedIndex = -1;
    private int lastClickIndex = -1;
    private long lastClickTick = -1L;
    private int lastWindowId = -1;
    private int lastWindowSession = -1;
    private long lastFlagTime = 0L;
    private boolean hasFlagged = false;

    public InventoryBotA(PlayerData playerData) {
        super(playerData);
    }

    @Override
    public synchronized void run() {
        if (playerData.isBedrock() || playerData.isInVehicle() || playerData.isGliding()
                || playerData.isCreativeFlying() || playerData.isSpectator()
                || playerData.isRecentTeleport(TELEPORT_GRACE_TICKS)) {
            return;
        }
        PacketDatas packets = playerData.packetDataList();
        List<PacketData> recent = packets.getRecent(RECENT_SCAN_LIMIT);
        for (int i = 0; i < recent.size(); i++) {
            PacketData pkt = recent.get(i);
            if (pkt == null || pkt.index() <= lastProcessedIndex || pkt.checkType() != CheckType.INVENTORY) {
                continue;
            }
            lastProcessedIndex = pkt.index();
            processWindowClick(packets, pkt);
        }
    }

    private void processWindowClick(PacketDatas packets, PacketData pkt) {
        int windowId = pkt.actionId();
        int session = pkt.actionParam();
        if (session < 0) {
            // QUICK_CRAFT drag packet
            return;
        }

        int oldestIdx = packets.oldestIndex();
        if (lastClickIndex >= 0 && lastClickIndex >= oldestIdx
                && windowId == lastWindowId && session == lastWindowSession) {
            evaluateSpan(packets, lastClickIndex, lastClickTick, pkt);
        }

        lastClickIndex = pkt.index();
        lastClickTick = pkt.tick();
        lastWindowId = windowId;
        lastWindowSession = session;
    }

    private void evaluateSpan(PacketDatas packets, int startClickIndex, long startClickTick, PacketData endClick) {
        long now = endClick.timeStamp();
        double totalRot = 0.0;
        PacketData startClick = packets.get(startClickIndex);
        PacketData initRot = packets.getPrevious(startClick, CheckType.ROTATION, CheckType.FLYING);
        RotationData prevRot = initRot != null ? initRot.rotationData() : null;

        boolean canCheckSprint = playerData.isSprinting() && !playerData.isSneaking()
                && playerData.lastVelocityTick() < startClickTick
                && !playerData.isRecentVelocity(VELOCITY_GRACE_TICKS);
        PacketData initPos = canCheckSprint ? packets.getPrevious(startClick, CheckType.POSITION, CheckType.FLYING) : null;
        PositionData prevPos = initPos != null ? initPos.positionData() : null;
        long prevPosTick = initPos != null ? initPos.tick() : -1L;
        int curStreak = 0;
        double curFirst = 0.0;
        double curLast = 0.0;
        int bestStreak = 0;
        double bestFirst = 0.0;
        double bestLast = 0.0;

        for (int i = startClickIndex + 1; i < endClick.index(); i++) {
            PacketData p = packets.get(i);
            if (p == null) {
                continue;
            }
            CheckType t = p.checkType();
            if ((t == CheckType.ROTATION || t == CheckType.FLYING) && p.rotationData() != null) {
                RotationData r = p.rotationData();
                if (prevRot != null) {
                    double dYaw = RotationMath.absDeltaYaw(prevRot.yaw(), r.yaw());
                    double dPitch = Math.abs(r.pitch() - prevRot.pitch());
                    totalRot += Math.hypot(dYaw, dPitch);
                }
                prevRot = r;
            }
            if (canCheckSprint && (t == CheckType.POSITION || t == CheckType.FLYING) && p.positionData() != null) {
                PositionData pos = p.positionData();
                if (prevPos != null) {
                    long tickGap = prevPosTick >= 0L ? (p.tick() - prevPosTick) : 1L;
                    double dy = Math.abs(pos.y() - prevPos.y());
                    double hdist = Math.hypot(pos.x() - prevPos.x(), pos.z() - prevPos.z());
                    if (p.onGround() && tickGap == 1L && dy <= MAX_FLAT_DY
                            && hdist >= MIN_SPRINT_HDIST && hdist <= MAX_SPRINT_HDIST) {
                        if (curStreak == 0) {
                            curFirst = hdist;
                        }
                        curStreak++;
                        curLast = hdist;
                        if (curStreak > bestStreak) {
                            bestStreak = curStreak;
                            bestFirst = curFirst;
                            bestLast = curLast;
                        }
                    } else {
                        curStreak = 0;
                    }
                }
                prevPos = pos;
                prevPosTick = p.tick();
            }
        }

        if (totalRot >= MIN_OPEN_ROTATION_DEG && (endClick.tick() - startClickTick) >= 1L) {
            prune(rotClickTimes, now);
            rotClickTimes.addLast(now);
            if (rotClickTimes.size() >= REQUIRED_ROT_CLICKS
                    && (!hasFlagged || (now - lastFlagTime) >= FLAG_COOLDOWN_MILLIS)) {
                debug(String.format("inv_rotate clicks=%d totalRot=%.2f window=%d",
                        rotClickTimes.size(), totalRot, endClick.actionId()));
                rotClickTimes.clear();
                lastFlagTime = now;
                hasFlagged = true;
                increaseVl(FLAG_VL);
                return;
            }
        }

        if (canCheckSprint && bestStreak >= MIN_SPRINT_STREAK && bestLast >= bestFirst - MAX_DECEL_ALLOWANCE) {
            prune(sprintClickTimes, now);
            sprintClickTimes.addLast(now);
            if (sprintClickTimes.size() >= REQUIRED_SPRINT_CLICKS
                    && (!hasFlagged || (now - lastFlagTime) >= FLAG_COOLDOWN_MILLIS)) {
                debug(String.format("inv_sprint clicks=%d streak=%d first=%.3f last=%.3f window=%d",
                        sprintClickTimes.size(), bestStreak, bestFirst, bestLast, endClick.actionId()));
                sprintClickTimes.clear();
                lastFlagTime = now;
                hasFlagged = true;
                increaseVl(FLAG_VL);
            }
        }
    }

    private static void prune(Deque<Long> times, long now) {
        while (!times.isEmpty() && now - times.peekFirst() > WINDOW_EXPIRY_MILLIS) {
            times.pollFirst();
        }
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        rotClickTimes.clear();
        sprintClickTimes.clear();
        lastProcessedIndex = -1;
        lastClickIndex = -1;
        lastClickTick = -1L;
        lastWindowId = -1;
        lastWindowSession = -1;
        lastFlagTime = 0L;
        hasFlagged = false;
    }
}
