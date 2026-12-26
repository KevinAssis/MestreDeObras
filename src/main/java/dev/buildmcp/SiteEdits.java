package dev.buildmcp;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import com.hypixel.hytale.math.util.ChunkUtil;

import static dev.buildmcp.WorldBlocks.Block;
import static dev.buildmcp.WorldBlocks.Cell;

final class SiteEdits {
    private static final int RADIUS = 12;
    private static final int MAX_CONNECTED = 768;
    private static final int[][] AXES = {{1, 0}, {0, 1}};
    private static final List<Point> SIDES = List.of(new Point(1, 0, 0), new Point(-1, 0, 0),
        new Point(0, 0, 1), new Point(0, 0, -1));
    private static final List<Point> FACES = List.of(SIDES.get(0), SIDES.get(1), SIDES.get(2), SIDES.get(3),
        new Point(0, 1, 0), new Point(0, -1, 0));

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

    static Box opening(Point anchor, boolean normalX, int width, int height) {
        int offset = (width - 1) / 2;
        Point start = anchor.plus(normalX ? 0 : -offset, -(height - 1) / 2, normalX ? -offset : 0);
        return Box.sized(start, normalX ? new Point(1, height, width) : new Point(width, height, 1));
    }

    static Set<Point> groundLayer(Point ground, Predicate<Point> surface) {
        if (!surface.test(ground)) throw new IllegalArgumentException("Fique em cima de terra ou grama exposta para nivelar.");
        return flood(ground, SIDES, surface, 16, 0, 512, "A camada excede o limite. Informe uma área menor com at e size.");
    }

    static Set<Point> treeWood(Point anchor, Predicate<Point> wood) {
        return flood(anchor, FACES, wood, 12, 32, 768, "A árvore é grande demais ou está ligada a outra estrutura de madeira.");
    }

    private static Set<Point> flood(Point anchor, List<Point> directions, Predicate<Point> matches,
                                    int horizontal, int vertical, int limit, String tooLarge) {
        var seen = new HashSet<Point>();
        var queue = new ArrayDeque<Point>();
        var selected = new LinkedHashSet<Point>();
        queue.add(anchor);
        while (!queue.isEmpty()) {
            var next = queue.removeFirst();
            if (!inWorld(next) || !seen.add(next) || !matches.test(next)) continue;
            if (Math.abs(next.x() - anchor.x()) > horizontal || Math.abs(next.z() - anchor.z()) > horizontal
                || Math.abs(next.y() - anchor.y()) > vertical || selected.size() == limit) {
                throw new IllegalArgumentException(tooLarge);
            }
            selected.add(next);
            queue.addAll(neighbors(next, directions));
        }
        return selected;
    }

    static Set<Point> treeLeaves(Set<Point> wood, Function<Point, Cell> get) {
        var leaves = new LinkedHashSet<Point>();
        var seen = new HashSet<>(wood);
        var frontier = new ArrayList<>(wood);
        for (int distance = 1; distance <= 4 && !frontier.isEmpty(); distance++) {
            var next = new ArrayList<Point>();
            for (var point : frontier) {
                for (var neighbor : neighbors(point, FACES)) {
                    if (!seen.add(neighbor)) continue;
                    var type = get.apply(neighbor).block().type();
                    if (WorldBlocks.wood(type)) throw new IllegalArgumentException("A copa encosta em outra árvore. Isole a árvore primeiro.");
                    if (!WorldBlocks.leaves(type)) continue;
                    if (leaves.size() == 1024) throw new IllegalArgumentException("A copa excede 1024 blocos.");
                    leaves.add(neighbor);
                    next.add(neighbor);
                }
            }
            frontier = next;
        }
        return leaves;
    }

    private static List<Point> neighbors(Point point, List<Point> directions) {
        return directions.stream().map(d -> point.plus(d.x(), d.y(), d.z())).filter(SiteEdits::inWorld).toList();
    }

    private static boolean inWorld(Point point) { return point.y() >= 0 && point.y() < ChunkUtil.HEIGHT; }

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
