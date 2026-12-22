// servercraft: the JavaFX launcher app. Dependencies are limited to the JDK and
// JavaFX (plus JUnit for tests); see CLAUDE.md "Launcher".

plugins {
    application
    id("org.openjfx.javafxplugin") version "0.1.0"
}

group = "io.github.lrobles917"
version = "0.1.0"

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
    mainClass = "io.github.lrobles917.servercraft.ServerCraftApplication"
    applicationName = "servercraft"
    // JavaFX loads its native libraries itself; allow it so Java 25 doesn't warn on every start.
    applicationDefaultJvmArgs = listOf("--enable-native-access=javafx.graphics")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

tasks.test {
    useJUnitPlatform()
    systemProperty("servercraft.mainSourceDirectory", file("src/main/java").absolutePath)
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
