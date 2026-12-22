package io.github.lrobles917.servercraft.boot;

/**
 * Whether the server starts on its own, and whether that can be changed here.
 *
 * @param isAvailable       whether this PC and this way of opening ServerCraft can start
 *                          the server on their own
 * @param isEnabled         whether the boot (or login) entry is in place
 * @param unavailableReason why it is not available; empty when it is
 */
public record BootStartState(boolean isAvailable, boolean isEnabled, String unavailableReason) {
}
