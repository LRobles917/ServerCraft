package io.github.lrobles917.servercraft.server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.Service;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.runtime.CommandOutput;
import io.github.lrobles917.servercraft.runtime.CommandRunner;

/**
 * Every container call the server screen and the headless commands make: start, stop,
 * restart, status probes, log reading and tailing, and the RCON console — all through
 * the injectable {@link CommandRunner}, so the logic is unit-tested headless. Stop is
 * {@code compose stop}, which saves the world in seconds; nothing here ever runs
 * {@code compose down}, which would delete the container.
 */
public final class ContainerCommandService implements Service {

    private static final Pattern COLOUR_CODE = Pattern.compile("\u001B\\[[0-9;]*m");
    /**
     * The container name the generated compose.yaml pins.
     */
    static final String CONTAINER_NAME = "servercraft";

    /**
     * The playit.gg tunnel agent's container, present when a key is stored (#8).
     */
    static final String TUNNEL_AGENT_CONTAINER_NAME = "servercraft-playit";

    /**
     * Stopping can legitimately take minutes (world save).
     */
    private static final Duration COMMAND_TIMEOUT = Duration.ofMinutes(10);

    /**
     * The first start downloads the server image, which takes a while on a slow connection.
     */
    static final Duration START_TIMEOUT = Duration.ofMinutes(45);

    /**
     * What Podman and Docker print when a container doesn't exist. Any other failure
     * means the engine itself could not answer.
     */
    private static final Pattern MISSING_CONTAINER_ANSWER =
            Pattern.compile("no such|no container with", Pattern.CASE_INSENSITIVE);

    private final CommandRunner commandRunner;
    private final List<String> composeCommand;
    private final Path composeFile;

    /**
     * @param commandRunner  runs the commands, injectable for tests
     * @param composeCommand the Compose base, e.g. {@code [podman, compose]}; empty when
     *                       no runtime was found
     * @param composeFile    the generated compose.yaml
     */
    public ContainerCommandService(
            final CommandRunner commandRunner,
            final List<String> composeCommand,
            final Path composeFile) {
        this.commandRunner = Objects.requireNonNull(commandRunner, "commandRunner");
        this.composeCommand = List.copyOf(composeCommand);
        this.composeFile = Objects.requireNonNull(composeFile, "composeFile");
    }

    /**
     * Starts every service in compose.yaml. {@code --remove-orphans} removes a tunnel
     * agent left over from before its key was removed.
     *
     * @return success when the server is starting; the world saves on the next stop
     */
    public OperationResult<Void> startServer() {
        removeStoppedPodmanContainers();
        return runCompose(START_TIMEOUT, List.of("up", "-d", "--remove-orphans"), "The server did not start");
    }

    /**
     * Clears the way for podman-compose 1.6.0. When compose.yaml changed since the last
     * start (a different amount of RAM is enough), its {@code up} removes the network
     * container along with the changed one, doesn't create it again, and then waits
     * forever for it (#37). With no old container to replace, it never gets there.
     *
     * <p>Without {@code --force}, Podman refuses to remove a running container. The world
     * is in the data folder, not in the container. A failure here isn't reported: if it
     * matters, {@code up} fails right after with the reason.
     */
    private void removeStoppedPodmanContainers() {
        if (!"podman".equals(getRuntimeBinary())) {
            return;
        }
        commandRunner.run(COMMAND_TIMEOUT, List.of(
                "podman", "rm", "--ignore", TUNNEL_AGENT_CONTAINER_NAME, CONTAINER_NAME));
    }

    /**
     * @return success when the server saved its world and stopped (seconds, measured
     *         in #1)
     */
    public OperationResult<Void> stopServer() {
        return runCompose(COMMAND_TIMEOUT, List.of("stop"), "The server did not stop");
    }

    /**
     * @return success when the server saved its world and is starting again
     */
    public OperationResult<Void> restartServer() {
        return stopServer().flatMap(ignoredStop -> startServer());
    }

    /**
     * @return the runtime this service drives, "podman" or "docker"; "" when none was found
     */
    public String getRuntimeBinary() {
        return composeCommand.isEmpty() ? "" : composeCommand.getFirst();
    }

    /**
     * @return whether the container exists and runs; a missing container is "no", not
     *         an error, but an engine that doesn't answer is one
     */
    public OperationResult<Boolean> isContainerRunning() {
        return isNamedContainerRunning(CONTAINER_NAME);
    }

    /**
     * @return whether the playit.gg tunnel agent runs; no agent container is "no"
     */
    public OperationResult<Boolean> isTunnelAgentRunning() {
        return isNamedContainerRunning(TUNNEL_AGENT_CONTAINER_NAME);
    }

    private OperationResult<Boolean> isNamedContainerRunning(final String containerName) {
        if (composeCommand.isEmpty()) {
            return OperationResult.failure(noRuntimeError());
        }
        final List<String> command = new ArrayList<>(List.of(
                "inspect", "--format", "{{.State.Running}}", containerName));
        command.add(0, composeCommand.getFirst());
        final OperationResult<CommandOutput> commandResult =
                commandRunner.run(COMMAND_TIMEOUT, command);
        if (commandResult.isFailure()) {
            return OperationResult.failure(commandResult.getError());
        }
        final CommandOutput commandOutput = commandResult.getValue();
        if (commandOutput.exitCode() != 0
                && !MISSING_CONTAINER_ANSWER.matcher(commandOutput.output()).find()) {
            return OperationResult.failure(engineNotAnsweringError(commandOutput.output().trim()));
        }
        return OperationResult.success(
                commandOutput.exitCode() == 0 && commandOutput.output().trim().equals("true"));
    }

    /**
     * @param tailLineCount how many of the last lines to read
     * @return the server's recent log lines
     */
    public OperationResult<String> readServerLogTail(final int tailLineCount) {
        return runRuntime(List.of("logs", "--tail", String.valueOf(tailLineCount), CONTAINER_NAME),
                "The server log could not be read")
                .map(commandOutput -> commandOutput.output());
    }

    /**
     * Sends one console command over RCON, inside the container.
     *
     * @param consoleCommand the command, e.g. {@code list} or {@code say hello}
     * @return the command's answer, without the terminal colours rcon-cli adds
     */
    public OperationResult<String> sendConsoleCommand(final String consoleCommand) {
        final String trimmedCommand = Objects.requireNonNull(consoleCommand, "consoleCommand").trim();
        if (trimmedCommand.isEmpty()) {
            return OperationResult.failure(new UserFacingError(
                    "The console command is empty",
                    "Type a command such as 'list' or 'say hello' first.",
                    "",
                    "Try 'list' to see who is online."));
        }
        final List<String> runtimeArguments = new ArrayList<>();
        runtimeArguments.add("exec");
        runtimeArguments.add(CONTAINER_NAME);
        runtimeArguments.add("rcon-cli");
        runtimeArguments.addAll(List.of(trimmedCommand.split("\\s+")));
        return runRuntime(runtimeArguments, "The console command failed")
                .map(commandOutput -> COLOUR_CODE.matcher(commandOutput.output()).replaceAll("").trim());
    }

    /**
     * @return the container's memory usage line, e.g. "7.14GB / 10GB"; empty best-effort
     */
    public OperationResult<String> readMemoryUsage() {
        return runRuntime(List.of(
                "stats", "--no-stream", "--format", "{{.MemUsage}}", CONTAINER_NAME),
                "Memory usage could not be read")
                .map(commandOutput -> commandOutput.output().trim());
    }

    /**
     * Starts a live tail of the server log; the consumer receives each line as it is
     * written. The caller closes the handle when the screen hides or the app exits.
     *
     * @param lineConsumer receives every new log line, on the tail's own thread
     * @return the tail handle, or a readable error when the log could not be followed
     */
    public OperationResult<ServerLogTailer> followServerLog(final Consumer<String> lineConsumer) {
        Objects.requireNonNull(lineConsumer, "lineConsumer");
        if (composeCommand.isEmpty()) {
            return OperationResult.failure(noRuntimeError());
        }
        final List<String> command = List.of(
                composeCommand.getFirst(), "logs", "-f", "--tail", "200", CONTAINER_NAME);
        final ProcessBuilder processBuilder = new ProcessBuilder(command);
        processBuilder.redirectErrorStream(true);
        final Process logProcess;
        try {
            logProcess = processBuilder.start();
        } catch (final IOException startException) {
            return OperationResult.failure(new UserFacingError(
                    "The server log could not be followed",
                    "The container log could not be read live.",
                    startException.toString(),
                    "The server may not exist yet; press Start, then try again."));
        }
        Thread.ofVirtual().start(() -> {
            try (BufferedReader logLines = new BufferedReader(
                    new InputStreamReader(logProcess.getInputStream(), StandardCharsets.UTF_8))) {
                String logLine;
                while ((logLine = logLines.readLine()) != null) {
                    lineConsumer.accept(logLine);
                }
            } catch (final IOException ignoredEndOfLog) {
                // The tail was closed or the container went away; nothing to report.
            }
        });
        return OperationResult.success(new ServerLogTailer(logProcess));
    }

    private OperationResult<Void> runCompose(
            final Duration timeout, final List<String> composeArguments, final String failureTitle) {
        if (composeCommand.isEmpty()) {
            return OperationResult.failure(noRuntimeError());
        }
        final List<String> command = new ArrayList<>(composeCommand);
        command.add("-f");
        command.add(composeFile.toString());
        command.addAll(composeArguments);
        final OperationResult<CommandOutput> commandResult =
                commandRunner.run(timeout, command);
        if (commandResult.isFailure()) {
            return OperationResult.failure(commandResult.getError());
        }
        final CommandOutput commandOutput = commandResult.getValue();
        if (commandOutput.exitCode() != 0) {
            return OperationResult.failure(new UserFacingError(
                    failureTitle,
                    "'" + String.join(" ", composeArguments) + "' exited with "
                            + commandOutput.exitCode() + ".",
                    commandOutput.output().trim(),
                    "Read the log pane; parts of the server may still have come up."));
        }
        return OperationResult.success(null);
    }

    private OperationResult<CommandOutput> runRuntime(
            final List<String> runtimeArguments, final String failureTitle) {
        if (composeCommand.isEmpty()) {
            return OperationResult.failure(noRuntimeError());
        }
        final List<String> command = new ArrayList<>(runtimeArguments);
        command.add(0, composeCommand.getFirst());
        final OperationResult<CommandOutput> commandResult =
                commandRunner.run(COMMAND_TIMEOUT, command);
        if (commandResult.isFailure()) {
            return OperationResult.failure(commandResult.getError());
        }
        final CommandOutput commandOutput = commandResult.getValue();
        if (commandOutput.exitCode() != 0) {
            return OperationResult.failure(new UserFacingError(
                    failureTitle,
                    "'" + String.join(" ", runtimeArguments) + "' exited with "
                            + commandOutput.exitCode() + ".",
                    commandOutput.output().trim(),
                    "The container may not exist yet; press Start first."));
        }
        return OperationResult.success(commandOutput);
    }

    private UserFacingError engineNotAnsweringError(final String technicalDetail) {
        final String runtimeDisplayName = "podman".equals(getRuntimeBinary()) ? "Podman" : "Docker";
        return new UserFacingError(
                runtimeDisplayName + " isn't answering",
                runtimeDisplayName + " is installed, but it isn't answering.",
                technicalDetail,
                "podman".equals(getRuntimeBinary())
                        ? "Check that Podman works, then try again."
                        : "Make sure Docker is open and its engine is running, then try again.");
    }

    private static UserFacingError noRuntimeError() {
        return new UserFacingError(
                "No container runtime",
                "Neither Podman nor Docker was found on this machine.",
                "",
                "Install Podman (Linux) or Docker Desktop (Windows, macOS), then try again.");
    }
}
