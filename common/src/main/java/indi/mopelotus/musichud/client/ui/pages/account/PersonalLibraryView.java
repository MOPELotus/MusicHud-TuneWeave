package indi.mopelotus.musichud.client.ui.pages.account;

import icyllis.modernui.core.Context;
import icyllis.modernui.mc.ui.ClampingScrollView;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.text.TextPaint;
import icyllis.modernui.text.TextUtils;
import icyllis.modernui.widget.*;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.client.services.tuneweave.*;
import indi.mopelotus.musichud.client.ui.*;
import indi.mopelotus.musichud.client.ui.components.*;
import indi.mopelotus.musichud.client.ui.layouts.*;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import net.minecraft.client.resources.language.I18n;
import java.util.List;

/** Account catalogs use the same upstream cards and rows as search, with a bounded visible window. */
public final class PersonalLibraryView extends LinearLayout implements RouterContainer.RouteAware {
    private boolean routeActive;
    private final ScopedViewTasks tasks = ClientViewTasks.create();
    private final TuneWeavePlatform platform;
    private final TuneWeavePersonalLibrary.Kind kind;
    private final TuneWeavePersonalLibrary.Entry collection;
    private final LinearLayout content;
    private FlexWrapLayout pendingCardReveal;
    private boolean submissionDeletionSupported;
    private List<TuneWeavePersonalLibrary.Entry> currentEntries = List.of();
    private record LibraryPage(java.util.Set<String> capabilities, List<TuneWeavePersonalLibrary.Entry> entries) {}
    private final TextView status;
    private final TuneWeaveClientService service = TuneWeaveClientService.getInstance();
    PersonalLibraryView(Context context, TuneWeavePlatform platform, TuneWeavePersonalLibrary.Kind kind) {
        this(context, platform, kind, null);
    }
    public PersonalLibraryView(Context context, TuneWeavePlatform platform, TuneWeavePersonalLibrary.Kind kind,
                                TuneWeavePersonalLibrary.Entry collection) {
        super(context); this.platform = platform; this.kind = kind; this.collection = collection;
        setOrientation(VERTICAL);
        String section = I18n.get(MusicHud.MOD_ID + ".library." + kind.key());
        LinearLayout header = AccountChrome.toolbar(context, section, this::load);
        if (collection != null && collection.resourceKind().equals("digital_album") && platform == TuneWeavePlatform.MIGU) {
            ToggleSubscribeButton subscription = new ToggleSubscribeButton(context);
            subscription.bindState(new indi.mopelotus.musichud.beans.state.ISubscribeState<TuneWeavePersonalLibrary.Entry>() {
                public long getBeanId() { return collection.occurrence(); }
                private <T> java.util.concurrent.CompletableFuture<T> request(java.util.function.Supplier<T> action) {
                    return java.util.concurrent.CompletableFuture.supplyAsync(service.prepareViewRequest(action), MusicHud.EXECUTOR);
                }
                public java.util.concurrent.CompletableFuture<Boolean> isSupported() {
                    return request(() -> service.capabilities(platform).contains("digital_album_subscription_write"));
                }
                public java.util.concurrent.CompletableFuture<Boolean> isSubscribed() {
                    return request(() -> service.loadPersonalLibrary(platform, TuneWeavePersonalLibrary.Kind.DIGITAL_ALBUMS)
                            .stream().anyMatch(item -> item.reference().equals(collection.reference())));
                }
                private java.util.concurrent.CompletableFuture<Void> modify(boolean subscribed) {
                    return request(() -> { service.setDigitalAlbumSubscribed(collection, subscribed); return null; });
                }
                public java.util.concurrent.CompletableFuture<Void> subscribe() { return modify(true); }
                public java.util.concurrent.CompletableFuture<Void> unsubscribe() { return modify(false); }
                public indi.mopelotus.musichud.interfaces.Unregister onOthersModify(java.util.function.Consumer<Boolean> listener) {
                    // Each detail page owns one control; reattachment always reloads the account catalog.
                    return () -> {};
                }
            });
            header.addView(subscription, new LayoutParams(dp(40), dp(40)));
        }
        ClampingScrollView scroll = new ClampingScrollView(context);
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(VERTICAL);
        scroll.addView(body, new ScrollView.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        addView(AccountChrome.route(header, scroll), new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        if (collection != null) {
            LinearLayout identity = new LinearLayout(context);
            identity.setGravity(Gravity.CENTER_VERTICAL);
            identity.setPadding(dp(6), dp(4), dp(6), dp(16));
            UrlImageView artwork = new UrlImageView(context);
            artwork.setCornerRadius(dp(12));
            artwork.loadUrl(collection.coverUrl().isBlank() ? MusicHud.ICON_BASE64 : collection.coverUrl());
            identity.addView(artwork, new LayoutParams(dp(96), dp(96)));
            TextView title = new TextView(context);
            title.setText(collection.name());
            title.setTextStyle(TextPaint.BOLD);
            title.setTextSize(Theme.TEXT_SIZE_LARGER);
            title.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
            title.setMaxLines(3);
            title.setEllipsize(TextUtils.TruncateAt.END);
            Tooltip.attach(title, collection.name());
            LayoutParams titleParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1);
            titleParams.leftMargin = dp(16);
            identity.addView(title, titleParams);
            body.addView(identity, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }
        status = new TextView(context);
        status.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        status.setTextSize(Theme.TEXT_SIZE_NORMAL);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(12), dp(16), dp(12), dp(16));
        status.setOnClickListener(v -> load());
        body.addView(status, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        content = new LinearLayout(context);
        content.setOrientation(VERTICAL);
        body.addView(content, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }
    @Override public void onRoutePushed() {
        routeActive = true;
        syncArtwork();
    }

    @Override public void onRoutePopped() {
        routeActive = false;
        MinecraftBackgroundView.clearArtworkOverride(this);
    }

    private void syncArtwork() {
        if (routeActive && collection != null && isAttachedToWindow()) {
            MinecraftBackgroundView.setArtworkOverride(this, collection.coverUrl());
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        syncArtwork();
        tasks.attach();
        load();
    }

    @Override protected void onDetachedFromWindow() {
        tasks.detach();
        pendingCardReveal = null;
        MinecraftBackgroundView.clearArtworkOverride(this);
        super.onDetachedFromWindow();
    }
    private void load() {
        pendingCardReveal = null;
        content.removeAllViews(); status.setVisibility(VISIBLE); status.setText(I18n.get(MusicHud.MOD_ID + ".text.loading"));
        if (collection == null) tasks.<LibraryPage>load(partial -> new LibraryPage(service.capabilities(platform), service.loadPersonalLibrary(platform, kind)), page -> {
            submissionDeletionSupported = page.capabilities().contains("playlist_submission_record_delete");
            renderEntries(page.entries());
        }, failure -> failed());
        else tasks.load(partial -> service.loadPersonalLibraryTracks(collection), this::renderTracks, failure -> failed());
    }
    private void failed() {
        status.setVisibility(VISIBLE);
        status.setText(I18n.get(MusicHud.MOD_ID + ".button.loadingError") + " · " + I18n.get(MusicHud.MOD_ID + ".button.retry"));
    }
    private void ready(boolean empty) { status.setVisibility(empty ? VISIBLE : GONE); status.setText(I18n.get(MusicHud.MOD_ID + ".text.programs.empty")); }
    public static MusicCollectionCard digitalAlbumCard(Context context, TuneWeavePersonalLibrary.Entry entry, int size) {
        String label = entry.status().isBlank() ? ".library.digital_albums" : ".library.status." + entry.status();
        return MusicCollectionCard.preview(context, size, entry.coverUrl(), entry.name(),
                I18n.get(MusicHud.MOD_ID + label), "/assets/" + MusicHud.MOD_ID + "/textures/gui/icons/disc_album.png");
    }

    private MusicCollectionCard submissionCard(TuneWeavePersonalLibrary.Entry entry) {
        String detail = I18n.get(MusicHud.MOD_ID + ".library.status." + entry.status());
        var card = MusicCollectionCard.preview(getContext(), dp(200), entry.coverUrl(), entry.name(),
                I18n.get(MusicHud.MOD_ID + ".library.submissions"), AccountChrome.ICONS + "list_music.png");
        Tooltip.attach(card, entry.name() + "\n" + detail);
        TextView label = new TextView(getContext());
        label.setText(detail);
        label.setTextSize(Theme.TEXT_SIZE_SMALL);
        label.setTextColor(switch (entry.status()) {
            case "pending" -> Theme.WARN_TEXT_COLOR;
            case "rejected" -> Theme.ERROR_TEXT_COLOR;
            case "approved" -> Theme.PRIMARY_COLOR;
            default -> Theme.SECONDARY_TEXT_COLOR;
        });
        card.getButtons().addView(label);
        if (submissionDeletionSupported) {
            var binding = tasks.capture();
            Button delete = new Button(getContext());
            delete.setText(I18n.get(MusicHud.MOD_ID + ".button.deleteSubmissionRecords"));
            delete.setOnClickListener(v -> {
                if (v.isAttachedToWindow() && tasks.isCurrent(binding)) confirmDeleteRecords(entry);
            });
            AccountChrome.styleButton(delete, false);
            delete.setTextColor(Theme.ERROR_TEXT_COLOR);
            card.addView(delete, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }
        return card;
    }

    private void renderCards(List<TuneWeavePersonalLibrary.Entry> entries) {
        var binding = tasks.capture();
        FlexWrapLayout cards = new FlexWrapLayout(getContext());
        for (var entry : entries) {
            MusicCollectionCard card;
            if (kind == TuneWeavePersonalLibrary.Kind.SUBMISSIONS) card = submissionCard(entry);
            else if (entry.resource() instanceof Album album)
                card = new MusicCollectionCard(getContext(), album, PusherInfo.EMPTY, dp(200));
            else card = digitalAlbumCard(getContext(), entry, dp(200));
            if (!entry.reference().isBlank()) card.setOnClickListener(view -> {
                if (!view.isAttachedToWindow() || !tasks.isCurrent(binding)) return;
                var router = RouterContainer.getInstance();
                if (router == null) return;
                if (entry.resource() instanceof Album album) router.pushNavigate(new MusicCollectionDetailView(getContext(), album));
                else router.pushNavigate(new PersonalLibraryView(getContext(), platform, kind, entry));
            });
            cards.addView(card);
        }
        content.addView(cards, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        pendingCardReveal = cards;
        cards.post(() -> { if (cards == pendingCardReveal) revealCards(); });
    }

    private void revealCards() {
        if (pendingCardReveal != null && pendingCardReveal.isShown()) {
            pendingCardReveal.staggerReveal();
            pendingCardReveal = null;
        }
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) revealCards();
    }

    private void renderEntries(List<TuneWeavePersonalLibrary.Entry> entries) {
        currentEntries = List.copyOf(entries);
        content.removeAllViews(); ready(entries.isEmpty());
        if (kind == TuneWeavePersonalLibrary.Kind.PURCHASED_TRACKS) {
            renderTrackRows(entries.stream().map(TrackRow::purchase).toList());
        } else {
            renderCards(entries);
        }
    }
    private void confirmDeleteRecords(TuneWeavePersonalLibrary.Entry entry) {
        var binding = tasks.capture();
        if (!tasks.canMutate()) return;
        TextView title = new TextView(getContext()); title.setText(entry.name());
        TextView warning = new TextView(getContext());
        warning.setText(I18n.get(MusicHud.MOD_ID + ".text.submission.deleteWarning"));
        new Modal(getContext(), title, warning,
                new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.confirm"), (button, modal) -> {
                    modal.dismiss();
                    var result = new java.util.concurrent.atomic.AtomicReference<TuneWeaveSubmissionOutcome>();
                    tasks.mutate(binding, () -> result.set(service.deleteSubmissionRecords(entry.reference())), () -> {
                        var outcome = result.get();
                        if (outcome.acknowledged()) renderEntries(currentEntries.stream()
                                .filter(item -> !item.reference().equals(entry.reference())).toList());
                        status.setVisibility(VISIBLE); status.setText(submissionMessage(outcome, true));
                    }, error -> failed());
                }), new Modal.ActionButton(I18n.get(MusicHud.MOD_ID + ".button.cancel"), (button, modal) -> modal.dismiss())).show();
    }
    static String submissionMessage(TuneWeaveSubmissionOutcome outcome, boolean deletion) {
        String prefix = MusicHud.MOD_ID + ".text.submission.";
        String message = I18n.get(prefix + (outcome.acknowledged() ? deletion ? "recordsRemoved" : "accepted" : "notConfirmed"), outcome.removedRecords());
        if (outcome.metadataUpdated()) message += " · " + I18n.get(prefix + "metadataUpdated");
        if (outcome.ownedPlaylistPresent() != null) message += " · " + I18n.get(prefix + (outcome.ownedPlaylistPresent() ? "playlistRetained" : "playlistAbsent"));
        return message + " · " + I18n.get(prefix + (outcome.published() == null ? "publicationUnknown" : outcome.published() ? "published" : "notPublished"));
    }
    record TrackRow(long occurrence, MusicDetail track, String name, String coverUrl) {
        static TrackRow purchase(TuneWeavePersonalLibrary.Entry entry) {
            return new TrackRow(entry.occurrence(), entry.resource() instanceof MusicDetail track ? track : null,
                    entry.name(), entry.coverUrl());
        }
    }

    private void renderTracks(List<MusicDetail> tracks) {
        content.removeAllViews();
        ready(tracks.isEmpty());
        renderTrackRows(java.util.stream.IntStream.range(0, tracks.size())
                .mapToObj(i -> new TrackRow(i, tracks.get(i), "", "")).toList());
    }

    private void renderTrackRows(List<TrackRow> tracks) {
        var binding = tasks.capture();
        var list = new ViewportListLayout<TrackRow, MusicListItem>(getContext(), new VirtualizedListLayout.Adapter<>() {
            public long idOf(TrackRow row) { return row.occurrence(); }
            public MusicListItem createItem(ViewGroup parent) {
                var view = MusicListFactory.createItem(parent, ignored -> !tasks.isCurrent(binding));
                TextView unavailable = new TextView(getContext());
                unavailable.setTextSize(Theme.TEXT_SIZE_NORMAL);
                unavailable.setTextColor(Theme.SECONDARY_TEXT_COLOR);
                unavailable.setSingleLine(true);
                unavailable.setEllipsize(TextUtils.TruncateAt.END);
                view.getInfoRow().addView(unavailable);
                return view;
            }
            public void clearItem(MusicListItem view) { view.clearData(); }
            public long boundIdOf(MusicListItem view) { return view.getTag() instanceof Long id ? id : -1; }
            public void bindItem(MusicListItem view, TrackRow row) {
                view.bindData(row.track());
                view.setTag(row.occurrence());
                boolean playable = row.track() != null && row.track() != MusicDetail.NONE;
                view.setActionButtonsVisible(playable);
                view.setClickable(playable);
                var info = view.getInfoRow();
                TextView unavailable = (TextView) info.getChildAt(info.getChildCount() - 1);
                unavailable.setVisibility(playable ? GONE : VISIBLE);
                if (!playable) {
                    unavailable.setText(row.name() + " · " + I18n.get(MusicHud.MOD_ID + ".library.status.unresolved"));
                }
                if (!row.coverUrl().isBlank() && (!playable || row.track().getAlbum().getPicUrl().isBlank())) {
                    view.getAlbumImageView().loadUrl(row.coverUrl());
                }
            }
        });
        list.setDefaultItemHeight(dp(MusicListItem.imageSize));
        list.setStaggerNewViews(true);
        list.resetItems(tracks);
        content.addView(list, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
    }
}
