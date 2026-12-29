package uz.osoncode.zeebeorch.spring;

import io.camunda.client.api.CamundaFuture;
import io.camunda.client.api.command.ClientException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Tells when the orchestrator has an answer. Like Camunda's own futures, it fails with a {@link ClientException}.
 *
 * @param <R> Camunda's response.
 */
final class CamundaAnswerFuture<R> extends CompletableFuture<R> implements CamundaFuture<R> {

    static <R> CamundaAnswerFuture<R> of(CompletableFuture<Void> sent, Supplier<R> response) {
        CamundaAnswerFuture<R> future = new CamundaAnswerFuture<>();
        sent.whenComplete((nothing, error) -> future.settle(response, error));
        return future;
    }

    private void settle(Supplier<R> response, Throwable error) {
        if (error == null) {
            complete(response.get());
        } else {
            completeExceptionally(readable(error));
        }
    }

    private static ClientException readable(Throwable error) {
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        return cause instanceof ClientException known ? known : new ClientException(cause.getMessage(), cause);
    }

    @Override
    public R join() {
        try {
            return get();
        } catch (ExecutionException e) {
            throw readable(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ClientException("interrupted while waiting for the orchestrator", e);
        }
    }

    @Override
    public R join(long timeout, TimeUnit unit) {
        try {
            return get(timeout, unit);
        } catch (ExecutionException e) {
            throw readable(e.getCause());
        } catch (TimeoutException e) {
            throw new ClientException("the orchestrator has not answered in time", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ClientException("interrupted while waiting for the orchestrator", e);
        }
    }

    /** The answer goes on its way all the same. */
    @Override
    public boolean cancel(boolean mayInterrupt, Throwable cause) {
        return completeExceptionally(cause);
    }
}
