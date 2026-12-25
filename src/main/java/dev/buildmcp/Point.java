package dev.buildmcp;

record Point(int x, int y, int z) {
    Point plus(int dx, int dy, int dz) {
        return new Point(Math.addExact(x, dx), Math.addExact(y, dy), Math.addExact(z, dz));
    }

    int[] array() { return new int[]{x, y, z}; }
}

record Box(Point min, Point max) {
    static final int MAX_DIMENSION = 128;
    static final int MAX_SCAN = 32_768;

    static Box between(Point a, Point b) {
        return new Box(new Point(Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.min(a.z(), b.z())),
            new Point(Math.max(a.x(), b.x()), Math.max(a.y(), b.y()), Math.max(a.z(), b.z())));
    }

    static Box sized(Point origin, Point size) {
        if (size.x() < 1 || size.y() < 1 || size.z() < 1
            || size.x() > MAX_DIMENSION || size.y() > MAX_DIMENSION || size.z() > MAX_DIMENSION) {
            throw new IllegalArgumentException("Cada dimensão deve estar entre 1 e " + MAX_DIMENSION + ".");
        }
        return new Box(origin, origin.plus(size.x() - 1, size.y() - 1, size.z() - 1));
    }

    void validate(Point player, int height) {
        long width = (long) max.x() - min.x() + 1;
        long heightInBlocks = (long) max.y() - min.y() + 1;
        long depth = (long) max.z() - min.z() + 1;
        if (width > MAX_DIMENSION || heightInBlocks > MAX_DIMENSION || depth > MAX_DIMENSION
            || width * heightInBlocks * depth > MAX_SCAN) {
            throw new IllegalArgumentException("Área excede 128 por eixo ou 32768 células examinadas.");
        }
        if (min.y() < 0 || max.y() >= height) {
            throw new IllegalArgumentException("Altura fora do mundo.");
        }
        for (Point corner : new Point[]{min, max}) {
            if (Math.abs((long) corner.x() - player.x()) > 128
                || Math.abs((long) corner.y() - player.y()) > 128
                || Math.abs((long) corner.z() - player.z()) > 128) {
                throw new IllegalArgumentException("Área fora do alcance de 128 blocos por eixo.");
            }
        }
    }

    Point size() { return new Point(max.x() - min.x() + 1, max.y() - min.y() + 1, max.z() - min.z() + 1); }

    boolean contains(Point p) {
        return p.x() >= min.x() && p.x() <= max.x() && p.y() >= min.y() && p.y() <= max.y()
            && p.z() >= min.z() && p.z() <= max.z();
    }

    void each(java.util.function.Consumer<Point> visitor) {
        Point size = size();
        for (int dy = 0; dy < size.y(); dy++) {
            for (int dz = 0; dz < size.z(); dz++) {
                for (int dx = 0; dx < size.x(); dx++) visitor.accept(min.plus(dx, dy, dz));
            }
        }
    }
}
