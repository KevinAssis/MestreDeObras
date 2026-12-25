package dev.buildmcp;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

final class Excavation {
    private Excavation() {}

    record Sample(double x, double y, double z) {}

    static Set<Point> tunnel(List<Point> controls, int width, int height, boolean rounded) {
        var cells = new LinkedHashSet<Point>();
        for (int i = 0; i < controls.size() - 1; i++) {
            Point a = controls.get(Math.max(0, i - 1));
            Point b = controls.get(i);
            Point c = controls.get(i + 1);
            Point d = controls.get(Math.min(controls.size() - 1, i + 2));
            int steps = 4 * Math.max(Math.abs(c.x() - b.x()) + Math.abs(c.z() - b.z()), Math.abs(c.y() - b.y()));
            if (steps == 0) throw new IllegalArgumentException("Pontos consecutivos do túnel precisam ser distintos.");
            for (int j = 0; j <= steps; j++) {
                double t = (double) j / steps;
                var sample = new Sample(
                    curve(a.x(), b.x(), c.x(), d.x(), t),
                    curve(a.y(), b.y(), c.y(), d.y(), t),
                    curve(a.z(), b.z(), c.z(), d.z(), t));
                section(cells, sample, controls, i, width, height, rounded);
            }
        }
        return cells;
    }

    private static double curve(int a, int b, int c, int d, double t) {
        return b + .5 * t * ((c - (double) a) + t * ((2.0 * a - 5.0 * b + 4.0 * c - d)
            + t * (3.0 * (b - (double) c) + d - (double) a)));
    }

    private static void section(Set<Point> cells, Sample sample, List<Point> points, int segment,
                                int width, int height, boolean rounded) {
        double radius = width / 2.0;
        int floor = (int) Math.round(sample.y());
        Point start = points.getFirst();
        Point end = points.getLast();
        Point second = points.get(1);
        Point previous = points.get(points.size() - 2);
        for (int z = (int) Math.ceil(sample.z() - radius); z <= Math.floor(sample.z() + radius); z++) {
            for (int x = (int) Math.ceil(sample.x() - radius); x <= Math.floor(sample.x() + radius); x++) {
                double dx = x - sample.x();
                double dz = z - sample.z();
                double radial = (dx * dx + dz * dz) / (radius * radius);
                if (radial > 1
                    || (segment == 0 && (x - start.x()) * (second.x() - start.x()) + (z - start.z()) * (second.z() - start.z()) < 0)
                    || (segment == points.size() - 2 && (x - end.x()) * (end.x() - previous.x())
                        + (z - end.z()) * (end.z() - previous.z()) > 0)) continue;
                int wall = (height + 1) / 2;
                int roof = rounded ? wall + (int) Math.round((height - wall) * Math.sqrt(1 - radial)) : height;
                for (int y = 0; y < roof; y++) {
                    cells.add(new Point(x, floor + y, z));
                    if (cells.size() > Box.MAX_SCAN) throw new IllegalArgumentException("Túnel grande demais. Divida o trajeto.");
                }
            }
        }
    }

    static Set<Point> cave(Box area, int rooms, int cover) {
        Point size = area.size();
        boolean alongX = size.x() >= size.z();
        int length = alongX ? size.x() : size.z();
        int width = alongX ? size.z() : size.x();
        int usableHeight = size.y() - cover;
        if (length < Math.max(7, rooms * 4 + 2) || width < 5 || usableHeight < 5) {
            throw new IllegalArgumentException("A região da caverna é pequena para o número de câmaras e a cobertura.");
        }
        double middleY = (usableHeight - 1) / 2.0;
        double middleWidth = (width - 1) / 2.0;
        double stride = (length - 2.0) / rooms;
        double first = .5 + stride / 2;
        double last = first + (rooms - 1) * stride;
        var cells = new LinkedHashSet<Point>();
        for (int along = 1; along < length - 1; along++) {
            int room = Math.clamp((int) Math.round((along - first) / stride), 0, rooms - 1);
            for (int y = 1; y < usableHeight - 1; y++) {
                for (int cross = 1; cross < width - 1; cross++) {
                    double local = (along - first - room * stride) / (.48 * stride);
                    double h = (y - middleY) / (middleY - .25);
                    double offset = (room % 2 == 0 ? -.15 : .15) * (middleWidth - 1);
                    double side = (cross - middleWidth - offset) / (.78 * middleWidth);
                    boolean corridor = along >= Math.floor(first) && along <= Math.ceil(last)
                        && Math.abs(y - middleY) <= 1 && Math.abs(cross - middleWidth) <= 1;
                    if (corridor || local * local + h * h + side * side <= 1) {
                        cells.add(area.min().plus(alongX ? along : cross, y, alongX ? cross : along));
                    }
                }
            }
        }
        return cells;
    }
}
