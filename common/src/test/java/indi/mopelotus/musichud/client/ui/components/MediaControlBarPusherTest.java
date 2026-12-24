package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.beans.music.PusherInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.*;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/** Runs the real 1.4 media controls and pusher lifecycle with resource-free image/service endpoints. */
class MediaControlBarPusherTest {
    private static final String ROOT = "indi.mopelotus.musichud.";
    private static final String COMPONENT = ROOT + "client.ui.components.";
    @TempDir Path fixtures;
    private final LayoutTestContext context = new LayoutTestContext();

    @Test void emptyAndBlankPushersRemoveTheWholeRowAcrossRealBindings() throws Exception {
        try (var e = environment()) {
            Object card = card(e);
            assertHidden(card);
            bind(card, music(PusherInfo.EMPTY)); assertHidden(card);
            bind(card, music(new PusherInfo(UUID.randomUUID(), "   "))); assertHidden(card);
            bind(card, music(new PusherInfo(new UUID(0, 0), "placeholder"))); assertHidden(card);
            bind(card, music(new PusherInfo(UUID.randomUUID(), "player")));
            assertEquals(View.VISIBLE, view(card, "getPusherRow").getVisibility());
            assertEquals("player", ((TextView) call(card, "getPusherText")).getText().toString());
            assertEquals(View.GONE, view(card, "getPusherText").getVisibility());
            assertTrue(view(card, "getPusherRow").getContentDescription().toString().endsWith("player"));
            bind(card, MusicDetail.NONE); assertHidden(card);
            bind(card, music(new PusherInfo(UUID.randomUUID(), "again")));
            bind(card, null); assertHidden(card);
        }
    }

    @Test void oldSuppliersCannotResolveSkinAfterRapidClearAndRebind() throws Exception {
        try (var e = environment()) {
            Object card = card(e);
            UUID first = UUID.randomUUID(), second = UUID.randomUUID();
            bind(card, music(new PusherInfo(first, "first")));
            var old = supplier(card);
            assertNotNull(old.get());
            bind(card, music(PusherInfo.EMPTY));
            assertNull(old.get()); assertHidden(card);
            bind(card, music(new PusherInfo(second, "second")));
            assertNull(old.get());
            assertNotNull(supplier(card).get());
            assertEquals(second, e.loadClass(ROOT + "client.utils.PlayerInfoUtil").getField("last").get(null));
            bind(card, null); assertNull(old.get()); assertHidden(card);
        }
    }

    @Test void skinCompletionThatReentersAnEmptyBindCannotReviveThePusher() throws Exception {
        try (var e = environment()) {
            Object card = card(e);
            bind(card, music(new PusherInfo(UUID.randomUUID(), "player")));
            var old = supplier(card);
            e.loadClass(ROOT + "client.utils.PlayerInfoUtil").getField("duringResolve").set(null, (Runnable) () -> {
                try { bind(card, music(PusherInfo.EMPTY)); } catch (Exception ex) { throw new AssertionError(ex); }
            });
            assertNull(old.get());
            assertHidden(card);
        }
    }

    @Test void sharedWidgetHidesMissingSkinsAndRestoresThemWithoutChangingTheBoundPlayer() throws Exception {
        try (var e = environment()) {
            Object card = card(e);
            UUID player = UUID.randomUUID();
            bind(card, music(new PusherInfo(player, "player")));
            var lookup = e.loadClass(ROOT + "client.utils.PlayerInfoUtil");
            lookup.getField("missing").setBoolean(null, true);
            assertNull(supplier(card).get());
            assertEquals(View.GONE, view(card, "getPusherHeadView").getVisibility());
            assertEquals(View.VISIBLE, view(card, "getPusherRow").getVisibility());
            lookup.getField("missing").setBoolean(null, false);
            assertNotNull(supplier(card).get());
            assertEquals(View.VISIBLE, view(card, "getPusherHeadView").getVisibility());
            assertEquals(player, lookup.getField("last").get(null));
            assertTrue(((icyllis.modernui.view.ViewGroup)view(card, "getPusherRow")).getLayoutTransition()
                    .isTransitionTypeEnabled(icyllis.modernui.animation.LayoutTransition.CHANGING));
            bind(card, null); assertHidden(card);
        }
    }

    private MusicDetail music(PusherInfo info) {
        var detail = MusicDetail.fromTuneWeave(UUID.randomUUID().getLeastSignificantBits(), "qq:test", "video", "track", 3000, null, List.of());
        detail.setPusherInfo(info); return detail;
    }
    private Object card(StaggeredLyricLifecycleTest.Environment e) throws Exception {
        return e.productionClass(COMPONENT + "MediaControlBar").getConstructor(Context.class).newInstance(context);
    }
    private void bind(Object card, MusicDetail detail) throws Exception { card.getClass().getMethod("bind", MusicDetail.class).invoke(card, detail); }
    private Object call(Object card, String name) throws Exception {
        if (card.getClass().getName().equals(COMPONENT + "MediaControlBar")) {
            var field = card.getClass().getDeclaredField("pusherWidget");
            field.setAccessible(true);
            card = field.get(card);
            if (name.equals("getPusherRow")) return card;
        }
        return card.getClass().getMethod(name).invoke(card);
    }
    private View view(Object card, String getter) throws Exception { return (View) call(card, getter); }
    private Supplier<?> supplier(Object card) throws Exception { return (Supplier<?>) call(call(card, "getPusherHeadView"), "getPlayerSkinSupplier"); }
    private void assertHidden(Object card) throws Exception {
        assertEquals(View.GONE, view(card, "getPusherRow").getVisibility());
        assertEquals(View.GONE, view(card, "getPusherHeadView").getVisibility());
        assertEquals("", ((TextView) call(card, "getPusherText")).getText().toString());
        assertNull(supplier(card));
        assertNull(view(card, "getPusherRow").getContentDescription());
    }
    private StaggeredLyricLifecycleTest.Environment environment() throws Exception {
        Map<String, String> s = new LinkedHashMap<>();
        s.put(ROOT + "MusicHud", "public class MusicHud { public static final String ICON_BASE64=\"icon\", MOD_ID=\"musichud_tuneweave\"; public static org.apache.logging.log4j.Logger getLogger(Class<?> t) { return org.apache.logging.log4j.LogManager.getLogger(t); } }");
        s.put("net.minecraft.client.resources.language.I18n", "public class I18n { public static String get(String key, Object... values) { return key; } }");
        s.put("net.minecraft.resources.Identifier", "public record Identifier(String value) {}");
        s.put("net.minecraft.client.multiplayer.PlayerInfo", "public class PlayerInfo {}");
        s.put(ROOT + "client.utils.PlayerInfoUtil", """
                public class PlayerInfoUtil {
                    public static java.util.UUID last; public static Runnable duringResolve; public static boolean missing;
                    public static net.minecraft.client.multiplayer.PlayerInfo getPlayerInfoByUUID(java.util.UUID uuid) {
                        last=uuid; Runnable next=duringResolve; duringResolve=null; if(next!=null) next.run();
                        return new net.minecraft.client.multiplayer.PlayerInfo();
                    }
                    public static net.minecraft.resources.Identifier getPlayerSkin(net.minecraft.client.multiplayer.PlayerInfo info) { return missing ? null : new net.minecraft.resources.Identifier("skin"); }
                }
                """);
        s.put(COMPONENT + "PlayerHeadView", """
                public class PlayerHeadView extends icyllis.modernui.widget.FrameLayout {
                    private java.util.function.Supplier<net.minecraft.resources.Identifier> supplier;
                    public PlayerHeadView(icyllis.modernui.core.Context c) { super(c); }
                    public boolean isAvatarReady() { return false; }
                    public void setOnAvatarStateChangedListener(Runnable listener) {}
                    public void setPlayerSkinSupplier(java.util.function.Supplier<net.minecraft.resources.Identifier> s) { supplier=s; if(s!=null) s.get(); }
                    public java.util.function.Supplier<net.minecraft.resources.Identifier> getPlayerSkinSupplier() { return supplier; }
                }
                """);
        s.put(COMPONENT + "volume.VolumeIconButton", "public class VolumeIconButton extends icyllis.modernui.widget.Button { public VolumeIconButton(icyllis.modernui.core.Context c) { super(c); } }");
        s.put(COMPONENT + "volume.VolumeUiController", "public class VolumeUiController { public static VolumeUiController getInstance() { return new VolumeUiController(); } public void dismiss() {} }");
        s.put(COMPONENT + "Tooltip", "public class Tooltip { public static Tooltip attach(icyllis.modernui.view.View anchor, CharSequence text) { return null; } }");
        s.put(ROOT + "client.utils.image.ImageUtils", "public class ImageUtils { public static icyllis.modernui.graphics.Image getImageFromResource(String path) { return null; } public static String coverPlaceholder() { return \"icon\"; } }");
        s.put(COMPONENT + "PlaybackSourceLink", "public class PlaybackSourceLink extends icyllis.modernui.widget.Button { public PlaybackSourceLink(icyllis.modernui.core.Context c) { super(c); } public void setIconOnly(boolean compact) {} public void bind(indi.mopelotus.musichud.beans.music.PlaybackSource s) {} }");
        s.put(COMPONENT + "ToggleTrackLikeStateButton", "public class ToggleTrackLikeStateButton extends icyllis.modernui.widget.Button { public ToggleTrackLikeStateButton(icyllis.modernui.core.Context c) { super(c); } public void bindMusicList(indi.mopelotus.musichud.beans.state.IMusicTrackState.IPlaylistSubState s) {} }");
        s.put(COMPONENT + "ModifyPlaylistTrackModalButton", "public class ModifyPlaylistTrackModalButton extends icyllis.modernui.widget.Button { public ModifyPlaylistTrackModalButton(icyllis.modernui.core.Context c) { super(c); } public void bindMusicDetail(indi.mopelotus.musichud.beans.music.MusicDetail s) {} }");
        s.put(COMPONENT + "VoteSkipButton", "public class VoteSkipButton extends icyllis.modernui.widget.Button { public VoteSkipButton(icyllis.modernui.core.Context c) { super(c); } public void reset() {} }");
        s.put(ROOT + "client.utils.ui.InsetBackgroundFactory", """
                public class InsetBackgroundFactory {
                    public record Padding(int left,int top,int right,int bottom) {}
                    public static InsetBackgroundFactoryBuilder builder() { return new InsetBackgroundFactoryBuilder(); }
                    public icyllis.modernui.graphics.drawable.ShapeDrawable applyBackgroundTo(icyllis.modernui.view.View view) { view.setStateListAnimator(null); return null; }
                    public static class InsetBackgroundFactoryBuilder {
                        public InsetBackgroundFactoryBuilder backgroundColor(icyllis.modernui.util.ColorStateList c) { return this; }
                        public InsetBackgroundFactoryBuilder padding(Padding p) { return this; }
                        public InsetBackgroundFactoryBuilder cornerRadius(int r) { return this; }
                        public InsetBackgroundFactoryBuilder inset(int r) { return this; }
                        public InsetBackgroundFactory build() { return new InsetBackgroundFactory(); }
                    }
                }
                """);
        // The resource identifier was renamed after 1.21.10. Read the real endpoint's
        // signature without initializing Minecraft, so these environment fixtures follow
        // production bytecode on both sides of that API change.
        ClassLoader loader = getClass().getClassLoader();
        Class<?> playerInfo = Class.forName("net.minecraft.client.multiplayer.PlayerInfo", false, loader);
        String skinType = Class.forName(ROOT + "client.utils.PlayerInfoUtil", false, loader)
                .getDeclaredMethod("getPlayerSkin", playerInfo).getReturnType().getSimpleName();
        Map<String, String> versioned = new LinkedHashMap<>();
        s.forEach((name, source) -> versioned.put(name.replace("Identifier", skinType),
                source.replace("Identifier", skinType)));
        return new StaggeredLyricLifecycleTest.Environment(fixtures, context, versioned);
    }
}
