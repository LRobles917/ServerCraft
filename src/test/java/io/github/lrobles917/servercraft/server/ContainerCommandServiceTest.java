package io.github.lrobles917.servercraft.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.lrobles917.servercraft.core.OperationResult;
import io.github.lrobles917.servercraft.core.UserFacingError;
import io.github.lrobles917.servercraft.runtime.CommandOutput;
import io.github.lrobles917.servercraft.runtime.CommandRunner;
import org.junit.jupiter.api.Test;

/**
 * {@link ContainerCommandService}: the exact commands it builds, and errors that read
 * as messages, all against a fake runner.
 */
class ContainerCommandServiceTest {

    private static final Path COMPOSE_FILE = Path.of("/data/server/compose.yaml");

    private static final class RecordingRunner implements CommandRunner {
        private final Map<String, CommandOutput> answersByCommand = new HashMap<>();
        private final List<List<String>> recordedCommands = new ArrayList<>();
        private final List<Duration> recordedTimeouts = new ArrayList<>();

        @Override
        public OperationResult<CommandOutput> run(final Duration timeout, final List<String> command) {
            recordedCommands.add(command);
            recordedTimeouts.add(timeout);
            final CommandOutput answer = answersByCommand.get(String.join(" ", command));
            if (answer == null) {
                return OperationResult.failure(new UserFacingError(
                        "not on PATH", "'" + command.getFirst() + "' is missing", "", "install it"));
            }
            return OperationResult.success(answer);
        }
    }

    private static ContainerCommandService service(final RecordingRunner runner) {
        return new ContainerCommandService(runner, List.of("podman", "compose"), COMPOSE_FILE);
    }

    @Test
    void startRunsComposeUpDetachedOnTheGeneratedFile() {
        final RecordingRunner runner = new RecordingRunner();
        runner.answersByCommand.put("podman compose -f /data/server/compose.yaml up -d --remove-orphans",
                new CommandOutput(0, ""));

        final OperationResult<Void> startResult = service(runner).startServer();

        assertTrue(startResult.isSuccess());
        assertEquals(
                List.of("podman", "compose", "-f", "/data/server/compose.yaml", "up", "-d", "--remove-orphans"),
                runner.recordedCommands.getLast());
        assertEquals(ContainerCommandService.START_TIMEOUT, runner.recordedTimeouts.getLast(),
                "the first start may be downloading the image");
    }

    @Test
    void startClearsStoppedPodmanContainersFirstSoAChangedComposeFileCannotHangIt() {
        final RecordingRunner runner = new RecordingRunner();
        runner.answersByCommand.put("podman rm --ignore servercraft-playit servercraft",
                new CommandOutput(0, ""));
        runner.answersByCommand.put("podman compose -f /data/server/compose.yaml up -d --remove-orphans",
                new CommandOutput(0, ""));

        assertTrue(service(runner).startServer().isSuccess());

        assertEquals(2, runner.recordedCommands.size());
        assertEquals(List.of("podman", "rm", "--ignore", "servercraft-playit", "servercraft"),
                runner.recordedCommands.getFirst(), "never --force: a running server must stay");
    }

    @Test
    void containersThatCannotBeClearedDoNotStopTheStart() {
        final RecordingRunner runner = new RecordingRunner();
        runner.answersByCommand.put("podman rm --ignore servercraft-playit servercraft",
                new CommandOutput(2, "container is running"));
        runner.answersByCommand.put("podman compose -f /data/server/compose.yaml up -d --remove-orphans",
                new CommandOutput(0, ""));

        assertTrue(service(runner).startServer().isSuccess());
    }

    @Test
    void dockerReplacesChangedContainersItselfSoNothingIsClearedFirst() {
        final RecordingRunner runner = new RecordingRunner();
        runner.answersByCommand.put("docker compose -f /data/server/compose.yaml up -d --remove-orphans",
                new CommandOutput(0, ""));

        assertTrue(new ContainerCommandService(runner, List.of("docker", "compose"), COMPOSE_FILE)
                .startServer().isSuccess());

        assertEquals(1, runner.recordedCommands.size());
    }

    @Test
    void stopRunsComposeStopWhichSavesTheWorld() {
        final RecordingRunner runner = new RecordingRunner();
        runner.answersByCommand.put("podman compose -f /data/server/compose.yaml stop",
                new CommandOutput(0, "stopped\n"));

        final OperationResult<Void> stopResult = service(runner).stopServer();

        assertTrue(stopResult.isSuccess());
        assertEquals(
                List.of("podman", "compose", "-f", "/data/server/compose.yaml", "stop"),
                runner.recordedCommands.getFirst());
    }

    @Test
    void aFailingComposeCommandIsAReadableError() {
        final RecordingRunner runner = new RecordingRunner();
        runner.answersByCommand.put("podman compose -f /data/server/compose.yaml up -d --remove-orphans",
                new CommandOutput(1, "no such network"));

        final OperationResult<Void> startResult = service(runner).startServer();

        assertTrue(startResult.isFailure());
        assertEquals("The server did not start", startResult.getError().getErrorTitle());
        assertTrue(startResult.getError().getTechnicalDetail().contains("no such network"));
    }

    @Test
    void aMissingContainerCountsAsNotRunning() {
        final RecordingRunner exitedRunner = new RecordingRunner();
        exitedRunner.answersByCommand.put("podman inspect --format {{.State.Running}} servercraft",
                new CommandOutput(1, "Error: no container with name or ID"));
        final RecordingRunner stoppedRunner = new RecordingRunner();
        stoppedRunner.answersByCommand.put("podman inspect --format {{.State.Running}} servercraft",
                new CommandOutput(0, "false\n"));
        final RecordingRunner runningRunner = new RecordingRunner();
        runningRunner.answersByCommand.put("podman inspect --format {{.State.Running}} servercraft",
                new CommandOutput(0, "true\n"));

        assertEquals(false, service(exitedRunner).isContainerRunning().getValue());
        assertEquals(false, service(stoppedRunner).isContainerRunning().getValue());
        assertEquals(true, service(runningRunner).isContainerRunning().getValue());
    }

    @Test
    void anEngineThatDoesNotAnswerIsAnErrorNotAStoppedServer() {
        final RecordingRunner runner = new RecordingRunner();
        runner.answersByCommand.put("docker inspect --format {{.State.Running}} servercraft",
                new CommandOutput(1, "failed to connect to the docker API at"
                        + " npipe:////./pipe/dockerDesktopLinuxEngine; check if the path is correct"));
        final ContainerCommandService dockerService =
                new ContainerCommandService(runner, List.of("docker", "compose"), COMPOSE_FILE);

        final OperationResult<Boolean> runningResult = dockerService.isContainerRunning();

        assertTrue(runningResult.isFailure());
        assertEquals("Docker isn't answering", runningResult.getError().getErrorTitle());
        assertTrue(runningResult.getError().getTechnicalDetail().contains("npipe"));
    }

    @Test
    void theTunnelAgentIsCheckedByItsOwnContainer() {
        final RecordingRunner noAgentRunner = new RecordingRunner();
        noAgentRunner.answersByCommand.put("podman inspect --format {{.State.Running}} servercraft-playit",
                new CommandOutput(125, "Error: no such container servercraft-playit"));
        final RecordingRunner agentRunner = new RecordingRunner();
        agentRunner.answersByCommand.put("podman inspect --format {{.State.Running}} servercraft-playit",
                new CommandOutput(0, "true\n"));

        assertEquals(false, service(noAgentRunner).isTunnelAgentRunning().getValue());
        assertEquals(true, service(agentRunner).isTunnelAgentRunning().getValue());
        assertEquals("podman", service(agentRunner).getRuntimeBinary());
    }

    @Test
    void consoleCommandsGoThroughRconCli() {
        final RecordingRunner runner = new RecordingRunner();
        runner.answersByCommand.put("podman exec servercraft rcon-cli list",
                new CommandOutput(0, "There are 0 of a max of 20 players online\n\u001B[0m\n"));

        final OperationResult<String> listResult = service(runner).sendConsoleCommand("list");

        assertTrue(listResult.isSuccess());
        assertEquals("There are 0 of a max of 20 players online", listResult.getValue());
        assertEquals(
                List.of("podman", "exec", "servercraft", "rcon-cli", "list"),
                runner.recordedCommands.getFirst());
    }

    @Test
    void anEmptyConsoleCommandIsRefusedWithoutRunningAnything() {
        final RecordingRunner runner = new RecordingRunner();

        final OperationResult<String> emptyResult = service(runner).sendConsoleCommand("   ");

        assertTrue(emptyResult.isFailure());
        assertEquals("The console command is empty", emptyResult.getError().getErrorTitle());
        assertEquals(List.of(), runner.recordedCommands);
    }

    @Test
    void withoutARuntimeEveryCommandIsAReadableError() {
        final RecordingRunner runner = new RecordingRunner();
        final ContainerCommandService noRuntimeService =
                new ContainerCommandService(runner, List.of(), COMPOSE_FILE);

        assertTrue(noRuntimeService.startServer().isFailure());
        assertEquals("No container runtime", noRuntimeService.startServer().getError().getErrorTitle());
        assertEquals(List.of(), runner.recordedCommands);
    }

    @Test
    void theLogTailAsksForTheLastLines() {
        final RecordingRunner runner = new RecordingRunner();
        runner.answersByCommand.put("podman logs --tail 50 servercraft",
                new CommandOutput(0, "line 1\nline 2\n"));

        final OperationResult<String> tailResult = service(runner).readServerLogTail(50);

        assertTrue(tailResult.isSuccess());
        assertEquals("line 1\nline 2\n", tailResult.getValue());
    }
}
