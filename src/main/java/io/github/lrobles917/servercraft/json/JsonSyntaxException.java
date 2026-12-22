package io.github.lrobles917.servercraft.json;

/**
 * Thrown by {@link JsonParser} when a document is not valid JSON. Services catch it at
 * their boundary and turn it into a {@code UserFacingError}, so it never reaches the UI.
 */
public final class JsonSyntaxException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * @param message what is wrong with the document, including the position
     */
    public JsonSyntaxException(final String message) {
        super(message);
    }
}
