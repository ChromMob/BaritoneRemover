package me.chrommob.baritoneremover.checks.impl.rotation;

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
import java.util.Objects;

@CheckData(name = "Repeated", identifier = "C", checkType = CheckType.AGGREGATE,
        description = "Checks if the player is changing rotation in a repeated sequence")
public class RepeatedC extends Check {
    private static final int WINDOW_PACKETS = 600;
    private static final long COOLDOWN_PACKETS = 100L;
    private static final int FLAG_AMOUNT = 5;

    private long lastFlagPacketTotal = -1L;

    public RepeatedC(PlayerData playerData) {
        super(playerData);
    }

    @Override
    public void run() {
        if (playerData.isBedrock() || playerData.isCinematic() || playerData.isInVehicle()
                || playerData.isGliding() || playerData.isSpectator() || playerData.isRecentTeleport(10)) {
            return;
        }
        List<PacketData> recent = playerData.packetDataList().getRecent(WINDOW_PACKETS);
        if (recent.size() < 4) {
            return;
        }
        List<PacketData> rotations = new ArrayList<>();
        for (int i = 0; i < recent.size(); i++) {
            PacketData packet = recent.get(i);
            if (packet == null || packet.rotationData() == null) {
                continue;
            }
            CheckType type = packet.checkType();
            if (type == CheckType.FLYING || type == CheckType.ROTATION) {
                rotations.add(packet);
            }
        }
        if (rotations.size() < 4) {
            return;
        }

        List<Data> datas = new ArrayList<>();
        int seqIndex = 0;
        for (int i = 0; i < rotations.size() - 1; i++) {
            PacketData packetData = rotations.get(i);
            PacketData nextPacketData = rotations.get(i + 1);
            if (nextPacketData.tick() - packetData.tick() > 5L) {
                seqIndex++;
                continue;
            }
            float yawDifference = packetData.rotationData().differenceYaw(nextPacketData.rotationData());
            float pitchDifference = packetData.rotationData().differencePitch(nextPacketData.rotationData());
            if (yawDifference < 0.01f && pitchDifference < 0.01f) {
                continue;
            }
            datas.add(new Data(yawDifference, pitchDifference, seqIndex++));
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
            if (indexes.size() < 3) {
                continue;
            }
            List<Integer> pattern = Utils.computePattern(indexes);
            if (pattern.size() < 2) {
                continue;
            }
            List<Data> list = patternToDataMap.get(pattern);
            if (list == null) {
                list = new ArrayList<>();
                patternToDataMap.put(pattern, list);
            }
            list.add(entry.getKey());
        }

        int maxPatternLength = 0;
        int maxPatternRepeats = 0;
        int totalPatternsC = 0;
        List<Data> maxPatternData = null;
        for (Map.Entry<List<Integer>, List<Data>> patternEntry : patternToDataMap.entrySet()) {
            List<Integer> pattern = patternEntry.getKey();
            List<Data> rotationDataList = patternEntry.getValue();
            int patternLength = pattern.size();
            int patternRepeats = rotationDataList.size();
            int totalPatterns = patternLength * patternRepeats;
            if (totalPatterns > totalPatternsC) {
                maxPatternData = rotationDataList;
                totalPatternsC = totalPatterns;
                maxPatternLength = patternLength;
                maxPatternRepeats = patternRepeats;
            }
        }
        if (maxPatternData == null) {
            return;
        }
        if (playerData.isDebug() && maxPatternRepeats > 1) {
            StringBuilder patternBuilder = new StringBuilder();
            int limit = Math.min(maxPatternData.size(), 10);
            for (int i = 0; i < limit; i++) {
                patternBuilder.append(maxPatternData.get(i).toString()).append(' ');
            }
            debug("totalPatternsC=" + totalPatternsC + " maxPatternLength=" + maxPatternLength
                    + " maxPatternRepeats=" + maxPatternRepeats + " sample=" + patternBuilder);
        }
        if (totalPatternsC > 200 && maxPatternLength > 1 && maxPatternRepeats > 1) {
            long totalAdded = playerData.packetDataList().totalAdded();
            synchronized (this) {
                if (lastFlagPacketTotal >= 0L && (totalAdded - lastFlagPacketTotal) < COOLDOWN_PACKETS) {
                    return;
                }
                lastFlagPacketTotal = totalAdded;
            }
            increaseVl(FLAG_AMOUNT);
        }
    }

    @Override
    public synchronized void resetState() {
        super.resetState();
        lastFlagPacketTotal = -1L;
    }

    private static final class Data {
        private final float yawDifference;
        private final float pitchDifference;
        private final int index;

        private Data(float yawDifference, float pitchDifference, int index) {
            this.yawDifference = yawDifference == 0.0f ? 0.0f : yawDifference;
            this.pitchDifference = pitchDifference == 0.0f ? 0.0f : pitchDifference;
            this.index = index;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof Data)) {
                return false;
            }
            Data other = (Data) obj;
            return Float.compare(other.yawDifference, yawDifference) == 0
                    && Float.compare(other.pitchDifference, pitchDifference) == 0;
        }

        @Override
        public int hashCode() {
            return Objects.hash(yawDifference, pitchDifference);
        }

        @Override
        public String toString() {
            return yawDifference + ":" + pitchDifference;
        }
    }
}
