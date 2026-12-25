package me.chrommob.baritoneremover.checks.impl.interaction;

import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.data.PacketDatas;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.PacketData;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@CheckData(name = "AutoAttack", identifier = "A", checkType = CheckType.ATTACK,
        description = "Checks for robotic constant-interval entity attacks (mob-farm bots and macro auto-clickers)")
public class AutoAttackA extends Check {
    private static final int TELEPORT_GRACE_TICKS = 10;
    private static final int RECENT_SCAN_LIMIT = 16;
    private static final long MAX_INTERVAL_TICKS = 200L;

    private static final int SLOW_WINDOW = 23;
    private static final int SLOW_MIN_MODE_COUNT = 21;
    private static final double SLOW_MIN_MEAN = 8.0;
    private static final double SLOW_MAX_STDDEV = 0.25;

    private static final int FAST_WINDOW = 35;
    private static final int FAST_MIN_MODE_COUNT = 33;
    private static final double FAST_MIN_MEAN = 3.0;
    private static final double FAST_MAX_STDDEV = 0.20;

    private static final int FLAG_VL = 4;

    private final Deque<Long> intervals = new ArrayDeque<>(FAST_WINDOW);
    private int lastProcessedIndex = -1;
    private long lastAttackTick = -1L;

    public AutoAttackA(PlayerData playerData) {
        super(playerData);
    }

    @Override
    public synchronized void run() {
        if (playerData.isBedrock() || playerData.isSpectator() || playerData.isRecentTeleport(TELEPORT_GRACE_TICKS)) {
            return;
        }
        PacketDatas packets = playerData.packetDataList();
        List<PacketData> recent = packets.getRecent(RECENT_SCAN_LIMIT);
        for (int i = 0; i < recent.size(); i++) {
            PacketData pkt = recent.get(i);
            if (pkt == null || pkt.index() <= lastProcessedIndex || pkt.checkType() != CheckType.ATTACK) {
                continue;
            }
            lastProcessedIndex = pkt.index();
            processAttack(pkt.tick());
        }
    }

    private void processAttack(long tick) {
        if (lastAttackTick >= 0L) {
            long dt = tick - lastAttackTick;
            if (dt <= 0L || dt > MAX_INTERVAL_TICKS) {
                intervals.clear();
            } else {
                intervals.addLast(dt);
                while (intervals.size() > FAST_WINDOW) {
                    intervals.pollFirst();
                }
            }
        }
        lastAttackTick = tick;

        if (intervals.size() >= SLOW_WINDOW) {
            Long[] all = intervals.toArray(new Long[0]);
            if (checkMetronome(all, all.length - SLOW_WINDOW, SLOW_WINDOW,
                    SLOW_MIN_MEAN, MAX_INTERVAL_TICKS, SLOW_MAX_STDDEV, SLOW_MIN_MODE_COUNT, "slow")) {
                intervals.clear();
                return;
            }
            if (all.length >= FAST_WINDOW
                    && checkMetronome(all, 0, FAST_WINDOW,
                    FAST_MIN_MEAN, SLOW_MIN_MEAN, FAST_MAX_STDDEV, FAST_MIN_MODE_COUNT, "fast")) {
                intervals.clear();
            }
        }
    }

    private boolean checkMetronome(Long[] all, int offset, int count,
            double minMean, double maxMeanExclusiveOrInclusive, double maxStdDev, int minModeCount, String mode) {
        double sum = 0.0;
        Map<Long, Integer> freq = new HashMap<>();
        int bestFreq = 0;
        long bestVal = 0L;
        for (int i = 0; i < count; i++) {
            long v = all[offset + i];
            sum += v;
            Integer prev = freq.get(v);
            int next = prev == null ? 1 : prev + 1;
            freq.put(v, next);
            if (next > bestFreq) {
                bestFreq = next;
                bestVal = v;
            }
        }
        double mean = sum / count;
        boolean meanInRange = "fast".equals(mode)
                ? (mean >= minMean && mean < maxMeanExclusiveOrInclusive)
                : (mean >= minMean && mean <= maxMeanExclusiveOrInclusive);
        if (!meanInRange || bestFreq < minModeCount) {
            return false;
        }
        double varSum = 0.0;
        for (int i = 0; i < count; i++) {
            double diff = all[offset + i] - mean;
            varSum += diff * diff;
        }
        double stddev = Math.sqrt(varSum / count);
        if (stddev > maxStdDev) {
            return false;
        }
        debug(String.format("mode=%s count=%d mean=%.2f stddev=%.3f modal=%d(%d/%d)",
                mode, count, mean, stddev, bestVal, bestFreq, count));
        increaseVl(FLAG_VL);
        return true;
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        intervals.clear();
        lastProcessedIndex = -1;
        lastAttackTick = -1L;
    }
}
