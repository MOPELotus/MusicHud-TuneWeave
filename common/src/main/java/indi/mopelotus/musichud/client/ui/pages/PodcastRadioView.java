package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.core.Context;
import icyllis.modernui.mc.ui.ClampingScrollView;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.ArrayAdapter;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.ScrollView;
import icyllis.modernui.widget.Spinner;
import icyllis.modernui.widget.TextView;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeavePodcast;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeavePodcastCategory;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveRadioOption;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveRadioStation;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveRadioTaxonomy;
import indi.mopelotus.musichud.client.ui.ClientViewTasks;
import indi.mopelotus.musichud.client.ui.ScopedViewTasks;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.FlexWrapLayout;
import indi.mopelotus.musichud.client.ui.components.RouterContainer;
import indi.mopelotus.musichud.client.ui.components.SegmentedBar;
import indi.mopelotus.musichud.client.ui.layouts.VirtualizedCardGrid;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;

import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Consumer-facing podcast and radio catalog. Creator/write endpoints are intentionally absent. */
public final class PodcastRadioView extends LinearLayout {
    private final ScopedViewTasks tasks = ClientViewTasks.create();
    private enum Mode {
        PODCASTS("podcasts", "audio_lines"), RADIO("radio", "radio"), LIBRARY("library", "heart");

        final String label;
        final String icon;

        Mode(String label, String icon) {
            this.label = label;
            this.icon = icon;
        }

        String title() { return I18n.get(MusicHud.MOD_ID + ".text.programs." + label); }
    }

    private static final TuneWeavePlatform PLATFORM = TuneWeavePlatform.NETEASE;
    private final TuneWeaveClientService tuneWeave = TuneWeaveClientService.getInstance();
    private final FlexWrapLayout filters;
    private final ClampingScrollView scroll;
    private final LinearLayout rows;
    private final TextView status;
    private Mode mode = Mode.PODCASTS;
    private List<TuneWeavePodcastCategory> podcastCategories = List.of();
    private List<TuneWeaveRadioOption> radioCategories = List.of();
    private List<TuneWeaveRadioOption> radioRegions = List.of();
    private String podcastCategoryId = "";
    private String radioCategoryId = "";
    private String radioRegionId = "";

    public PodcastRadioView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        FrameLayout surface = new FrameLayout(context);
        addView(surface, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        scroll = new ClampingScrollView(context);
        scroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        scroll.setClipToPadding(false);
        scroll.setPadding(dp(12), dp(68), dp(12), dp(16));
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(VERTICAL);
        scroll.addView(body, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        surface.addView(scroll, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        filters = new FlexWrapLayout(context);
        filters.setAnimationsEnabled(false);
        filters.setLineGravity(Gravity.CENTER_VERTICAL);
        filters.setPadding(dp(6), 0, dp(6), dp(6));
        body.addView(filters, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        status = PodcastMediaHeader.status(context);
        body.addView(status, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        rows = new LinearLayout(context);
        rows.setOrientation(VERTICAL);
        body.addView(rows, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        SegmentedBar tabs = new SegmentedBar(context);
        TextView title = PodcastMediaHeader.text(context, Theme.TEXT_SIZE_LARGE, Theme.EMPHASIZE_TEXT_COLOR);
        title.setText(mode.title());
        for (Mode item : Mode.values()) {
            tabs.addItem(new SegmentedBar.Item(item.name(), null,
                    "/assets/" + MusicHud.MOD_ID + "/textures/gui/icons/" + item.icon + ".png", item.title()));
        }
        tabs.setOnItemSelectedListener((key, index) -> {
            Mode next = Mode.valueOf(key);
            title.setText(next.title());
            switchMode(next);
        });
        LinearLayout toolbar = PodcastMediaHeader.controls(context, title, tabs, this::refresh);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.TOP);
        lp.setMargins(0, dp(12), 0, dp(12));
        PodcastMediaHeader.insetUnderToolbar(scroll, toolbar);
        surface.addView(toolbar, lp);

        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { tasks.attach(); refresh(); }
            @Override public void onViewDetachedFromWindow(View v) { tasks.detach(); }
        });
    }

    private void switchMode(Mode next) {
        if (mode == next) return;
        mode = next;
        filters.removeAllViews();
        rows.removeAllViews();
        scroll.scrollTo(0, 0);
        refresh();
    }

    private record Content(Mode mode, List<TuneWeavePodcastCategory> categories, TuneWeaveRadioTaxonomy taxonomy,
                           List<TuneWeavePodcast> podcasts, List<TuneWeaveRadioStation> stations) {}

    private void refresh() {
        Mode requestedMode = mode;
        String podcastCategory = podcastCategoryId, radioCategory = radioCategoryId, radioRegion = radioRegionId;
        boolean refresh = !tasks.failed();
        showStatus(I18n.get(MusicHud.MOD_ID + ".text.programs.loading"));
        tasks.<Content>load(progress -> {
            var current = new java.util.concurrent.atomic.AtomicReference<>(new Content(requestedMode, List.of(),
                    new TuneWeaveRadioTaxonomy(List.of(), List.of()), List.of(), List.of()));
            List<RuntimeException> errors = new ArrayList<>();
            Consumer<Content> publish = value -> { current.set(value); progress.accept(value); };
            Consumer<List<TuneWeavePodcast>> podcasts = values -> {
                Content old = current.get(); publish.accept(new Content(old.mode(), old.categories(), old.taxonomy(), List.copyOf(values), old.stations()));
            };
            Consumer<List<TuneWeaveRadioStation>> stations = values -> {
                Content old = current.get(); publish.accept(new Content(old.mode(), old.categories(), old.taxonomy(), old.podcasts(), List.copyOf(values)));
            };
            if (requestedMode == Mode.PODCASTS) {
                attemptModule(() -> {
                    var categories = tuneWeave.loadPodcastCategories(PLATFORM); Content old = current.get();
                    publish.accept(new Content(old.mode(), categories, old.taxonomy(), old.podcasts(), old.stations()));
                }, errors);
                attemptModule(() -> podcasts.accept(tuneWeave.loadPodcasts(PLATFORM, podcastCategory, refresh, podcasts)), errors);
            } else if (requestedMode == Mode.RADIO) {
                attemptModule(() -> {
                    var taxonomy = tuneWeave.loadRadioTaxonomy(PLATFORM); Content old = current.get();
                    publish.accept(new Content(old.mode(), old.categories(), taxonomy, old.podcasts(), old.stations()));
                }, errors);
                attemptModule(() -> stations.accept(tuneWeave.loadRadioStations(PLATFORM, radioCategory, radioRegion, refresh, stations)), errors);
                if (includeStyledStations(radioCategory, radioRegion)) {
                    attemptModule(() -> {
                        var merged = new LinkedHashMap<String, TuneWeaveRadioStation>();
                        current.get().stations().forEach(value -> merged.put(value.reference(), value));
                        tuneWeave.loadStyledRadioStations(PLATFORM).forEach(value -> merged.putIfAbsent(value.reference(), value));
                        stations.accept(List.copyOf(merged.values()));
                    }, errors);
                }
            } else {
                attemptModule(() -> podcasts.accept(tuneWeave.loadAccountPodcasts(PLATFORM, refresh, podcasts)), errors);
                attemptModule(() -> stations.accept(tuneWeave.loadAccountRadioStations(PLATFORM, refresh, stations)), errors);
            }
            if (!errors.isEmpty()) throw errors.getFirst();
            return current.get();
        }, content -> {
            rows.removeAllViews();
            switch (content.mode()) {
                case PODCASTS -> renderPodcasts(content.categories(), content.podcasts());
                case RADIO -> renderRadio(content.taxonomy(), content.stations());
                case LIBRARY -> renderLibrary(content.podcasts(), content.stations());
            }
            if (rows.getChildCount() > 0) showStatus("");
            else if (tasks.canMutate()) showStatus(I18n.get(MusicHud.MOD_ID + ".text.programs.empty"));
        }, error -> showStatus(message(error)));
    }

    static boolean includeStyledStations(String category, String region) {
        // The styles catalog does not accept broadcast category or region filters.
        return category.isBlank() && region.isBlank();
    }

    private static void attemptModule(Runnable request, List<RuntimeException> errors) {
        try { request.run(); }
        catch (java.util.concurrent.CancellationException cancelled) { throw cancelled; }
        catch (RuntimeException error) { errors.add(error); }
    }

    private void renderPodcasts(List<TuneWeavePodcastCategory> categories,
                                List<TuneWeavePodcast> podcasts) {
        podcastCategories = List.copyOf(categories);
        filters.removeAllViews();
        Spinner category = spinner(categoryLabels(categories, ".text.programs.allCategories"));
        category.setSelection(indexOfPodcastCategory());
        category.setOnItemSelectedListener((parent, view, position, id) -> {
            if (category.getParent() != filters || position < 0 || position > podcastCategories.size()) return;
            String next = position == 0 ? "" : podcastCategories.get(position - 1).id();
            if (!next.equals(podcastCategoryId)) {
                podcastCategoryId = next;
                refresh();
            }
        });
        filters.addView(category, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        filters.addView(label(I18n.get(MusicHud.MOD_ID + ".text.programs.podcastCount")
                .replace("{}", Integer.toString(podcasts.size()))), new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        addPodcasts(podcasts);
    }

    private void renderRadio(TuneWeaveRadioTaxonomy taxonomy,
                             List<TuneWeaveRadioStation> stations) {
        radioCategories = List.copyOf(taxonomy.categories());
        radioRegions = List.copyOf(taxonomy.regions());
        filters.removeAllViews();
        Spinner category = spinner(optionLabels(radioCategories, ".text.programs.allCategories"));
        Spinner region = spinner(optionLabels(radioRegions, ".text.programs.allRegions"));
        category.setSelection(indexOfOption(radioCategories, radioCategoryId));
        region.setSelection(indexOfOption(radioRegions, radioRegionId));
        category.setOnItemSelectedListener((parent, view, position, id) -> {
            if (category.getParent() != filters || position < 0 || position > radioCategories.size()) return;
            String next = position == 0 ? "" : radioCategories.get(position - 1).id();
            if (!next.equals(radioCategoryId)) { radioCategoryId = next; refresh(); }
        });
        region.setOnItemSelectedListener((parent, view, position, id) -> {
            if (region.getParent() != filters || position < 0 || position > radioRegions.size()) return;
            String next = position == 0 ? "" : radioRegions.get(position - 1).id();
            if (!next.equals(radioRegionId)) { radioRegionId = next; refresh(); }
        });
        filters.addView(category, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        filters.addView(region, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        filters.addView(label(I18n.get(MusicHud.MOD_ID + ".text.programs.stationCount")
                .replace("{}", Integer.toString(stations.size()))), new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        addStations(stations);
    }

    private void renderLibrary(List<TuneWeavePodcast> podcasts,
                               List<TuneWeaveRadioStation> stations) {
        filters.removeAllViews();
        filters.addView(label(I18n.get(MusicHud.MOD_ID + ".text.programs.libraryCount")
                .replace("{podcasts}", Integer.toString(podcasts.size()))
                .replace("{stations}", Integer.toString(stations.size()))),
                new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        if (!podcasts.isEmpty()) {
            rows.addView(section(I18n.get(MusicHud.MOD_ID + ".text.programs.podcasts")));
            addPodcasts(podcasts);
        }
        if (!stations.isEmpty()) {
            rows.addView(section(I18n.get(MusicHud.MOD_ID + ".text.programs.radio")));
            addStations(stations);
        }
    }

    private void addPodcasts(List<TuneWeavePodcast> podcasts) {
        var binding = tasks.capture();
        addShelf(podcasts, podcast -> {
            PodcastProgramCard card = new PodcastProgramCard(getContext(), podcast, v -> {
                if (tasks.isCurrent(binding)) togglePodcast(podcast);
            });
            card.setOnClickListener(v -> {
                if (tasks.isCurrent(binding)) RouterContainer.getInstance().pushNavigate(new PodcastDetailView(getContext(), podcast));
            });
            return card;
        });
    }

    private void addStations(List<TuneWeaveRadioStation> stations) {
        var binding = tasks.capture();
        addShelf(stations, station -> {
            PodcastProgramCard card = new PodcastProgramCard(getContext(), station, v -> {
                if (tasks.isCurrent(binding)) toggleRadio(station);
            });
            card.setOnClickListener(v -> {
                if (tasks.isCurrent(binding)) RouterContainer.getInstance().pushNavigate(new RadioDetailView(getContext(), station));
            });
            return card;
        });
    }

    private <T> void addShelf(List<T> values, Function<T, View> createCard) {
        if (values.isEmpty()) return;
        VirtualizedCardGrid<T> grid = new VirtualizedCardGrid<>(getContext(),
                PodcastProgramCard.WIDTH_DP, PodcastProgramCard.HEIGHT_DP, createCard);
        grid.setItems(values);
        rows.addView(grid, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
    }

    private void togglePodcast(TuneWeavePodcast podcast) {
        mutate(() -> tuneWeave.setPodcastSubscribed(podcast, !podcast.subscribed()));
    }

    private void toggleRadio(TuneWeaveRadioStation station) {
        mutate(() -> tuneWeave.setRadioStationSubscribed(station, !station.subscribed()));
    }

    private void mutate(Runnable operation) {
        if (tasks.mutate(tasks.capture(), operation, this::refresh, error -> showStatus(message(error))))
            showStatus(I18n.get(MusicHud.MOD_ID + ".text.programs.saving"));
    }

    private Spinner spinner(List<String> values) {
        Spinner spinner = new Spinner(getContext());
        spinner.setAdapter(new ArrayAdapter<>(getContext(), values.toArray(String[]::new)));
        return spinner;
    }

    private TextView label(String text) {
        TextView value = new TextView(getContext());
        value.setText(text);
        value.setTextSize(Theme.TEXT_SIZE_SMALL);
        value.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        LayoutParams params = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        params.setMargins(dp(12), 0, 0, 0);
        value.setLayoutParams(params);
        return value;
    }

    private TextView section(String text) {
        TextView value = label(text);
        value.setTextSize(Theme.TEXT_SIZE_LARGE);
        value.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        value.setPadding(0, dp(12), 0, dp(6));
        return value;
    }

    private List<String> categoryLabels(List<TuneWeavePodcastCategory> values, String allKey) {
        List<String> result = new ArrayList<>();
        result.add(I18n.get(MusicHud.MOD_ID + allKey));
        values.forEach(value -> result.add(value.name()));
        return result;
    }

    private List<String> optionLabels(List<TuneWeaveRadioOption> values, String allKey) {
        List<String> result = new ArrayList<>();
        result.add(I18n.get(MusicHud.MOD_ID + allKey));
        values.forEach(value -> result.add(value.name()));
        return result;
    }

    private int indexOfPodcastCategory() {
        for (int i = 0; i < podcastCategories.size(); i++) {
            if (podcastCategories.get(i).id().equals(podcastCategoryId)) return i + 1;
        }
        return 0;
    }

    private static int indexOfOption(List<TuneWeaveRadioOption> values, String id) {
        for (int i = 0; i < values.size(); i++) if (values.get(i).id().equals(id)) return i + 1;
        return 0;
    }

    private void showStatus(String text) { PodcastMediaHeader.status(status, text); }

    private static String message(RuntimeException error) {
        return error.getMessage() == null || error.getMessage().isBlank()
                ? error.getClass().getSimpleName() : error.getMessage();
    }
}
