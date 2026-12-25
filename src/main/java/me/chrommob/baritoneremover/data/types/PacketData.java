package me.chrommob.baritoneremover.data.types;

import me.chrommob.baritoneremover.checks.inter.CheckType;

import java.util.Objects;

public final class PacketData {
    private final CheckType checkType;
    private final int index;
    private final long timeStamp;
    private final PositionData positionData;
    private final RotationData rotationData;
    private final boolean mining;
    private final boolean finishedMining;
    private final boolean placedBlock;
    private final BlockTargetData blockTargetData;
    private final long tick;
    private final boolean onGround;
    private final int hotbarSlot;
    private final boolean cancelledMining;
    private final int actionId;
    private final int actionParam;

    public PacketData(CheckType checkType, int index, long timeStamp, PositionData positionData,
            RotationData rotationData, boolean mining, boolean finishedMining, boolean placedBlock,
            BlockTargetData blockTargetData) {
        this(checkType, index, timeStamp, positionData, rotationData, mining, finishedMining, placedBlock,
                blockTargetData, 0L, false, -1, false, -1, -1);
    }

    public PacketData(CheckType checkType, int index, long timeStamp, PositionData positionData,
            RotationData rotationData, boolean mining, boolean finishedMining, boolean placedBlock,
            BlockTargetData blockTargetData, long tick, boolean onGround, int hotbarSlot, boolean cancelledMining) {
        this(checkType, index, timeStamp, positionData, rotationData, mining, finishedMining, placedBlock,
                blockTargetData, tick, onGround, hotbarSlot, cancelledMining, -1, -1);
    }

    public PacketData(CheckType checkType, int index, long timeStamp, PositionData positionData,
            RotationData rotationData, boolean mining, boolean finishedMining, boolean placedBlock,
            BlockTargetData blockTargetData, long tick, boolean onGround, int hotbarSlot, boolean cancelledMining,
            int actionId, int actionParam) {
        this.checkType = checkType;
        this.index = index;
        this.timeStamp = timeStamp;
        this.positionData = positionData;
        this.rotationData = rotationData;
        this.mining = mining;
        this.finishedMining = finishedMining;
        this.placedBlock = placedBlock;
        this.blockTargetData = blockTargetData;
        this.tick = tick;
        this.onGround = onGround;
        this.hotbarSlot = hotbarSlot;
        this.cancelledMining = cancelledMining;
        this.actionId = actionId;
        this.actionParam = actionParam;
    }

    public int index() {
        return index;
    }

    public long timeStamp() {
        return timeStamp;
    }

    public PositionData positionData() {
        return positionData;
    }

    public RotationData rotationData() {
        return rotationData;
    }

    public boolean mining() {
        return mining;
    }

    public boolean finishedMining() {
        return finishedMining;
    }

    public boolean placedBlock() {
        return placedBlock;
    }

    public BlockTargetData blockTargetData() {
        return blockTargetData;
    }

    public long tick() {
        return tick;
    }

    public boolean onGround() {
        return onGround;
    }

    public int hotbarSlot() {
        return hotbarSlot;
    }

    public boolean cancelledMining() {
        return cancelledMining;
    }

    public int actionId() {
        return actionId;
    }

    public int actionParam() {
        return actionParam;
    }

    @Override
    public boolean equals(Object obj) {
        if (obj == this)
            return true;
        if (obj == null || obj.getClass() != this.getClass())
            return false;
        PacketData that = (PacketData) obj;
        return this.index == that.index &&
                this.timeStamp == that.timeStamp &&
                this.checkType == that.checkType &&
                Objects.equals(this.positionData, that.positionData) &&
                Objects.equals(this.rotationData, that.rotationData) &&
                this.mining == that.mining &&
                this.finishedMining == that.finishedMining &&
                this.placedBlock == that.placedBlock &&
                this.tick == that.tick &&
                this.onGround == that.onGround &&
                this.hotbarSlot == that.hotbarSlot &&
                this.cancelledMining == that.cancelledMining &&
                this.actionId == that.actionId &&
                this.actionParam == that.actionParam;
    }

    @Override
    public int hashCode() {
        return Objects.hash(checkType, index, timeStamp, positionData, rotationData, mining, finishedMining,
                placedBlock, tick, onGround, hotbarSlot, cancelledMining, actionId, actionParam);
    }

    @Override
    public String toString() {
        return "PacketData[" +
                "checkType=" + checkType + ", " +
                "index=" + index + ", " +
                "timeStamp=" + timeStamp + ", " +
                "positionData=" + positionData + ", " +
                "rotationData=" + rotationData + ", " +
                "mining=" + mining + ", " +
                "finishedMining=" + finishedMining + ", " +
                "placedBlock=" + placedBlock + ", " +
                "tick=" + tick + ", " +
                "onGround=" + onGround + ", " +
                "hotbarSlot=" + hotbarSlot + ", " +
                "cancelledMining=" + cancelledMining + ", " +
                "actionId=" + actionId + ", " +
                "actionParam=" + actionParam + ']';
    }

    public double distance(PacketData other) {
        return positionData.distance(other.positionData().location());
    }

    public float distanceRotation(PacketData other) {
        return rotationData.distance(other.rotationData());
    }

    public float differencePitch(PacketData other) {
        return rotationData.differencePitch(other.rotationData());
    }

    public float differenceYaw(PacketData other) {
        return rotationData.differenceYaw(other.rotationData());
    }

    public CheckType checkType() {
        return checkType;
    }
}
