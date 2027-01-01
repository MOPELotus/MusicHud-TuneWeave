package indi.mopelotus.musichud.client.ui.components;

import com.google.gson.Gson;
import icyllis.modernui.R;
import icyllis.modernui.core.Context;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.*;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.audio.NowPlayingInfo;
import indi.mopelotus.musichud.client.services.ConnectionManager;
import indi.mopelotus.musichud.client.services.tuneweave.RadioImport;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.ToastUtil;
import indi.mopelotus.musichud.network.RequestResponseManager;
import indi.mopelotus.musichud.network.payloads.requestResponseCycle.*;
import indi.mopelotus.musichud.server.playback.RadioLibrary.Track;
import indi.mopelotus.musichud.server.playback.RadioPlaylists;
import indi.mopelotus.musichud.server.playback.RadioSchedule.Empty;
import indi.mopelotus.musichud.server.playback.RadioPlaylists.*;
import net.minecraft.client.resources.language.I18n;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import static icyllis.modernui.view.ViewGroup.LayoutParams.*;

final class ServerPlaylistDialog {
    private static final int PAGE = 12;
    private final View owner;
    private final Context context;
    private final int generation = ConnectionManager.getInstance().getConnectionGeneration();
    private final LinearLayout body;
    private final ScrollView scroll;
    private final Modal modal;
    private final String source;
    private final int total;
    private List<Track> pending;
    private Book book;
    private boolean busy;

    private static String tr(String key, Object... args) {
        return I18n.get(MusicHud.MOD_ID + ".radio." + key, args);
    }

    static void open(View owner, String source, List<MusicDetail> items) {
        if (MusicHud.getConnectStatus() != MusicHud.ConnectStatus.CONNECTED) {
            ToastUtil.show(tr("offline"));
            return;
        }
        new ServerPlaylistDialog(owner, source, items);
    }

    private ServerPlaylistDialog(View owner, String source, List<MusicDetail> items) {
        this.owner = owner;
        this.source = source;
        total = items.size();
        context = owner.getContext();
        body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll = Modal.scrollable(body);
        modal = Modal.titled(context, tr("title"), scroll, new Modal.ActionButton(tr("close"), (b, m) -> m.dismiss()));
        label(tr("loading"));
        modal.show();
        busy = true;
        CompletableFuture.supplyAsync(() -> RadioImport.snapshot(items), MusicHud.EXECUTOR)
                .whenComplete((tracks, error) -> MuiModApi.postToUiThread(() -> {
                    busy = false;
                    if (!live()) return;
                    if (error != null || !source.isEmpty() && tracks.isEmpty()) {
                        reset();
                        label(tr("emptyImport"));
                        return;
                    }
                    pending = tracks;
                    send(Action.READ, -1, -1, null, List.of());
                }));
    }

    private boolean live() {
        return owner.isAttachedToWindow() && modal.isShowing()
                && generation == ConnectionManager.getInstance().getConnectionGeneration()
                && MusicHud.getConnectStatus() == MusicHud.ConnectStatus.CONNECTED;
    }

    private void send(Action action, int list, int track, Settings settings, List<Track> add) {
        send(action, list, track, settings, add, null);
    }

    private void send(Action action, int list, int track, Settings settings, List<Track> add, Options options) {
        if (!live() || busy) return;
        busy = true;
        Command command = new Command(action, book == null ? null : book.revision(), list, track, settings, add, options);
        CompletableFuture.supplyAsync(() -> RadioPlaylists.encode(command), MusicHud.EXECUTOR)
                .thenCompose(data -> {
                    if (generation != ConnectionManager.getInstance().getConnectionGeneration())
                        throw new IllegalStateException();
                    return RequestResponseManager.send(new RadioPlaylistRequest(data),
                            RadioPlaylistResponse.class, Duration.ofSeconds(15));
                }).thenApplyAsync(response -> new Gson().fromJson(response.data, Reply.class), MusicHud.EXECUTOR)
                .whenComplete((reply, error) -> MuiModApi.postToUiThread(() -> {
                    busy = false;
                    if (!live()) return;
                    if (error != null || reply == null || reply.book() == null) {
                        String reason = tr(error == null && reply != null ? reply.status() : "failed");
                        if (book == null || reply != null && "denied".equals(reply.status())) {
                            reset();
                            label(reason);
                        } else ToastUtil.show(reason);
                        return;
                    }
                    book = reply.book();
                    if (!"ok".equals(reply.status())) {
                        ToastUtil.show(tr(reply.status()));
                        if ("stale".equals(reply.status())) home();
                        return;
                    }
                    if (!add.isEmpty()) {
                        ToastUtil.show(tr("added", reply.added(), total == 0 ? add.size() : total));
                        pending = List.of();
                    }
                    if (action == Action.READ || action == Action.DELETE || action == Action.OPTIONS) home();
                    else detail(action == Action.CREATE ? book.playlists().size() - 1 : list,
                            Math.max(0, track + (action == Action.DOWN ? 1 : action == Action.UP ? -1 : 0)) / PAGE);
                }));
    }

    private void reset() {
        body.removeAllViews();
        scroll.scrollTo(0, 0);
    }

    private void label(String text) {
        body.addView(Modal.text(context, text, Theme.SECONDARY_TEXT_COLOR), MATCH_PARENT, WRAP_CONTENT);
    }

    private Button button(String caption, Runnable click) {
        Button button = new Button(context);
        button.setText(caption);
        button.setOnClickListener(v -> { if (live() && !busy) click.run(); });
        body.addView(button, MATCH_PARENT, WRAP_CONTENT);
        return button;
    }

    private void home() {
        reset();
        if (!pending.isEmpty()) label(tr("target", source, pending.size(), total));
        else label(tr("priority"));
        button(tr("new"), () -> edit(-1));
        if (pending.isEmpty()) button(tr("options"), this::options);
        for (int i = 0; i < book.playlists().size(); i++) {
            int index = i;
            var list = book.playlists().get(i);
            button(tr("entry", list.settings().name(), list.tracks().size())
                    + (list.settings().enabled() ? "" : " · " + tr("paused")), () -> {
                if (pending.isEmpty()) detail(index, 0);
                else send(Action.ADD, index, -1, null, pending);
            });
        }
    }

    private void detail(int index, int page) {
        reset();
        var list = book.playlists().get(index);
        var tracks = list.tracks();
        button(tr("back"), this::home);
        label(tr("entry", list.settings().name(), tracks.size()));
        button(tr("edit"), () -> edit(index));
        button(tr("playing"), () -> {
            var current = NowPlayingInfo.getInstance().getCurrentlyPlayingMusicDetail();
            var add = current == null ? List.<Track>of() : RadioImport.snapshot(List.of(current));
            if (add.isEmpty()) ToastUtil.show(tr("emptyImport"));
            else send(Action.ADD, index, -1, null, add);
        });
        int first = Math.min(page, Math.max(0, tracks.size() - 1) / PAGE) * PAGE;
        if (first > 0) button(tr("previous"), () -> detail(index, page - 1));
        for (int i = first; i < Math.min(first + PAGE, tracks.size()); i++) {
            int row = i;
            var item = tracks.get(i);
            button((i + 1) + "  " + item.name() + " · " + item.ref().split(":", 2)[0], () -> {
                reset();
                button(tr("back"), () -> detail(index, page));
                label(item.name());
                if (row > 0) button(tr("up"), () -> send(Action.UP, index, row, null, List.of()));
                if (row + 1 < tracks.size()) button(tr("down"), () -> send(Action.DOWN, index, row, null, List.of()));
                button(tr("remove"), () -> send(Action.REMOVE, index, row, null, List.of()));
            });
        }
        if (first + PAGE < tracks.size()) button(tr("next"), () -> detail(index, page + 1));
        button(tr("delete"), () -> {
            reset();
            label(tr("confirm", list.settings().name()));
            button(tr("back"), () -> detail(index, page));
            button(tr("delete"), () -> send(Action.DELETE, index, -1, null, List.of()));
        });
    }

    private EditText field(String key, String value) {
        label(tr(key));
        EditText text = new EditText(context, null, R.attr.editTextOutlinedStyle);
        text.setSingleLine();
        text.setText(value);
        body.addView(text, MATCH_PARENT, WRAP_CONTENT);
        return text;
    }

    private CheckBox check(String key, boolean value) {
        CheckBox box = new CheckBox(context);
        box.setText(tr(key));
        box.setChecked(value);
        body.addView(box, MATCH_PARENT, WRAP_CONTENT);
        return box;
    }

    private void options() {
        reset();
        var old = book.options();
        button(tr("back"), this::home);
        var zone = field("zone", old.zone());
        Button empty = button(tr(old.empty().name()), () -> {});
        empty.setTag(old.empty());
        empty.setOnClickListener(view -> {
            var modes = Empty.values();
            Empty value = modes[(((Empty) empty.getTag()).ordinal() + 1) % modes.length];
            empty.setTag(value);
            empty.setText(tr(value.name()));
        });
        var finish = check("finish", old.finishTrack());
        var priority = check("first", old.radioFirst());
        button(tr("save"), () -> {
            try {
                var settings = new Options(zone.getText().toString().strip(), (Empty) empty.getTag(),
                        finish.isChecked(), priority.isChecked());
                send(Action.OPTIONS, -1, -1, null, List.of(), settings);
            } catch (java.time.DateTimeException invalid) { ToastUtil.show(tr("badZone")); }
        });
    }

    private void edit(int index) {
        reset();
        Settings existing = index < 0 ? null : book.playlists().get(index).settings();
        button(tr("back"), () -> { if (index < 0) home(); else detail(index, 0); });
        var name = field("name", existing == null ? source : existing.name());
        label(book.options().zone());
        var hours = field("hours", existing == null ? "" : existing.hours());
        var days = field("days", existing == null ? "" : existing.weekdays());
        var dates = field("dates", existing == null ? "" : existing.dates());
        var shuffle = check("shuffle", existing != null && existing.shuffle());
        var enabled = check("enabled", existing == null || existing.enabled());
        button(tr(index < 0 && !pending.isEmpty() ? "createImport" : "save"), () -> {
            try {
                var settings = new Settings(name.getText().toString(), hours.getText().toString(),
                        dates.getText().toString(), days.getText().toString(), shuffle.isChecked(), enabled.isChecked());
                send(index < 0 ? Action.CREATE : Action.EDIT, index, -1, settings, pending);
            } catch (IllegalArgumentException bad) { ToastUtil.show(tr("invalid")); }
        });
    }
}
