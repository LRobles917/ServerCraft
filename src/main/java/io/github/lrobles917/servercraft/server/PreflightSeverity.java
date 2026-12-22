package io.github.lrobles917.servercraft.server;

/**
 * How serious one preflight finding is. A BLOCKING issue stops Start; a WARNING shows
 * and asks for a confirmation instead (#10: an amount larger than free RAM is a
 * warning, never a hard stop).
 */
public enum PreflightSeverity {
    BLOCKING,
    WARNING
}
