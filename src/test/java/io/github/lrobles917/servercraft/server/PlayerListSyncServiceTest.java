package io.github.lrobles917.servercraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import io.github.lrobles917.servercraft.core.OperationResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link PlayerListSyncService}: the launcher's lists win, names compare without case,
 * and nothing is sent when the server's lists cannot be read.
 */
class PlayerListSyncServiceTest {

    @Test
    void missingNamesAreAddedAndExtraNamesRemoved() {
        final List<String> syncCommands = PlayerListSyncService.planSyncCommands(
                List.of("ItBeRiver", "Bunz47"),
                List.of("ItBeRiver"),
                List.of("Bunz47", "OldFriend"),
                List.of("ItBeRiver", "Bunz47"));

        assertEquals(List.of(
                "whitelist add ItBeRiver",
                "whitelist remove OldFriend",
                "deop Bunz47"), syncCommands);
    }

    @Test
    void namesCompareWithoutCaseAndDuplicatesCountOnce() {
        final List<String> syncCommands = PlayerListSyncService.planSyncCommands(
                List.of("sneakyhelix", "SneakyHelix"),
                List.of(),
                List.of("SneakyHelix"),
                List.of());

        assertEquals(List.of(), syncCommands);
    }

    @Test
    void invalidNamesAreNeverSentToTheConsole() {
        final List<String> syncCommands = PlayerListSyncService.planSyncCommands(
                List.of("Good_Name", "bad name", "x", "stop; op me"),
                List.of(),
                List.of(),
                List.of());

        assertEquals(List.of("whitelist add Good_Name"), syncCommands);
    }

    @Test
    void syncReadsTheServerFilesAndSendsTheCommands(@TempDir final Path worldDirectory) throws IOException {
        Files.writeString(worldDirectory.resolve("whitelist.json"), """
                [ { "uuid": "a", "name": "ItBeRiver" }, { "uuid": "b", "name": "OldFriend" } ]
                """);
        Files.writeString(worldDirectory.resolve("ops.json"), """
                [ { "uuid": "a", "name": "ItBeRiver", "level": 4, "bypassesPlayerLimit": false } ]
                """);
        final List<String> sentCommands = new ArrayList<>();

        final OperationResult<List<String>> syncResult = new PlayerListSyncService(worldDirectory,
                consoleCommand -> {
                    sentCommands.add(consoleCommand);
                    return OperationResult.success("done");
                }).syncPlayerLists(List.of("ItBeRiver", "Bunz47"), List.of("ItBeRiver"));

        assertTrue(syncResult.isSuccess());
        assertEquals(List.of("whitelist add Bunz47", "whitelist remove OldFriend"), sentCommands);
        assertEquals(List.of("whitelist add Bunz47: done", "whitelist remove OldFriend: done"),
                syncResult.getValue());
    }

    @Test
    void noServerFilesYetMeansAddEveryone(@TempDir final Path worldDirectory) {
        final List<String> sentCommands = new ArrayList<>();

        final OperationResult<List<String>> syncResult = new PlayerListSyncService(worldDirectory,
                consoleCommand -> {
                    sentCommands.add(consoleCommand);
                    return OperationResult.success("");
                }).syncPlayerLists(List.of("ItBeRiver"), List.of("ItBeRiver"));

        assertTrue(syncResult.isSuccess());
        assertEquals(List.of("whitelist add ItBeRiver", "op ItBeRiver"), sentCommands);
    }

    @Test
    void anUnreadableListSendsNothing(@TempDir final Path worldDirectory) throws IOException {
        Files.writeString(worldDirectory.resolve("whitelist.json"), "[ broken");
        final List<String> sentCommands = new ArrayList<>();

        final OperationResult<List<String>> syncResult = new PlayerListSyncService(worldDirectory,
                consoleCommand -> {
                    sentCommands.add(consoleCommand);
                    return OperationResult.success("");
                }).syncPlayerLists(List.of("ItBeRiver"), List.of());

        assertTrue(syncResult.isFailure());
        assertEquals("Whitelist not synced", syncResult.getError().getErrorTitle());
        assertEquals(List.of(), sentCommands);
    }
}
