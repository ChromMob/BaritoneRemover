package me.chrommob.baritoneremover.api.event;

import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.config.ConfigData;
import me.chrommob.baritoneremover.data.PlayerData;
import org.junit.Test;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class BaritoneEventsTest {
    @CheckData(name = "EventTest", identifier = "A", checkType = CheckType.TICK,
            description = "Synthetic event test check")
    private static final class DummyCheck extends Check {
        private final List<BaritoneEvent> events = new ArrayList<>();
        private final List<String> executedCommands = new ArrayList<>();
        private boolean cancelFlag;
        private boolean cancelPunish;

        private DummyCheck(PlayerData playerData, ConfigData config) {
            super(playerData, config);
        }

        @Override
        public void run() {
        }

        @Override
        protected void dispatchEvent(BaritoneEvent event) {
            events.add(event);
            if (cancelFlag && event instanceof BaritoneFlagEvent) {
                event.setCancelled(true);
            }
            if (cancelPunish && event instanceof BaritonePunishEvent) {
                event.setCancelled(true);
            }
        }

        @Override
        protected void executePunishment(String command) {
            executedCommands.add(command);
        }
    }

    private static ConfigData configData(boolean enable, boolean punish, int punishVl, String punishCommand) {
        try {
            Constructor<ConfigData> ctor = ConfigData.class.getDeclaredConstructor(
                    boolean.class, boolean.class, int.class, String.class);
            ctor.setAccessible(true);
            return ctor.newInstance(enable, punish, punishVl, punishCommand);
        } catch (Exception e) {
            throw new AssertionError("Failed to construct ConfigData for test", e);
        }
    }

    @Test
    public void flagEventExposesMetadataAndCancellationStopsFlag() {
        UUID uuid = UUID.randomUUID();
        PlayerData pd = new PlayerData("EventPlayer", uuid, null);
        DummyCheck check = new DummyCheck(pd, configData(true, true, 10, "kick %player% bot"));

        check.increaseVl(4);
        assertEquals(1, check.events.size());
        BaritoneFlagEvent flag = (BaritoneFlagEvent) check.events.get(0);
        assertEquals("EventPlayer", flag.getPlayerName());
        assertEquals(uuid, flag.getPlayerUuid());
        assertEquals("EventTest", flag.getCheckName());
        assertEquals("A", flag.getCheckIdentifier());
        assertEquals("Synthetic event test check", flag.getCheckDescription());
        assertEquals(CheckType.TICK, flag.getCheckType());
        assertEquals(0, flag.getPreviousVl());
        assertEquals(4, flag.getVlAmount());
        assertEquals(4, flag.getVl());
        assertEquals(10, flag.getPunishVl());
        assertEquals(1, flag.getTotalFlags());
        assertTrue(flag.getTimestamp() > 0L);
        assertFalse(flag.willPunish());
        assertTrue(flag.isAsynchronous());
        assertSame(BaritoneFlagEvent.getHandlerList(), flag.getHandlers());
        assertEquals(4, check.currentVl());
        assertEquals(1, check.totalFlags());
        long flagTime = check.latestFlagTime();

        check.cancelFlag = true;
        check.increaseVl(6);
        assertEquals(4, check.currentVl());
        assertEquals(1, check.totalFlags());
        assertEquals(flagTime, check.latestFlagTime());
        assertTrue(check.executedCommands.isEmpty());
        assertEquals(2, check.events.size());
    }

    @Test
    public void punishEventFiresAndCancellationStillResetsVl() {
        PlayerData pd = new PlayerData("PunishPlayer", UUID.randomUUID(), null);
        DummyCheck check = new DummyCheck(pd, configData(true, true, 5, "kick %player% baritone"));

        check.increaseVl(5);
        assertEquals(2, check.events.size());
        BaritoneFlagEvent flag = (BaritoneFlagEvent) check.events.get(0);
        BaritonePunishEvent punish = (BaritonePunishEvent) check.events.get(1);
        assertTrue(flag.willPunish());
        assertEquals("kick PunishPlayer baritone", punish.getPunishCommand());
        assertSame(BaritonePunishEvent.getHandlerList(), punish.getHandlers());
        assertEquals(1, check.executedCommands.size());
        assertEquals("kick PunishPlayer baritone", check.executedCommands.get(0));
        assertEquals(0, check.currentVl());

        check.events.clear();
        check.executedCommands.clear();
        check.cancelPunish = true;
        check.increaseVl(5);
        assertEquals(2, check.events.size());
        assertTrue(check.events.get(1) instanceof BaritonePunishEvent);
        assertTrue(check.executedCommands.isEmpty());
        assertEquals(0, check.currentVl());
    }

    @Test
    public void disabledPunishSkipsPunishEventAndResetsVl() {
        PlayerData pd = new PlayerData("SafePlayer", UUID.randomUUID(), null);
        DummyCheck check = new DummyCheck(pd, configData(true, false, 5, "kick %player%"));

        check.increaseVl(5);
        assertEquals(1, check.events.size());
        BaritoneFlagEvent flag = (BaritoneFlagEvent) check.events.get(0);
        assertFalse(flag.willPunish());
        assertTrue(check.executedCommands.isEmpty());
        assertEquals(0, check.currentVl());
    }
}
