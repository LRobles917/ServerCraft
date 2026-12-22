package io.github.lrobles917.servercraft.compose;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import io.github.lrobles917.servercraft.core.OperationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link FirstStartCheckService}: the server itself witnesses a good first start —
 * scripts unpacked, CraftTweaker finished — with readable errors when it did not.
 */
class FirstStartCheckServiceTest {

    @Test
    void aGoodFirstStartPasses(@TempDir final Path dataDirectory) throws IOException {
        writeScriptsAndLog(dataDirectory, 3, true);

        final OperationResult<FirstStartCheck> checkResult =
                new FirstStartCheckService(dataDirectory).checkFirstStart();

        assertTrue(checkResult.isSuccess());
        assertEquals(3, checkResult.getValue().scriptCount());
        assertTrue(checkResult.getValue().summary().contains("3 scripts"));
    }

    @Test
    void missingScriptsAreAReadableError(@TempDir final Path dataDirectory) throws IOException {
        writeScriptsAndLog(dataDirectory, 0, true);

        final OperationResult<FirstStartCheck> checkResult =
                new FirstStartCheckService(dataDirectory).checkFirstStart();

        assertTrue(checkResult.isFailure());
        assertEquals("The pack's scripts are missing", checkResult.getError().getErrorTitle());
    }

    @Test
    void anUnfinishedCraftTweakerRunIsAReadableError(@TempDir final Path dataDirectory)
            throws IOException {
        writeScriptsAndLog(dataDirectory, 3, false);

        final OperationResult<FirstStartCheck> checkResult =
                new FirstStartCheckService(dataDirectory).checkFirstStart();

        assertTrue(checkResult.isFailure());
        assertEquals("CraftTweaker did not finish", checkResult.getError().getErrorTitle());
    }

    @Test
    void noLogYetIsAReadableError(@TempDir final Path dataDirectory) throws IOException {
        Files.createDirectories(dataDirectory.resolve("scripts"));
        Files.writeString(dataDirectory.resolve("scripts/one.zs"), "// script");

        final OperationResult<FirstStartCheck> checkResult =
                new FirstStartCheckService(dataDirectory).checkFirstStart();

        assertTrue(checkResult.isFailure());
        assertEquals("CraftTweaker log is missing", checkResult.getError().getErrorTitle());
    }

    private static void writeScriptsAndLog(
            final Path dataDirectory, final int scriptCount, final boolean craftTweakerSucceeded)
            throws IOException {
        final Path scriptsDirectory = dataDirectory.resolve("scripts");
        Files.createDirectories(scriptsDirectory);
        for (int scriptIndex = 0; scriptIndex < scriptCount; scriptIndex++) {
            Files.writeString(scriptsDirectory.resolve("script" + scriptIndex + ".zs"), "// script");
        }
        final Path logDirectory = dataDirectory.resolve("logs");
        Files.createDirectories(logDirectory);
        Files.writeString(logDirectory.resolve("crafttweaker.log"), craftTweakerSucceeded
                ? "[INFO] Loading scripts\n" + FirstStartCheckService.CRAFTTWEAKER_SUCCESS_LINE + "\n"
                : "[INFO] Loading scripts\n[ERROR] a script failed\n");
    }
}
