package dev.buildmcp;

import java.util.function.BiConsumer;

final class Shapes {
    static final int MAIN = 1;
    static final int ACCENT = 2;

    private Shapes() {}

    static void draw(String shape, Box box, Point start, Point end, boolean hollow, Formula formula,
                     BiConsumer<Point, Integer> write) {
        Point size = box.size();
        if (shape.equals("line")) {
            int dx = end.x() - start.x();
            int dy = end.y() - start.y();
            int dz = end.z() - start.z();
            int length = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
            for (int i = 0; i <= length; i++) {
                double t = length == 0 ? 0 : (double) i / length;
                write.accept(start.plus((int) Math.round(dx * t), (int) Math.round(dy * t),
                    (int) Math.round(dz * t)), MAIN);
            }
            return;
        }
        if (shape.equals("cabin") && (size.x() < 5 || size.y() < 5 || size.z() < 5)) {
            throw new IllegalArgumentException("cabin exige pelo menos [5,5,5].");
        }
        if (shape.equals("tower") && (size.x() < 5 || size.y() < 6 || size.z() < 5)) {
            throw new IllegalArgumentException("tower exige pelo menos [5,6,5].");
        }
        if (shape.equals("bridge") && (size.x() < 3 || size.y() < 2 || size.z() < 3)) {
            throw new IllegalArgumentException("bridge exige pelo menos [3,2,3].");
        }
        box.each(point -> {
            int x = point.x() - box.min().x();
            int y = point.y() - box.min().y();
            int z = point.z() - box.min().z();
            int material = switch (shape) {
                case "cabin" -> cabin(size, x, y, z);
                case "tower" -> tower(size, x, y, z);
                case "bridge" -> bridge(size, x, y, z);
                case "stairs" -> y <= (long) z * (size.y() - 1) / Math.max(1, size.z() - 1) ? MAIN : 0;
                default -> solid(shape, size, x, y, z, formula)
                    && (!hollow || boundary(shape, size, x, y, z, formula)) ? MAIN : 0;
            };
            if (material != 0) write.accept(point, material);
        });
    }

    private static boolean solid(String shape, Point s, int x, int y, int z, Formula formula) {
        if (x < 0 || y < 0 || z < 0 || x >= s.x() || y >= s.y() || z >= s.z()) return false;
        return switch (shape) {
            case "box", "replace", "remove", "place" -> true;
            case "walls", "remove_walls" -> edge(x, s.x()) || edge(z, s.z());
            case "sphere" -> square(x, s.x()) + square(y, s.y()) + square(z, s.z()) <= 1;
            case "cylinder" -> square(x, s.x()) + square(z, s.z()) <= 1;
            case "pyramid" -> Math.abs(2 * x - s.x() + 1) < 1 + s.x() * (1.0 - (double) y / s.y())
                && Math.abs(2 * z - s.z() + 1) < 1 + s.z() * (1.0 - (double) y / s.y());
            case "formula", "carve", "heightmap" -> {
                double value = formula.eval(x, y, z);
                if (!Double.isFinite(value)) throw new IllegalArgumentException("Fórmula indefinida em [" + x + "," + y + "," + z + "].");
                yield shape.equals("heightmap") ? y <= Math.floor(value) : value <= 0;
            }
            default -> throw new IllegalArgumentException("Operação desconhecida: " + shape);
        };
    }

    private static boolean boundary(String shape, Point size, int x, int y, int z, Formula formula) {
        return !solid(shape, size, x - 1, y, z, formula) || !solid(shape, size, x + 1, y, z, formula)
            || !solid(shape, size, x, y - 1, z, formula) || !solid(shape, size, x, y + 1, z, formula)
            || !solid(shape, size, x, y, z - 1, formula) || !solid(shape, size, x, y, z + 1, formula);
    }

    private static double square(int v, int size) {
        double radius = (2.0 * v - size + 1) / size;
        return radius * radius;
    }

    private static boolean edge(int position, int size) {
        return position == 0 || position == size - 1;
    }

    private static int cabin(Point s, int x, int y, int z) {
        int roof = Math.min((s.x() + 1) / 2, s.y() - 3);
        int wallTop = s.y() - roof - 1;
        if (y == 0) return ACCENT;
        if (y > wallTop) {
            int offset = y - wallTop - 1;
            int slope = Math.min(x, s.x() - 1 - x);
            if (offset == Math.min(slope, roof - 1)) return ACCENT;
            return edge(z, s.z()) && offset < slope ? MAIN : 0;
        }
        if (z == 0 && x == s.x() / 2 && y <= 2) return 0;
        if (edge(x, s.x()) && z == s.z() / 2 && y == 2) return 0;
        return edge(x, s.x()) || edge(z, s.z()) ? MAIN : 0;
    }

    private static int tower(Point s, int x, int y, int z) {
        boolean rim = edge(x, s.x()) || edge(z, s.z());
        if (y == 0 || y == s.y() - 2) return ACCENT;
        if (y == s.y() - 1) return rim && (x + z) % 2 == 0 ? ACCENT : 0;
        if (z == 0 && x == s.x() / 2 && y <= 2) return 0;
        if (rim && (x == s.x() / 2 || z == s.z() / 2) && y > 2 && y % 4 == 0) return 0;
        return rim ? MAIN : 0;
    }

    private static int bridge(Point s, int x, int y, int z) {
        int deck = s.y() - 2;
        if (y == deck) return MAIN;
        if (y > deck) return edge(x, s.x()) ? ACCENT : 0;
        boolean support = z == 0 || z == s.z() - 1 || z % 8 == 0;
        return support && (x == 1 || x == s.x() - 2) ? ACCENT : 0;
    }
}
