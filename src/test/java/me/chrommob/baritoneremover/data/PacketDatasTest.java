package me.chrommob.baritoneremover.data;

import com.github.retrooper.packetevents.util.Vector3d;
import me.chrommob.baritoneremover.checks.inter.CheckType;
import me.chrommob.baritoneremover.data.types.PacketData;
import me.chrommob.baritoneremover.data.types.PositionData;
import me.chrommob.baritoneremover.data.types.RotationData;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class PacketDatasTest {
    @Test
    public void ringBufferEvictsOldestWhilePreservingMonotonicIndices() {
        AtomicLong clock = new AtomicLong(1000L);
        PacketDatas packets = new PacketDatas(clock::get, 5);

        assertEquals(5, packets.capacity());
        assertEquals(-1, packets.oldestIndex());
        assertNull(packets.getLatest());

        for (int i = 0; i < 12; i++) {
            clock.set(1000L + i * 50L);
            CheckType type = (i % 3 == 0) ? CheckType.ROTATION : CheckType.POSITION;
            packets.add(type,
                    type == CheckType.POSITION ? new PositionData(new Vector3d(i, 64.0, 0.0)) : null,
                    type == CheckType.ROTATION ? new RotationData(10.0f, i * 5.0f) : null,
                    false, false, false, null, i, true, 0, false);
        }

        assertEquals(5, packets.size());
        assertEquals(12L, packets.totalAdded());
        assertEquals(7, packets.oldestIndex());
        for (int i = 0; i < 7; i++) {
            assertNull("Evicted index " + i + " should return null", packets.get(i));
        }
        for (int i = 7; i < 12; i++) {
            PacketData p = packets.get(i);
            assertNotNull(p);
            assertEquals(i, p.index());
            assertEquals(1000L + i * 50L, p.timeStamp());
            assertEquals((long) i, p.tick());
        }
        assertNull(packets.get(12));

        PacketData latest = packets.getLatest();
        assertNotNull(latest);
        assertEquals(11, latest.index());
        assertEquals(CheckType.POSITION, latest.checkType());

        PacketData latestRot = packets.getLatest(CheckType.ROTATION);
        assertNotNull(latestRot);
        assertEquals(9, latestRot.index());

        PacketData prevRot = packets.getPrevious(latest, CheckType.ROTATION);
        assertNotNull(prevRot);
        assertEquals(9, prevRot.index());
        assertNull(packets.getPrevious(prevRot, CheckType.ROTATION)); // index 6 was evicted

        assertEquals(1, packets.size(CheckType.ROTATION));
        assertEquals(4, packets.size(CheckType.POSITION));
    }

    @Test
    public void slidingWindowQueriesAndClearWorkCorrectly() {
        AtomicLong clock = new AtomicLong(5000L);
        PacketDatas packets = new PacketDatas(clock::get, 10);
        for (int i = 0; i < 8; i++) {
            clock.set(5000L + i * 100L);
            packets.add(i % 2 == 0 ? CheckType.FLYING : CheckType.TICK,
                    i % 2 == 0 ? new PositionData(new Vector3d(i, 64.0, 0.0)) : null,
                    i % 2 == 0 ? new RotationData(0.0f, i) : null,
                    false, false, false, null, 10L + i, true, 1, false);
        }

        assertTrue(packets.getRecent(0).isEmpty());
        List<PacketData> recent3 = packets.getRecent(3);
        assertEquals(3, recent3.size());
        assertEquals(5, recent3.get(0).index());
        assertEquals(7, recent3.get(2).index());

        assertEquals(4, packets.getAllType(CheckType.FLYING).size());
        assertEquals(8, packets.getAllType(CheckType.FLYING, CheckType.TICK).size());
        assertEquals(3, packets.getSinceTimestamp(5500L).size());
        assertEquals(4, packets.getSinceTick(14L).size());

        packets.clear();
        assertEquals(0, packets.size());
        assertEquals(-1, packets.oldestIndex());
        assertNull(packets.getLatest());
        assertEquals(8L, packets.totalAdded());
    }

    @Test
    public void concurrentReadsAndWritesDoNotThrowOrCorruptOrder() throws Exception {
        final PacketDatas packets = new PacketDatas(System::currentTimeMillis, 128);
        final AtomicBoolean running = new AtomicBoolean(true);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<Void>> futures = new ArrayList<>();
            futures.add(pool.submit(new Callable<Void>() {
                @Override
                public Void call() {
                    for (int i = 0; i < 4000; i++) {
                        packets.add(CheckType.FLYING,
                                new PositionData(new Vector3d(i * 0.1, 64.0, 0.0)),
                                new RotationData(0.0f, i % 360),
                                false, false, false, null, i, true, 0, false);
                    }
                    running.set(false);
                    return null;
                }
            }));

            for (int r = 0; r < 3; r++) {
                futures.add(pool.submit(new Callable<Void>() {
                    @Override
                    public Void call() {
                        while (running.get()) {
                            List<PacketData> snap = packets.getRecent(32);
                            int prevIdx = -1;
                            for (int i = 0; i < snap.size(); i++) {
                                PacketData p = snap.get(i);
                                assertNotNull(p);
                                assertTrue(p.index() > prevIdx);
                                prevIdx = p.index();
                            }
                            PacketData latest = packets.getLatest();
                            if (latest != null) {
                                packets.getPrevious(latest, CheckType.FLYING);
                                packets.get(latest.index());
                            }
                        }
                        return null;
                    }
                }));
            }

            for (Future<Void> f : futures) {
                f.get();
            }
            assertEquals(128, packets.size());
            assertEquals(4000L, packets.totalAdded());
            assertEquals(4000 - 128, packets.oldestIndex());
        } finally {
            pool.shutdownNow();
        }
    }
}
