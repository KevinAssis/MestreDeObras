package dev.buildmcp;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.Function;

import static dev.buildmcp.WorldBlocks.Block;
import static dev.buildmcp.WorldBlocks.Cell;

final class SiteEdits {
    private static final int RADIUS = 12;
    private static final int MAX_CONNECTED = 768;
    private static final int[][] AXES = {{1, 0}, {0, 1}};

    private SiteEdits() {}

    static List<Point> roof(Point anchor, Function<Point, Cell> get) {
        Block start = get.apply(anchor).block();
        if (!WorldBlocks.roof(start.type())) {
            throw new IllegalArgumentException("Mire num bloco de telhado do Hytale ou selecione a região do telhado.");
        }
        return connected(anchor, get, block -> WorldBlocks.roof(block.type()), true, false);
    }

    static List<Point> wall(Point anchor, Function<Point, Cell> get, boolean normalX) {
        Block start = get.apply(anchor).block();
        if (start.id() == 0 || WorldBlocks.roof(start.type())) {
            throw new IllegalArgumentException("Mire num bloco da parede a remover.");
        }
        return connected(anchor, get, block -> block.id() == start.id(), false, normalX);
    }

    private static List<Point> connected(Point start, Function<Point, Cell> get,
                                         java.util.function.Predicate<Block> matches,
                                         boolean roof, boolean normalX) {
        var visited = new HashSet<Point>();
        var result = new ArrayList<Point>();
        var queue = new ArrayDeque<Point>();
        queue.add(start);
        while (!queue.isEmpty()) {
            Point point = queue.removeFirst();
            if (!visited.add(point)) continue;
            if (point.y() < 0 || point.y() >= com.hypixel.hytale.math.util.ChunkUtil.HEIGHT) continue;
            if (!matches.test(get.apply(point).block())) continue;
            if (Math.abs(point.x() - start.x()) > RADIUS || Math.abs(point.y() - start.y()) > RADIUS
                || Math.abs(point.z() - start.z()) > RADIUS || result.size() == MAX_CONNECTED) {
                throw new IllegalArgumentException("A área conectada excede o limite. Selecione a área exata.");
            }
            result.add(point);
            if (!roof) {
                queue.add(point.plus(0, 1, 0));
                queue.add(point.plus(0, -1, 0));
            }
            for (int[] direction : AXES) {
                if (!roof && (normalX ? direction[0] != 0 : direction[1] != 0)) continue;
                for (int sign : new int[]{-1, 1}) {
                    int x = direction[0] * sign;
                    int z = direction[1] * sign;
                    queue.add(point.plus(x, 0, z));
                    if (roof) {
                        queue.add(point.plus(x, 1, z));
                        queue.add(point.plus(x, -1, z));
                    }
                }
            }
        }
        return result;
    }

    static Integer correctedRotation(Point point, Block current, Function<Point, Cell> get) {
        Integer inferred = null;
        for (int[] axis : AXES) {
            Block left = get.apply(point.plus(-axis[0], 0, -axis[1])).block();
            Block right = get.apply(point.plus(axis[0], 0, axis[1])).block();
            if (left.id() != current.id() || right.id() != current.id() || left.rotation() != right.rotation()) continue;
            if (inferred != null && inferred != left.rotation()) return null;
            inferred = left.rotation();
        }
        return inferred;
    }

    static Box bounds(java.util.Collection<Point> points) {
        Point min = points.iterator().next();
        Point max = min;
        for (Point point : points) {
            min = new Point(Math.min(min.x(), point.x()), Math.min(min.y(), point.y()), Math.min(min.z(), point.z()));
            max = new Point(Math.max(max.x(), point.x()), Math.max(max.y(), point.y()), Math.max(max.z(), point.z()));
        }
        return new Box(min, max);
    }
}
