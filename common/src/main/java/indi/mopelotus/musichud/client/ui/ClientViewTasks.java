package indi.mopelotus.musichud.client.ui;

import icyllis.modernui.mc.MuiModApi;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.services.LoginService;
import indi.mopelotus.musichud.interfaces.Unregister;
import indi.mopelotus.musichud.client.services.music.MusicEntityCache;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;

import java.util.concurrent.Executor;

public final class ClientViewTasks {
    private ClientViewTasks() {}
    public static ScopedViewTasks create() {
        return new ScopedViewTasks(MusicHud.EXECUTOR, MuiModApi::postToUiThread,
                MusicEntityCache::captureGeneration, TuneWeaveClientService.getInstance()::prepareViewRequest);
    }

    /** Session restoration can finish while a library page is already visible. */
    public static Unregister refreshOnLogin(ScopedViewTasks tasks, Runnable refresh) {
        return LoginService.getInstance().addLoginStateListener(ignored ->
                scheduleRefresh(tasks, MuiModApi::postToUiThread, refresh));
    }

    static void scheduleRefresh(ScopedViewTasks tasks, Executor ui, Runnable refresh) {
        var previous = tasks.capture();
        if (previous == null) return;
        ui.execute(() -> {
            if (tasks.capture() == previous && !tasks.isCurrent(previous)) refresh.run();
        });
    }
}
