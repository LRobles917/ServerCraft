package io.github.lrobles917.servercraft.json;

/**
 * One parsed JSON value: an object, array, string, number, boolean or null, as produced
 * by {@link JsonParser}. All implementations are immutable.
 */
public sealed interface JsonValue permits JsonObject, JsonArray, JsonString, JsonNumber, JsonBoolean, JsonNull {
}
