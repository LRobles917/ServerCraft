package io.github.lrobles917.servercraft.headless;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import io.github.lrobles917.servercraft.core.OperationResult;
import org.junit.jupiter.api.Test;

/**
 * {@link HeadlessCommandParser}: every known command parses, everything else is a usage
 * error.
 */
class HeadlessCommandParserTest {

    @Test
    void everyCommandNameParses() {
        final HeadlessCommandParser parser = new HeadlessCommandParser();

        for (final HeadlessCommand command : HeadlessCommand.values()) {
            final OperationResult<HeadlessInvocation> result =
                    parser.parse(List.of(command.getCommandLineName()));

            assertTrue(result.isSuccess(), command.getCommandLineName() + " should parse");
            assertEquals(new HeadlessInvocation(command, OptionalInt.empty(), Optional.empty()), result.getValue());
        }
    }

    @Test
    void noArgumentsIsAUsageError() {
        final OperationResult<HeadlessInvocation> result = new HeadlessCommandParser().parse(List.of());

        assertTrue(result.isFailure());
        assertTrue(result.getError().getSuggestedAction()
                .contains("servercraft --headless <up|down|status|logs|backup|profiles>"));
    }

    @Test
    void tooManyArgumentsIsAUsageError() {
        final OperationResult<HeadlessInvocation> result =
                new HeadlessCommandParser().parse(List.of("status", "extra"));

        assertTrue(result.isFailure());
    }

    @Test
    void unknownCommandIsAUsageError() {
        final OperationResult<HeadlessInvocation> result =
                new HeadlessCommandParser().parse(List.of("restart"));

        assertTrue(result.isFailure());
        assertTrue(result.getError().getErrorMessage().contains("restart"));
    }

    @Test
    void upTakesAMemoryAmountInEitherForm() {
        final HeadlessCommandParser parser = new HeadlessCommandParser();

        assertEquals(new HeadlessInvocation(HeadlessCommand.UP, OptionalInt.of(10), Optional.empty()),
                parser.parse(List.of("up", "--memory", "10G")).getValue());
        assertEquals(new HeadlessInvocation(HeadlessCommand.UP, OptionalInt.of(9), Optional.empty()),
                parser.parse(List.of("--memory=9g", "up")).getValue());
    }

    @Test
    void upTakesAServerNameInEitherForm() {
        final HeadlessCommandParser parser = new HeadlessCommandParser();

        assertEquals(new HeadlessInvocation(HeadlessCommand.UP, OptionalInt.of(10), Optional.of("Second world")),
                parser.parse(List.of("up", "--profile", "Second world", "--memory", "10G")).getValue());
        assertEquals(new HeadlessInvocation(HeadlessCommand.UP, OptionalInt.empty(), Optional.of("second")),
                parser.parse(List.of("--profile=second", "up")).getValue());
        assertTrue(parser.parse(List.of("up", "--profile")).isFailure());
        assertTrue(parser.parse(List.of("down", "--profile", "second")).getError().getErrorMessage()
                .contains("only applies to up"));
    }

    @Test
    void aBadMemoryFlagIsAUsageError() {
        final HeadlessCommandParser parser = new HeadlessCommandParser();

        assertTrue(parser.parse(List.of("up", "--memory")).isFailure());
        assertTrue(parser.parse(List.of("up", "--memory", "lots")).isFailure());
        assertTrue(parser.parse(List.of("up", "--memory", "64G")).isFailure());
        final OperationResult<HeadlessInvocation> statusWithMemory =
                parser.parse(List.of("status", "--memory", "8G"));
        assertTrue(statusWithMemory.isFailure());
        assertTrue(statusWithMemory.getError().getErrorMessage().contains("only applies to up"));
    }
}
