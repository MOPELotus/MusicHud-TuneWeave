package indi.mopelotus.musichud.client.ui.pages.account;

import indi.mopelotus.musichud.ProjectIdentity;
import indi.mopelotus.musichud.client.services.music.QueueSubmissionGate;

import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;

/** One queue request at a time, bound to the initiating view, account and transport. */
record DailyQueueBatch(int size, IntFunction<QueueSubmissionGate.Submission> submit,
                       Executor ui, BooleanSupplier active, Consumer<Summary> finish) {
    /** Written only by the batch's UI callbacks. Never count unacknowledged sends as accepted. */
    static final class Summary {
        int accepted, submitted, rejected, unknown, unavailable, failed;
        boolean expired;
        String rejection;

        boolean hasErrors() { return rejected + unknown + unavailable + failed != 0; }
    }

    void start() { next(0, new Summary()); }

    private void next(int index, Summary summary) {
        if (!active.getAsBoolean()) return;
        if (index == size) {
            finish.accept(summary);
            return;
        }
        var request = submit.apply(index);
        request.result().whenComplete((result, error) -> ui.execute(() -> {
            if (!active.getAsBoolean()) return;
            if (!request.current().getAsBoolean()) {
                // No transport at admission still needs a useful hint. An old server's
                // reply must never update the new connection or continue its batch.
                if (result == QueueSubmissionGate.Result.REJECTED) summary.unavailable++;
                else summary.expired = true;
                finish.accept(summary);
                return;
            }
            if (error != null || result == null) summary.failed++;
            else switch (result) {
                case ACCEPTED -> summary.accepted++;
                case SUBMITTED -> summary.submitted++;
                case REJECTED -> summary.unavailable++;
                case SERVER_REJECTED -> {
                    String message = request.message().get();
                    if ((ProjectIdentity.MOD_ID + ".text.queueResultUnknown").equals(message)) summary.unknown++;
                    else {
                        summary.rejected++;
                        if (summary.rejection == null && message != null && !message.isBlank()) summary.rejection = message;
                    }
                }
                case EXPIRED -> {
                    summary.expired = true;
                    finish.accept(summary);
                    return;
                }
            }
            next(index + 1, summary);
        }));
    }
}
