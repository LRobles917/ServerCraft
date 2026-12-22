/**
 * ServerCraft: a JavaFX front end over the modded Minecraft server's container setup.
 */
@SuppressWarnings("module") // "lrobles917" ends in digits; it is the GitHub owner name.
module io.github.lrobles917.servercraft {
    requires transitive javafx.graphics;
    requires javafx.controls;
    requires java.net.http;

    exports io.github.lrobles917.servercraft to javafx.graphics;
}
