package io.github.lrobles917.servercraft.json;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A parsed JSON object. Member order is not kept; a duplicate key keeps the last value
 * seen in the document.
 *
 * @param values the object's members, never null, never containing null values
 */
public record JsonObject(Map<String, JsonValue> values) implements JsonValue {

    public JsonObject {
        values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    /**
     * @param name the member name
     * @return the member's value, or empty if the object has no such member
     */
    public Optional<JsonValue> getValue(final String name) {
        return Optional.ofNullable(values.get(name));
    }

    /**
     * @return the object's member names
     */
    public Set<String> getNames() {
        return values.keySet();
    }
}
