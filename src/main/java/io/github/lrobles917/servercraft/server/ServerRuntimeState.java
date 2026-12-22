package io.github.lrobles917.servercraft.server;

/**
 * The server's lifecycle state as the window shows it.
 */
public enum ServerRuntimeState {

    /**
     * No container is running. The server saves its world before leaving this state.
     */
    STOPPED,

    /**
     * The container runs but the game server has not answered the console yet.
     */
    STARTING,

    /**
     * The game server answers the console; players can join.
     */
    RUNNING,

    /**
     * No container runtime could be reached, so nothing can be said.
     */
    UNAVAILABLE
}
