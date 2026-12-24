package io.github.lrobles917.servercraft.profile;

import java.util.Objects;

import io.github.lrobles917.servercraft.settings.ServerSettings;

/**
 * One saved server: its name, its world and its settings (#39).
 *
 * @param id          the name of its folder under {@code profiles/}; it never changes, even
 *                    when the server is renamed
 * @param name        what the owner calls it
 * @param worldFolder where its world, mods and configs live, inside ServerCraft's data
 *                    folder and written with {@code /}: {@code data} for the server that
 *                    was there first, {@code servers/<id>/data} for every other one
 * @param settings    its settings, with the ports and tunnel addresses every server shares
 */
public record ServerProfile(String id, String name, String worldFolder, ServerSettings settings) {

    public ServerProfile {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(worldFolder, "worldFolder");
        Objects.requireNonNull(settings, "settings");
    }

    /**
     * @param newSettings the settings to have instead
     * @return a copy of this server with only its settings changed
     */
    public ServerProfile withSettings(final ServerSettings newSettings) {
        return new ServerProfile(id, name, worldFolder, newSettings);
    }
}
