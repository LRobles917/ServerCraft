package io.github.lrobles917.servercraft.serverfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.download.CurseForgeFileService;
import io.github.lrobles917.servercraft.instance.InstanceFixtures;
import io.github.lrobles917.servercraft.instance.InstanceInfo;
import io.github.lrobles917.servercraft.instance.InstanceReaderService;
import io.github.lrobles917.servercraft.pack.ModClassificationService;
import io.github.lrobles917.servercraft.pack.ModReference;
import io.github.lrobles917.servercraft.pack.PackResolutionService;
import io.github.lrobles917.servercraft.pack.ResolvedPack;
import io.github.lrobles917.servercraft.pack.ServerFiles;

class ServerFilesBuildServiceTest {

    @TempDir
    private Path instanceDirectory;
    @TempDir
    private Path dataDirectory;
    private ServerFilesBuildService buildService;

    @BeforeEach
    void writeInstance() throws IOException {
        InstanceFixtures.writeOwnProfile(instanceDirectory);
        buildService = new ServerFilesBuildService(dataDirectory);
    }

    private OperationResult<BuiltServerFiles> build() {
        final InstanceInfo instance = new InstanceReaderService(instanceDirectory).readInstance().getValue();
        final ResolvedPack pack = new PackResolutionService(new ModClassificationService())
                .resolveInstance(instance, 21).getValue();
        return buildService.buildServerFiles(instance, pack);
    }

    private List<String> listEntries(final ServerFiles serverFiles) throws IOException {
        try (ZipFile zipFile = new ZipFile(buildService.findZip(serverFiles).toFile())) {
            return zipFile.stream().map(ZipEntry::getName).toList();
        }
    }

    @Test
    void theZipHasTheChosenModsAndConfigsAndNothingPrivate() throws IOException {
        final OperationResult<BuiltServerFiles> buildResult = build();

        assertTrue(buildResult.isSuccess(), () -> buildResult.getError().toString());
        final ServerFiles serverFiles = buildResult.getValue().serverFiles();
        assertEquals(List.of(
                "config/machines.toml",
                "config/nested/deep.json",
                "kubejs/server_scripts/recipes.js",
                "mods/big-machines-1.0.jar",
                "mods/machine-library-1.0.jar",
                "scripts/old.zs"), listEntries(serverFiles));
        assertTrue(Files.getPosixFilePermissions(buildService.findZip(serverFiles))
                .contains(PosixFilePermission.OTHERS_READ), "the container reads it as another user");
        assertEquals(CurseForgeFileService.computeSha1(buildService.findZip(serverFiles)),
                serverFiles.sha1().orElseThrow());
        try (ZipFile zipFile = new ZipFile(buildService.findZip(serverFiles).toFile())) {
            assertEquals("text of config/machines.toml", new String(zipFile.getInputStream(
                    zipFile.getEntry("config/machines.toml")).readAllBytes(), StandardCharsets.UTF_8));
            assertEquals("1:10", zipFile.getEntry("mods/big-machines-1.0.jar").getComment());
        }
    }

    @Test
    void buildingTwiceGivesTheSameZip() {
        assertEquals(build().getValue(), build().getValue());
    }

    @Test
    void aJarThatIsNotWhatCurseForgeInstalledStopsTheBuild() throws IOException {
        Files.writeString(instanceDirectory.resolve("mods/big-machines-1.0.jar"), "half a download");

        final OperationResult<BuiltServerFiles> buildResult = build();

        assertEquals("Big Machines is not the file CurseForge installed.", buildResult.getError().getErrorMessage());
        assertNothingLeft();

        Files.delete(instanceDirectory.resolve("mods/big-machines-1.0.jar"));
        assertEquals("Big Machines is missing from the instance.", build().getError().getErrorMessage());
        assertNothingLeft();
    }

    private void assertNothingLeft() throws IOException {
        final Path buildsFolder = dataDirectory.resolve("built-server-files");
        if (Files.isDirectory(buildsFolder)) {
            try (Stream<Path> leftovers = Files.list(buildsFolder)) {
                assertEquals(List.of(), leftovers.toList());
            }
        }
    }

    @Test
    void jarsPutInByHandGoAlongUnlessTheyAreForTheGameOnly() throws IOException {
        InstanceFixtures.writeModJar(instanceDirectory.resolve("mods/handmade.jar"), "handmade", false);
        InstanceFixtures.writeModJar(instanceDirectory.resolve("mods/hand-shader.jar"), "handshader", true);

        final BuiltServerFiles built = build().getValue();

        assertEquals(List.of("handmade.jar"), built.extraJarNames());
        assertTrue(listEntries(built.serverFiles()).contains("mods/handmade.jar"));
        assertFalse(listEntries(built.serverFiles()).contains("mods/hand-shader.jar"));
    }

    @Test
    void linksAreNotFollowed(@TempDir final Path otherFolder) throws IOException {
        Files.writeString(otherFolder.resolve("secret.txt"), "secret");
        Files.createSymbolicLink(instanceDirectory.resolve("config/link"), otherFolder);
        Files.createSymbolicLink(instanceDirectory.resolve("config/file-link"), otherFolder.resolve("secret.txt"));

        assertTrue(listEntries(build().getValue().serverFiles()).stream().noneMatch(name -> name.contains("link")));
    }

    @Test
    void modsAreTakenOutAndPutInWithoutBuildingAgain() throws IOException {
        final ServerFiles firstFiles = build().getValue().serverFiles();
        final ServerFiles smallerFiles = buildService.changeMods(firstFiles,
                Set.of(new ModReference(3, 30, "Machine Library")), List.of(), Path.of("")).getValue();

        assertFalse(listEntries(smallerFiles).contains("mods/machine-library-1.0.jar"));
        assertEquals(listEntries(firstFiles).size() - 1, listEntries(smallerFiles).size());

        final InstanceInfo instance = new InstanceReaderService(instanceDirectory).readInstance().getValue();
        final ServerFiles restoredFiles = buildService.changeMods(smallerFiles, Set.of(),
                instance.installedMods().stream().filter(mod -> mod.reference().projectId() == 3).toList(),
                instanceDirectory.resolve("mods")).getValue();
        assertEquals(firstFiles, restoredFiles);
    }

    @Test
    void onlyUnusedZipsAreDeleted() throws IOException {
        final ServerFiles usedFiles = build().getValue().serverFiles();
        final ServerFiles mountedFiles = buildService.changeMods(usedFiles,
                Set.of(new ModReference(3, 30, "Machine Library")), List.of(), Path.of("")).getValue();
        final ServerFiles unusedFiles = buildService.changeMods(usedFiles,
                Set.of(new ModReference(1, 10, "Big Machines")), List.of(), Path.of("")).getValue();
        Files.writeString(dataDirectory.resolve("compose.yaml"), "- " + buildService.findZip(mountedFiles));

        buildService.deleteUnusedZips(List.of(usedFiles));

        assertTrue(Files.exists(buildService.findZip(usedFiles)));
        assertTrue(Files.exists(buildService.findZip(mountedFiles)), "a running server still mounts it");
        assertFalse(Files.exists(buildService.findZip(unusedFiles).getParent()));
    }
}
