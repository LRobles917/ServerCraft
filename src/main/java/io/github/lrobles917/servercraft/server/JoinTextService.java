package io.github.lrobles917.servercraft.server;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.ModSide;
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.profile.ServerProfile;

/**
 * Writes the message the owner sends to friends after a swap (#42): which pack, which
 * version, which mods to add, and the address.
 */
public final class JoinTextService implements Service {

    /** CurseForge turns this into the project's page, so no slug is needed. */
    private static final String PROJECT_PAGE_URL = "https://www.curseforge.com/projects/";

    private final ModClassificationService modClassificationService;

    /**
     * @param modClassificationService says which mods only the server needs
     */
    public JoinTextService(final ModClassificationService modClassificationService) {
        this.modClassificationService =
                Objects.requireNonNull(modClassificationService, "modClassificationService");
    }

    /**
     * @param server a server with its pack stored
     * @return the message, or a readable error when the mod lists can't be read
     */
    public OperationResult<String> createJoinText(final ServerProfile server) {
        final PackDefinition pack = server.getPackDefinition();
        // Server files built here hold the whole pack, which players get by installing the pack.
        final List<ModReference> serverMods = server.pack()
                .filter(resolvedPack -> !pack.serverFiles().isBuiltHere())
                .map(ResolvedPack::serverMods)
                .orElse(pack.bothSidesMods());
        return modClassificationService.classifyAll(serverMods).map(classification -> {
            final Set<Integer> serverOnlyIds = classification.getModsForSide(ModSide.SERVER).stream()
                    .map(ModReference::projectId)
                    .collect(Collectors.toSet());
            final StringBuilder text = new StringBuilder("Join \"" + server.name() + "\" in Minecraft\n\n")
                    .append("Pack: ").append(pack.getDisplayName())
                    .append(pack.isOwnProfile() ? ", which I put together. I'll send you its file."
                            + " In the CurseForge app choose Create Custom Profile, then import, and pick that file.\n"
                            : " (exactly this version)\n" + PROJECT_PAGE_URL + pack.packProjectId() + "\n")
                    .append("Minecraft ").append(pack.minecraftVersion()).append(", ")
                    .append(pack.modLoader().getDisplayName()).append(' ').append(pack.modLoaderVersion()).append('\n');
            final List<ModReference> playerMods = serverMods.stream()
                    .filter(mod -> !serverOnlyIds.contains(mod.projectId()))
                    .toList();
            if (!playerMods.isEmpty()) {
                text.append("\nAlso add these mods to it:\n");
                playerMods.forEach(mod -> text.append("- ").append(mod.displayName())
                        .append(", file ").append(mod.fileId())
                        .append(": ").append(PROJECT_PAGE_URL).append(mod.projectId()).append('\n'));
            }
            return text.append("\nAddress: ")
                    .append(server.settings().tunnelAddresses().gameAddress()
                            .orElse("only from the same network as the server"))
                    .append('\n')
                    .toString();
        });
    }
}
