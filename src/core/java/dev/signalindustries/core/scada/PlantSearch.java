package dev.signalindustries.core.scada;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.LongConsumer;

/**
 * Finds all devices that are connected with a block, however far away and through other devices. The
 * nearest ones come first, measured along the connections.
 *
 * <p>{@link #run} limits the work per call, so the caller can spread a large search over time. The plant
 * may change in between. The result can then contain some blocks from before the change and some from
 * after it, so the caller has to search again.
 */
public final class PlantSearch {
    /** The blocks to search. They are identified by numbers, such as packed positions. */
    public interface Plant {
        /** Reports every block that is connected with this one. Reports nothing if the block is gone. */
        void neighbours(long block, LongConsumer result);

        /** Whether the search should list this block. Cables are not devices. */
        boolean isDevice(long block);

        /** False if nobody can know what is at this place. The search cannot continue behind it. */
        boolean isLoaded(long block);
    }

    private final Plant plant;
    private final int maxDevices;
    private final Set<Long> seen = new HashSet<>();
    private final Deque<Long> frontier = new ArrayDeque<>();
    private final List<Long> devices = new ArrayList<>();
    private boolean incomplete;
    private boolean reachesUnloaded;

    public PlantSearch(Plant plant, long start, int maxDevices) {
        this.plant = plant;
        this.maxDevices = maxDevices;
        found(start);
    }

    private void found(long block) {
        if (seen.add(block)) {
            frontier.add(block);
        }
    }

    /**
     * Continues the search.
     *
     * @return how many blocks were visited, at most {@code maxBlocks}
     */
    public int run(int maxBlocks) {
        int visited = 0;
        while (visited < maxBlocks && !frontier.isEmpty()) {
            long block = frontier.remove();
            visited++;
            if (!plant.isLoaded(block)) {
                reachesUnloaded = true;
                continue;
            }
            if (plant.isDevice(block)) {
                if (devices.size() == maxDevices) {
                    cancel();
                    break;
                }
                devices.add(block);
            }
            plant.neighbours(block, this::found);
        }
        return visited;
    }

    /** The search is done and stays incomplete. */
    public void cancel() {
        incomplete = true;
        frontier.clear();
    }

    public boolean isDone() {
        return frontier.isEmpty();
    }

    /** The devices found so far. */
    public List<Long> devices() {
        return Collections.unmodifiableList(devices);
    }

    /** Whether there can be more devices, for example because of the limit. */
    public boolean isIncomplete() {
        return incomplete;
    }

    /** Whether the plant goes on where nothing is loaded. More devices can be connected through that place. */
    public boolean reachesUnloaded() {
        return reachesUnloaded;
    }
}
