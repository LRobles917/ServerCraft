package io.github.lrobles917.servercraft;

import java.util.List;

import io.github.lrobles917.servercraft.headless.HeadlessMain;
import io.github.lrobles917.servercraft.paths.AppPathsService;
import javafx.application.Application;

/**
 * Entry point: with {@code --headless <command>} it runs the services without a window
 * (for starting on boot, #8); otherwise it opens the launcher window.
 *
 * <p>This must not be the {@link ServerCraftApplication} itself. When the main class
 * extends {@link Application}, Java starts JavaFX before calling {@code main}, and that
 * fails where there is no display, such as at boot before anyone logs in.
 */
public final class ServerCraftMain {

    private static final String HEADLESS_FLAG = "--headless";

    /**
     * @param commandLineArguments {@code --headless <command>}, or nothing for the window
     */
    public static void main(final String[] commandLineArguments) {
        final List<String> arguments = List.of(commandLineArguments);
        if (!arguments.isEmpty() && arguments.getFirst().equals(HEADLESS_FLAG)) {
            System.exit(HeadlessMain.run(
                    arguments.subList(1, arguments.size()),
                    AppPathsService.forCurrentSystem(),
                    System.out));
        }
        Application.launch(ServerCraftApplication.class, commandLineArguments);
    }

    private ServerCraftMain() {
        throw new AssertionError("not instantiable");
    }
}
