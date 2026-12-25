package io.github.lrobles917.servercraft.pack;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The mods the owner has to look over before a server is saved or rebuilt (#43).
 *
 * @param suggestions a side for each, the least certain first
 * @param isForBuild  true when ServerCraft builds the server files, so these are all the
 *                    pack's mods; false when they are only added mods it doesn't know
 */
public record ModReview(List<SideSuggestion> suggestions, boolean isForBuild) {

    public ModReview {
        suggestions = List.copyOf(suggestions);
    }

    /**
     * Picks the answers worth remembering. What ServerCraft was sure of and the owner left
     * alone isn't kept, so a better suggestion later still counts.
     *
     * @param chosenSides the side the owner confirmed for each project ID
     * @return the ones that differ from the suggestion or settle an uncertain one
     */
    public Map<Integer, ModSide> findAnswersToKeep(final Map<Integer, ModSide> chosenSides) {
        return suggestions.stream()
                .filter(suggestion -> chosenSides.containsKey(suggestion.mod().projectId()))
                .filter(suggestion -> suggestion.reason().isUncertain()
                        || suggestion.side() != chosenSides.get(suggestion.mod().projectId()))
                .collect(Collectors.toMap(
                        suggestion -> suggestion.mod().projectId(),
                        suggestion -> chosenSides.get(suggestion.mod().projectId())));
    }
}
