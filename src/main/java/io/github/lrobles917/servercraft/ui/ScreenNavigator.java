package io.github.lrobles917.servercraft.ui;

import java.util.Objects;

import io.github.lrobles917.servercraft.core.ErrorReporter;
import io.github.lrobles917.servercraft.core.Screen;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;

/**
 * Shows one screen at a time in the window and tells the hidden screen it went away,
 * so it can stop timers and log tails. The window's scene holds this navigator's root.
 */
public final class ScreenNavigator {

    private final ErrorReporter errorReporter;
    private final StackPane rootPane;
    private io.github.lrobles917.servercraft.core.Screen currentScreen;

    /**
     * @param errorReporter where a screen's unexpected failure is reported
     */
    public ScreenNavigator(final ErrorReporter errorReporter) {
        this.errorReporter = Objects.requireNonNull(errorReporter, "errorReporter");
        this.rootPane = new StackPane();
    }

    /**
     * @return the node the window's scene holds
     */
    public Pane getRootNode() {
        return rootPane;
    }

    /**
     * @param screen any screen
     * @return true when it is the one showing now
     */
    public boolean isShowing(final Screen screen) {
        return currentScreen == screen;
    }

    /**
     * @param screen the screen to show from now on
     */
    public void showScreen(final Screen screen) {
        Objects.requireNonNull(screen, "screen");
        if (currentScreen != null) {
            currentScreen.onScreenHidden();
        }
        currentScreen = screen;
        rootPane.getChildren().setAll(screen.getRootNode());
        screen.onScreenShown();
    }
}
