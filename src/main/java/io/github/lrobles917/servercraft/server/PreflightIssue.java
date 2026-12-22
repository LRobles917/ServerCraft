package io.github.lrobles917.servercraft.server;

/**
 * One finding from the preflight check before Start.
 *
 * @param severity how serious the finding is
 * @param message  what is wrong, in plain language
 * @param hint     what to do about it, per OS where it matters
 */
public record PreflightIssue(PreflightSeverity severity, String message, String hint) {
}
