package io.github.lrobles917.servercraft.profile;

import java.util.Objects;

import io.github.lrobles917.servercraft.core.OperationResult;

/**
 * One line in the list of saved servers. A server whose file can't be read is still in
 * the list, with the reason, so it never disappears without a word.
 *
 * @param id            the server's folder name under {@code profiles/}
 * @param isActive      true for the server Start starts
 * @param profileResult the server, or why it can't be read
 */
public record ProfileEntry(String id, boolean isActive, OperationResult<ServerProfile> profileResult) {

    public ProfileEntry {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(profileResult, "profileResult");
    }
}
