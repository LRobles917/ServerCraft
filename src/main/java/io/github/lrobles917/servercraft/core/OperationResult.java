package io.github.lrobles917.servercraft.core;

import java.util.Objects;
import java.util.function.Function;

/**
 * The outcome of a Service call: either a value or a {@link UserFacingError}, never an
 * exception. Services return this at their boundaries so nothing they do can throw into
 * the UI or the headless entry point.
 *
 * @param <T> the type of the value on success
 */
public final class OperationResult<T> {

    private final T resultValue;
    private final UserFacingError resultError;

    private OperationResult(final T resultValue, final UserFacingError resultError) {
        this.resultValue = resultValue;
        this.resultError = resultError;
    }

    /**
     * @param resultValue the value; may be null only for {@code OperationResult<Void>}
     */
    public static <T> OperationResult<T> success(final T resultValue) {
        return new OperationResult<>(resultValue, null);
    }

    /**
     * @param resultError the error to report to the user
     */
    public static <T> OperationResult<T> failure(final UserFacingError resultError) {
        return new OperationResult<>(null, Objects.requireNonNull(resultError, "resultError"));
    }

    public boolean isSuccess() {
        return resultError == null;
    }

    public boolean isFailure() {
        return resultError != null;
    }

    /**
     * @return the value
     * @throws IllegalStateException if this result is a failure; check {@link #isSuccess()} first
     */
    public T getValue() {
        if (isFailure()) {
            throw new IllegalStateException("getValue() on a failed result: " + resultError);
        }
        return resultValue;
    }

    /**
     * @return the error
     * @throws IllegalStateException if this result is a success; check {@link #isFailure()} first
     */
    public UserFacingError getError() {
        if (isSuccess()) {
            throw new IllegalStateException("getError() on a successful result");
        }
        return resultError;
    }

    /**
     * Transforms the value of a success; a failure passes through unchanged. An exception
     * thrown by the transformation becomes a failure instead of escaping.
     */
    public <R> OperationResult<R> map(final Function<? super T, ? extends R> valueTransformation) {
        if (isFailure()) {
            return failure(resultError);
        }
        try {
            return success(valueTransformation.apply(resultValue));
        } catch (final RuntimeException transformationException) {
            return failure(UserFacingError.fromUnexpectedThrowable(transformationException));
        }
    }

    /**
     * Chains another operation that can itself fail; a failure passes through unchanged.
     * An exception thrown by the next operation becomes a failure instead of escaping.
     */
    public <R> OperationResult<R> flatMap(final Function<? super T, OperationResult<R>> nextOperation) {
        if (isFailure()) {
            return failure(resultError);
        }
        try {
            return Objects.requireNonNull(nextOperation.apply(resultValue), "next operation returned null");
        } catch (final RuntimeException operationException) {
            return failure(UserFacingError.fromUnexpectedThrowable(operationException));
        }
    }

    @Override
    public String toString() {
        return isSuccess() ? "Success[" + resultValue + "]" : "Failure[" + resultError + "]";
    }
}
