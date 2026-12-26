package io.github.lrobles917.servercraft.serverfiles;

import java.util.Objects;
import java.util.Optional;

import io.github.lrobles917.servercraft.pack.ModReview;

/**
 * What the owner looks at before a server's files are built again (#43).
 *
 * @param serverId   the server
 * @param serverName what it is called
 * @param review     every mod of the instance, with a suggestion
 * @param worldBytes how much a safety copy takes; empty when there is no world yet
 */
public record RebuildPlan(String serverId, String serverName, ModReview review, Optional<Long> worldBytes) {

    public RebuildPlan {
        Objects.requireNonNull(serverId, "serverId");
        Objects.requireNonNull(serverName, "serverName");
        Objects.requireNonNull(review, "review");
        Objects.requireNonNull(worldBytes, "worldBytes");
    }
}
