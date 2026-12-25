package me.chrommob.baritoneremover.checks.impl.movement;

import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.checks.inter.Utils;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.PacketData;
import me.chrommob.baritoneremover.data.types.PositionData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@CheckData(name = "Repeated", identifier = "B", checkType = CheckType.AGGREGATE, description = "Checks if the player is moving in a repeated sequence")
public class RepeatedB extends Check {
    private static final int RECENT_PACKET_LIMIT = 600;
    private static final int MAX_POSITION_SAMPLES = 400;
    private static final int MIN_TOTAL_BLOCKS = 180;
    private static final int MIN_OCCURRENCES = 3;
    private static final int MIN_PATTERN_INTERVALS = 2;
    private static final int MIN_PATTERN_REPEATS = 3;
    private static final double MIN_HORIZONTAL_SPAN = 1.0;
    private static final long COOLDOWN_PACKETS = 100L;
    private static final int FLAG_VL = 4;

    private long lastFlagPacketTotal = -1L;

    public RepeatedB(PlayerData playerData) {
        super(playerData);
    }

    @Override
    public void run() {
        if (playerData.isBedrock() || playerData.isInVehicle() || playerData.isGliding()
                || playerData.isSpectator() || playerData.isRecentTeleport(10)) {
            return;
        }
        List<PacketData> recent = playerData.packetDataList().getRecent(RECENT_PACKET_LIMIT);
        if (recent.size() < 2) {
            return;
        }

        List<PacketData> positionPackets = new ArrayList<>();
        for (int i = 0; i < recent.size(); i++) {
            PacketData p = recent.get(i);
            if (p.positionData() != null
                    && (p.checkType() == CheckType.FLYING || p.checkType() == CheckType.POSITION)) {
                positionPackets.add(p);
            }
        }
        if (positionPackets.size() < 6) {
            return;
        }
        if (positionPackets.size() > MAX_POSITION_SAMPLES) {
            positionPackets = positionPackets.subList(positionPackets.size() - MAX_POSITION_SAMPLES,
                    positionPackets.size());
        }

        Map<PositionData, List<Integer>> same = new HashMap<>();
        PositionData prevPos = null;
        long prevTick = -1L;
        int seqIndex = 0;

        for (int i = 0; i < positionPackets.size(); i++) {
            PacketData packetData = positionPackets.get(i);
            PositionData positionData = packetData.positionData();
            if (prevPos != null) {
                if (positionData.equals(prevPos)) {
                    continue;
                }
                long tickGap = prevTick >= 0L ? (packetData.tick() - prevTick) : 1L;
                if (tickGap > 4L || tickGap < 0L || positionData.distance(prevPos.location()) > 4.0) {
                    seqIndex++;
                    prevPos = positionData;
                    prevTick = packetData.tick();
                    continue;
                }
            }
            prevPos = positionData;
            prevTick = packetData.tick();

            List<Integer> indexes = same.get(positionData);
            if (indexes == null) {
                indexes = new ArrayList<>();
                same.put(positionData, indexes);
            }
            indexes.add(seqIndex++);
        }

        Map<List<Integer>, List<PositionData>> patternToPositionDataMap = new HashMap<>();
        for (Map.Entry<PositionData, List<Integer>> entry : same.entrySet()) {
            List<Integer> indexes = entry.getValue();
            if (indexes.size() < MIN_OCCURRENCES) {
                continue;
            }
            List<Integer> pattern = Utils.computePattern(indexes);
            if (pattern.size() < MIN_PATTERN_INTERVALS) {
                continue;
            }
            List<PositionData> group = patternToPositionDataMap.get(pattern);
            if (group == null) {
                group = new ArrayList<>();
                patternToPositionDataMap.put(pattern, group);
            }
            group.add(entry.getKey());
        }

        int maxPatternLength = 0;
        int maxPatternRepeats = 0;
        int totalBlocks = 0;
        double maxHorizontalSpan = 0.0;
        List<PositionData> maxPatternData = null;

        for (Map.Entry<List<Integer>, List<PositionData>> patternEntry : patternToPositionDataMap.entrySet()) {
            List<Integer> pattern = patternEntry.getKey();
            List<PositionData> positionDataList = patternEntry.getValue();
            int patternLength = pattern.size() + 1;
            int patternRepeats = positionDataList.size();
            if (pattern.size() < MIN_PATTERN_INTERVALS || patternRepeats < MIN_PATTERN_REPEATS) {
                continue;
            }
            double minX = Double.MAX_VALUE;
            double maxX = -Double.MAX_VALUE;
            double minZ = Double.MAX_VALUE;
            double maxZ = -Double.MAX_VALUE;
            for (int i = 0; i < positionDataList.size(); i++) {
                PositionData pos = positionDataList.get(i);
                if (pos.x() < minX) minX = pos.x();
                if (pos.x() > maxX) maxX = pos.x();
                if (pos.z() < minZ) minZ = pos.z();
                if (pos.z() > maxZ) maxZ = pos.z();
            }
            double horizontalSpan = (maxX - minX) + (maxZ - minZ);
            if (horizontalSpan < MIN_HORIZONTAL_SPAN) {
                continue;
            }
            int blocks = patternLength * patternRepeats;
            if (blocks > totalBlocks) {
                maxPatternData = positionDataList;
                totalBlocks = blocks;
                maxPatternLength = patternLength;
                maxPatternRepeats = patternRepeats;
                maxHorizontalSpan = horizontalSpan;
            }
        }

        if (maxPatternData == null) {
            return;
        }
        if (playerData.isDebug() && totalBlocks >= MIN_TOTAL_BLOCKS / 2) {
            debug("totalBlocks: " + totalBlocks + " maxPatternLength: " + maxPatternLength
                    + " maxPatternRepeats: " + maxPatternRepeats + " span: " + maxHorizontalSpan);
        }
        if (totalBlocks > MIN_TOTAL_BLOCKS) {
            long totalAdded = playerData.packetDataList().totalAdded();
            synchronized (this) {
                if (lastFlagPacketTotal >= 0L && (totalAdded - lastFlagPacketTotal) < COOLDOWN_PACKETS) {
                    return;
                }
                lastFlagPacketTotal = totalAdded;
            }
            increaseVl(Math.min(FLAG_VL, punishVl()));
        }
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        lastFlagPacketTotal = -1L;
    }
}
