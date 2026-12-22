package io.github.lrobles917.servercraft.json;

/**
 * A parsed JSON string with its escapes already resolved.
 *
 * @param value the string's text
 */
public record JsonString(String value) implements JsonValue {
}
