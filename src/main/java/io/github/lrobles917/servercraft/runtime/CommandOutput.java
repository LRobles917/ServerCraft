package io.github.lrobles917.servercraft.runtime;

/**
 * What one finished command left behind.
 *
 * @param exitCode the process exit code
 * @param output   standard output and error combined, as the runtime printed it
 */
public record CommandOutput(int exitCode, String output) {
}
