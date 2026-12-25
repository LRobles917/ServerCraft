package io.github.lrobles917.servercraft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * Enforces the Screen/Service split from CLAUDE.md: only UI classes may touch JavaFX,
 * so every Service stays testable headless and portable across Linux, Windows and macOS.
 */
class ServerCraftCodeRulesTest {

    private static final Set<String> UI_CLASS_FILES =
            Set.of("ServerCraftMain.java", "ServerCraftApplication.java", "Screen.java", "ErrorReporter.java",
                    "ScreenNavigator.java", "ThemeSwitcher.java", "MemoryControl.java", "ModReviewDialog.java",
                    "ServerRebuildFlow.java",
                    "WorldTypeControl.java", "PackControl.java", "InstanceChangeControl.java",
                    "DuplicateServerDialog.java");

    private static List<Path> getMainSourceFiles() throws IOException {
        final Path mainSourceDirectory = Path.of(System.getProperty("servercraft.mainSourceDirectory"));
        try (Stream<Path> sourcePaths = Files.walk(mainSourceDirectory)) {
            return sourcePaths.filter(sourcePath -> sourcePath.toString().endsWith(".java")).toList();
        }
    }

    private static boolean isUiClassFile(final Path sourceFile) {
        final String fileName = sourceFile.getFileName().toString();
        return UI_CLASS_FILES.contains(fileName) || fileName.endsWith("Screen.java");
    }

    @Test
    void onlyScreensAndUiInfrastructureImportJavaFx() throws IOException {
        final List<Path> sourceFiles = getMainSourceFiles();
        assertFalse(sourceFiles.isEmpty(), "no sources found");
        final List<String> violatingFiles = sourceFiles.stream()
                .filter(sourceFile -> !isUiClassFile(sourceFile))
                .filter(sourceFile -> !sourceFile.getFileName().toString().equals("module-info.java"))
                .filter(sourceFile -> readSource(sourceFile).contains("import javafx."))
                .map(Path::toString)
                .toList();
        assertEquals(List.of(), violatingFiles,
                "these classes must not import JavaFX (move the UI part into a Screen)");
    }

    /** Java starts JavaFX before main when the main class is the Application, which fails with no display. */
    @Test
    void theEntryPointIsNotAJavaFxApplication() {
        assertFalse(javafx.application.Application.class.isAssignableFrom(ServerCraftMain.class));
    }

    @Test
    void everyServiceClassImplementsService() throws IOException {
        final List<String> violatingFiles = getMainSourceFiles().stream()
                .filter(sourceFile -> sourceFile.getFileName().toString().endsWith("Service.java"))
                .filter(sourceFile -> !sourceFile.getFileName().toString().equals("Service.java"))
                .filter(sourceFile -> !readSource(sourceFile).contains("implements Service"))
                .map(Path::toString)
                .toList();
        assertEquals(List.of(), violatingFiles, "these *Service classes must implement Service");
    }

    private static String readSource(final Path sourceFile) {
        try {
            return Files.readString(sourceFile);
        } catch (final IOException readException) {
            throw new IllegalStateException("cannot read " + sourceFile, readException);
        }
    }
}
