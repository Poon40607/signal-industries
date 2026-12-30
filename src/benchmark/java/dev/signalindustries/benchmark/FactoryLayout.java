package dev.signalindustries.benchmark;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The blocks of a large flat factory, relative to its central cable. The benchmark, the unit tests
 * and the game tests all use it. It has no randomness, so every run builds the same factory.
 *
 * <p>Four arms meet only at the center, so removing that one cable leaves four networks. Each arm is
 * a trunk with ribs on both sides. Pairs of ribs are joined at their ends, which forms cable loops.
 * Devices sit between two ribs and touch both.
 *
 * <p>Knows nothing about the engine or Minecraft, because the game tests cannot share classes that
 * use the engine with the mod.
 */
public final class FactoryLayout {
    public static final int ARMS = 4;
    /** The arm of the central cable, which belongs to none. */
    public static final int CENTER = -1;

    public enum Kind { CABLE, SOURCE, RECEIVER, LOGIC }

    /** @param number counts the blocks of one kind, across all arms */
    public record Block(int x, int z, Kind kind, int number, int arm) {
    }

    private record Cell(int x, int z) {
    }

    private final List<Block> blocks = new ArrayList<>();
    private final Set<Cell> occupied = new HashSet<>();
    private final int[] numbers = new int[Kind.values().length];

    /** @throws IllegalArgumentException if the devices do not fit between the ribs */
    public FactoryLayout(int cables, int devices) {
        add(new Cell(0, 0), Kind.CABLE, CENTER);
        List<List<Cell>> arms = new ArrayList<>();
        for (int arm = 0; arm < ARMS; arm++) {
            arms.add(armCells(arm, cables));
        }
        for (int i = 0; blocks.size() < cables; i++) {
            add(arms.get(i % ARMS).get(i / ARMS), Kind.CABLE, i % ARMS);
        }
        List<List<Cell>> places = new ArrayList<>();
        for (int arm = 0; arm < ARMS; arm++) {
            places.add(devicePlaces(arm));
        }
        for (int i = 0; i < devices; i++) {
            List<Cell> free = places.get(i % ARMS);
            // Two sources, two receivers and one logic device in turn, spread evenly over the arm.
            int inArm = i / ARMS;
            Kind kind = switch (inArm % 5) {
                case 0, 1 -> Kind.SOURCE;
                case 2, 3 -> Kind.RECEIVER;
                default -> Kind.LOGIC;
            };
            add(free.get((int) ((long) inArm * free.size() * ARMS / devices)), kind, i % ARMS);
        }
    }

    /** In an order in which each cable touches an earlier one, starting next to the center. */
    public List<Block> blocks() {
        return List.copyOf(blocks);
    }

    public Block center() {
        return blocks.getFirst();
    }

    private void add(Cell cell, Kind kind, int arm) {
        if (!occupied.add(cell)) {
            throw new IllegalArgumentException("Too many devices for this number of cables");
        }
        blocks.add(new Block(cell.x, cell.z, kind, numbers[kind.ordinal()]++, arm));
    }

    /** Ribs grow longer with the distance from the center, so that the arms fill a square without touching. */
    private static List<Cell> armCells(int arm, int atLeast) {
        List<Cell> cells = new ArrayList<>();
        for (int along = 1; cells.size() < atLeast; along++) {
            cells.add(cell(arm, along, 0));
            if (along % 2 == 0) {
                for (int side = -1; side <= 1; side += 2) {
                    for (int across = 1; across <= along - 3; across++) {
                        cells.add(cell(arm, along, side * across));
                    }
                    if (along % 4 == 2 && along > 4) {
                        // Joins the end of the previous rib.
                        cells.add(cell(arm, along - 1, side * (along - 5)));
                    }
                }
            }
        }
        return cells;
    }

    /** The places that touch a rib on both sides. They do not touch each other or a trunk. */
    private List<Cell> devicePlaces(int arm) {
        List<Cell> places = new ArrayList<>();
        for (int along = 7; occupied.contains(cell(arm, along, 0)); along += 4) {
            for (int across = 2; across <= along - 4; across += 2) {
                for (int side = -1; side <= 1; side += 2) {
                    if (occupied.contains(cell(arm, along - 1, side * across))
                            && occupied.contains(cell(arm, along + 1, side * across))) {
                        places.add(cell(arm, along, side * across));
                    }
                }
            }
        }
        return places;
    }

    private static Cell cell(int arm, int along, int across) {
        return switch (arm) {
            case 0 -> new Cell(along, across);
            case 1 -> new Cell(across, along);
            case 2 -> new Cell(-along, across);
            default -> new Cell(across, -along);
        };
    }
}
