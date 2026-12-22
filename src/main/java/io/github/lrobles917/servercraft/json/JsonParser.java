package io.github.lrobles917.servercraft.json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Parses one JSON document into a {@link JsonValue}. Strict: rejects malformed input,
 * trailing garbage, raw control characters in strings, and numbers that are not valid
 * JSON. A duplicate object key keeps the last value seen. Dependencies stay at zero —
 * the launcher parses the CurseForge instance's JSON with this, not with a library.
 */
public final class JsonParser {

    private final String text;
    private int position;

    private JsonParser(final String text) {
        this.text = Objects.requireNonNull(text, "text");
    }

    /**
     * @param text the JSON document
     * @return the parsed value
     * @throws JsonSyntaxException if the document is not valid JSON
     */
    public static JsonValue parse(final String text) {
        final JsonParser parser = new JsonParser(text);
        parser.skipWhitespace();
        final JsonValue value = parser.parseValue();
        parser.skipWhitespace();
        if (parser.position < parser.text.length()) {
            throw parser.syntaxError("unexpected content after the JSON value");
        }
        return value;
    }

    private JsonValue parseValue() {
        if (position >= text.length()) {
            throw syntaxError("the document ended where a value was expected");
        }
        return switch (text.charAt(position)) {
            case '{' -> parseObject();
            case '[' -> parseArray();
            case '"' -> new JsonString(parseString());
            case 't' -> parseLiteral("true", new JsonBoolean(true));
            case 'f' -> parseLiteral("false", new JsonBoolean(false));
            case 'n' -> parseLiteral("null", new JsonNull());
            default -> parseNumber();
        };
    }

    private JsonObject parseObject() {
        position++;
        final Map<String, JsonValue> members = new LinkedHashMap<>();
        skipWhitespace();
        if (peek() == '}') {
            position++;
            return new JsonObject(members);
        }
        while (true) {
            skipWhitespace();
            if (peek() != '"') {
                throw syntaxError("expected a key string in the object");
            }
            final String key = parseString();
            skipWhitespace();
            if (peek() != ':') {
                throw syntaxError("expected ':' after the key \"" + key + "\"");
            }
            position++;
            skipWhitespace();
            members.put(key, parseValue());
            skipWhitespace();
            final char separator = peek();
            if (separator == ',') {
                position++;
                continue;
            }
            if (separator == '}') {
                position++;
                return new JsonObject(members);
            }
            throw syntaxError("expected ',' or '}' in the object");
        }
    }

    private JsonArray parseArray() {
        position++;
        final List<JsonValue> elements = new ArrayList<>();
        skipWhitespace();
        if (peek() == ']') {
            position++;
            return new JsonArray(elements);
        }
        while (true) {
            skipWhitespace();
            elements.add(parseValue());
            skipWhitespace();
            final char separator = peek();
            if (separator == ',') {
                position++;
                continue;
            }
            if (separator == ']') {
                position++;
                return new JsonArray(elements);
            }
            throw syntaxError("expected ',' or ']' in the array");
        }
    }

    private String parseString() {
        if (peek() != '"') {
            throw syntaxError("expected a string");
        }
        position++;
        final StringBuilder characters = new StringBuilder();
        while (true) {
            if (position >= text.length()) {
                throw syntaxError("the string ended without a closing quote");
            }
            final char character = text.charAt(position);
            if (character == '"') {
                position++;
                return characters.toString();
            }
            if (character < ' ') {
                throw syntaxError("control characters must be escaped in a string");
            }
            if (character == '\\') {
                position++;
                characters.append(parseEscape());
            } else {
                characters.append(character);
                position++;
            }
        }
    }

    private char parseEscape() {
        if (position >= text.length()) {
            throw syntaxError("the string ended inside an escape");
        }
        final char escape = text.charAt(position);
        final char resolved = switch (escape) {
            case '"' -> '"';
            case '\\' -> '\\';
            case '/' -> '/';
            case 'b' -> '\b';
            case 'f' -> '\f';
            case 'n' -> '\n';
            case 'r' -> '\r';
            case 't' -> '\t';
            case 'u' -> parseUnicodeEscape();
            default -> throw syntaxError("unknown escape '\\" + escape + "'");
        };
        position++;
        return resolved;
    }

    private char parseUnicodeEscape() {
        if (position + 4 >= text.length()) {
            throw syntaxError("a \\u escape needs four hex digits");
        }
        final String digits = text.substring(position + 1, position + 5);
        final int codePoint;
        try {
            codePoint = Integer.parseInt(digits, 16);
        } catch (final NumberFormatException badDigits) {
            throw syntaxError("'\\u" + digits + "' is not four hex digits");
        }
        position += 4;
        return (char) codePoint;
    }

    private JsonNumber parseNumber() {
        final int start = position;
        if (peek() == '-') {
            position++;
        }
        if (peek() == '0') {
            position++;
        } else if (isDigit(peek())) {
            position++;
            while (position < text.length() && isDigit(text.charAt(position))) {
                position++;
            }
        } else {
            throw syntaxError("expected a number");
        }
        if (position < text.length() && text.charAt(position) == '.') {
            position++;
            if (position >= text.length() || !isDigit(text.charAt(position))) {
                throw syntaxError("a fraction needs at least one digit");
            }
            while (position < text.length() && isDigit(text.charAt(position))) {
                position++;
            }
        }
        if (position < text.length() && (text.charAt(position) == 'e' || text.charAt(position) == 'E')) {
            position++;
            if (position < text.length() && (text.charAt(position) == '+' || text.charAt(position) == '-')) {
                position++;
            }
            if (position >= text.length() || !isDigit(text.charAt(position))) {
                throw syntaxError("an exponent needs at least one digit");
            }
            while (position < text.length() && isDigit(text.charAt(position))) {
                position++;
            }
        }
        return new JsonNumber(text.substring(start, position));
    }

    private JsonValue parseLiteral(final String literal, final JsonValue value) {
        if (!text.regionMatches(position, literal, 0, literal.length())) {
            throw syntaxError("expected '" + literal + "'");
        }
        position += literal.length();
        return value;
    }

    private void skipWhitespace() {
        while (position < text.length() && Character.isWhitespace(text.charAt(position))) {
            position++;
        }
    }

    private char peek() {
        if (position >= text.length()) {
            throw syntaxError("the document ended unexpectedly");
        }
        return text.charAt(position);
    }

    private static boolean isDigit(final char character) {
        return character >= '0' && character <= '9';
    }

    private JsonSyntaxException syntaxError(final String message) {
        return new JsonSyntaxException(message + " at position " + position);
    }
}
