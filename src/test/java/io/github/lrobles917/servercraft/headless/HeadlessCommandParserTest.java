package io.github.lrobles917.servercraft.headless;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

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
            final OperationResult<HeadlessCommand> result =
                    parser.parse(List.of(command.getCommandLineName()));

            assertTrue(result.isSuccess(), command.getCommandLineName() + " should parse");
            assertEquals(command, result.getValue());
        }
    }

    @Test
    void noArgumentsIsAUsageError() {
        final OperationResult<HeadlessCommand> result = new HeadlessCommandParser().parse(List.of());

        assertTrue(result.isFailure());
        assertTrue(result.getError().getSuggestedAction()
                .contains("servercraft --headless <up|down|status|logs|backup>"));
    }

    @Test
    void tooManyArgumentsIsAUsageError() {
        final OperationResult<HeadlessCommand> result =
                new HeadlessCommandParser().parse(List.of("status", "extra"));

        assertTrue(result.isFailure());
    }

    @Test
    void unknownCommandIsAUsageError() {
        final OperationResult<HeadlessCommand> result =
                new HeadlessCommandParser().parse(List.of("restart"));

        assertTrue(result.isFailure());
        assertTrue(result.getError().getErrorMessage().contains("restart"));
    }
}
