package me.chrommob.baritoneremover.checks.inter;

import me.chrommob.baritoneremover.checks.impl.general.CombinedA;
import me.chrommob.baritoneremover.checks.impl.interaction.AutoToolA;
import me.chrommob.baritoneremover.checks.impl.interaction.PlacementCursorA;
import me.chrommob.baritoneremover.checks.impl.movement.AutoWalkA;
import me.chrommob.baritoneremover.checks.impl.movement.GridPathA;
import me.chrommob.baritoneremover.checks.impl.movement.RepeatedB;
import me.chrommob.baritoneremover.checks.impl.movement.RepeatedD;
import me.chrommob.baritoneremover.checks.impl.rotation.Cinematic;
import me.chrommob.baritoneremover.checks.impl.rotation.FreeLookSnapA;
import me.chrommob.baritoneremover.checks.impl.rotation.PitchNudgeA;
import me.chrommob.baritoneremover.checks.impl.rotation.RepeatedA;
import me.chrommob.baritoneremover.checks.impl.rotation.RepeatedC;
import me.chrommob.baritoneremover.checks.impl.rotation.RotationSnapA;
import me.chrommob.baritoneremover.checks.impl.rotation.SmoothLookA;
import me.chrommob.baritoneremover.checks.impl.rotation.TargetLockA;
import me.chrommob.baritoneremover.checks.impl.rotation.TargetLockB;
import me.chrommob.baritoneremover.checks.impl.rotation.TargetLockC;
import me.chrommob.baritoneremover.checks.impl.rotation.TargetLockD;
import me.chrommob.baritoneremover.checks.impl.rotation.TimeBetweenA;
import me.chrommob.baritoneremover.checks.impl.rotation.TimeBetweenB;
import me.chrommob.baritoneremover.checks.impl.rotation.YawJitterA;
import me.chrommob.baritoneremover.data.PlayerData;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ChecksTest {
    @Test
    public void preciseMiningChecksAreRegistered() {
        Checks checks = new Checks(null);
        assertTrue(checks.getChecks().contains(TargetLockA.class));
        assertTrue(checks.getChecks().contains(TargetLockD.class));
    }

    @Test
    public void allTwentyOneChecksAreRegisteredWithValidMetadataAndDefaults() {
        Checks checks = new Checks(null);
        List<Class<? extends Check>> expected = Arrays.<Class<? extends Check>>asList(
                AutoWalkA.class,
                RepeatedB.class,
                RepeatedD.class,
                GridPathA.class,
                Cinematic.class,
                RepeatedA.class,
                RepeatedC.class,
                TimeBetweenA.class,
                TimeBetweenB.class,
                TargetLockA.class,
                TargetLockB.class,
                TargetLockC.class,
                TargetLockD.class,
                YawJitterA.class,
                PitchNudgeA.class,
                RotationSnapA.class,
                FreeLookSnapA.class,
                SmoothLookA.class,
                PlacementCursorA.class,
                AutoToolA.class,
                CombinedA.class
        );

        Set<Class<? extends Check>> registered = checks.getChecks();
        assertEquals(21, registered.size());
        for (Class<? extends Check> cls : expected) {
            assertTrue("Missing check " + cls.getName(), registered.contains(cls));
        }

        PlayerData playerData = new PlayerData("CheckInitBot", checks);
        assertFalse(playerData.isCinematic());
        assertEquals(21, playerData.checks().size());

        Set<String> visibleKeys = new HashSet<>();
        int hiddenCount = 0;
        for (Check check : playerData.checks()) {
            CheckData data = check.getClass().getAnnotation(CheckData.class);
            assertNotNull("Missing @CheckData on " + check.getClass().getName(), data);
            assertFalse(data.name().isEmpty());
            assertFalse(data.identifier().isEmpty());
            assertTrue(check.isEnabled());
            assertTrue(check.checkType() != CheckType.NONE);
            assertEquals(0, check.currentVl());
            assertEquals(0, check.totalFlags());
            assertEquals(0L, check.latestFlagTime());
            if (check instanceof Cinematic) {
                hiddenCount++;
                assertTrue(data.hidden());
                assertTrue(check.isHidden());
                assertEquals(CheckType.TICK, check.checkType());
            } else {
                assertFalse(data.hidden());
                assertFalse(check.isHidden());
                assertTrue("Duplicate config key for " + data.name() + data.identifier(),
                        visibleKeys.add(data.name() + data.identifier()));
            }
        }
        assertEquals(1, hiddenCount);
        assertEquals(20, visibleKeys.size());
    }
}
