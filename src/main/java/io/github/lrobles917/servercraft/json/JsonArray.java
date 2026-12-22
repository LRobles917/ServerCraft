package io.github.lrobles917.servercraft.json;

import java.util.List;

/**
 * A parsed JSON array.
 *
 * @param values the array's elements, never null, never containing null elements
 */
public record JsonArray(List<JsonValue> values) implements JsonValue {

    public JsonArray {
        values = List.copyOf(values);
    }
}
