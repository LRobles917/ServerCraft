package io.github.lrobles917.servercraft.json;

/**
 * A parsed JSON number, kept as its literal text so no precision is lost before it is
 * asked for. Validated at parse time, so the conversions below cannot fail on a value
 * this parser produced.
 *
 * @param literal the number exactly as written in the document
 */
public record JsonNumber(String literal) implements JsonValue {

    /**
     * @return the number as an int, truncating any fraction
     */
    public int intValue() {
        return (int) Double.parseDouble(literal);
    }

    /**
     * @return the number as a long, truncating any fraction
     */
    public long longValue() {
        return (long) Double.parseDouble(literal);
    }

    /**
     * @return the number as a double
     */
    public double doubleValue() {
        return Double.parseDouble(literal);
    }
}
