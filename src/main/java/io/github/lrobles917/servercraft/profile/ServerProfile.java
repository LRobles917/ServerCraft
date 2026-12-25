package io.github.lrobles917.servercraft.profile;

import java.util.Objects;
import java.util.Optional;

import io.github.lrobles917.servercraft.pack.BuiltInPackSource;
import io.github.lrobles917.servercraft.pack.PackDefinition;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.settings.ServerSettings;

/**
 * One saved server: its name, its world, its settings and the pack it runs (#39).
 *
 * @param id          the name of its folder under {@code profiles/}; it never changes, even
 *                    when the server is renamed
 * @param name        what the owner calls it
 * @param worldFolder where its world, mods and configs live, inside ServerCraft's data
 *                    folder and written with {@code /}: {@code data} for the server that
 *                    was there first, {@code servers/<id>/data} for every other one
 * @param settings    its settings, with the ports and tunnel addresses every server shares
 * @param pack        the pack it was set up with, which Start uses (#41); empty for a server
 *                    saved before that, until {@code ProfilePackService} fills it in
 */
public record ServerProfile(
        String id, String name, String worldFolder, ServerSettings settings, Optional<ResolvedPack> pack) {

    public ServerProfile {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(worldFolder, "worldFolder");
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(pack, "pack");
    }

    /**
     * @param newName what to call it instead
     * @return a copy of this server with only its name changed
     */
    public ServerProfile withName(final String newName) {
        return new ServerProfile(id, newName, worldFolder, settings, pack);
    }

    /**
     * @param newSettings the settings to have instead
     * @return a copy of this server with only its settings changed
     */
    public ServerProfile withSettings(final ServerSettings newSettings) {
        return new ServerProfile(id, name, worldFolder, newSettings, pack);
    }

    /**
     * @param newPack the pack to run instead, with every added mod sorted
     * @return a copy of this server with only its pack changed
     */
    public ServerProfile withPack(final ResolvedPack newPack) {
        return new ServerProfile(id, name, worldFolder, settings, Optional.of(newPack));
    }

    /**
     * @return what is particular to its pack, for showing its settings. Until its pack is
     *         stored that is the built-in one, the only pack there was before #41
     */
    public PackDefinition getPackDefinition() {
        return pack.map(ResolvedPack::definition).orElseGet(BuiltInPackSource::getPackDefinition);
    }
}
