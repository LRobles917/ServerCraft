package io.github.lrobles917.servercraft.pack;

import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.settings.MemoryGuidance;
import io.github.lrobles917.servercraft.settings.WorldType;

/**
 * The pack definition checked in with the app, so a friend with no CurseForge instance
 * hosts the identical server by running the app: they enter their own API key (#5) and
 * everything else comes from here. On the owner's machine the optional instance reader
 * (#3) may add mods on top, but this pack is the default on every machine.
 *
 * <p>Values for 4.0.3, from the spike (#1) and the instance's own records. A pack update
 * (#7) updates these constants and the app ships them with its next release.
 */
public final class BuiltInPackSource implements PackSource {

    /**
     * The pack ServerCraft runs, as decided in the planning issues.
     */
    public static final String PACK_NAME = "Vault Hunters Third Edition Remastered";

    /**
     * The pack's CurseForge project ID.
     */
    static final int PACK_PROJECT_ID = 1503412;

    /**
     * The 4.0.3 pack file ID.
     */
    static final int PACK_FILE_ID = 10203019;

    /**
     * The 4.0.3 official server-files zip, CurseForge file 10203038.
     */
    static final int SERVER_FILES_FILE_ID = 10203038;

    /**
     * The SHA-1 CurseForge records for that zip (verified during the spike).
     */
    static final String SERVER_FILES_SHA1 = "a159891b8ac75dbca806250388b4ab4f04f82442";

    /**
     * That zip's size, for the message before the download.
     */
    static final long SERVER_FILES_SIZE_BYTES = 297_152_980L;

    /**
     * What Vault Hunters wants: 4 to 12 GB by itself, a warning below 6 GB (#10), and
     * 2 GB beyond the heap, of which Java used about 1.1 GiB (measured in #1).
     */
    static final MemoryGuidance MEMORY_GUIDANCE = new MemoryGuidance(
            4, 12, 6, "Vault Hunters is likely to lag or crash below 6 GB", 2);

    /**
     * @return the built-in 4.0.3 pack; always a success
     */
    @Override
    public OperationResult<PackDefinition> loadPackDefinition() {
        return OperationResult.success(getPackDefinition());
    }

    /**
     * @param pack any pack
     * @return true for the built-in pack in any version. ServerCraft has its own defaults for
     *         it; every other pack brings its own in its server.properties (#41)
     */
    public static boolean isBuiltInPack(final PackDefinition pack) {
        return pack.packProjectId() == PACK_PROJECT_ID;
    }

    /**
     * @return the same pack without the result around it, for callers that need its fixed
     *         values and nothing else
     */
    public static PackDefinition getPackDefinition() {
        return new PackDefinition(
                PACK_PROJECT_ID,
                PACK_FILE_ID,
                new ServerFiles(
                        SERVER_FILES_FILE_ID,
                        Optional.of(SERVER_FILES_SHA1),
                        OptionalLong.of(SERVER_FILES_SIZE_BYTES)),
                PACK_NAME,
                "4.0.3",
                "1.18.2",
                ModLoader.FORGE,
                "40.3.11",
                17,
                List.of(
                        new ModReference(274259, 5141758, "Carry On"),
                        new ModReference(1023364, 5766975, "Armor Auto Swap")),
                List.of(WorldType.SKY_VAULTS),
                MEMORY_GUIDANCE,
                true);
    }
}
