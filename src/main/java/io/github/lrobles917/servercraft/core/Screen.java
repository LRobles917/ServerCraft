package io.github.lrobles917.servercraft.core;

import java.util.Objects;

import javafx.scene.Parent;

/**
 * One screen of the launcher: its JavaFX nodes and its screen logic. A Screen talks only
 * to its own {@link Service}; everything that is not drawing belongs there. Screens are
 * built lazily on the UI thread and reused afterwards.
 */
public abstract class Screen {

    private final String screenTitle;
    private Parent rootNode;

    /**
     * @param screenTitle the screen's name, shown in the window's navigation path
     */
    protected Screen(final String screenTitle) {
        this.screenTitle = Objects.requireNonNull(screenTitle, "screenTitle");
    }

    /**
     * @return the screen's name in the navigation path at the top of the window
     */
    public final String getScreenTitle() {
        return screenTitle;
    }

    /**
     * @return the screen's content, built on first use and reused afterwards
     */
    public final Parent getRootNode() {
        if (rootNode == null) {
            rootNode = Objects.requireNonNull(createRootNode(), "createRootNode() returned null");
        }
        return rootNode;
    }

    /**
     * Builds the screen's nodes. Called once, on the UI thread.
     */
    protected abstract Parent createRootNode();

    /**
     * Called on the UI thread each time the screen is shown.
     */
    public void onScreenShown() {
    }

    /**
     * Called on the UI thread each time another screen replaces it.
     */
    public void onScreenHidden() {
    }
}
