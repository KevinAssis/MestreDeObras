package dev.buildmcp;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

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
        if (!value.isJsonArray() || value.getAsJsonArray().size() != 3) {
            throw new IllegalArgumentException(key + " deve ser [x,y,z].");
        }
        var array = value.getAsJsonArray();
        return new Point(integer(array.get(0), key), integer(array.get(1), key), integer(array.get(2), key));
    }

    static void fields(JsonObject input, Set<String> allowed) {
        for (String key : input.keySet()) {
            if (!allowed.contains(key)) throw new IllegalArgumentException("Campo inválido: " + key);
        }
    }
}
