package io.github.lrobles917.servercraft.json;

import java.util.Map;

/**
 * Writes a {@link JsonValue} back as readable JSON: two-space indentation, one member
 * per line, and the minimum escapes. Objects keep the order they were built with, so
 * files ServerCraft writes are deterministic — the golden tests rely on that.
 */
public final class JsonWriter {

    /**
     * @param value the value to write
     * @return the JSON text, without a trailing newline
     */
    public static String write(final JsonValue value) {
        final StringBuilder text = new StringBuilder();
        writeValue(value, 0, text);
        return text.toString();
    }

    private static void writeValue(final JsonValue value, final int indent, final StringBuilder text) {
        switch (value) {
            case JsonObject objectValue -> writeObject(objectValue, indent, text);
            case JsonArray arrayValue -> writeArray(arrayValue, indent, text);
            case JsonString stringValue -> writeString(stringValue.value(), text);
            case JsonNumber numberValue -> text.append(numberValue.literal());
            case JsonBoolean booleanValue -> text.append(booleanValue.value() ? "true" : "false");
            case JsonNull ignored -> text.append("null");
        }
    }

    private static void writeObject(final JsonObject object, final int indent, final StringBuilder text) {
        if (object.getNames().isEmpty()) {
            text.append("{}");
            return;
        }
        text.append("{\n");
        boolean firstMember = true;
        for (final Map.Entry<String, JsonValue> member : object.values().entrySet()) {
            if (!firstMember) {
                text.append(",\n");
            }
            firstMember = false;
            appendIndent(indent + 1, text);
            writeString(member.getKey(), text);
            text.append(": ");
            writeValue(member.getValue(), indent + 1, text);
        }
        text.append("\n");
        appendIndent(indent, text);
        text.append("}");
    }

    private static void writeArray(final JsonArray array, final int indent, final StringBuilder text) {
        if (array.values().isEmpty()) {
            text.append("[]");
            return;
        }
        text.append("[\n");
        boolean firstElement = true;
        for (final JsonValue element : array.values()) {
            if (!firstElement) {
                text.append(",\n");
            }
            firstElement = false;
            appendIndent(indent + 1, text);
            writeValue(element, indent + 1, text);
        }
        text.append("\n");
        appendIndent(indent, text);
        text.append("]");
    }

    private static void writeString(final String value, final StringBuilder text) {
        text.append('"');
        for (final char character : value.toCharArray()) {
            switch (character) {
                case '"' -> text.append("\\\"");
                case '\\' -> text.append("\\\\");
                case '\n' -> text.append("\\n");
                case '\r' -> text.append("\\r");
                case '\t' -> text.append("\\t");
                default -> {
                    if (character < ' ') {
                        text.append(String.format("\\u%04x", (int) character));
                    } else {
                        text.append(character);
                    }
                }
            }
        }
        text.append('"');
    }

    private static void appendIndent(final int indent, final StringBuilder text) {
        text.append("  ".repeat(indent));
    }

    private JsonWriter() {
        throw new AssertionError("not instantiable");
    }
}
