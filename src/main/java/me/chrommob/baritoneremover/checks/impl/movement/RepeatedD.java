package me.chrommob.baritoneremover.checks.impl.movement;

import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.checks.inter.Utils;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.PacketData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@CheckData(name = "Repeated", identifier = "D", checkType = CheckType.AGGREGATE, description = "Checks if the player moving difference is in a repeated sequence")
public class RepeatedD extends Check {
    private static final int RECENT_PACKET_LIMIT = 600;
    private static final int MAX_POSITION_SAMPLES = 400;
    private static final int MIN_TOTAL_PATTERNS = 180;
    private static final int MIN_OCCURRENCES = 3;
    private static final int MIN_PATTERN_INTERVALS = 2;
    private static final int MIN_PATTERN_REPEATS = 3;
    private static final double MIN_HORIZONTAL_DELTA = 0.05;
    private static final long COOLDOWN_PACKETS = 100L;
    private static final int FLAG_VL = 4;

    private long lastFlagPacketTotal = -1L;

    public RepeatedD(PlayerData playerData) {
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

        List<Data> datas = new ArrayList<>();
        int seqIndex = 0;
        for (int i = 0; i < positionPackets.size() - 1; i++) {
            PacketData packetData = positionPackets.get(i);
            PacketData nextPacketData = positionPackets.get(i + 1);
            long tickGap = nextPacketData.tick() - packetData.tick();
            if (tickGap > 4L || tickGap < 0L || packetData.distance(nextPacketData) > 4.0) {
                seqIndex++;
                continue;
            }
            double xDifference = packetData.positionData().differenceX(nextPacketData.positionData());
            double yDifference = packetData.positionData().differenceY(nextPacketData.positionData());
            double zDifference = packetData.positionData().differenceZ(nextPacketData.positionData());

            if ((xDifference == 0.0 && yDifference == 0.0)
                    || (xDifference == 0.0 && zDifference == 0.0)
                    || (yDifference == 0.0 && zDifference == 0.0)) {
                continue;
            }
            if (Math.hypot(xDifference, zDifference) < MIN_HORIZONTAL_DELTA) {
                continue;
            }
            datas.add(new Data(xDifference, yDifference, zDifference, seqIndex++));
        }

        if (datas.size() < 6) {
            return;
        }

        Map<Data, List<Integer>> same = new HashMap<>();
        for (int i = 0; i < datas.size(); i++) {
            Data data = datas.get(i);
            List<Integer> indexes = same.get(data);
            if (indexes == null) {
                indexes = new ArrayList<>();
                same.put(data, indexes);
            }
            indexes.add(data.index);
        }

        Map<List<Integer>, List<Data>> patternToDataMap = new HashMap<>();
        for (Map.Entry<Data, List<Integer>> entry : same.entrySet()) {
            List<Integer> indexes = entry.getValue();
            if (indexes.size() < MIN_OCCURRENCES) {
                continue;
            }
            List<Integer> pattern = Utils.computePattern(indexes);
            if (pattern.size() < MIN_PATTERN_INTERVALS) {
                continue;
            }
            List<Data> group = patternToDataMap.get(pattern);
            if (group == null) {
                group = new ArrayList<>();
                patternToDataMap.put(pattern, group);
            }
            group.add(entry.getKey());
        }

        int maxPatternLength = 0;
        int maxPatternRepeats = 0;
        int totalPatternsD = 0;
        List<Data> maxPatternData = null;

        for (Map.Entry<List<Integer>, List<Data>> patternEntry : patternToDataMap.entrySet()) {
            List<Integer> pattern = patternEntry.getKey();
            List<Data> dataList = patternEntry.getValue();
            int patternLength = pattern.size() + 1;
            int patternRepeats = dataList.size();
            if (pattern.size() < MIN_PATTERN_INTERVALS || patternRepeats < MIN_PATTERN_REPEATS) {
                continue;
            }
            int totalPatterns = patternLength * patternRepeats;
            if (totalPatterns > totalPatternsD) {
                maxPatternData = dataList;
                totalPatternsD = totalPatterns;
                maxPatternLength = patternLength;
                maxPatternRepeats = patternRepeats;
            }
        }

        if (maxPatternData == null) {
            return;
        }
        if (playerData.isDebug() && totalPatternsD >= MIN_TOTAL_PATTERNS / 2) {
            debug("totalPatternsD: " + totalPatternsD + " maxPatternLength: " + maxPatternLength
                    + " maxPatternRepeats: " + maxPatternRepeats);
        }
        if (totalPatternsD > MIN_TOTAL_PATTERNS) {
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

    private static final class Data {
        private final double xDifference;
        private final double yDifference;
        private final double zDifference;
        private final int index;

        private Data(double xDifference, double yDifference, double zDifference, int index) {
            this.xDifference = xDifference;
            this.yDifference = yDifference;
            this.zDifference = zDifference;
            this.index = index;
        }

        @Override
        public boolean equals(Object obj) {
            if (obj == this) {
                return true;
            }
            if (!(obj instanceof Data)) {
                return false;
            }
            Data other = (Data) obj;
            return Double.doubleToLongBits(this.xDifference) == Double.doubleToLongBits(other.xDifference)
                    && Double.doubleToLongBits(this.yDifference) == Double.doubleToLongBits(other.yDifference)
                    && Double.doubleToLongBits(this.zDifference) == Double.doubleToLongBits(other.zDifference);
        }

        @Override
        public int hashCode() {
            int result = Double.hashCode(xDifference);
            result = 31 * result + Double.hashCode(yDifference);
            result = 31 * result + Double.hashCode(zDifference);
            return result;
        }

        @Override
        public String toString() {
            return xDifference + ":" + yDifference + ":" + zDifference;
        }
    }
}

