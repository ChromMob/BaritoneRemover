package me.chrommob.baritoneremover.checks.inter;

import me.chrommob.baritoneremover.data.PlayerData;
import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ChecksTest {
    @Test
    public void registeredChecksHaveValidMetadataAndUniqueConfigKeys() {
        Checks checks = new Checks(null);
        Set<Class<? extends Check>> registered = checks.getChecks();
        assertFalse(registered.isEmpty());

        PlayerData playerData = new PlayerData("CheckInit", checks);
        assertEquals(registered.size(), playerData.checks().size());

        Set<String> visibleKeys = new HashSet<>();
        for (Check check : playerData.checks()) {
            CheckData data = check.getClass().getAnnotation(CheckData.class);
            assertNotNull("Missing @CheckData on " + check.getClass().getName(), data);
            assertFalse(data.name().isEmpty());
            assertFalse(data.identifier().isEmpty());
            assertTrue(check.checkType() != CheckType.NONE);
            assertTrue(check.isEnabled());
            assertEquals(data.hidden(), check.isHidden());
            if (!check.isHidden()) {
                assertTrue("Duplicate config key for " + data.name() + data.identifier(),
                        visibleKeys.add(data.name() + data.identifier()));
            }
        }
    }
}
