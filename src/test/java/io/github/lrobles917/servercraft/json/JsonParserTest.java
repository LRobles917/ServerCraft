package io.github.lrobles917.servercraft.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * {@link JsonParser}: the shapes the CurseForge instance files use, plus the malformed
 * documents it must reject instead of half-reading.
 */
class JsonParserTest {

    @Test
    void parsesAnObjectWithMembersOfEveryKind() {
        final JsonValue root = JsonParser.parse("""
                {
                  "name": "Vault Hunters",
                  "projectID": 1503412,
                  "alternateFileId": 10203038,
                  "fraction": 1.5,
                  "exponent": -3.2e2,
                  "enabled": true,
                  "deleted": false,
                  "nothing": null,
                  "list": [1, "two", false],
                  "nested": { "inner": { "deep": 7 } }
                }""");

        final JsonObject rootObject = (JsonObject) root;
        assertEquals("Vault Hunters", ((JsonString) rootObject.getValue("name").orElseThrow()).value());
        assertEquals(1503412, ((JsonNumber) rootObject.getValue("projectID").orElseThrow()).intValue());
        assertEquals(10203038, ((JsonNumber) rootObject.getValue("alternateFileId").orElseThrow()).intValue());
        assertEquals(1.5, ((JsonNumber) rootObject.getValue("fraction").orElseThrow()).doubleValue());
        assertEquals(-320.0, ((JsonNumber) rootObject.getValue("exponent").orElseThrow()).doubleValue());
        assertEquals(true, ((JsonBoolean) rootObject.getValue("enabled").orElseThrow()).value());
        assertEquals(false, ((JsonBoolean) rootObject.getValue("deleted").orElseThrow()).value());
        assertEquals(true, rootObject.getValue("nothing").orElseThrow() instanceof JsonNull);
        final JsonArray list = (JsonArray) rootObject.getValue("list").orElseThrow();
        assertEquals(3, list.values().size());
        final JsonObject nested = (JsonObject) rootObject.getValue("nested").orElseThrow();
        final JsonObject inner = (JsonObject) nested.getValue("inner").orElseThrow();
        assertEquals(7, ((JsonNumber) inner.getValue("deep").orElseThrow()).intValue());
    }

    @Test
    void parsesAnEmptyObjectAndAnEmptyArray() {
        assertEquals(0, ((JsonObject) JsonParser.parse("  { } ")).getNames().size());
        assertEquals(0, ((JsonArray) JsonParser.parse("[]")).values().size());
    }

    @Test
    void resolvesStringEscapes() {
        final JsonValue root = JsonParser.parse("{\"text\": \"a\\nb\\t\\\"q\\\" \\\\ \\/ \\u0041\\u00e9\"}");

        assertEquals("a\nb\t\"q\" \\ / Aé", ((JsonString) ((JsonObject) root).getValue("text").orElseThrow()).value());
    }

    @Test
    void keepsTheLastValueOfADuplicateKey() {
        final JsonValue root = JsonParser.parse("{\"key\": 1, \"key\": 2}");

        assertEquals(2, ((JsonNumber) ((JsonObject) root).getValue("key").orElseThrow()).intValue());
    }

    @Test
    void acceptsSurroundingWhitespace() {
        assertEquals(4, ((JsonNumber) JsonParser.parse("\n\t 4 \r\n")).intValue());
    }

    @Test
    void rejectsAnEmptyDocument() {
        assertThrows(JsonSyntaxException.class, () -> JsonParser.parse("   "));
    }

    @Test
    void rejectsContentAfterTheValue() {
        assertThrows(JsonSyntaxException.class, () -> JsonParser.parse("{} trailing"));
    }

    @Test
    void rejectsAnUnclosedObject() {
        assertThrows(JsonSyntaxException.class, () -> JsonParser.parse("{\"a\": 1"));
    }

    @Test
    void rejectsAMissingColon() {
        assertThrows(JsonSyntaxException.class, () -> JsonParser.parse("{\"a\" 1}"));
    }

    @Test
    void rejectsAnUnknownEscape() {
        assertThrows(JsonSyntaxException.class, () -> JsonParser.parse("{\"a\": \"\\x\"}"));
    }

    @Test
    void rejectsBadUnicodeEscapes() {
        assertThrows(JsonSyntaxException.class, () -> JsonParser.parse("{\"a\": \"\\u00g7\"}"));
        assertThrows(JsonSyntaxException.class, () -> JsonParser.parse("{\"a\": \"\\u00\"}"));
    }

    @Test
    void rejectsNumbersThatAreNotJsonNumbers() {
        assertThrows(JsonSyntaxException.class, () -> JsonParser.parse("01"));
        assertThrows(JsonSyntaxException.class, () -> JsonParser.parse("1."));
        assertThrows(JsonSyntaxException.class, () -> JsonParser.parse(".5"));
        assertThrows(JsonSyntaxException.class, () -> JsonParser.parse("-"));
        assertThrows(JsonSyntaxException.class, () -> JsonParser.parse("1e"));
    }

    @Test
    void rejectsBrokenLiterals() {
        assertThrows(JsonSyntaxException.class, () -> JsonParser.parse("tru"));
        assertThrows(JsonSyntaxException.class, () -> JsonParser.parse("[truex]"));
    }

    @Test
    void rejectsRawControlCharactersInStrings() {
        assertThrows(JsonSyntaxException.class, () -> JsonParser.parse("{\"a\": \"line\nbreak\"}"));
    }
}
