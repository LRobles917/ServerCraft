package io.github.lrobles917.servercraft.compose;

/**
 * The outcome of the check the launcher runs after the server's first start.
 *
 * @param scriptCount how many CraftTweaker script files the server unpacked
 * @param summary      plain-language result for the window or the headless report
 */
public record FirstStartCheck(int scriptCount, String summary) {
}
