package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.animation.LayoutTransition;
import icyllis.modernui.core.Context;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.MotionEvent;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.ImageView;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import net.minecraft.client.resources.language.I18n;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.beans.music.PusherInfo;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.utils.PlayerInfoUtil;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/** Shared pusher presentation; each binding resolves its own player and rejects stale lookups. */
public class PusherWidget extends LinearLayout {
    private final PlayerHeadView pusherHeadView;
    private final TextView pusherText;
    private final FrameLayout avatar;
    private final ImageView fallback;
    private long binding;

    public PusherWidget(Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        avatar = new FrameLayout(context);
        fallback = new ImageView(context);
        fallback.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        var icon = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/user_star.png");
        if (icon != null) fallback.setImageDrawable(new ScaledImageDrawable(
                context.getResources(), icon, dp(14), dp(14)));
        fallback.setAlpha(0.8f);
        avatar.addView(fallback, new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER));
        pusherHeadView = new PlayerHeadView(context);
        avatar.addView(pusherHeadView, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        pusherHeadView.setOnAvatarStateChangedListener(() ->
                fallback.setVisibility(pusherHeadView.isAvatarReady() ? GONE : VISIBLE));
        var headParams = new LayoutParams(dp(18), dp(18));
        headParams.setMargins(0, 0, dp(4), 0);
        addView(avatar, headParams);
        pusherText = new TextView(context);
        pusherText.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        pusherText.setTextSize(Theme.TEXT_SIZE_NORMAL);
        pusherText.setSingleLine();
        var textParams = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        textParams.gravity = Gravity.CENTER_VERTICAL;
        addView(pusherText, textParams);
        var transition = new LayoutTransition();
        transition.enableTransitionType(LayoutTransition.CHANGING);
        // Animating a recycled ancestor pulls the next song back to the previous row.
        transition.setAnimateParentHierarchy(false);
        setLayoutTransition(transition);
        clear();
    }

    public PlayerHeadView getPusherHeadView() { return pusherHeadView; }
    public TextView getPusherText() { return pusherText; }

    public void setIconOnly(boolean iconOnly) {
        setGravity(iconOnly ? Gravity.CENTER : Gravity.CENTER_VERTICAL);
        pusherText.setVisibility(iconOnly ? GONE : VISIBLE);
        ((LayoutParams) avatar.getLayoutParams()).rightMargin = iconOnly ? 0 : dp(4);
        requestLayout();
    }

    @Override
    protected boolean dispatchHoverEvent(MotionEvent event) {
        Tooltip.handleHover(this, event);
        return super.dispatchHoverEvent(event);
    }

    public void clear() {
        binding++;
        pusherHeadView.setPlayerSkinSupplier(null);
        pusherHeadView.setVisibility(GONE);
        pusherText.setText("");
        setContentDescription(null);
        Tooltip.attach(this, null);
        setVisibility(GONE);
    }

    public void bind(@Nullable PusherInfo info) {
        clear();
        if (info == null || PusherInfo.EMPTY.equals(info) || info.getPlayerName() == null
                || info.getPlayerName().isBlank()) return;
        long ticket = binding;
        pusherText.setText(info.getPlayerName());
        String label = I18n.get(MusicHud.MOD_ID + ".text.pusherSource") + info.getPlayerName();
        setContentDescription(label);
        Tooltip.attach(this, label);
        setVisibility(VISIBLE);
        pusherHeadView.setPlayerSkinSupplier(() -> {
            if (ticket != binding) return null;
            ResourceLocation skin = null;
            try { skin = PlayerInfoUtil.getPlayerSkin(PlayerInfoUtil.getPlayerInfoByUUID(info.getPlayerUUID())); }
            catch (Exception ignored) { }
            if (ticket != binding) return null;
            pusherHeadView.setVisibility(skin == null && !pusherHeadView.isAvatarReady() ? GONE : VISIBLE);
            return skin;
        });
    }
}
