package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.LinearLayout;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.beans.music.PlaybackSource;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveCloudTrack;
import indi.mopelotus.musichud.client.ui.dto.CloudTrackEntry;
import indi.mopelotus.musichud.client.ui.layouts.VirtualizedListLayout;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static org.junit.jupiter.api.Assertions.*;

/** Runs the production row and cloud caller; only rendering and external service endpoints are fixtures. */
class MusicListItemLayoutTest {
    private static final String ROOT = "indi.mopelotus.musichud.";
    private static final String COMPONENT = ROOT + "client.ui.components.";
    @TempDir Path fixtures;
    private final LayoutTestContext context = new LayoutTestContext();

    @Test void allActionsMoveTogetherAndLateActionsUseTheCurrentMetrics() throws Exception {
        try (var environment = environment()) {
            View row = row(environment);
            LinearLayout actions = (LinearLayout) call(row, "getButtonsLayout");
            LinearLayout info = (LinearLayout) call(row, "getInfoRow");
            var clicked = new AtomicInteger();
            View action = (View) row.getClass().getMethod("addActionButton", String.class, CharSequence.class, View.OnClickListener.class)
                    .invoke(row, "unused.png", "extra", (View.OnClickListener) ignored -> clicked.incrementAndGet());
            measure(row, 400);
            assertEquals(row.dp(16), field(row, "feeLabel").getLayoutParams().height);
            assertSame(row, actions.getParent());
            assertEquals(row.dp(40), action.getLayoutParams().width);
            measure(row, 399);
            assertSame(info.getParent(), actions.getParent());
            assertEquals(WRAP_CONTENT, info.getLayoutParams().width);
            assertEquals(row.dp(8), ((LinearLayout.LayoutParams) actions.getLayoutParams()).leftMargin);
            assertActionSizes(actions, row.dp(22));
            View late = (View) row.getClass().getMethod("addActionButton", String.class, CharSequence.class, View.OnClickListener.class)
                    .invoke(row, "unused.png", "late", (View.OnClickListener) ignored -> clicked.addAndGet(10));
            assertEquals(row.dp(22), late.getLayoutParams().width);
            measure(row, 410);
            assertSame(info.getParent(), actions.getParent());
            action.callOnClick(); late.callOnClick();
            assertEquals(11, clicked.get());
            measure(row, 416);
            assertSame(row, actions.getParent());
            assertActionSizes(actions, row.dp(40));
            measure(row, 0);
            assertSame(row, actions.getParent());
        }
    }

    @Test void recycledRowsShowTheCurrentProviderEvenWhenPlatformActionsAreDisabled() throws Exception {
        try (var environment = environment()) {
            View row = row(environment);
            View icon = field(row, "platformIcon");
            var unavailable = row.getClass().getMethod("setUnavailableTitle", TuneWeavePlatform.class, String.class);
            var bind = row.getClass().getMethod("bindData", MusicDetail.class);
            row.getClass().getMethod("setPlatformActionsEnabled", boolean.class).invoke(row, false);
            unavailable.invoke(row, TuneWeavePlatform.KUGOU, "Unavailable");
            assertEquals(View.VISIBLE, icon.getVisibility());
            assertEquals("musichud_tuneweave.platform.kugou", icon.getContentDescription().toString());
            assertNull(call(row, "getMusicDetail"));
            for (var provider : List.of("qq", "netease")) {
                var track = MusicDetail.fromTuneWeave(1, provider + ":track:1", "track", "Title", 3000, null, List.of());
                bind.invoke(row, track);
                unavailable.invoke(row, TuneWeavePlatform.KUWO, "Stale");
                assertEquals(View.VISIBLE, icon.getVisibility());
                assertEquals("musichud_tuneweave.platform." + provider, icon.getContentDescription().toString());
                assertEquals(icon.getContentDescription(), icon.getTooltipText());
                measure(row, 320);
                assertEquals(row.dp(16), icon.getMeasuredWidth());
            }
            bind.invoke(row, MusicDetail.fromTuneWeave(2, "", "track", "Unknown", 3000, null, List.of()));
            assertEquals(View.GONE, icon.getVisibility());
            assertNull(icon.getContentDescription());
            assertNull(icon.getTooltipText());
            unavailable.invoke(row, TuneWeavePlatform.MIGU, "Stale");
            assertEquals(View.GONE, icon.getVisibility());
            call(row, "clearData");
            unavailable.invoke(row, TuneWeavePlatform.MIGU, "Pending");
            assertEquals(View.VISIBLE, icon.getVisibility());
            call(row, "clearData");
            assertEquals(View.GONE, icon.getVisibility());
            assertNull(icon.getContentDescription());
            assertNull(icon.getTooltipText());
        }
    }

    @Test void reusedRowsClearProvenanceAndKeepMediaCapabilityRestrictions() throws Exception {
        try (var environment = environment()) {
            View row = row(environment);
            row.setTag(42L);
            MusicDetail video = MusicDetail.fromTuneWeave(1, "bilibili:test", "video", "video", 3000, null, List.of());
            row.getClass().getMethod("bindData", MusicDetail.class).invoke(row, video);
            assertEquals(42L, row.getTag());
            assertInstanceOf(icyllis.modernui.widget.ImageButton.class, field(row, "sourceButton"));
            assertEquals(View.VISIBLE, field(row, "addToPlaylistButton").getVisibility());
            assertEquals(View.GONE, field(row, "likeButton").getVisibility());
            MusicDetail episode = MusicDetail.fromTuneWeave(2, "", "podcast_episode", "episode", 3000, null, List.of());
            row.getClass().getMethod("bindData", MusicDetail.class).invoke(row, episode);
            assertEquals(View.GONE, field(row, "addToPlaylistButton").getVisibility());
            assertEquals(View.GONE, field(row, "likeButton").getVisibility());
            call(row, "clearData");
            assertNull(row.getTag());
            assertNull(call(row, "getMusicDetail"));
            assertEquals(View.GONE, field(row, "sourceButton").getVisibility());
            assertEquals(View.GONE, field(row, "pusherInfo").getVisibility());
        }
    }

    @Test void playlistEditingOnlyChangesExtraActionsAndPrivateSourcesKeepTheirRedactedHint() throws Exception {
        try (var environment = environment()) {
            View row = row(environment);
            MusicDetail track = MusicDetail.fromTuneWeave(1, "bilibili:test", "video", "video", 3000, null, List.of())
                    .withPlaybackSource(new PlaybackSource("", "private", "do-not-display", "", "RANDOM"));
            row.getClass().getMethod("bindData", MusicDetail.class).invoke(row, track);
            View source = field(row, "sourceButton");
            assertEquals(View.VISIBLE, source.getVisibility());
            assertTrue(source.isEnabled(), "Tooltip requires an enabled anchor");
            assertTrue(source.getContentDescription().toString().endsWith(".source.private"));
            assertFalse(source.getContentDescription().toString().contains("do-not-display"));
            source.callOnClick(); // A non-navigable source must not issue a service request.
            View like = field(row, "likeButton");
            like.setEnabled(false);
            View edit = (View) row.getClass().getMethod("addActionButton", String.class, CharSequence.class, View.OnClickListener.class)
                    .invoke(row, "unused.png", "edit", (View.OnClickListener) ignored -> {});
            var setEditing = row.getClass().getMethod("setExtraActionsEnabled", boolean.class);
            setEditing.invoke(row, false);
            assertFalse(edit.isEnabled());
            assertTrue(source.isEnabled());
            setEditing.invoke(row, true);
            assertTrue(edit.isEnabled());
            assertFalse(like.isEnabled());
        }
    }

    @Test void detailRowsReplaceSameIdMetadataAndQueueTheCurrentSourceOnce() throws Exception {
        try (var environment = environment()) {
            var factory = environment.productionClass(COMPONENT + "MusicListFactory")
                    .getDeclaredMethod("createItem", ViewGroup.class, Function.class, UnaryOperator.class);
            factory.setAccessible(true);
            var source = new AtomicReference<>(PlaybackSource.NONE);
            var blocked = new java.util.concurrent.atomic.AtomicBoolean();
            var parent = new LinearLayout(context);
            View row = (View) factory.invoke(null, parent, (Function<View, Boolean>) ignored -> blocked.get(),
                    (UnaryOperator<MusicDetail>) track -> track.withPlaybackSource(source.get()));
            var bound = new AtomicInteger();
            var list = environment.productionClass(ROOT + "client.ui.layouts.MusicVirtualizedListLayout")
                    .getConstructor(Context.class, Function.class, Consumer.class)
                    .newInstance(context, (Function<ViewGroup, View>) ignored -> row, (Consumer<View>) ignored -> bound.incrementAndGet());
            var field = VirtualizedListLayout.class.getDeclaredField("adapter");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            var adapter = (VirtualizedListLayout.Adapter<MusicDetail, View>) field.get(list);
            assertSame(row, adapter.createItem(parent));
            MusicDetail original = MusicDetail.fromTuneWeave(17, "bilibili:test", "video", "old", 3000, null, List.of());
            MusicDetail refreshed = MusicDetail.fromTuneWeave(17, "bilibili:test", "video", "new", 3000, null, List.of());
            adapter.bindItem(row, original);
            row.setTag("old");
            adapter.bindItem(row, refreshed);
            assertNull(row.getTag());
            assertEquals(2, bound.get());
            assertSame(refreshed, call(row, "getMusicDetail"));
            source.set(new PlaybackSource("bilibili:playlist:17", "playlist", "List", "", "MANUAL"));
            row.callOnClick();
            blocked.set(true);
            row.callOnClick();
            var feedback = environment.loadClass(ROOT + "client.ui.QueueSubmissionFeedback");
            assertEquals(1, feedback.getField("submissions").getInt(null));
            MusicDetail submitted = (MusicDetail) feedback.getField("track").get(null);
            assertEquals("new", submitted.getName());
            assertEquals(source.get(), submitted.getPlaybackSource());
            assertEquals(PlaybackSource.NONE, refreshed.getPlaybackSource());
        }
    }

    @Test void cloudDeleteAndMoreStayClickableAfterNarrowingAndExpansion() throws Exception {
        try (var environment = environment()) {
            Object cloud = environment.productionClass(COMPONENT + "CloudTrackItem").getConstructor(Context.class).newInstance(context);
            var deleted = new AtomicReference<CloudTrackEntry>();
            var opened = new AtomicReference<CloudTrackEntry>();
            cloud.getClass().getMethod("setOnDelete", Consumer.class).invoke(cloud, (Consumer<CloudTrackEntry>) deleted::set);
            cloud.getClass().getMethod("setOnMore", Consumer.class).invoke(cloud, (Consumer<CloudTrackEntry>) opened::set);
            MusicDetail track = MusicDetail.fromTuneWeave(3, "netease:cloud:test", "cloud_upload", "upload", 3000, null, List.of());
            var entry = new CloudTrackEntry(3, new TuneWeaveCloudTrack("netease:cloud:test", track, "test.flac", 1024, "", 0, "", "", ""), null);
            cloud.getClass().getMethod("bindData", CloudTrackEntry.class).invoke(cloud, entry);
            View row = field(cloud, "musicItem");
            var actions = (LinearLayout) call(row, "getButtonsLayout");
            measure(row, 399);
            assertActionSizes(actions, row.dp(22));
            findAction(actions, ".button.delete").callOnClick();
            findAction(actions, ".button.more").callOnClick();
            assertSame(entry, deleted.get()); assertSame(entry, opened.get());
            measure(row, 416);
            assertActionSizes(actions, row.dp(40));
        }
    }

    private static View findAction(LinearLayout actions, String key) {
        for (int i = 0; i < actions.getChildCount(); i++) {
            View action = actions.getChildAt(i);
            if (("musichud_tuneweave" + key).contentEquals(action.getContentDescription() == null ? "" : action.getContentDescription())) return action;
        }
        throw new AssertionError("Missing action " + key);
    }
    private static void assertActionSizes(LinearLayout actions, int size) {
        for (int i = 0; i < actions.getChildCount(); i++) {
            assertEquals(size, actions.getChildAt(i).getLayoutParams().width);
            assertEquals(size, actions.getChildAt(i).getLayoutParams().height);
        }
    }
    private static void measure(View view, int width) {
        view.measure(MeasureSpec.makeMeasureSpec(view.dp(width), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(view.dp(100), MeasureSpec.AT_MOST));
    }
    private View row(StaggeredLyricLifecycleTest.Environment environment) throws Exception {
        return (View) environment.productionClass(COMPONENT + "MusicListItem").getConstructor(Context.class).newInstance(context);
    }
    private static Object call(Object target, String method) throws Exception { return target.getClass().getMethod(method).invoke(target); }
    private static View field(Object target, String name) throws Exception {
        var field = target.getClass().getDeclaredField(name); field.setAccessible(true); return (View) field.get(target);
    }
    private StaggeredLyricLifecycleTest.Environment environment() throws Exception {
        context.getResources().getDisplayMetrics().setToDefaults();
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(ROOT + "MusicHud", "public class MusicHud { public static final String MOD_ID=\"musichud_tuneweave\"; public static org.apache.logging.log4j.Logger getLogger(Class<?> c) { return org.apache.logging.log4j.LogManager.getLogger(c); } }");
        sources.put("net.minecraft.client.resources.language.I18n", "public class I18n { public static String get(String key, Object... args) { return key; } }");
        sources.put(ROOT + "client.services.music.MusicService", "public class MusicService { public static MusicService getInstance() { return new MusicService(); } public indi.mopelotus.musichud.beans.state.IMusicTrackState getMusicTrackState(indi.mopelotus.musichud.beans.music.MusicDetail d) { throw new AssertionError(\"No platform-track request expected\"); } }");
        sources.put(ROOT + "client.ui.QueueSubmissionFeedback", """
                import indi.mopelotus.musichud.beans.music.MusicDetail;
                public final class QueueSubmissionFeedback {
                    public static MusicDetail track;
                    public static int submissions;
                    public static void submit(icyllis.modernui.view.View v, MusicDetail value) {
                        track = value;
                        submissions++;
                    }
                }
                """);
        sources.put(ROOT + "client.utils.image.ImageUtils", "public class ImageUtils { public static icyllis.modernui.graphics.Image getImageFromResource(String p) { return null; } public static icyllis.modernui.text.style.ImageSpan getIconSpan(icyllis.modernui.graphics.Image i) { return null; } }");
        sources.put(COMPONENT + "UrlImageView", "public class UrlImageView extends icyllis.modernui.view.View { public UrlImageView(icyllis.modernui.core.Context c) { super(c); } public void setCornerRadius(int r) {} public void setAspectRatio(float r) {} public void loadUrl(String s) {} public void clear() {} }");
        sources.put(COMPONENT + "MarqueeTextView", "public class MarqueeTextView extends icyllis.modernui.widget.TextView { public MarqueeTextView(icyllis.modernui.core.Context c) { super(c); } }");
        sources.put(COMPONENT + "PlayerHeadView", "public class PlayerHeadView extends icyllis.modernui.view.View { private java.util.function.Supplier<?> supplier; public PlayerHeadView(icyllis.modernui.core.Context c) { super(c); } public void setOnAvatarStateChangedListener(Runnable r) {} public void setPlayerSkinSupplier(java.util.function.Supplier<?> s) { supplier=s; } public java.util.function.Supplier<?> getPlayerSkinSupplier() { return supplier; } public boolean isAvatarReady() { return false; } }");
        sources.put(COMPONENT + "Tooltip", "public class Tooltip { public static Tooltip attach(icyllis.modernui.view.View v, CharSequence text) { return null; } public static void handleHover(icyllis.modernui.view.View v, icyllis.modernui.view.MotionEvent e) {} }");
        sources.put(COMPONENT + "ToggleTrackLikeStateButton", "public class ToggleTrackLikeStateButton extends icyllis.modernui.widget.ImageButton { public ToggleTrackLikeStateButton(icyllis.modernui.core.Context c) { super(c); } public void bindMusicList(indi.mopelotus.musichud.beans.state.IMusicTrackState.IPlaylistSubState s) {} }");
        sources.put(COMPONENT + "ModifyPlaylistTrackModalButton", "public class ModifyPlaylistTrackModalButton extends icyllis.modernui.widget.ImageButton { public ModifyPlaylistTrackModalButton(icyllis.modernui.core.Context c) { super(c); } public void bindMusicDetail(indi.mopelotus.musichud.beans.music.MusicDetail d) {} }");
        sources.put(ROOT + "client.utils.ui.InsetBackgroundFactory", """
                public class InsetBackgroundFactory {
                    public record Padding(int left,int top,int right,int bottom) {}
                    public static InsetBackgroundFactoryBuilder builder() { return new InsetBackgroundFactoryBuilder(); }
                    public icyllis.modernui.graphics.drawable.ShapeDrawable applyBackgroundTo(icyllis.modernui.view.View v) { v.setStateListAnimator(null); return null; }
                    public static class InsetBackgroundFactoryBuilder {
                        public InsetBackgroundFactoryBuilder inset(int i) { return this; } public InsetBackgroundFactoryBuilder cornerRadius(int i) { return this; }
                        public InsetBackgroundFactoryBuilder backgroundColor(icyllis.modernui.util.ColorStateList c) { return this; }
                        public InsetBackgroundFactoryBuilder padding(Padding p) { return this; } public InsetBackgroundFactory build() { return new InsetBackgroundFactory(); }
                    }
                }
                """);
        return new StaggeredLyricLifecycleTest.Environment(fixtures, context, sources,
                Set.of(COMPONENT + "MusicPlatformIcon", COMPONENT + "MusicListItem", COMPONENT + "MusicListFactory", COMPONENT + "CloudTrackItem", COMPONENT + "PlaybackSourceLink",
                        ROOT + "client.ui.layouts.MusicVirtualizedListLayout"));
    }
}
