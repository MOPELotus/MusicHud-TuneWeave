package indi.mopelotus.musichud.client.ui.pages.search;

import icyllis.modernui.R;
import icyllis.modernui.core.Context;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.text.SpannableString;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.KeyEvent;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.Button;
import icyllis.modernui.widget.EditText;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.api.SearchType;
import indi.mopelotus.musichud.beans.music.Artist;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.beans.music.Playlist;
import indi.mopelotus.musichud.client.services.music.MusicEntityCache;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeavePodcast;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveSearchPage;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.PlatformDropdown;
import indi.mopelotus.musichud.client.ui.components.SegmentedBar;
import indi.mopelotus.musichud.client.ui.components.Tooltip;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.ui.PanelStyle;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

import net.minecraft.client.resources.language.I18n;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class SearchView extends FrameLayout {
    @Getter
    private static SearchView instance = null;
    @Getter
    private final Map<SearchType, SearchMeta> searchMetas = new HashMap<>();
    @Getter
    private final HashSet<Consumer<SearchMeta>> searchRefreshListeners = new HashSet<>();
    private static final ClientConfig clientConfig = ClientConfig.getInstance();
    private LinearLayout topBar;
    private FrameLayout tabSlot;
    private EditText searchTextInput;
    private PlatformDropdown platformSelector;
    private SearchResultTabPage searchResultTabPage;
    private Object capabilityRequest;
    private TextView capabilityStatus;
    @Getter
    private String searchText;
    private final SearchRequestGate<SearchType> requests = new SearchRequestGate<>(MusicEntityCache::captureGeneration);

    public SearchView(Context context) {
        super(context);
        instance = this;
        refresh();
    }

    public void refresh() {
        capabilityRequest = null;
        cancelSearches();
        Context context = getContext();
        removeAllViews();
        topBar = null;
        tabSlot = null;
        platformSelector = null;
        capabilityStatus = null;
        searchTextInput = null;
        searchResultTabPage = null;

        boolean enabled = clientConfig.getEnable();
        if (MusicHud.getConnectStatus() != MusicHud.ConnectStatus.CONNECTED && !ClientConfig.getInstance().getEnableIsolatedMode() || !enabled) {
            TextView textView = Theme.getNotificationTextView(context, enabled);
            addView(textView, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER));
            return;
        }

        capabilityStatus = new TextView(context);
        capabilityStatus.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        capabilityStatus.setTextAlignment(TEXT_ALIGNMENT_CENTER);
        capabilityStatus.setOnClickListener(v -> loadSearchCapabilities());
        addView(capabilityStatus, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER));

        // Reserve space for the input when the provider exposes all five categories.
        // Switching GUI scale only reflows the views, preserving focus and the active query.
        tabSlot = new FrameLayout(context);
        tabSlot.setVisibility(GONE);
        LinearLayout searchBar = new LinearLayout(context);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setClickable(true);
        styleBar(searchBar);
        topBar = new LinearLayout(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = Math.min(MeasureSpec.getSize(widthSpec), dp(720));
                int tabs = tabSlot.getChildAt(0) instanceof SegmentedBar bar ? bar.getItemCount() : 0;
                boolean stacked = tabs > 0 && width < dp(360 + 40 * tabs);
                int direction = stacked ? VERTICAL : HORIZONTAL;
                if (getOrientation() != direction) setOrientation(direction);
                LinearLayout.LayoutParams field = (LinearLayout.LayoutParams) searchBar.getLayoutParams();
                field.width = stacked ? MATCH_PARENT : 0;
                field.weight = stacked ? 0 : 1;
                field.setMargins(!stacked && tabs > 0 ? dp(8) : 0, stacked ? dp(6) : 0, 0, 0);
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightSpec);
            }
        };
        topBar.setGravity(Gravity.CENTER);
        topBar.addView(tabSlot, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        topBar.addView(searchBar, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        LayoutParams barParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        barParams.setMargins(dp(12), dp(12), dp(12), dp(12));
        addView(topBar, barParams);

        platformSelector = new PlatformDropdown(context);
        platformSelector.setSelectedPlatform(TuneWeaveClientService.getInstance().defaultPlatform());
        searchBar.addView(platformSelector, new LinearLayout.LayoutParams(WRAP_CONTENT, dp(40)));
        searchTextInput = new EditText(context, null, R.attr.editTextStyle);
        searchTextInput.setTextAlignment(TEXT_ALIGNMENT_TEXT_START);
        searchTextInput.setTextSize(Theme.TEXT_SIZE_LARGE);
        searchTextInput.setHint(I18n.get(MusicHud.MOD_ID + ".field.hint.searchMusic"));
        searchTextInput.setSingleLine();
        searchBar.addView(searchTextInput, new LinearLayout.LayoutParams(0, dp(40), 1));

        Button searchButton = new Button(context);
        String label = I18n.get(MusicHud.MOD_ID + ".button.searchMusic");
        var icon = ImageUtils.getImageFromResource("/assets/" + MusicHud.MOD_ID + "/textures/gui/icons/search.png");
        if (icon != null) {
            SpannableString span = new SpannableString(" ");
            span.setSpan(ImageUtils.getIconSpan(icon), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            searchButton.setText(span);
        } else searchButton.setText(label);
        Tooltip.attach(searchButton, label);
        searchButton.setContentDescription(label);
        searchButton.setTextSize(Theme.TEXT_SIZE_LARGE);
        InsetBackgroundFactory.builder().inset(dp(1)).cornerRadius(dp(14)).build().applyBackgroundTo(searchButton);
        searchBar.addView(searchButton, new LinearLayout.LayoutParams(dp(40), dp(40)));

        searchTextInput.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEY_ENTER && event.getAction() == KeyEvent.ACTION_DOWN) {
                refreshSearch(true);
                return true;
            }
            return false;
        });
        searchButton.setOnClickListener((v) -> refreshSearch(true));
        platformSelector.setOnPlatformSelectedListener(platform -> loadSearchCapabilities());
        if (isAttachedToWindow()) loadSearchCapabilities();

    }

    void showSearchHint(CharSequence category) {
        searchTextInput.setHint(I18n.get(MusicHud.MOD_ID + ".field.hint.searchCategory").replace("{category}", category));
    }

    private void styleBar(View view) {
        int pad = dp(2);
        PanelStyle.applyDynamically(view, dp(16),
                new InsetBackgroundFactory.Padding(pad, pad, pad, pad),
                InsetBackgroundFactory.BackdropBlur.UI_LAYER);
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        if (topBar != null && searchResultTabPage != null) {
            LayoutParams lp = (LayoutParams) topBar.getLayoutParams();
            searchResultTabPage.setContentTopInset(lp.topMargin + topBar.getMeasuredHeight() + lp.bottomMargin);
        }
        super.onLayout(changed, left, top, right, bottom);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        instance = this;
        post(() -> { if (instance == this && isAttachedToWindow() && platformSelector != null) loadSearchCapabilities(); });
    }

    @Override protected void onDetachedFromWindow() {
        capabilityRequest = null;
        if (instance == this) instance = null;
        cancelSearches();
        super.onDetachedFromWindow();
    }

    private void loadSearchCapabilities() {
        if (instance != this || !isAttachedToWindow() || capabilityStatus == null) return;
        Object ticket = capabilityRequest = new Object();
        cancelSearches();
        if (searchResultTabPage != null) {
            searchResultTabPage.clearResult();
            removeView(searchResultTabPage);
            searchResultTabPage = null;
        } else {
            // Result buffers outlive individual pages. A rebuilt page must not
            // display another platform's rows while its new request is pending.
            SearchResultTabPage.clearCachedResults();
        }
        searchTextInput.setHint(I18n.get(MusicHud.MOD_ID + ".field.hint.searchMusic"));
        tabSlot.removeAllViews();
        tabSlot.setVisibility(GONE);
        capabilityStatus.setVisibility(VISIBLE);
        capabilityStatus.setText(I18n.get(MusicHud.MOD_ID + ".text.loading"));
        TuneWeavePlatform platform = platformSelector.getSelectedPlatform();
        var service = TuneWeaveClientService.getInstance();
        var request = service.prepareViewRequest(() -> service.capabilities(platform));
        MusicHud.EXECUTOR.execute(() -> {
            try {
                var capabilities = request.get();
                var types = SearchPlatformPolicy.types(capabilities, platform);
                MuiModApi.postToUiThread(() -> {
                    if (instance != this || !isAttachedToWindow() || capabilityRequest != ticket) return;
                    capabilityStatus.setVisibility(types.isEmpty() ? VISIBLE : GONE);
                    capabilityStatus.setText(I18n.get(MusicHud.MOD_ID + ".text.platformUnavailable"));
                    if (types.isEmpty()) return;
                    searchResultTabPage = new SearchResultTabPage(getContext(), this, types);
                    SegmentedBar tabs = new SegmentedBar(getContext());
                    tabs.setClickable(true);
                    styleBar(tabs);
                    searchResultTabPage.bindBar(tabs, platform == TuneWeavePlatform.BILIBILI);
                    tabSlot.addView(tabs, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
                    tabSlot.setVisibility(VISIBLE);
                    // Render results before both floating panels so they can sample the list.
                    addView(searchResultTabPage, 0, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
                    refreshSearch(true);
                });
            } catch (RuntimeException failure) {
                MuiModApi.postToUiThread(() -> {
                    if (instance != this || !isAttachedToWindow() || capabilityRequest != ticket) return;
                    capabilityStatus.setText(I18n.get(MusicHud.MOD_ID + ".button.loadingError"));
                });
            }
        });
    }

    public void refreshSearch(boolean force) {
        if (searchResultTabPage == null || searchTextInput == null) return;
        searchText = searchTextInput.getText().toString().trim();
        if (searchText.isEmpty()) return;
        SearchType searchType = searchResultTabPage.currentSearchType();
        if (searchType == null) return;
        SearchMeta searchMeta = searchMetas.get(searchType);
        if (force || searchMeta == null || !searchMeta.text.equals(searchText)
                || searchMeta.platform != platformSelector.getSelectedPlatform() || searchMeta.account != MusicEntityCache.captureGeneration()) {
            if (searchMeta != null && searchMeta.pendingFuture != null) {
                searchMeta.pendingFuture.cancel(true);
            }
            SearchMeta searchMeta1 = new SearchMeta(searchType, searchText, platformSelector.getSelectedPlatform(), MusicEntityCache.captureGeneration());
            searchMeta1.pendingFuture = new CompletableFuture<>();
            searchMetas.put(searchType, searchMeta1);
            SearchResultTabPage.clearCachedResults(searchType);
            indi.mopelotus.musichud.utils.collections.ListenerDispatch.notifyEach(List.copyOf(searchRefreshListeners), listener -> listener.accept(searchMeta1));
            sendSearchRequest(searchText, searchType, 0);
        }
    }

    public void loadMoreSearchResult() {
        if (searchResultTabPage == null) return;
        SearchType searchType = searchResultTabPage.currentSearchType();
        if (searchType == null) return;
        SearchMeta searchMeta = searchMetas.get(searchType);
        if (searchMeta != null && (searchMeta.platform != platformSelector.getSelectedPlatform()
                || searchMeta.account != MusicEntityCache.captureGeneration())) { refreshSearch(true); return; }
        if (searchMeta != null && searchMeta.pendingFuture == null && searchMeta.mayHasMore) {
            int offset = searchMeta.nextOffset;
            searchMeta.pendingFuture = new CompletableFuture<>();
            indi.mopelotus.musichud.utils.collections.ListenerDispatch.notifyEach(List.copyOf(searchRefreshListeners), listener -> listener.accept(searchMeta));
            sendSearchRequest(searchMeta.text, searchType, offset);
        }
    }

    private void cancelSearches() {
        requests.clear();
        searchMetas.values().forEach(meta -> { if (meta.pendingFuture != null) meta.pendingFuture.cancel(false); });
        searchMetas.clear();
    }

    private void sendSearchRequest(String text, SearchType type, int offset) {
        SearchMeta meta = searchMetas.get(type);
        if (meta == null) return;
        var ticket = requests.begin(type);
        var prepared = TuneWeaveClientService.getInstance().prepareViewRequest(() ->
                TuneWeaveClientService.getInstance().searchPage(text, type, offset, meta.platform));
        MusicHud.EXECUTOR.execute(() -> {
            try {
                if (!requests.isCurrent(ticket)) return;
                var result = prepared.get();
                MuiModApi.postToUiThread(() -> {
                    if (instance != this || !requests.isCurrent(ticket) || searchMetas.get(type) != meta) return;
                    try { handleDirectSearchResult(offset, type, result); }
                    catch (RuntimeException error) { handleSearchFailure(type, error); }
                });
            } catch (RuntimeException error) {
                MuiModApi.postToUiThread(() -> {
                    if (instance == this && requests.isCurrent(ticket) && searchMetas.get(type) == meta) handleSearchFailure(type, error);
                });
            }
        });
    }

    @SuppressWarnings("unchecked")
    private void handleDirectSearchResult(int offset, SearchType type, TuneWeaveSearchPage page) {
        List<?> result = page.items();
        switch (type) {
            case MUSIC -> setSearchMusicResult(offset, (List<MusicDetail>) result);
            case PLAYLIST -> setSearchPlaylistResult(offset, (List<Playlist>) result);
            case ALBUM -> setSearchAlbumResult(offset, result);
            case ARTIST -> setSearchArtistResult(offset, (List<Artist>) result);
            case RADIO -> setSearchRadioResult(offset, (List<TuneWeavePodcast>) result);
            default -> { }
        }
        SearchMeta meta = searchMetas.get(type);
        meta.hasResults |= !result.isEmpty();
        meta.failureMessage = null;
        meta.nextOffset = page.nextOffset();
        meta.mayHasMore = page.hasMore() && page.nextOffset() < 100_000;
        var pending = meta.pendingFuture; meta.pendingFuture = null;
        if (pending != null) pending.complete(meta.mayHasMore ? CompletingType.NORMAL : CompletingType.NO_MORE_RESULT);
    }

    private void handleSearchFailure(SearchType searchType, Throwable failure) {
        SearchMeta searchMeta = searchMetas.get(searchType);
        if (searchMeta == null) return;
        searchMeta.failureMessage = searchFailureMessage(failure);
        CompletableFuture<CompletingType> pendingFuture = searchMeta.pendingFuture;
        if (pendingFuture != null) {
            pendingFuture.complete(CompletingType.FAILED);
        }
        indi.mopelotus.musichud.utils.collections.ListenerDispatch.notifyEach(List.copyOf(searchRefreshListeners), listener -> listener.accept(searchMeta));
        searchMeta.pendingFuture = null;
    }

    public String searchFailureMessage(SearchType searchType) {
        SearchMeta meta = searchMetas.get(searchType);
        return meta == null || meta.failureMessage == null ? null : meta.failureMessage;
    }

    private static String searchFailureMessage(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient.TuneWeaveException error) {
                if (error.getStatusCode() == 429 || "rate_limited".equals(error.getCode())) return "musichud_tuneweave.text.rateLimited";
                if (error.getStatusCode() == 401 || "authentication_required".equals(error.getCode())) return "musichud_tuneweave.text.loginRequired";
                break;
            }
            current = current.getCause();
        }
        return "musichud_tuneweave.button.loadingError";
    }

    public void setSearchMusicResult(int offset, List<MusicDetail> result) {
        SearchType searchType = SearchType.MUSIC;
        if (offset == 0) {
            SearchMusicResultView.setResult(result);
        } else {
            SearchMusicResultView instance = SearchMusicResultView.getInstance();
            if (instance != null) {
                instance.append(result);
            }
        }
    }

    public void setSearchPlaylistResult(int offset, List<Playlist> result) {
        SearchType searchType = SearchType.PLAYLIST;
        if (offset == 0) {
            SearchPlaylistResultView.setResult(result);
        } else {
            SearchPlaylistResultView instance = SearchPlaylistResultView.getInstance();
            if (instance != null) {
                instance.append(result);
            }
        }
    }

    public void setSearchAlbumResult(int offset, List<?> result) {
        SearchType searchType = SearchType.ALBUM;
        if (offset == 0) {
            SearchAlbumResultView.setResult(result);
        } else {
            SearchAlbumResultView instance = SearchAlbumResultView.getInstance();
            if (instance != null) {
                instance.append(result);
            }
        }
    }

    public void setSearchArtistResult(int offset, List<Artist> result) {
        SearchType searchType = SearchType.ARTIST;
        if (offset == 0) {
            SearchArtistResultView.setResult(result);
        } else {
            SearchArtistResultView instance = SearchArtistResultView.getInstance();
            if (instance != null) {
                instance.append(result);
            }
        }
    }

    public void setSearchRadioResult(int offset, List<TuneWeavePodcast> result) {
        SearchType searchType = SearchType.RADIO;
        if (offset == 0) {
            SearchPodcastResultView.setResult(result);
        } else {
            SearchPodcastResultView instance = SearchPodcastResultView.getInstance();
            if (instance != null) instance.append(result);
        }
    }

    public enum CompletingType {
        NORMAL, NO_MORE_RESULT, FAILED
    }

    @Data
    @EqualsAndHashCode
    @ToString
    @Getter
    public static final class SearchMeta {
        private final SearchType searchType;
        private final String text;
        private final TuneWeavePlatform platform;
        private final Object account;
        CompletableFuture<CompletingType> pendingFuture;
        private int nextOffset = 0;
        private boolean mayHasMore = true;
        private boolean hasResults;
        private String failureMessage;

        private SearchMeta(SearchType searchType, String text, TuneWeavePlatform platform, Object account) {
            this.searchType = searchType;
            this.text = text;
            this.platform = platform;
            this.account = account;
        }
    }
}
