// servercraft: the JavaFX launcher app. Dependencies are limited to the JDK and
// JavaFX (plus JUnit for tests); see CLAUDE.md "Launcher".

import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.inject.Inject
import org.gradle.process.ExecOperations

plugins {
    application
    id("org.openjfx.javafxplugin") version "0.1.0"
}

group = "io.github.lrobles917"
// -PinstallerVersion lets the installer checks build an "update" to install over this one.
version = providers.gradleProperty("installerVersion").getOrElse("1.1.0")

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

javafx {
    version = "25.0.5"
    modules = listOf("javafx.controls")
}

dependencies {
    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainModule = "io.github.lrobles917.servercraft"
    mainClass = "io.github.lrobles917.servercraft.ServerCraftMain"
    applicationName = "servercraft"
    // JavaFX loads its native libraries itself; allow it so Java 25 doesn't warn on every start.
    applicationDefaultJvmArgs = listOf("--enable-native-access=javafx.graphics")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

tasks.processResources {
    // The app reads its own version from here (AppVersionService), so it is only set above.
    val appVersionText = project.version.toString()
    inputs.property("appVersionText", appVersionText)
    filesMatching("**/version.txt") {
        expand("version" to appVersionText)
    }
    // The window's icon is the installers' icon.
    from("packaging/icon/servercraft.png") {
        into("io/github/lrobles917/servercraft")
    }
}

tasks.test {
    useJUnitPlatform()
    systemProperty("servercraft.mainSourceDirectory", file("src/main/java").absolutePath)
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// --- Installers -------------------------------------------------------------------------
// ./gradlew packageInstaller writes this OS's installer to dist/. jpackage only builds for
// the OS it runs on; .github/workflows/installers.yml runs this on each of them.

/** Bundles the app, JavaFX and a trimmed Java runtime into one installer, using jpackage. */
abstract class PackageInstallerTask : DefaultTask() {

    /** The app jar and its runtime dependencies, all of them modules. */
    @get:Classpath
    abstract val modulePath: ConfigurableFileCollection

    /** Icons, the macOS Info.plist and the Windows console launcher. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val packagingDirectory: DirectoryProperty

    @get:Nested
    abstract val packagingJava: Property<JavaLauncher>

    /** "msi", "rpm", "deb" or "dmg". */
    @get:Input
    abstract val installerType: Property<String>

    @get:Input
    abstract val appVersion: Property<String>

    /** The entry point as "module/class". */
    @get:Input
    abstract val mainModuleAndClass: Property<String>

    @get:Input
    abstract val jvmArguments: ListProperty<String>

    @get:OutputFile
    abstract val installerFile: RegularFileProperty

    @get:Inject
    abstract val execOperations: ExecOperations

    @TaskAction
    fun packageInstaller() {
        val outputDirectory = temporaryDir.resolve("output")
        outputDirectory.deleteRecursively()
        outputDirectory.mkdirs()
        val executableSuffix = if (installerType.get() == "msi") ".exe" else ""
        val jpackageBinary = packagingJava.get().metadata.installationPath
            .file("bin/jpackage$executableSuffix").asFile
        execOperations.exec {
            executable = jpackageBinary.path
            args(getCommonArguments(outputDirectory) + getPlatformArguments())
            // ./gradlew packageInstaller --info shows what WiX, rpmbuild and dpkg say.
            if (logger.isInfoEnabled) args("--verbose")
        }
        val builtInstaller = outputDirectory.listFiles().orEmpty()
            .singleOrNull { it.extension == installerType.get() }
            ?: throw GradleException("jpackage left no single .${installerType.get()} in $outputDirectory")
        val targetFile = installerFile.get().asFile
        targetFile.parentFile.mkdirs()
        Files.move(builtInstaller.toPath(), targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        logger.lifecycle("Installer written: $targetFile (${targetFile.length() / 1_000_000} MB)")
    }

    private fun getCommonArguments(outputDirectory: File): List<String> = listOf(
        "--type", installerType.get(),
        "--name", "ServerCraft",
        "--app-version", appVersion.get(),
        "--vendor", "ServerCraft",
        "--description", "Run a Vault Hunters server for your friends",
        "--module-path", modulePath.asPath,
        "--module", mainModuleAndClass.get(),
        "--dest", outputDirectory.path,
    ) + jvmArguments.get().flatMap { listOf("--java-options", it) }

    private fun getPlatformArguments(): List<String> = when (installerType.get()) {
        "msi" -> listOf(
            "--icon", getPackagingFile("icon/servercraft.ico"),
            "--win-per-user-install",
            // Not jpackage's default, %LOCALAPPDATA%\ServerCraft: that folder holds the download
            // cache (AppPathsService), and the uninstaller deletes the whole install folder.
            // One level only: WiX refuses a per-user package that makes a parent folder too.
            "--install-dir", "ServerCraftApp",
            "--win-menu",
            "--win-shortcut",
            // Never change this: it is how a newer installer finds and replaces an older one.
            "--win-upgrade-uuid", "fcfefb8f-7ec8-4e5a-a893-bd8584cd9ac3",
            "--add-launcher",
            "ServerCraft-headless=" + getPackagingFile("windows/ServerCraft-headless.properties"),
        )
        "dmg" -> listOf(
            "--icon", getPackagingFile("icon/servercraft.icns"),
            "--mac-package-identifier", "io.github.lrobles917.servercraft",
            "--resource-dir", getPackagingFile("macos"),
        )
        // JavaFX loads GTK and OpenGL from inside its jars, where jpackage can't see it.
        "rpm" -> getLinuxArguments("gtk3, libXtst, libXxf86vm, mesa-libGL")
        "deb" -> getLinuxArguments("libgtk-3-0, libxtst6, libxxf86vm1, libgl1") +
            listOf("--resource-dir", getPackagingFile("deb"))
        else -> throw GradleException("Unknown installer type: ${installerType.get()}")
    }

    private fun getLinuxArguments(packageDependencies: String): List<String> = listOf(
        "--icon", getPackagingFile("icon/servercraft.png"),
        "--linux-package-name", "servercraft",
        "--linux-shortcut",
        "--linux-menu-group", "Game;Utility;",
        "--linux-package-deps", packageDependencies,
    )

    private fun getPackagingFile(relativePath: String): String =
        packagingDirectory.get().asFile.resolve(relativePath).path
}

tasks.register<PackageInstallerTask>("packageInstaller") {
    group = "distribution"
    description = "Writes this OS's installer to dist/ (Linux: -PinstallerType=rpm or deb)."

    val operatingSystemName = System.getProperty("os.name").lowercase()
    val platformName = when {
        operatingSystemName.contains("win") -> "windows"
        operatingSystemName.contains("mac") -> "macos"
        else -> "linux"
    }
    val chosenType = when (platformName) {
        "windows" -> "msi"
        "macos" -> "dmg"
        else -> providers.gradleProperty("installerType").getOrElse("rpm")
    }
    val isArm = System.getProperty("os.arch") == "aarch64"
    val architectureName = when (chosenType) {
        "rpm" -> if (isArm) "aarch64" else "x86_64"
        "deb" -> if (isArm) "arm64" else "amd64"
        else -> if (isArm) "arm64" else "x64"
    }

    modulePath.from(tasks.jar, configurations.runtimeClasspath)
    packagingDirectory = layout.projectDirectory.dir("packaging")
    // Always Eclipse Temurin: a Linux distro's own JDK links its config and certificates to
    // paths outside the JDK, so an installer built from it breaks on other distros.
    packagingJava = javaToolchains.launcherFor {
        languageVersion = JavaLanguageVersion.of(25)
        vendor = JvmVendorSpec.ADOPTIUM
    }
    installerType = chosenType
    appVersion = project.version.toString()
    mainModuleAndClass = application.mainModule.zip(application.mainClass) { module, mainClass ->
        "$module/$mainClass"
    }
    jvmArguments = application.applicationDefaultJvmArgs.toList()
    installerFile = layout.projectDirectory.file(
        "dist/ServerCraft-${project.version}-$platformName-$architectureName.$chosenType")
}
