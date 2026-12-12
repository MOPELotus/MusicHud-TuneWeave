package indi.mopelotus.musichud.client.ui.pages.account;

import indi.mopelotus.musichud.client.services.music.QueueSubmissionGate;

import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

/** One queue request at a time, bound to the initiating view, account and transport. */
record DailyQueueBatch(int size, IntFunction<QueueSubmissionGate.Submission> submit,
                       Executor ui, BooleanSupplier active, IntConsumer finish) {
    void start() { next(0, 0); }

    private void next(int index, int sent) {
        if (!active.getAsBoolean()) return;
        if (index == size) {
            finish.accept(sent);
            return;
        }
        var request = submit.apply(index);
        request.result().whenComplete((result, error) -> ui.execute(() -> {
            if (!active.getAsBoolean()) return;
            if (!request.current().getAsBoolean()) {
                finish.accept(sent);
                return;
            }
            boolean ok = error == null && result == QueueSubmissionGate.Result.SUBMITTED;
            next(index + 1, ok ? sent + 1 : sent);
        }));
    }
}
