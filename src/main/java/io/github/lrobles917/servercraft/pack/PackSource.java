package io.github.lrobles917.servercraft.pack;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;

/**
 * A place packs come from. Whatever the place, the answer has the same shape, so nothing
 * that generates or starts a server needs to know where its pack came from. The pack
 * built into ServerCraft is one source; CurseForge instances (#41) and other platforms
 * (#45) are others.
 */
public interface PackSource extends Service {

    /**
     * @return everything needed to build the pack's server, or a readable error; never
     *         throws
     */
    OperationResult<PackDefinition> loadPackDefinition();
}
