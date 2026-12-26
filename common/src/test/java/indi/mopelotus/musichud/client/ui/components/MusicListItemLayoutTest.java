package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.LinearLayout;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveCloudTrack;
import indi.mopelotus.musichud.client.ui.dto.CloudTrackEntry;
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
                Set.of(COMPONENT + "MusicListItem", COMPONENT + "MusicListFactory", COMPONENT + "CloudTrackItem", COMPONENT + "PlaybackSourceLink"));
    }
}
