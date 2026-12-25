package me.chrommob.baritoneremover.data;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.util.Vector3d;
import me.chrommob.baritoneremover.BaritoneRemover;
import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.checks.inter.Checks;
import me.chrommob.baritoneremover.config.ConfigManager;
import me.chrommob.baritoneremover.data.types.BlockTargetData;
import me.chrommob.baritoneremover.data.types.PacketData;
import me.chrommob.baritoneremover.data.types.PositionData;
import me.chrommob.baritoneremover.data.types.RotationData;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

public class PlayerData {
    private static final long PENDING_PLACEMENT_TTL_MS = 2000L;
    private static final long FALLBACK_PLACEMENT_TTL_MS = 500L;
    private static final int MAX_PENDING_PLACEMENTS = 16;

    private final String name;
    private final UUID uuid;
    private final boolean isBedrock;
    private final Checks checksRegistry;
    private final AtomicBoolean debugConsole = new AtomicBoolean(false);
    private final Set<String> debugPlayers = ConcurrentHashMap.newKeySet();
    private final Set<Check> checks = ConcurrentHashMap.newKeySet();
    private final PacketDatas packetDataList;
    private final Deque<PendingPlacement> pendingPlacements = new ArrayDeque<>();
    private final AtomicLong lastAggregatePacketCount = new AtomicLong(0L);

    private final AtomicLong clientTicks = new AtomicLong(0L);
    private final AtomicInteger windowSession = new AtomicInteger(0);
    private volatile boolean isCinematic = false;
    private volatile boolean onGround = false;
    private volatile long lastTeleportTick = -1L;
    private volatile long lastTeleportTimestamp = 0L;
    private volatile long lastVelocityTick = -1L;
    private volatile long lastAttackTick = -1L;
    private volatile boolean sneaking = false;
    private volatile boolean sprinting = false;
    private volatile boolean gliding = false;
    private volatile boolean creativeFlying = false;
    private volatile boolean creativeMode = false;
    private volatile boolean spectator = false;
    private volatile boolean inVehicle = false;
    private volatile boolean hasPlayerInput = false;
    private volatile boolean inputForward = false;
    private volatile boolean inputBackward = false;
    private volatile boolean inputLeft = false;
    private volatile boolean inputRight = false;
    private volatile boolean inputSprint = false;
    private volatile int currentHotbarSlot = 0;
    private volatile long lastSlotChangeTick = -1L;
    private volatile long lastSlotChangeTimestamp = 0L;

    public PlayerData(String name, Checks checks) {
        this(name, null, checks, System::currentTimeMillis);
    }

    public PlayerData(String name, Checks checks, LongSupplier clock) {
        this(name, null, checks, clock);
    }

    public PlayerData(String name, UUID uuid, Checks checks) {
        this(name, uuid, checks, System::currentTimeMillis);
    }

    private PlayerData(String name, UUID uuid, Checks checks, LongSupplier clock) {
        this.name = name;
        this.checksRegistry = checks;
        this.packetDataList = new PacketDatas(clock);
        initChecks();

        Player bukkitPlayer = Bukkit.getServer() != null ? Bukkit.getPlayerExact(name) : null;
        UUID resolvedUuid = uuid != null ? uuid : (bukkitPlayer != null ? bukkitPlayer.getUniqueId() : null);
        this.uuid = resolvedUuid;
        ConfigManager cm = ConfigManager.getInstance();
        this.isBedrock = cm != null
                && cm.floodgateApi() != null
                && resolvedUuid != null
                && cm.floodgateApi().isFloodgatePlayer(resolvedUuid);

        if (bukkitPlayer != null) {
            try {
                this.currentHotbarSlot = bukkitPlayer.getInventory().getHeldItemSlot();
                this.inVehicle = bukkitPlayer.isInsideVehicle();
            } catch (Throwable ignored) {
            }
        }
    }

    private void initChecks() {
        checks.clear();
        if (checksRegistry == null) {
            return;
        }
        for (Class<? extends Check> checkClass : checksRegistry.getChecks()) {
            try {
                this.checks.add(checkClass.getConstructor(PlayerData.class).newInstance(this));
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    public static double resolveEyeHeight(Object bukkitPlayer, PlayerData pd) {
        if (bukkitPlayer instanceof Player) {
            try {
                return ((Player) bukkitPlayer).getEyeHeight();
            } catch (Throwable ignored) {
            }
        }
        if (pd != null && pd.isGliding()) {
            return 0.4;
        }
        return pd != null && pd.isSneaking() ? 1.27 : 1.62;
    }

    public void onFlyingTick(boolean onGround) {
        this.onGround = onGround;
        if (onGround) {
            this.gliding = false;
        }
        clientTicks.incrementAndGet();
    }

    public void recordTick() {
        packetDataList.add(CheckType.TICK, null, null, false, false, false, null,
                clientTicks.get(), onGround, currentHotbarSlot, false);
        runChecks(CheckType.TICK);
        runChecks(CheckType.ANY);
    }

    public void updatePosition(Vector3d location) {
        packetDataList.add(CheckType.POSITION, new PositionData(location), null, false, false, false, null,
                clientTicks.get(), onGround, currentHotbarSlot, false);
        runChecks(CheckType.POSITION);
        runChecks(CheckType.TICK);
        runChecks(CheckType.ANY);
    }

    public void updateRotation(float pitch, float yaw) {
        packetDataList.add(CheckType.ROTATION, null, new RotationData(pitch, yaw), false, false, false, null,
                clientTicks.get(), onGround, currentHotbarSlot, false);
        runChecks(CheckType.ROTATION);
        runChecks(CheckType.TICK);
        runChecks(CheckType.ANY);
    }

    public void updateBoth(Vector3d position, float pitch, float yaw) {
        packetDataList.add(CheckType.FLYING, new PositionData(position), new RotationData(pitch, yaw), false, false,
                false, null, clientTicks.get(), onGround, currentHotbarSlot, false);
        runChecks(CheckType.FLYING);
        runChecks(CheckType.TICK);
        runChecks(CheckType.ANY);
    }

    public void startMining(BlockTargetData blockTargetData) {
        packetDataList.add(CheckType.MINING, null, null, true, false, false, blockTargetData,
                clientTicks.get(), onGround, currentHotbarSlot, false);
        if (isDebug() && blockTargetData != null) {
            sendDebug(Component.text("Mining START " + blockTargetData.key() + " face=" + blockTargetData.faceX()
                    + "," + blockTargetData.faceY() + "," + blockTargetData.faceZ()));
        }
        runChecks(CheckType.MINING);
        runChecks(CheckType.ANY);
    }

    public void finishMining() {
        finishMining(null);
    }

    public void finishMining(BlockTargetData blockTargetData) {
        packetDataList.add(CheckType.MINED, null, null, false, true, false, blockTargetData,
                clientTicks.get(), onGround, currentHotbarSlot, false);
        if (isDebug()) {
            sendDebug(Component.text("Mining FINISH" + (blockTargetData != null ? " " + blockTargetData.key() : "")));
        }
        runChecks(CheckType.MINED);
        runChecks(CheckType.ANY);
    }

    public void cancelMining() {
        cancelMining(null);
    }

    public void cancelMining(BlockTargetData blockTargetData) {
        packetDataList.add(CheckType.NONE, null, null, false, false, false, blockTargetData,
                clientTicks.get(), onGround, currentHotbarSlot, true);
        if (isDebug()) {
            sendDebug(Component.text("Mining CANCEL" + (blockTargetData != null ? " " + blockTargetData.key() : "")));
        }
        runChecks(CheckType.ANY);
    }

    public void recordPendingBlockPlacement(int againstX, int againstY, int againstZ,
            int faceX, int faceY, int faceZ,
            float cursorX, float cursorY, float cursorZ, boolean hasCursor, double eyeHeight) {
        long now = packetDataList.currentTimeMillis();
        synchronized (pendingPlacements) {
            prunePendingPlacements(now);
            while (pendingPlacements.size() >= MAX_PENDING_PLACEMENTS) {
                pendingPlacements.pollFirst();
            }
            pendingPlacements.addLast(new PendingPlacement(againstX, againstY, againstZ,
                    faceX, faceY, faceZ, cursorX, cursorY, cursorZ, hasCursor, eyeHeight, now));
        }
    }

    public void confirmBlockPlace(int againstX, int againstY, int againstZ,
            int placedX, int placedY, int placedZ, double fallbackEyeHeight) {
        int faceX = placedX - againstX;
        int faceY = placedY - againstY;
        int faceZ = placedZ - againstZ;
        PendingPlacement matched = null;
        long now = packetDataList.currentTimeMillis();
        synchronized (pendingPlacements) {
            prunePendingPlacements(now);
            Iterator<PendingPlacement> exactIt = pendingPlacements.iterator();
            while (exactIt.hasNext()) {
                PendingPlacement candidate = exactIt.next();
                if (candidate.againstX == againstX && candidate.againstY == againstY && candidate.againstZ == againstZ
                        && candidate.faceX == faceX && candidate.faceY == faceY && candidate.faceZ == faceZ) {
                    matched = candidate;
                    exactIt.remove();
                    break;
                }
            }
            if (matched == null) {
                Iterator<PendingPlacement> fallbackIt = pendingPlacements.iterator();
                while (fallbackIt.hasNext()) {
                    PendingPlacement candidate = fallbackIt.next();
                    if (now - candidate.timestamp <= FALLBACK_PLACEMENT_TTL_MS
                            && ((candidate.againstX == placedX && candidate.againstY == placedY && candidate.againstZ == placedZ)
                                || (candidate.againstX == againstX && candidate.againstY == againstY && candidate.againstZ == againstZ))) {
                        matched = candidate;
                        fallbackIt.remove();
                        break;
                    }
                }
            }
        }
        double eyeHeight = matched != null ? matched.eyeHeight : fallbackEyeHeight;
        BlockTargetData targetData = (matched != null && matched.hasCursor)
                ? BlockTargetData.placement(againstX, againstY, againstZ, placedX, placedY, placedZ,
                        eyeHeight, matched.cursorX, matched.cursorY, matched.cursorZ)
                : BlockTargetData.placement(againstX, againstY, againstZ, placedX, placedY, placedZ, eyeHeight);
        blockPlace(targetData);
    }

    public void blockPlace(BlockTargetData blockTargetData) {
        packetDataList.add(CheckType.PLACE, null, null, false, false, true, blockTargetData,
                clientTicks.get(), onGround, currentHotbarSlot, false);
        if (isDebug() && blockTargetData != null) {
            String cursorInfo = blockTargetData.hasCursor()
                    ? String.format(" cursor=(%.2f,%.2f,%.2f)", blockTargetData.cursorX(),
                            blockTargetData.cursorY(), blockTargetData.cursorZ())
                    : "";
            sendDebug(Component.text("Block PLACE " + blockTargetData.key() + cursorInfo));
        }
        if (BaritoneRemover.scheduler() != null) {
            BaritoneRemover.scheduler().runAsync(() -> {
                runChecks(CheckType.PLACE);
                runChecks(CheckType.ANY);
            });
        } else {
            runChecks(CheckType.PLACE);
            runChecks(CheckType.ANY);
        }
    }

    public void updateHotbarSlot(int slot) {
        if (slot < 0 || slot > 8) {
            return;
        }
        this.currentHotbarSlot = slot;
        this.lastSlotChangeTick = clientTicks.get();
        this.lastSlotChangeTimestamp = packetDataList.currentTimeMillis();
        packetDataList.add(CheckType.SLOT_CHANGE, null, null, false, false, false, null,
                clientTicks.get(), onGround, slot, false);
        runChecks(CheckType.SLOT_CHANGE);
        runChecks(CheckType.ANY);
    }

    public void setServerHotbarSlot(int slot) {
        if (slot >= 0 && slot <= 8) {
            this.currentHotbarSlot = slot;
        }
    }

    public void markTeleport() {
        this.lastTeleportTick = clientTicks.get();
        this.lastTeleportTimestamp = packetDataList.currentTimeMillis();
        this.gliding = false;
        invalidateWindowSession();
    }

    public void markVelocity() {
        this.lastVelocityTick = clientTicks.get();
    }

    public void recordAttack(int entityId) {
        this.lastAttackTick = clientTicks.get();
        packetDataList.add(CheckType.ATTACK, null, null, false, false, false, null,
                clientTicks.get(), onGround, currentHotbarSlot, false, entityId, 0);
        runChecks(CheckType.ATTACK);
        runChecks(CheckType.ANY);
    }

    public void recordWindowClick(int windowId, boolean quickCraft) {
        int session = quickCraft ? -1 : windowSession.get();
        packetDataList.add(CheckType.INVENTORY, null, null, false, false, false, null,
                clientTicks.get(), onGround, currentHotbarSlot, false, windowId, session);
        runChecks(CheckType.INVENTORY);
        runChecks(CheckType.ANY);
    }

    public int windowSession() {
        return windowSession.get();
    }

    public void invalidateWindowSession() {
        windowSession.incrementAndGet();
    }

    public void updatePlayerInput(boolean forward, boolean backward, boolean left, boolean right,
            boolean shift, boolean sprint) {
        this.hasPlayerInput = true;
        this.inputForward = forward;
        this.inputBackward = backward;
        this.inputLeft = left;
        this.inputRight = right;
        this.sneaking = shift;
        this.inputSprint = sprint;
    }

    private void prunePendingPlacements(long now) {
        while (!pendingPlacements.isEmpty() && now - pendingPlacements.peekFirst().timestamp > PENDING_PLACEMENT_TTL_MS) {
            pendingPlacements.pollFirst();
        }
    }

    public boolean toggleDebug(CommandSender viewer) {
        if (!(viewer instanceof Player)) {
            boolean enabled = !debugConsole.get();
            debugConsole.set(enabled);
            return enabled;
        }
        String viewerName = viewer.getName();
        if (debugPlayers.remove(viewerName)) {
            return false;
        }
        debugPlayers.add(viewerName);
        return true;
    }

    public void clearDebug() {
        debugConsole.set(false);
        debugPlayers.clear();
    }

    public void sendDebug(Component message) {
        ConfigManager cm = ConfigManager.getInstance();
        if (cm == null || !cm.isAdventureAvailable() || Bukkit.getServer() == null) {
            return;
        }
        if (debugConsole.get()) {
            cm.adventure().sender(Bukkit.getConsoleSender()).sendMessage(message);
        }
        for (String viewerName : new HashSet<>(debugPlayers)) {
            Player viewer = Bukkit.getPlayerExact(viewerName);
            if (viewer == null) {
                debugPlayers.remove(viewerName);
                continue;
            }
            cm.adventure().player(viewer).sendMessage(message);
        }
    }

    public String name() {
        return name;
    }

    public UUID uuid() {
        return uuid;
    }

    public void runChecks(CheckType updateType) {
        if (updateType == CheckType.NONE) {
            return;
        }
        BaritoneRemover plugin = BaritoneRemover.getInstance();
        if (plugin != null && plugin.isLowTps()) {
            return;
        }
        Player player = Bukkit.getServer() != null ? Bukkit.getPlayerExact(name) : null;
        if (shouldDisableChecksForPing(player)) {
            return;
        }
        if (player != null && player.hasPermission("br.bypass") && !isDebug()) {
            return;
        }
        for (Check check : checks) {
            if (check.checkType() != updateType) {
                continue;
            }
            check.run();
        }
        long totalAdded = packetDataList.totalAdded();
        if (totalAdded > 0L && totalAdded % 100L == 0L
                && lastAggregatePacketCount.getAndSet(totalAdded) != totalAdded) {
            for (Check check : checks) {
                if (check.checkType() == CheckType.AGGREGATE) {
                    check.run();
                }
            }
        }
    }

    private boolean shouldDisableChecksForPing(Player player) {
        ConfigManager configManager = ConfigManager.getInstance();
        if (configManager == null || !configManager.pingDisableEnabled() || player == null) {
            return false;
        }
        try {
            if (PacketEvents.getAPI() == null) {
                return false;
            }
            User user = PacketEvents.getAPI().getPlayerManager().getUser(player);
            return user != null
                    && PacketEvents.getAPI().getPlayerManager().getPing(player) >= configManager.pingDisableThreshold();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public void resetChecks() {
        for (Check check : checks) {
            check.resetState();
        }
        synchronized (pendingPlacements) {
            pendingPlacements.clear();
        }
        isCinematic = false;
        lastVelocityTick = -1L;
        lastAttackTick = -1L;
        creativeFlying = false;
        creativeMode = false;
        spectator = false;
        invalidateWindowSession();
        hasPlayerInput = false;
        inputForward = false;
        inputBackward = false;
        inputLeft = false;
        inputRight = false;
        inputSprint = false;
        packetDataList.clear();
        lastAggregatePacketCount.set(packetDataList.totalAdded());
        if (checksRegistry != null) {
            initChecks();
        }
    }

    public boolean isDebug() {
        return debugConsole.get() || !debugPlayers.isEmpty();
    }

    public boolean isBedrock() {
        return isBedrock;
    }

    public PacketDatas packetDataList() {
        return packetDataList;
    }

    public Set<Check> checks() {
        return checks;
    }

    public void setCinematic(boolean cinematic) {
        isCinematic = cinematic;
    }

    public boolean isCinematic() {
        return isCinematic;
    }

    public long clientTicks() {
        return clientTicks.get();
    }

    public boolean isOnGround() {
        return onGround;
    }

    public long lastTeleportTick() {
        return lastTeleportTick;
    }

    public long lastTeleportTimestamp() {
        return lastTeleportTimestamp;
    }

    public boolean isRecentTeleport(int graceTicks) {
        long tpTick = lastTeleportTick;
        return tpTick >= 0L && (clientTicks.get() - tpTick) <= graceTicks;
    }

    public long lastVelocityTick() {
        return lastVelocityTick;
    }

    public boolean isRecentVelocity(int graceTicks) {
        long velTick = lastVelocityTick;
        return velTick >= 0L && (clientTicks.get() - velTick) <= graceTicks;
    }

    public boolean isRecentAttack(int graceTicks) {
        long atkTick = lastAttackTick;
        return atkTick >= 0L && (clientTicks.get() - atkTick) <= graceTicks;
    }

    public boolean hasPlayerInput() {
        return hasPlayerInput;
    }

    public boolean isInputForward() {
        return inputForward;
    }

    public boolean isInputBackward() {
        return inputBackward;
    }

    public boolean isInputLeft() {
        return inputLeft;
    }

    public boolean isInputRight() {
        return inputRight;
    }

    public boolean isInputSprint() {
        return inputSprint;
    }

    public boolean isSneaking() {
        return sneaking;
    }

    public void setSneaking(boolean sneaking) {
        this.sneaking = sneaking;
    }

    public boolean isSprinting() {
        return sprinting;
    }

    public void setSprinting(boolean sprinting) {
        this.sprinting = sprinting;
    }

    public boolean isGliding() {
        return gliding;
    }

    public void setGliding(boolean gliding) {
        this.gliding = gliding;
    }

    public boolean isCreativeFlying() {
        return creativeFlying;
    }

    public void setCreativeFlying(boolean creativeFlying) {
        this.creativeFlying = creativeFlying;
    }

    public boolean isCreativeMode() {
        return creativeMode;
    }

    public void setCreativeMode(boolean creativeMode) {
        this.creativeMode = creativeMode;
    }

    public boolean isSpectator() {
        return spectator;
    }

    public void setSpectator(boolean spectator) {
        this.spectator = spectator;
    }

    public void setGameMode(boolean creative, boolean spectator) {
        this.creativeMode = creative;
        this.spectator = spectator;
    }

    public boolean isInVehicle() {
        return inVehicle;
    }

    public void setInVehicle(boolean inVehicle) {
        this.inVehicle = inVehicle;
    }

    public int currentHotbarSlot() {
        return currentHotbarSlot;
    }

    public long lastSlotChangeTick() {
        return lastSlotChangeTick;
    }

    public long lastSlotChangeTimestamp() {
        return lastSlotChangeTimestamp;
    }

    private static final class PendingPlacement {
        private final int againstX;
        private final int againstY;
        private final int againstZ;
        private final int faceX;
        private final int faceY;
        private final int faceZ;
        private final float cursorX;
        private final float cursorY;
        private final float cursorZ;
        private final boolean hasCursor;
        private final double eyeHeight;
        private final long timestamp;

        private PendingPlacement(int againstX, int againstY, int againstZ,
                int faceX, int faceY, int faceZ,
                float cursorX, float cursorY, float cursorZ, boolean hasCursor,
                double eyeHeight, long timestamp) {
            this.againstX = againstX;
            this.againstY = againstY;
            this.againstZ = againstZ;
            this.faceX = faceX;
            this.faceY = faceY;
            this.faceZ = faceZ;
            this.cursorX = cursorX;
            this.cursorY = cursorY;
            this.cursorZ = cursorZ;
            this.hasCursor = hasCursor;
            this.eyeHeight = eyeHeight;
            this.timestamp = timestamp;
        }
    }
}
