package dev.buildmcp;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

final class Railway {
    private Railway() {}

    static List<Point> path(List<Point> controls, int gradeRun) {
        var path = new ArrayList<Point>();
        path.add(controls.getFirst());
        var columns = new HashSet<Point>();
        columns.add(new Point(path.getFirst().x(), 0, path.getFirst().z()));
        int lastSlope = -gradeRun;
        for (int part = 1; part < controls.size(); part++) {
            Point from = controls.get(part - 1);
            Point to = controls.get(part);
            int rise = to.y() - from.y();
            var flat = horizontal(from, to, rise == 0 ? 1 : Math.clamp(gradeRun, 3, 6));
            int sign = Integer.signum(rise);
            int steps = flat.size() - 1;
            var slopes = new HashSet<Integer>();
            if (steps == 0) throw new IllegalArgumentException("Cada trecho do trilho precisa avançar em X ou Z.");
            for (int i = 0; sign != 0 && i < steps && slopes.size() < Math.abs(rise); i++) {
                int low = sign > 0 ? i : i + 1;
                if (low < 1 || low >= steps || !straight(flat, low) || path.size() + i - lastSlope < gradeRun) continue;
                // Leave level cells at waypoints and spread rises through the segment.
                int due = (int) Math.round((slopes.size() + 1.0) * steps / (Math.abs(rise) + 1.0));
                int latest = steps - 2 - (Math.abs(rise) - slopes.size() - 1) * gradeRun;
                if (i < Math.min(due, latest)) continue;
                slopes.add(i);
                lastSlope = path.size() + i;
            }
            if (slopes.size() != Math.abs(rise)) {
                throw new IllegalArgumentException("Não há trechos retos suficientes para a inclinação. Alongue a rota ou ajuste via e grade_run.");
            }
            int y = from.y();
            for (int i = 0; i < steps; i++) {
                if (slopes.contains(i)) y += sign;
                Point next = flat.get(i + 1);
                if (!columns.add(new Point(next.x(), 0, next.z()))) {
                    throw new IllegalArgumentException("A rota cruza a própria linha. Separe-a em trechos.");
                }
                path.add(new Point(next.x(), y, next.z()));
            }
        }
        return path;
    }

    private static List<Point> horizontal(Point from, Point to, int stride) {
        int dx = Math.abs(to.x() - from.x());
        int dz = Math.abs(to.z() - from.z());
        int sx = Integer.signum(to.x() - from.x());
        int sz = Integer.signum(to.z() - from.z());
        int x = 0;
        int z = 0;
        var cells = new ArrayList<Point>();
        cells.add(from);
        while (x < dx || z < dz) {
            if (x < dx && (z == dz || (2 * x + 1) * dz <= (2 * z + 1) * dx)) {
                int stop = Math.min(dx, x + stride);
                while (x < stop) cells.add(from.plus(++x * sx, 0, z * sz));
            } else {
                int stop = Math.min(dz, z + stride);
                while (z < stop) cells.add(from.plus(x * sx, 0, ++z * sz));
            }
        }
        return cells;
    }

    private static boolean straight(List<Point> path, int i) {
        return path.get(i - 1).x() == path.get(i + 1).x() || path.get(i - 1).z() == path.get(i + 1).z();
    }

    private record End(int x, int y, int z) {
        static End toward(Point current, Point other) {
            return new End(other.x() - current.x(), Math.max(0, other.y() - current.y()), other.z() - current.z());
        }

        End oppositeAtLevel() { return new End(-x, 0, -z); }

        static End from(org.joml.Vector3fc point) {
            return new End(Math.round(2 * point.x() - 1), Math.round(point.y()), Math.round(2 * point.z() - 1));
        }
    }

    static WorldBlocks.Block rail(List<Point> path, int i, BlockType base) {
        Point p = path.get(i);
        End left = i > 0 ? End.toward(p, path.get(i - 1)) : null;
        End right = i + 1 < path.size() ? End.toward(p, path.get(i + 1)) : left.oppositeAtLevel();
        if (left == null) left = right.oppositeAtLevel();
        for (BlockType variant : new BlockType[]{base, base.getBlockForState("Corner_Left"),
                base.getBlockForState("Corner_Right"), base.getBlockForState("Slope")}) {
            if (variant == null) continue;
            for (Rotation yaw : Rotation.values()) {
                int rotation = RotationTuple.of(yaw, Rotation.None, Rotation.None).index();
                var rail = variant.getRailConfig(rotation);
                if (rail == null || rail.points.length < 2) continue;
                End a = End.from(rail.points[0].point);
                End b = End.from(rail.points[rail.points.length - 1].point);
                if ((a.equals(left) && b.equals(right)) || (b.equals(left) && a.equals(right))) {
                    return new WorldBlocks.Block(WorldBlocks.id(variant.getId()), rotation);
                }
            }
        }
        throw new IllegalArgumentException("O trilho não tem peça compatível em " + p + ". Mude a curva ou a inclinação.");
    }
}
