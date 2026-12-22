package io.github.lrobles917.servercraft.core;

/**
 * Marks a class that holds launcher logic: everything that is not drawing a screen.
 *
 * <p>Rules for every Service (checked by {@code ServerCraftCodeRulesTest}):
 * <ul>
 *   <li>It imports nothing from JavaFX, so it is unit tested headless and stays portable
 *       across Linux, Windows and macOS.</li>
 *   <li>Its public methods return {@link OperationResult} and never throw into the caller.</li>
 *   <li>Its blocking methods are called through {@link BackgroundTaskRunner} in the window
 *       app, never on the UI thread.</li>
 * </ul>
 */
public interface Service {
}
