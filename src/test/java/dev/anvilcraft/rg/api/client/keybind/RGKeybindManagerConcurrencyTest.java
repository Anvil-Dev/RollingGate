package dev.anvilcraft.rg.api.client.keybind;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RGKeybindManagerConcurrencyTest {
    private static final String TEST_PREFIX = "rg_concurrency_test:";
    private final List<String> registeredIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        RGKeybindManager manager = RGKeybindManager.getInstance();
        for (String id : this.registeredIds) {
            manager.unregister(id);
        }
        this.registeredIds.clear();
    }

    @Test
    void concurrentRegisterAndSnapshotNeverProducesNullOrCorruptEntries() throws Exception {
        RGKeybindManager manager = RGKeybindManager.getInstance();
        int threads = 16;
        int keysPerThread = 200;
        CountDownLatch startGate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<?>> futures = new ArrayList<>(threads);

        for (int t = 0; t < threads; t++) {
            final int tid = t;
            String ns = "ns_" + tid;
            for (int i = 0; i < keysPerThread; i++) {
                this.registeredIds.add(TEST_PREFIX + ns + "_" + i);
            }
            futures.add(pool.submit(() -> {
                startGate.await();
                for (int i = 0; i < keysPerThread; i++) {
                    String id = TEST_PREFIX + ns + "_" + i;
                    ChordKeybind kb = ChordKeybind.builder(id)
                        .namespace(ns)
                        .displayName(Component.literal(id))
                        .defaultKeys(65 + (i % 26))
                        .context(KeyContext.INGAME)
                        .triggerMode(TriggerMode.PRESS)
                        .build();
                    manager.register(kb);
                    if (i % 20 == 0) {
                        for (ChordKeybind item : manager.getAllKeybinds()) {
                            assertNotNull(item, "Snapshot must never contain null keybind");
                            assertNotNull(item.getKeys());
                        }
                        assertNotNull(manager.getNamespaces());
                        assertNotNull(manager.getKeybindsByNamespace(ns));
                    }
                }
                return null;
            }));
        }

        startGate.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdownNow();
        assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));

        Collection<ChordKeybind> snapshot = manager.getAllKeybinds();
        long found = snapshot.stream().filter(kb -> kb.getId().startsWith(TEST_PREFIX)).count();
        assertEquals(threads * keysPerThread, found);
        for (ChordKeybind kb : snapshot) {
            assertNotNull(kb);
            assertNotNull(kb.getKeys());
        }
    }
}
