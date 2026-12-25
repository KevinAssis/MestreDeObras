package dev.buildmcp;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

final class Input {
    private Input() {}

    static String string(JsonObject input, String key, String fallback) {
        var element = input.get(key);
        if (element == null) return fallback;
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException(key + " deve ser texto.");
        }
        return element.getAsString();
    }

    static boolean flag(JsonObject input, String key) {
        var element = input.get(key);
        if (element == null) return false;
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException(key + " deve ser true ou false.");
        }
        return element.getAsBoolean();
    }

    static int integer(JsonElement value, String key) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException(key + " deve conter inteiros.");
        }
        try {
            return value.getAsBigDecimal().intValueExact();
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException(key + " deve conter inteiros de 32 bits.");
        }
    }

    static Point point(JsonObject input, String key, Point fallback) {
        var value = input.get(key);
        if (value == null) return fallback;
        return point(value, key);
    }

    private static Point point(JsonElement value, String key) {
        if (!value.isJsonArray() || value.getAsJsonArray().size() != 3) {
            throw new IllegalArgumentException(key + " deve ser [x,y,z].");
        }
        var array = value.getAsJsonArray();
        return new Point(integer(array.get(0), key), integer(array.get(1), key), integer(array.get(2), key));
    }

    static int bounded(JsonObject input, String key, int fallback, int min, int max) {
        int value = input.has(key) ? integer(input.get(key), key) : fallback;
        if (value < min || value > max) throw new IllegalArgumentException(key + " deve estar entre " + min + " e " + max + ".");
        return value;
    }

    static List<Point> points(JsonObject input, String key) {
        if (!input.has(key)) return List.of();
        var value = input.get(key);
        if (!value.isJsonArray() || value.getAsJsonArray().size() > 12) {
            throw new IllegalArgumentException(key + " deve conter até 12 pontos [x,y,z].");
        }
        var points = new ArrayList<Point>();
        value.getAsJsonArray().forEach(element -> points.add(point(element, key)));
        return points;
    }

    static void fields(JsonObject input, Set<String> allowed) {
        for (String key : input.keySet()) {
            if (!allowed.contains(key)) throw new IllegalArgumentException("Campo inválido: " + key);
        }
    }
}
