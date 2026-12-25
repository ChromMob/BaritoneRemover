package me.chrommob.baritoneremover.data;

import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.data.types.BlockTargetData;
import me.chrommob.baritoneremover.data.types.PacketData;
import me.chrommob.baritoneremover.data.types.PositionData;
import me.chrommob.baritoneremover.data.types.RotationData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.LongSupplier;

public class PacketDatas {
    public static final int DEFAULT_CAPACITY = 1200;

    private final PacketData[] ring;
    private final int maxCapacity;
    private final LongSupplier clock;
    private int head = 0;
    private int count = 0;
    private int nextIndex = 0;
    private long totalAdded = 0L;

    public PacketDatas() {
        this(System::currentTimeMillis, DEFAULT_CAPACITY);
    }

    public PacketDatas(LongSupplier clock) {
        this(clock, DEFAULT_CAPACITY);
    }

    public PacketDatas(LongSupplier clock, int maxCapacity) {
        if (maxCapacity <= 0) {
            throw new IllegalArgumentException("maxCapacity must be positive");
        }
        this.clock = clock == null ? System::currentTimeMillis : clock;
        this.maxCapacity = maxCapacity;
        this.ring = new PacketData[maxCapacity];
    }

    public synchronized void add(CheckType checkType, PositionData positionData, RotationData rotationData, boolean mining,
            boolean finishedMining, boolean placedBlock) {
        add(checkType, positionData, rotationData, mining, finishedMining, placedBlock, null);
    }

    public synchronized void add(CheckType checkType, PositionData positionData, RotationData rotationData, boolean mining,
            boolean finishedMining, boolean placedBlock, BlockTargetData blockTargetData) {
        add(checkType, positionData, rotationData, mining, finishedMining, placedBlock, blockTargetData, 0L, false, -1, false);
    }

    public synchronized void add(CheckType checkType, PositionData positionData, RotationData rotationData, boolean mining,
            boolean finishedMining, boolean placedBlock, BlockTargetData blockTargetData,
            long tick, boolean onGround, int hotbarSlot, boolean cancelledMining) {
        add(checkType, positionData, rotationData, mining, finishedMining, placedBlock, blockTargetData,
                tick, onGround, hotbarSlot, cancelledMining, -1, -1);
    }

    public synchronized void add(CheckType checkType, PositionData positionData, RotationData rotationData, boolean mining,
            boolean finishedMining, boolean placedBlock, BlockTargetData blockTargetData,
            long tick, boolean onGround, int hotbarSlot, boolean cancelledMining, int actionId, int actionParam) {
        int sequence = nextIndex++;
        totalAdded++;
        PacketData packetData = new PacketData(checkType, sequence, clock.getAsLong(), positionData,
                rotationData, mining, finishedMining, placedBlock, blockTargetData,
                tick, onGround, hotbarSlot, cancelledMining, actionId, actionParam);
        if (count < maxCapacity) {
            ring[(head + count) % maxCapacity] = packetData;
            count++;
        } else {
            ring[head] = packetData;
            head = (head + 1) % maxCapacity;
        }
    }

    public synchronized PacketData getLatest() {
        if (count == 0) {
            return null;
        }
        return ring[(head + count - 1) % maxCapacity];
    }

    public synchronized PacketData getLatest(CheckType checkType) {
        for (int offset = count - 1; offset >= 0; offset--) {
            PacketData packetData = ring[(head + offset) % maxCapacity];
            if (packetData.checkType() == checkType) {
                return packetData;
            }
        }
        return null;
    }

    public synchronized PacketData getLatest(CheckType checkType, CheckType checkType2) {
        for (int offset = count - 1; offset >= 0; offset--) {
            PacketData packetData = ring[(head + offset) % maxCapacity];
            if (packetData.checkType() == checkType || packetData.checkType() == checkType2) {
                return packetData;
            }
        }
        return null;
    }

    public synchronized PacketData get(int index) {
        int baseIndex = nextIndex - count;
        if (index < baseIndex || index >= nextIndex) {
            return null;
        }
        return ring[(head + (index - baseIndex)) % maxCapacity];
    }

    public synchronized int size() {
        return count;
    }

    public synchronized int size(CheckType checkType) {
        int size = 0;
        for (int offset = 0; offset < count; offset++) {
            PacketData packetData = ring[(head + offset) % maxCapacity];
            if (packetData.checkType() == checkType) {
                size++;
            }
        }
        return size;
    }

    public synchronized PacketData getPrevious(PacketData latest) {
        if (latest == null) {
            return null;
        }
        return get(latest.index() - 1);
    }

    public synchronized PacketData getPrevious(PacketData latest, CheckType checkType) {
        if (latest == null) {
            return null;
        }
        int baseIndex = nextIndex - count;
        int startIndex = Math.min(latest.index() - 1, nextIndex - 1);
        for (int index = startIndex; index >= baseIndex; index--) {
            PacketData packetData = ring[(head + (index - baseIndex)) % maxCapacity];
            if (packetData != null && packetData.checkType() == checkType) {
                return packetData;
            }
        }
        return null;
    }

    public synchronized PacketData getPrevious(PacketData latest, CheckType checkType, CheckType checkType2) {
        if (latest == null) {
            return null;
        }
        int baseIndex = nextIndex - count;
        int startIndex = Math.min(latest.index() - 1, nextIndex - 1);
        for (int index = startIndex; index >= baseIndex; index--) {
            PacketData packetData = ring[(head + (index - baseIndex)) % maxCapacity];
            if (packetData != null && (packetData.checkType() == checkType || packetData.checkType() == checkType2)) {
                return packetData;
            }
        }
        return null;
    }

    public synchronized List<PacketData> getAllType(CheckType checkType) {
        List<PacketData> packetDataList = new ArrayList<>();
        for (int offset = 0; offset < count; offset++) {
            PacketData packetData = ring[(head + offset) % maxCapacity];
            if (packetData.checkType() == checkType) {
                packetDataList.add(packetData);
            }
        }
        return packetDataList;
    }

    public synchronized List<PacketData> getAllType(CheckType checkType, CheckType checkType2) {
        List<PacketData> packetDataList = new ArrayList<>();
        for (int offset = 0; offset < count; offset++) {
            PacketData packetData = ring[(head + offset) % maxCapacity];
            if (packetData.checkType() == checkType || packetData.checkType() == checkType2) {
                packetDataList.add(packetData);
            }
        }
        return packetDataList;
    }

    public synchronized List<PacketData> getRecent(int maxCount) {
        if (maxCount <= 0 || count == 0) {
            return Collections.emptyList();
        }
        int toReturn = Math.min(maxCount, count);
        List<PacketData> result = new ArrayList<>(toReturn);
        for (int offset = count - toReturn; offset < count; offset++) {
            result.add(ring[(head + offset) % maxCapacity]);
        }
        return result;
    }

    public synchronized List<PacketData> getSinceTimestamp(long minTimestamp) {
        if (count == 0) {
            return Collections.emptyList();
        }
        List<PacketData> result = new ArrayList<>();
        for (int offset = 0; offset < count; offset++) {
            PacketData packetData = ring[(head + offset) % maxCapacity];
            if (packetData.timeStamp() >= minTimestamp) {
                result.add(packetData);
            }
        }
        return result;
    }

    public synchronized List<PacketData> getSinceTick(long minTick) {
        if (count == 0) {
            return Collections.emptyList();
        }
        List<PacketData> result = new ArrayList<>();
        for (int offset = 0; offset < count; offset++) {
            PacketData packetData = ring[(head + offset) % maxCapacity];
            if (packetData.tick() >= minTick) {
                result.add(packetData);
            }
        }
        return result;
    }

    public synchronized long totalAdded() {
        return totalAdded;
    }

    public synchronized int capacity() {
        return maxCapacity;
    }

    public synchronized int oldestIndex() {
        return count == 0 ? -1 : (nextIndex - count);
    }

    public synchronized void clear() {
        for (int i = 0; i < maxCapacity; i++) {
            ring[i] = null;
        }
        head = 0;
        count = 0;
    }

    public long currentTimeMillis() {
        return clock.getAsLong();
    }
}
