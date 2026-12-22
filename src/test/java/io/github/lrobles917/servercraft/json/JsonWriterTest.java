package io.github.lrobles917.servercraft.json;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * {@link JsonWriter}: readable, deterministic output — objects keep build order, and
 * what it writes parses back to the same value.
 */
class JsonWriterTest {

    @Test
    void writesAnIndentedObjectInBuildOrder() {
        final Map<String, JsonValue> members = new LinkedHashMap<>();
        members.put("name", new JsonString("Vault Hunters"));
        members.put("gamePort", new JsonNumber("25565"));
        members.put("online", new JsonBoolean(true));
        members.put("worldType", new JsonNull());

        assertEquals("""
                {
                  "name": "Vault Hunters",
                  "gamePort": 25565,
                  "online": true,
                  "worldType": null
                }""", JsonWriter.write(new JsonObject(members)));
    }

    @Test
    void writesNestedArrays() {
        final Map<String, JsonValue> members = new LinkedHashMap<>();
        members.put("players", new JsonArray(List.of(
                new JsonObject(Map.of("name", new JsonString("SneakyHelix"))),
                new JsonString("Someone else"))));
        members.put("empty", new JsonArray(List.of()));

        assertEquals("""
                {
                  "players": [
                    {
                      "name": "SneakyHelix"
                    },
                    "Someone else"
                  ],
                  "empty": []
                }""", JsonWriter.write(new JsonObject(members)));
    }

    @Test
    void escapesStringsMinimally() {
        assertEquals("\"a\\\"b\\\\c\\nd\\te\\u0001f\"",
                JsonWriter.write(new JsonString("a\"b\\c\nd\te\u0001f")));
    }

    @Test
    void writesEmptyObjectsAndArrays() {
        assertEquals("{}", JsonWriter.write(new JsonObject(Map.of())));
        assertEquals("[]", JsonWriter.write(new JsonArray(List.of())));
    }

    @Test
    void whatItWritesParsesBackToTheSameValue() {
        final JsonValue value = new JsonObject(new LinkedHashMap<>(Map.ofEntries(
                Map.entry("text", new JsonString("escapes \" \\ \n end")),
                Map.entry("number", new JsonNumber("-3.25e2")),
                Map.entry("flag", new JsonBoolean(false)),
                Map.entry("nothing", new JsonNull()),
                Map.entry("list", new JsonArray(List.of(new JsonNumber("1"), new JsonNumber("2")))))));

        assertEquals(value, JsonParser.parse(JsonWriter.write(value)));
    }
}
