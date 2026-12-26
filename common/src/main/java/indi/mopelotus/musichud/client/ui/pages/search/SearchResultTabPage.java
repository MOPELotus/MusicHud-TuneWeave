package indi.mopelotus.musichud.client.ui.pages.search;

import icyllis.modernui.animation.MotionEasingUtils;
import icyllis.modernui.animation.ObjectAnimator;
import icyllis.modernui.core.Context;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.mc.ui.ClampingScrollView;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.OneShotPreDrawListener;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.*;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.api.SearchType;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.SegmentedBar;

import lombok.Getter;
import lombok.NonNull;

import net.minecraft.client.resources.language.I18n;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class SearchResultTabPage extends FrameLayout {
    @Getter
    private final ViewPager pager;
    private final SearchView owner;
    private int contentTopInset;
    private final java.util.List<SearchType> types;

    public SearchResultTabPage(Context context, SearchView owner, java.util.List<SearchType> types) {
        super(context);
        this.owner = owner;
        this.types = java.util.List.copyOf(types);

        pager = new ViewPager(context);
        {
            pager.setAdapter(new ResultAdapter());
            pager.setFocusableInTouchMode(true);
            pager.setKeyboardNavigationCluster(true);

            // 添加进入动画
            OneShotPreDrawListener.add(pager, () -> {
                var animator = ObjectAnimator.ofFloat(pager,
                        View.ROTATION_Y, pager.isLayoutRtl() ? -45 : 45, 0);
                animator.setInterpolator(MotionEasingUtils.MOTION_EASING_EMPHASIZED);
                animator.start();
            });
        }

        addView(pager, new LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.TOP));

        addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                if (pager.getAdapter() instanceof ResultAdapter adapter) {
                    adapter.unregisterAllListeners();
                }
            }
        });
    }

    void bindBar(SegmentedBar bar, boolean videos) {
        var labels = new java.util.ArrayList<CharSequence>(types.size());
        for (int index = 0; index < types.size(); index++) {
            SearchType type = types.get(index);
            String icon = switch (type) {
                case PLAYLIST -> "list_music";
                case ALBUM -> "disc_album";
                case ARTIST -> "user";
                case RADIO -> "radio";
                default -> videos ? "layout_grid" : "eighth_note";
            };
            CharSequence title = videos && type == SearchType.MUSIC
                    ? I18n.get(MusicHud.MOD_ID + ".uniPlaylist.item.video")
                    : pager.getAdapter().getPageTitle(index);
            labels.add(title);
            bar.addItem(new SegmentedBar.Item(type.name(), null,
                    "/assets/" + MusicHud.MOD_ID + "/textures/gui/icons/" + icon + ".png", title));
        }
        owner.showSearchHint(labels.get(pager.getCurrentItem()));
        bar.setOnItemSelectedListener((key, index) -> pager.setCurrentItem(index, true));
        pager.addOnPageChangeListener(new ViewPager.OnPageChangeListener() {
            @Override public void onPageSelected(int position) {
                bar.setSelectedIndex(position, true);
                MuiModApi.postToUiThread(() -> {
                    if (!isAttachedToWindow() || SearchView.getInstance() != owner
                            || pager.getCurrentItem() != position) return;
                    owner.showSearchHint(labels.get(position));
                    owner.refreshSearch(false);
                });
            }
        });
    }

    public void setContentTopInset(int inset) {
        if (inset == contentTopInset) return;
        contentTopInset = inset;
        for (int i = 0; i < pager.getChildCount(); i++) {
            if (pager.getChildAt(i) instanceof ClampingScrollView scroll) applyInsets(scroll);
        }
    }

    private void applyInsets(ClampingScrollView scroll) {
        if (scroll.getPaddingTop() != contentTopInset) {
            scroll.setPadding(scroll.getPaddingLeft(), contentTopInset,
                    scroll.getPaddingRight(), scroll.getPaddingBottom());
        }
    }

    public SearchType currentSearchType() {
        return types.isEmpty() ? null : types.get(pager.getCurrentItem());
    }

    public void clearResult() {
        if (SearchView.getInstance() != owner) return;
        clearCachedResults();
        if (pager.getAdapter() != null) pager.getAdapter().notifyDataSetChanged();
    }

    static void clearCachedResults() {
        SearchAlbumResultView.setResult(null);
        SearchArtistResultView.setResult(null);
        SearchPlaylistResultView.setResult(null);
        SearchMusicResultView.setResult(null);
        SearchPodcastResultView.setResult(null);
    }

    static void clearCachedResults(SearchType type) {
        switch (type) {
            case MUSIC -> SearchMusicResultView.setResult(null);
            case ALBUM -> SearchAlbumResultView.setResult(null);
            case ARTIST -> SearchArtistResultView.setResult(null);
            case PLAYLIST -> SearchPlaylistResultView.setResult(null);
            case RADIO -> SearchPodcastResultView.setResult(null);
            default -> { }
        }
    }

    private class ResultAdapter extends PagerAdapter {
        private final Map<View, Consumer<SearchView.SearchMeta>> registeredListeners = new HashMap<>();

        @Override
        public int getCount() {
            return types.size();
        }

        @NonNull
        @Override
        public Object instantiateItem(@NonNull ViewGroup container, int position) {
            var context = container.getContext();

            ClampingScrollView sv = new ClampingScrollView(context);
            sv.setTag(position);
            sv.setClipToPadding(false);
            applyInsets(sv);

            ProgressBar loadingMoreProgressBar = new ProgressBar(context);
            loadingMoreProgressBar.setVisibility(INVISIBLE);
            loadingMoreProgressBar.setIndeterminate(true);

            TextView noMoreResultText = new TextView(getContext());
            noMoreResultText.setText(I18n.get(MusicHud.MOD_ID + ".text.searchNoMoreResult"));
            noMoreResultText.setTextColor(Theme.SECONDARY_TEXT_COLOR);
            noMoreResultText.setTextSize(Theme.TEXT_SIZE_NORMAL);
            noMoreResultText.setTextAlignment(TEXT_ALIGNMENT_CENTER);
            noMoreResultText.setVisibility(INVISIBLE);
            noMoreResultText.setOnClickListener(view -> {
                if (isAttachedToWindow() && SearchView.getInstance() == owner
                        && pager.getCurrentItem() == position) owner.loadMoreSearchResult();
            });

            sv.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
                checkInfiniteScroll(scrollY, sv);
            });
            container.addView(sv);

            SearchType searchType = types.get(position);
            ViewGroup layout = switch (searchType) {
                case PLAYLIST -> new SearchPlaylistResultView(context);
                case ALBUM -> new SearchAlbumResultView(context);
                case ARTIST -> new SearchArtistResultView(context);
                case RADIO -> new SearchPodcastResultView(context);
                default -> new SearchMusicResultView(context);
            };
            Consumer<SearchView.SearchMeta> refreshListener = (searchMeta) -> {
                if (searchMeta.getSearchType() == searchType) {
                    CompletableFuture<SearchView.CompletingType> pendingFuture = searchMeta.pendingFuture;
                    checkFuture(noMoreResultText, loadingMoreProgressBar, pendingFuture, searchType);
                    if (pendingFuture == null) {
                        String failure = searchMeta.getFailureMessage();
                        noMoreResultText.setText(I18n.get(failure == null ? endMessage(searchType) : failure));
                        noMoreResultText.setVisibility(failure != null || !searchMeta.isMayHasMore() ? VISIBLE : INVISIBLE);
                    }
                }
            };
            SearchView instance = owner;
            if (instance != null) {
                instance.getSearchRefreshListeners().add(refreshListener);
                registeredListeners.put(sv, refreshListener);
                var previous = owner.getSearchMetas().get(searchType);
                if (previous != null) refreshListener.accept(previous);
            }

            LinearLayout ll = new LinearLayout(context);
            ll.setOrientation(LinearLayout.VERTICAL);

            var vgParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            vgParams.gravity = Gravity.CENTER_HORIZONTAL;
            ll.addView(layout, vgParams);

            var footer = new FrameLayout(context);
            ll.addView(footer, new LinearLayout.LayoutParams(MATCH_PARENT, dp(80)));
            footer.addView(loadingMoreProgressBar,
                    new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER));
            footer.addView(noMoreResultText,
                    new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER));

            var llParams = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            llParams.gravity = Gravity.CENTER_HORIZONTAL;
            sv.addView(ll, llParams);

            return sv;
        }

        private void checkInfiniteScroll(int scrollY, ClampingScrollView sv) {
            if (!isAttachedToWindow() || SearchView.getInstance() != owner
                    || !(sv.getTag() instanceof Integer position) || position != pager.getCurrentItem()) return;
            if (sv.getChildCount() > 0) {
                View child = sv.getChildAt(0);
                int contentHeight = child.getHeight() + sv.getPaddingTop() + sv.getPaddingBottom();
                int viewHeight = sv.getHeight();
                int maxScroll = Math.max(0, contentHeight - viewHeight);
                int threshold = sv.dp(100);

                if (maxScroll - scrollY <= threshold && owner.searchFailureMessage(currentSearchType()) == null) {
                    owner.loadMoreSearchResult();
                }
            }
        }

        private String endMessage(SearchType type) {
            var meta = owner.getSearchMetas().get(type);
            return MusicHud.MOD_ID + (meta != null && !meta.isHasResults() ? ".text.searchNoMatches" : ".text.searchNoMoreResult");
        }

        private void checkFuture(TextView noMore, ProgressBar loading, CompletableFuture<SearchView.CompletingType> future, SearchType searchType) {
            loading.setTag(future);
            if (future == null) { loading.setVisibility(INVISIBLE); return; }
            loading.setVisibility(future.isDone() ? INVISIBLE : VISIBLE);
            noMore.setVisibility(INVISIBLE);
            future.whenComplete((result, error) -> MuiModApi.postToUiThread(() -> {
                if (SearchView.getInstance() != owner || !loading.isAttachedToWindow() || loading.getTag() != future) return;
                loading.setVisibility(INVISIBLE);
                boolean failed = error != null || result == SearchView.CompletingType.FAILED;
                String failureText = failed ? owner.searchFailureMessage(searchType) : null;
                noMore.setText(I18n.get(failureText == null ? endMessage(searchType) : failureText));
                noMore.setVisibility(failed || result == SearchView.CompletingType.NO_MORE_RESULT ? VISIBLE : INVISIBLE);
            }));
        }

        @Override
        public void destroyItem(@NonNull ViewGroup container, int position, @NonNull Object object) {
            if (object instanceof View view) {
                container.removeView(view);
                SearchView instance = owner;
                if (instance != null) {
                    Consumer<SearchView.SearchMeta> listener = registeredListeners.remove(object);
                    if (listener != null) {
                        instance.getSearchRefreshListeners().remove(listener);
                    }
                }
            }
        }

        void unregisterAllListeners() {
            SearchView instance = owner;
            if (instance != null) {
                instance.getSearchRefreshListeners().removeAll(registeredListeners.values());
            }
            registeredListeners.clear();
        }

        @Override
        public boolean isViewFromObject(@NonNull View view, @NonNull Object object) {
            return view == object;
        }

        @Override
        public CharSequence getPageTitle(int position) {
            return I18n.get(switch (types.get(position)) {
                case MUSIC -> MusicHud.MOD_ID + ".text.page.search.music";
                case PLAYLIST -> MusicHud.MOD_ID + ".text.page.search.playlist";
                case ALBUM -> MusicHud.MOD_ID + ".text.page.search.album";
                case ARTIST -> MusicHud.MOD_ID + ".text.page.search.artist";
                case RADIO -> MusicHud.MOD_ID + ".text.page.search.radio";
                default -> "";
            });
        }
    }
}
