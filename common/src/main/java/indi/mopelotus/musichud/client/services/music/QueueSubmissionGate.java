package indi.mopelotus.musichud.client.services.music;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** One queue action belongs to the connection and account where it was requested; never replay it. */
public final class QueueSubmissionGate {
    public enum Result {
        SUBMITTED, ACCEPTED, REJECTED, SERVER_REJECTED, EXPIRED;
        public boolean submitted() { return this == SUBMITTED || this == ACCEPTED; }
    }
    public record Scope(Object connection, Object player, int generation, Object account) {
        boolean same(Scope other) {
            return connection != null && player != null && other != null
                    && connection == other.connection && player == other.player
                    && generation == other.generation && account == other.account;
        }
    }
    public record Submission(CompletableFuture<Result> result, BooleanSupplier current, Supplier<String> message) {
        public Submission(CompletableFuture<Result> result, BooleanSupplier current) { this(result, current, () -> ""); }
    }
    private final Object owner;
    private final Executor client;
    private final Supplier<Scope> scope;
    private final BooleanSupplier ready;

    public QueueSubmissionGate(Object owner, Executor client, Supplier<Scope> scope, BooleanSupplier ready) {
        this.owner = owner; this.client = client; this.scope = scope; this.ready = ready;
    }

    public Submission submit(Runnable send) {
        Scope expected = scope.get();
        BooleanSupplier current = () -> expected.same(scope.get());
        var result = new CompletableFuture<Result>();
        try {
            client.execute(() -> {
                try {
                    Result outcome;
                    synchronized (owner) {
                        if (!current.getAsBoolean() || !ready.getAsBoolean()) outcome = Result.REJECTED;
                        else {
                            send.run();
                            outcome = Result.SUBMITTED;
                        }
                    }
                    // Never run future callbacks under the connection owner's lock.
                    // Submitted to the transport, not acknowledged by the server queue.
                    result.complete(outcome);
                } catch (RuntimeException error) { result.completeExceptionally(error); }
            });
        } catch (RuntimeException error) { result.completeExceptionally(error); }
        return new Submission(result, current);
    }

    /** Preserve admission ordering, but do not report success before the server acknowledges it. */
    public Submission submitAcknowledged(Supplier<CompletableFuture<indi.mopelotus.musichud.beans.music.actions.MessagedResult<Void>>> send) {
        var response = new CompletableFuture<indi.mopelotus.musichud.beans.music.actions.MessagedResult<Void>>();
        var message = new java.util.concurrent.atomic.AtomicReference<>("");
        Submission admission = submit(() -> send.get().whenComplete((value, error) -> {
            if (error != null) response.completeExceptionally(error); else response.complete(value);
        }));
        var result = admission.result().thenCompose(outcome -> {
            if (outcome != Result.SUBMITTED) return CompletableFuture.completedFuture(outcome);
            return response.handle((value, error) -> {
                if (!admission.current().getAsBoolean()) return Result.EXPIRED;
                if (error != null) {
                    message.set(indi.mopelotus.musichud.ProjectIdentity.MOD_ID + ".text.queueResultUnknown");
                    return Result.SERVER_REJECTED;
                }
                message.set(value.message());
                return value.actionResult() == indi.mopelotus.musichud.beans.music.actions.ActionResult.SUCCESS
                        ? Result.ACCEPTED : Result.SERVER_REJECTED;
            });
        });
        return new Submission(result, admission.current(), message::get);
    }
}
