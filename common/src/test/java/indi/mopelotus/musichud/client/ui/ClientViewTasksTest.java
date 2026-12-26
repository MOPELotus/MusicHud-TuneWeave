package indi.mopelotus.musichud.client.ui;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class ClientViewTasksTest {
    private final ArrayDeque<Runnable> ui = new ArrayDeque<>();
    private Object account = new Object();
    private final ScopedViewTasks tasks = new ScopedViewTasks(Runnable::run, ui::add, () -> account,
            new ScopedViewTasks.Prepare() {
                public <T> Supplier<T> capture(Supplier<T> request) { return request; }
            });

    @Test void loginRestorationRefreshesOnlyTheStaleAccountOnce() {
        tasks.attach();
        ClientViewTasks.scheduleRefresh(tasks, ui::add, () -> fail("Unchanged account"));
        ui.remove().run();
        var old = tasks.capture();
        account = new Object();
        ClientViewTasks.scheduleRefresh(tasks, ui::add, tasks::attach);
        ClientViewTasks.scheduleRefresh(tasks, ui::add, () -> fail("Duplicate refresh"));
        while (!ui.isEmpty()) ui.remove().run();
        assertTrue(tasks.isCurrent());
        assertFalse(tasks.isCurrent(old));
        assertSame(account, tasks.capture().account());
    }

    @Test void lateLoginSignalCannotRefreshDetachedReattachedOrAlreadyReloadedViews() {
        tasks.attach();
        account = new Object();
        ClientViewTasks.scheduleRefresh(tasks, ui::add, () -> fail("Old lifetime"));
        tasks.detach();
        ClientViewTasks.scheduleRefresh(tasks, ui::add, () -> fail("Detached"));
        tasks.attach();
        account = new Object();
        ui.remove().run();
        assertTrue(ui.isEmpty());
        ClientViewTasks.scheduleRefresh(tasks, ui::add, () -> fail("Superseded reload"));
        tasks.<Boolean>load(ignored -> true, result -> assertTrue(result), error -> fail(error));
        while (!ui.isEmpty()) ui.remove().run();
        assertTrue(tasks.canMutate());
    }
}
