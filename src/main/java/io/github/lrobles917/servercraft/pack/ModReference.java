package io.github.lrobles917.servercraft.pack;

/**
 * One CurseForge mod or shaderpack, identified the only way this app may identify
 * anything: by numeric project and file IDs, never by slug (the API key cannot use
 * CurseForge search; see `docs/spike-findings.md`).
 *
 * @param projectId   the CurseForge project ID, e.g. 274259 for Carry On
 * @param fileId     the CurseForge file ID, e.g. 5141758
 * @param displayName the human name shown to the user, e.g. "Carry On"
 */
public record ModReference(int projectId, int fileId, String displayName) {
}
