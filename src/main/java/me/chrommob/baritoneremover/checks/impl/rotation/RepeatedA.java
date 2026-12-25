package me.chrommob.baritoneremover.checks.impl.rotation;

import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.checks.inter.Utils;
import me.chrommob.baritoneremover.data.PlayerData;
import me.chrommob.baritoneremover.data.types.PacketData;
import me.chrommob.baritoneremover.data.types.RotationData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@CheckData(name = "Repeated", identifier = "A", checkType = CheckType.AGGREGATE,
        description = "Checks if the player is rotating in a repeated sequence")
public class RepeatedA extends Check {
    private static final int WINDOW_PACKETS = 600;
    private static final long COOLDOWN_PACKETS = 100L;
    private static final int FLAG_AMOUNT = 5;

    private long lastFlagPacketTotal = -1L;

    public RepeatedA(PlayerData playerData) {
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
        Map<RotationData, List<Integer>> same = new HashMap<>();
        RotationData previousRotation = null;
        for (int i = 0; i < recent.size(); i++) {
            PacketData packetData = recent.get(i);
            if (packetData == null || packetData.rotationData() == null) {
                continue;
            }
            CheckType type = packetData.checkType();
            if (type != CheckType.FLYING && type != CheckType.ROTATION) {
                continue;
            }
            RotationData rotationData = packetData.rotationData();
            if (previousRotation != null && previousRotation.equals(rotationData)) {
                continue;
            }
            previousRotation = rotationData;
            List<Integer> indexes = same.get(rotationData);
            if (indexes == null) {
                indexes = new ArrayList<>();
                same.put(rotationData, indexes);
            }
            indexes.add(packetData.index());
        }

        Map<List<Integer>, List<RotationData>> patternToRotationDataMap = new HashMap<>();
        for (Map.Entry<RotationData, List<Integer>> entry : same.entrySet()) {
            List<Integer> indexes = entry.getValue();
            if (indexes.size() < 3) {
                continue;
            }
            List<Integer> pattern = Utils.computePattern(indexes);
            if (pattern.size() < 2) {
                continue;
            }
            List<RotationData> list = patternToRotationDataMap.get(pattern);
            if (list == null) {
                list = new ArrayList<>();
                patternToRotationDataMap.put(pattern, list);
            }
            list.add(entry.getKey());
        }

        int maxPatternLength = 0;
        int maxPatternRepeats = 0;
        int totalRotations = 0;
        List<RotationData> maxPatternData = null;
        for (Map.Entry<List<Integer>, List<RotationData>> patternEntry : patternToRotationDataMap.entrySet()) {
            List<Integer> pattern = patternEntry.getKey();
            List<RotationData> rotationDataList = patternEntry.getValue();
            int patternLength = pattern.size();
            int patternRepeats = rotationDataList.size();
            int totalPatternRotations = patternLength * patternRepeats;
            if (totalPatternRotations > totalRotations) {
                maxPatternData = rotationDataList;
                maxPatternLength = patternLength;
                maxPatternRepeats = patternRepeats;
                totalRotations = totalPatternRotations;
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
            debug("totalRotations=" + totalRotations + " maxPatternLength=" + maxPatternLength
                    + " maxPatternRepeats=" + maxPatternRepeats + " sample=" + patternBuilder);
        }
        if (totalRotations > 200 && maxPatternLength > 1 && maxPatternRepeats > 1) {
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
}
