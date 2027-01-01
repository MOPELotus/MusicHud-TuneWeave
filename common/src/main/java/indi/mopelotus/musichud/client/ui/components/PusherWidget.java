package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.view.MotionEvent;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.ImageView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.PusherInfo;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.mopelotus.musichud.client.utils.PlayerInfoUtil;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import net.minecraft.client.resources.language.I18n;
import org.jetbrains.annotations.Nullable;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;

/**
 * Compact requester marker from Ephern/MusicHud 1.4 Beta 1 (LGPL-3.0):
 * the avatar alone, the player name lives in the tooltip.
 */
public class PusherWidget extends FrameLayout {
    private static final String FALLBACK_ICON_PATH = "/assets/musichud_tuneweave/textures/gui/icons/user_star.png";
    private static final int DEFAULT_FALLBACK_ICON_SIZE_DP = 16;
    private static final float DEFAULT_FALLBACK_ICON_ALPHA = 0.8f;

    private final PlayerHeadView pusherHeadView;
    private final ImageView fallbackIconView;
    private int fallbackIconSizePx;
    private PusherInfo boundPusher;
    private long binding;

    public PusherWidget(Context context) {
        super(context);
        fallbackIconView = new ImageView(context);
        fallbackIconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        Image fallbackImage = ImageUtils.getImageFromResource(FALLBACK_ICON_PATH);
        if (fallbackImage != null) {
            var drawable = new ScaledImageDrawable(getContext().getResources(), fallbackImage);
            drawable.setFilter(true);
            fallbackIconView.setImageDrawable(drawable);
        }
        fallbackIconView.setAlpha(DEFAULT_FALLBACK_ICON_ALPHA);
        fallbackIconSizePx = dp(DEFAULT_FALLBACK_ICON_SIZE_DP);
        addView(fallbackIconView, new LayoutParams(MATCH_PARENT, MATCH_PARENT));

        pusherHeadView = new PlayerHeadView(context);
        addView(pusherHeadView, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        pusherHeadView.setOnAvatarStateChangedListener(this::updateFallbackIcon);
        clear();
    }

    /** Icon edge length in pixels, shrunk to fit the padded content box. */
    public void setFallbackIconSize(int sizePx) {
        fallbackIconSizePx = Math.max(0, sizePx);
        requestLayout();
    }

    public void setFallbackIconAlpha(float alpha) {
        fallbackIconView.setAlpha(Math.clamp(alpha, 0f, 1f));
    }

    public void clear() {
        long ticket = ++binding;
        boundPusher = null;
        pusherHeadView.setPlayerSkinSupplier(null);
        if (ticket != binding) return;
        setContentDescription(null);
        Tooltip.attach(this, null);
        setVisibility(GONE);
    }

    public void bind(@Nullable PusherInfo info) {
        if (info == null || PusherInfo.EMPTY.equals(info) || info.getPlayerName().isBlank()) {
            clear();
            return;
        }
        // The fork's head view isolates supplier identities. Reuse the supplier for the same
        // requester so a transient null lookup retains the upstream latched-skin behavior.
        long ticket;
        if (!info.equals(boundPusher)) {
            ticket = ++binding;
            boundPusher = info;
            pusherHeadView.setPlayerSkinSupplier(null);
            if (ticket != binding) return;
            if (!indi.mopelotus.musichud.server.playback.RadioLibrary.STATION.equals(info.getPlayerUUID())) {
                pusherHeadView.setPlayerSkinSupplier(() -> {
                    if (ticket != binding) return null;
                    try {
                        var skin = PlayerInfoUtil.getPlayerSkin(PlayerInfoUtil.getPlayerInfoByUUID(info.getPlayerUUID()));
                        return ticket == binding ? skin : null;
                    } catch (Exception ignored) {
                        return null;
                    }
                });
            }
        } else {
            ticket = binding;
            pusherHeadView.setPlayerSkinSupplier(pusherHeadView.getPlayerSkinSupplier());
        }
        if (ticket != binding) return;
        String label = I18n.get(MusicHud.MOD_ID + ".text.pusherSource") + info.getPlayerName();
        setContentDescription(label);
        Tooltip.attach(this, label);
        setVisibility(VISIBLE);
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        int contentW = right - left - getPaddingLeft() - getPaddingRight();
        int contentH = bottom - top - getPaddingTop() - getPaddingBottom();
        int box = Math.min(contentW, contentH);
        if (box <= 0) return;
        float scale = Math.min(1f, (float) fallbackIconSizePx / box);
        fallbackIconView.setPivotX(fallbackIconView.getWidth() / 2f);
        fallbackIconView.setPivotY(fallbackIconView.getHeight() / 2f);
        fallbackIconView.setScaleX(scale);
        fallbackIconView.setScaleY(scale);
    }

    private void updateFallbackIcon() {
        fallbackIconView.setVisibility(pusherHeadView.isAvatarReady() ? GONE : VISIBLE);
    }

    @Override
    protected boolean dispatchHoverEvent(MotionEvent event) {
        Tooltip.handleHover(this, event);
        return super.dispatchHoverEvent(event);
    }
}
