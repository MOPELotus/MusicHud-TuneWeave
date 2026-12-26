package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.View;
import icyllis.modernui.widget.ImageView;
import icyllis.modernui.widget.LinearLayout;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.Album;
import indi.mopelotus.musichud.beans.music.MusicCollection;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.beans.music.Playlist;
import indi.mopelotus.musichud.beans.music.Privacy;
import indi.mopelotus.musichud.beans.user.ProfileConfigData;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.mopelotus.musichud.client.utils.image.PlatformIconUtils;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import net.minecraft.client.resources.language.I18n;

import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** The provider of the displayed item, independent of the selected account or queue origin. */
public final class MusicPlatformIcon extends ImageView {
    private final int size;
    private TuneWeavePlatform platform;

    private MusicPlatformIcon(Context context, int sizeDp) {
        super(context);
        size = dp(sizeDp);
        setVisibility(GONE);
    }

    public static MusicPlatformIcon prepend(LinearLayout row, int sizeDp) {
        var icon = new MusicPlatformIcon(row.getContext(), sizeDp);
        var params = new LinearLayout.LayoutParams(icon.size, icon.size);
        params.setMargins(0, 0, icon.dp(6), 0);
        row.addView(icon, 0, params);
        return icon;
    }

    public static MusicPlatformIcon wrapTitle(LinearLayout parent, View title, LinearLayout.LayoutParams params, int sizeDp) {
        var row = new LinearLayout(parent.getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        var icon = prepend(row, sizeDp);
        row.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        parent.addView(row, params);
        return icon;
    }

    public void bind(MusicDetail detail) {
        bindPlatform(PlatformIconUtils.platform(detail));
    }

    public void bindReference(String reference) {
        bindPlatform(PlatformIconUtils.fromReference(reference));
    }

    public void bindCollection(MusicCollection collection) {
        if (collection instanceof Playlist playlist && (playlist.getPrivacy() != Privacy.PRIVATE
                || playlist.getCreator().equals(ProfileConfigData.getInstance().getProfile()))) {
            bindReference(playlist.getSourceRef());
        } else if (collection instanceof Album album) {
            bindReference(album.getSourceRef());
        } else {
            bindPlatform(null);
        }
    }

    public void bindPlatform(TuneWeavePlatform next) {
        if (next == platform) return;
        platform = next;
        String label = next == null ? null : I18n.get(MusicHud.MOD_ID + ".platform." + next.apiName());
        setContentDescription(label);
        setTooltipText(label);
        setImageDrawable(null);
        setVisibility(next == null ? GONE : VISIBLE);
        if (isAttachedToWindow()) loadIcon();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        loadIcon();
    }

    @Override
    protected void onDetachedFromWindow() {
        setImageDrawable(null);
        super.onDetachedFromWindow();
    }

    private void loadIcon() {
        if (platform == null) return;
        var image = PlatformIconUtils.image(platform, size);
        setImageDrawable(image == null ? null : new ScaledImageDrawable(getContext().getResources(), image, size, size));
        setVisibility(image == null ? GONE : VISIBLE);
    }
}
