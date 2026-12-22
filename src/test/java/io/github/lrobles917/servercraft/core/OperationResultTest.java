package io.github.lrobles917.servercraft.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * {@link OperationResult}: the success/failure contract every Service relies on.
 */
class OperationResultTest {

    @Test
    void successCarriesTheValue() {
        final OperationResult<String> result = OperationResult.success("value");

        assertTrue(result.isSuccess());
        assertFalse(result.isFailure());
        assertEquals("value", result.getValue());
    }

    @Test
    void successAllowsNullForVoidResults() {
        final OperationResult<Void> result = OperationResult.success(null);

        assertTrue(result.isSuccess());
        assertNull(result.getValue());
    }

    @Test
    void failureCarriesTheErrorAndRefusesNull() {
        final UserFacingError error = new UserFacingError("title", "message", "detail", "action");
        final OperationResult<String> result = OperationResult.failure(error);

        assertTrue(result.isFailure());
        assertSame(error, result.getError());
        assertThrows(NullPointerException.class, () -> OperationResult.failure(null));
    }

    @Test
    void accessorsRefuseTheWrongSide() {
        final OperationResult<String> success = OperationResult.success("value");
        final OperationResult<String> failure =
                OperationResult.failure(new UserFacingError("t", "m", "d", "a"));

        assertThrows(IllegalStateException.class, success::getError);
        assertThrows(IllegalStateException.class, failure::getValue);
    }

    @Test
    void mapTransformsSuccessAndPassesFailureThrough() {
        final UserFacingError error = new UserFacingError("t", "m", "d", "a");
        final OperationResult<Integer> mappedSuccess =
                OperationResult.<String>success("4").map(Integer::parseInt);
        final OperationResult<Integer> mappedFailure =
                OperationResult.<String>failure(error).map(Integer::parseInt);

        assertEquals(4, mappedSuccess.getValue());
        assertSame(error, mappedFailure.getError());
    }

    @Test
    void mapTurnsAnExceptionIntoAFailure() {
        final OperationResult<Integer> mapped =
                OperationResult.<String>success("not a number").map(Integer::parseInt);

        assertTrue(mapped.isFailure());
        assertEquals("Something went wrong", mapped.getError().getErrorTitle());
    }

    @Test
    void flatMapChainsOperationsAndPassesFailureThrough() {
        final UserFacingError error = new UserFacingError("t", "m", "d", "a");
        final OperationResult<Integer> chained =
                OperationResult.<String>success("4").flatMap(value -> OperationResult.success(4));
        final OperationResult<Integer> unchanged =
                OperationResult.<String>failure(error).flatMap(value -> OperationResult.success(4));

        assertEquals(4, chained.getValue());
        assertSame(error, unchanged.getError());
    }
}
