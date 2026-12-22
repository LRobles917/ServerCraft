package io.github.lrobles917.servercraft.pack;

import java.util.List;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;

/**
 * The pack definition checked in with the app, so a friend with no CurseForge instance
 * hosts the identical server by running the app: they enter their own API key (#5) and
 * everything else comes from here. On the owner's machine the optional instance reader
 * (#3) may add mods on top, but this profile is the default on every machine.
 *
 * <p>Values for 4.0.3, from the spike (#1) and the instance's own records. A pack update
 * (#7) updates these constants and the app ships them with its next release.
 */
public final class BuiltInPackProfileService implements Service {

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
     * @return the built-in 4.0.3 pack profile; always a success
     */
    public OperationResult<PackProfile> getPackProfile() {
        return OperationResult.success(new PackProfile(
                PACK_PROJECT_ID,
                PACK_FILE_ID,
                SERVER_FILES_FILE_ID,
                PACK_NAME,
                "4.0.3",
                "1.18.2",
                "40.3.11",
                List.of(
                        new ModReference(274259, 5141758, "Carry On"),
                        new ModReference(1023364, 5766975, "Armor Auto Swap"))));
    }
}
