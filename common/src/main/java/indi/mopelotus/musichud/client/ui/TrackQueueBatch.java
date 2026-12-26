package indi.mopelotus.musichud.client.ui;

import icyllis.modernui.mc.MuiModApi;
import indi.mopelotus.musichud.ProjectIdentity;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.services.music.MusicService;
import indi.mopelotus.musichud.client.services.music.QueueSubmissionGate;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;

/** One queue request at a time, bound to the initiating view, account and transport. */
public record TrackQueueBatch(int size, IntFunction<QueueSubmissionGate.Submission> submit,
                              Executor ui, BooleanSupplier active, Consumer<Summary> finish) {
    /** Written only by the batch's UI callbacks. Never count unacknowledged sends as accepted. */
    public static final class Summary {
        int accepted, submitted, rejected, unknown, unavailable, failed;
        boolean expired;
        String rejection;

        public boolean expired() { return expired; }

        public String message(int size) {
            String prefix = ProjectIdentity.MOD_ID + ".text.";
            var lines = new ArrayList<String>();
            if (accepted > 0) lines.add(I18n.get(prefix + "daily.accepted", accepted, size));
            if (submitted > 0) lines.add(I18n.get(prefix + "daily.sent", submitted, size));
            if (rejected > 0) {
                lines.add(I18n.get(prefix + "daily.rejected", rejected, size));
                if (rejection != null)
                    lines.add(rejection.startsWith(prefix) ? I18n.get(rejection) : rejection);
            }
            if (unknown > 0) lines.add(I18n.get(prefix + "queueResultUnknown"));
            if (unavailable > 0) lines.add(I18n.get(prefix + "queueConnectionNotReady"));
            if (failed > 0) lines.add(I18n.get(prefix + "musicPushError"));
            return String.join("\n", lines);
        }

        public boolean hasErrors() { return rejected + unknown + unavailable + failed != 0; }
    }

    public static void play(int size, IntFunction<MusicDetail> selection, BooleanSupplier active,
                            Consumer<Summary> finish) {
        new TrackQueueBatch(size, index -> {
            MusicDetail track = selection.apply(index);
            if (!active.getAsBoolean()) throw new CancellationException();
            return MusicService.getInstance().submitMusicToQueue(track, active);
        }, MuiModApi::postToUiThread, active, finish).start();
    }

    void start() { next(0, new Summary(), () -> true); }

    private void next(int index, Summary summary, BooleanSupplier transport) {
        if (!active.getAsBoolean()) return;
        if (!transport.getAsBoolean()) {
            summary.expired = true;
            finish.accept(summary);
            return;
        }
        if (index == size) {
            finish.accept(summary);
            return;
        }
        QueueSubmissionGate.Submission request;
        try {
            request = submit.apply(index);
        } catch (CancellationException changedScope) {
            if (active.getAsBoolean()) {
                summary.expired = true;
                finish.accept(summary);
            }
            return;
        } catch (RuntimeException invalidItem) {
            // Uni snapshots can have missing playback metadata. Keep later items in order.
            summary.failed++;
            ui.execute(() -> next(index + 1, summary, transport));
            return;
        }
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
            next(index + 1, summary, request.current());
        }));
    }
}
