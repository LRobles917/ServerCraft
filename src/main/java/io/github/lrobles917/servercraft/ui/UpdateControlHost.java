package io.github.lrobles917.servercraft.ui;

/**
 * What {@link UpdateControl} needs from the window it sits in.
 */
public interface UpdateControlHost {

    /**
     * @param webAddress the page to open in the user's browser
     */
    void openWebPage(String webAddress);

    /**
     * @return true while the server is being started, stopped or restarted, when closing
     *         ServerCraft would interrupt it
     */
    boolean isServerBusy();

    /**
     * @return true when closing ServerCraft now could lose something the user typed
     */
    boolean hasUnsavedInput();

    /**
     * Closes ServerCraft, so that the update can finish.
     */
    void closeApplication();
}
