package dev.signalindustries.core.scada;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.LongConsumer;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

class PlantSearchTest {
    private final TestPlant plant = new TestPlant();

    /** Blocks from 100 up are devices, the others are cables. */
    private static final class TestPlant implements PlantSearch.Plant {
        final Map<Long, Set<Long>> connections = new HashMap<>();
        final Set<Long> unloaded = new HashSet<>();

        void line(long... blocks) {
            for (int i = 1; i < blocks.length; i++) {
                connections.computeIfAbsent(blocks[i - 1], key -> new LinkedHashSet<>()).add(blocks[i]);
                connections.computeIfAbsent(blocks[i], key -> new LinkedHashSet<>()).add(blocks[i - 1]);
            }
        }

        void remove(long block) {
            connections.remove(block).forEach(other -> connections.get(other).remove(block));
        }

        @Override
        public void neighbours(long block, LongConsumer result) {
            connections.getOrDefault(block, Set.of()).forEach(result::accept);
        }

        @Override
        public boolean isDevice(long block) {
            return block >= 100 && connections.containsKey(block);
        }

        @Override
        public boolean isLoaded(long block) {
            return !unloaded.contains(block);
        }
    }

    private static List<Long> devices(PlantSearch search) {
        search.run(Integer.MAX_VALUE);
        assertTrue(search.isDone());
        return search.devices();
    }

    @Test
    void findsDevicesBehindOtherDevices() {
        plant.line(0, 1, 100, 2, 101);
        plant.line(100, 3, 102);
        assertEquals(List.of(100L, 101L, 102L), devices(new PlantSearch(plant, 0, 10)));
    }

    @Test
    void nearDevicesComeFirst() {
        plant.line(0, 1, 2, 3, 100);
        plant.line(0, 4, 101);
        plant.line(4, 5, 102);
        assertEquals(List.of(101L, 102L, 100L), devices(new PlantSearch(plant, 0, 10)));
    }

    @Test
    void visitsEachBlockOnceInALoop() {
        plant.line(0, 1, 100, 2, 101, 3, 0);
        PlantSearch search = new PlantSearch(plant, 0, 10);
        assertEquals(6, search.run(1000));
        assertEquals(List.of(100L, 101L), search.devices());
    }

    @Test
    void ignoresWhatIsNotConnected() {
        plant.line(0, 1, 100);
        plant.line(2, 101);
        assertEquals(List.of(100L), devices(new PlantSearch(plant, 0, 10)));
        assertEquals(List.of(), devices(new PlantSearch(plant, 7, 10)));
    }

    @Test
    void doesNotExceedTheWorkLimit() {
        plant.line(LongStream.range(0, 50).toArray());
        plant.line(49, 100);
        PlantSearch search = new PlantSearch(plant, 0, 10);
        for (int i = 0; i < 5; i++) {
            assertFalse(search.isDone());
            assertEquals(10, search.run(10));
        }
        assertEquals(List.of(), search.devices());
        assertEquals(1, search.run(10));
        assertTrue(search.isDone());
        assertEquals(List.of(100L), search.devices());
        assertEquals(0, search.run(10));
    }

    @Test
    void stopsAtTheHighestNumberOfDevices() {
        plant.line(0, 100, 101, 102, 1, 2, 3);
        PlantSearch exact = new PlantSearch(plant, 0, 3);
        assertEquals(List.of(100L, 101L, 102L), devices(exact));
        assertFalse(exact.isIncomplete());

        PlantSearch tooMany = new PlantSearch(plant, 0, 2);
        assertEquals(List.of(100L, 101L), devices(tooMany));
        assertTrue(tooMany.isIncomplete());

        // The rest of a large plant costs nothing more.
        plant.line(0, 4, 5, 6);
        PlantSearch stopped = new PlantSearch(plant, 0, 0);
        stopped.run(100);
        assertTrue(stopped.isDone());
    }

    @Test
    void reportsThatThePlantGoesOnWhereNothingIsLoaded() {
        plant.line(0, 1, 100, 2, 101);
        PlantSearch complete = new PlantSearch(plant, 0, 10);
        assertEquals(List.of(100L, 101L), devices(complete));
        assertFalse(complete.reachesUnloaded());

        plant.unloaded.add(2L);
        PlantSearch search = new PlantSearch(plant, 0, 10);
        assertEquals(List.of(100L), devices(search));
        assertTrue(search.reachesUnloaded());
        assertFalse(search.isIncomplete());

        // What is not connected does not matter.
        plant.line(50, 51);
        plant.unloaded.add(51L);
        assertFalse(new PlantSearch(plant, 7, 10).reachesUnloaded());
    }

    @Test
    void noticesThatABlockIsUnloadedDuringTheSearch() {
        plant.line(0, 1, 2, 100);
        PlantSearch search = new PlantSearch(plant, 0, 10);
        search.run(2);
        plant.unloaded.add(2L);
        assertEquals(List.of(), devices(search));
        assertTrue(search.reachesUnloaded());
    }

    @Test
    void survivesChangesDuringTheSearch() {
        plant.line(0, 1, 2, 100, 3, 101);
        PlantSearch search = new PlantSearch(plant, 0, 10);
        search.run(3);
        plant.remove(100);
        assertEquals(List.of(), devices(search));
    }

    @Test
    void findsTheSameAsARepeatedSpreadOverAllConnections() {
        Random random = new Random(7);
        for (int round = 0; round < 200; round++) {
            TestPlant plant = new TestPlant();
            for (int i = 0; i < 120; i++) {
                plant.line(80 + random.nextInt(60), 80 + random.nextInt(60));
            }
            Set<Long> reached = new HashSet<>(Set.of(80L));
            for (int size = 0; size < reached.size();) {
                size = reached.size();
                reached.addAll(reached.stream()
                    .flatMap(block -> plant.connections.getOrDefault(block, Set.of()).stream()).toList());
            }
            PlantSearch search = new PlantSearch(plant, 80, 1000);
            while (!search.isDone()) {
                search.run(1 + random.nextInt(5));
            }
            assertEquals(reached.stream().filter(plant::isDevice).collect(Collectors.toSet()),
                new HashSet<>(search.devices()));
        }
    }
}
