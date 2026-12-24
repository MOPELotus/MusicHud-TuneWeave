package indi.mopelotus.musichud.client.ui;

import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.Toast;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.services.music.MusicEntityCache;
import indi.mopelotus.musichud.client.services.music.MusicService;
import indi.mopelotus.musichud.client.services.music.QueueSubmissionGate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Queue feedback belongs to the clicked view lifetime, account and screen. */
public final class QueueSubmissionFeedback {
    private QueueSubmissionFeedback() {}

    public static void submit(View view, MusicDetail music) {
        if (!view.isAttachedToWindow()) return;
        Object account = MusicEntityCache.captureGeneration();
        Object screen = Minecraft.getInstance().gui.screen();
        var origin = Minecraft.getInstance().getConnection();
        var transport = origin == null ? null : origin.getConnection();
        var attached = new AtomicBoolean(true);
        var listener = new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View ignored) {}
            public void onViewDetachedFromWindow(View ignored) { attached.set(false); }
        };
        view.addOnAttachStateChangeListener(listener);
        var request = MusicService.getInstance().submitMusicToQueue(music,
                () -> account == MusicEntityCache.captureGeneration());
        observe(request, MuiModApi::postToUiThread,
                () -> attached.get() && view.isAttachedToWindow()
                        && account == MusicEntityCache.captureGeneration()
                        && screen == Minecraft.getInstance().gui.screen()
                        && (transport == null || transport.isConnected()),
                result -> {
                    String message = request.message().get();
                    String key = switch (result) {
                        case SUBMITTED -> ".text.queueRequestSubmitted";
                        case ACCEPTED -> ".text.queueRequestAccepted";
                        case SERVER_REJECTED -> ".text.musicPushError";
                        case REJECTED, EXPIRED -> ".text.queueConnectionNotReady";
                    };
                    String text = message == null || message.isBlank() ? I18n.get(MusicHud.MOD_ID + key)
                            : message.startsWith(MusicHud.MOD_ID + ".") ? I18n.get(message) : message;
                    ToastUtil.showOnUiThread(Toast.makeText(view.getContext(), text, Toast.LENGTH_SHORT));
                }, () -> view.removeOnAttachStateChangeListener(listener));
    }

    static void observe(QueueSubmissionGate.Submission request, Executor ui, BooleanSupplier visible,
                        Consumer<QueueSubmissionGate.Result> feedback, Runnable settled) {
        request.result().whenComplete((result, error) -> ui.execute(() -> {
            try {
                if (!visible.getAsBoolean()) return;
                var outcome = error == null ? result : QueueSubmissionGate.Result.REJECTED;
                // A rejected transport must still explain failure on the current page.
                if (!request.current().getAsBoolean() && outcome != QueueSubmissionGate.Result.REJECTED) return;
                feedback.accept(outcome);
            } finally { settled.run(); }
        }));
    }
}
