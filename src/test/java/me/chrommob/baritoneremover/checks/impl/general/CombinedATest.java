package me.chrommob.baritoneremover.checks.impl.general;

import me.chrommob.baritoneremover.checks.CheckTestSupport;
import me.chrommob.baritoneremover.checks.impl.movement.AutoWalkA;
import me.chrommob.baritoneremover.checks.impl.rotation.YawJitterA;
import me.chrommob.baritoneremover.data.PlayerData;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;

public class CombinedATest {
    @Test
    public void requiresMultipleStrongFamiliesAndEnforcesCooldown() {
        AtomicLong clock = new AtomicLong(1_000L);
        PlayerData pd = CheckTestSupport.newPlayer(clock);
        CombinedA combined = CheckTestSupport.getCheck(pd, CombinedA.class);
        YawJitterA rot = CheckTestSupport.getCheck(pd, YawJitterA.class);
        AutoWalkA move = CheckTestSupport.getCheck(pd, AutoWalkA.class);

        rot.increaseVl(20);
        pd.onFlyingTick(true);
        pd.recordTick();
        assertEquals("Single family VL must not trigger CombinedA", 0, combined.totalFlags());

        rot.resetState();
        rot.increaseVl(5);
        move.increaseVl(5);
        pd.onFlyingTick(true);
        pd.recordTick();
        assertEquals("Low-VL pair must not trigger CombinedA", 0, combined.totalFlags());

        rot.resetState();
        move.resetState();
        rot.increaseVl(10);
        move.increaseVl(10);
        pd.onFlyingTick(true);
        pd.recordTick();
        assertEquals("Two strong families must trigger CombinedA once", 1, combined.totalFlags());

        for (int i = 0; i < 20; i++) {
            pd.onFlyingTick(true);
            pd.recordTick();
        }
        assertEquals("Immediate follow-up ticks within cooldown must not flood CombinedA",
                1, combined.totalFlags());
    }
}
