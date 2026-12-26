package indi.mopelotus.musichud.client.ui.pages;

import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.drawable.ShapeDrawable;
import icyllis.modernui.text.TextPaint;
import icyllis.modernui.text.TextUtils;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.widget.FrameLayout;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeavePodcast;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveRadioStation;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.MusicPlatformIcon;
import indi.mopelotus.musichud.client.ui.components.Tooltip;
import indi.mopelotus.musichud.client.ui.components.UrlImageView;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;

import net.minecraft.client.resources.language.I18n;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** A shared cover tile for program discovery, subscriptions and podcast search. */
public final class PodcastProgramCard extends LinearLayout {
    public static final int WIDTH_DP = 174;
    public static final int HEIGHT_DP = 246;

    public PodcastProgramCard(Context context, TuneWeavePodcast podcast, OnClickListener toggle) {
        this(context, podcast.reference(), podcast.name(), podcast.coverUrl(), podcast.description(),
                podcast.creatorName().isBlank() ? podcast.category() : podcast.creatorName(),
                I18n.get(MusicHud.MOD_ID + ".text.programs.episodes").replace("{}", Long.toString(podcast.episodeCount())),
                podcast.subscribed(), toggle);
    }

    PodcastProgramCard(Context context, TuneWeaveRadioStation station, OnClickListener toggle) {
        this(context, station.reference(), station.name(), station.coverUrl(), station.description(),
                station.currentProgram().isBlank() ? station.region() : station.currentProgram(),
                station.category(), station.subscribed(), toggle);
    }

    private PodcastProgramCard(Context context, String reference, String name, String cover, String description,
                               String byline, String badge, boolean subscribed, OnClickListener toggle) {
        super(context);
        setOrientation(VERTICAL);
        int pad = dp(7);
        InsetBackgroundFactory.builder().cornerRadius(dp(16))
                .padding(new InsetBackgroundFactory.Padding(pad, pad, pad, pad))
                .build().applyBackgroundTo(this);
        FrameLayout art = new FrameLayout(context);
        UrlImageView image = new UrlImageView(context);
        image.setCornerRadius(dp(12));
        image.setSquareCrop(true);
        image.loadUrl(cover == null || cover.isBlank() ? MusicHud.ICON_BASE64 : cover);
        art.addView(image, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        if (!badge.isBlank()) {
            TextView caption = PodcastMediaHeader.text(context, Theme.TEXT_SIZE_SMALL, Theme.EMPHASIZE_TEXT_COLOR);
            caption.setText(badge);
            caption.setSingleLine(true);
            caption.setEllipsize(TextUtils.TruncateAt.END);
            caption.setBackground(scrim(dp(9)));
            caption.setPadding(dp(8), dp(3), dp(8), dp(3));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
            lp.setMargins(pad, 0, pad, pad);
            art.addView(caption, lp);
        }
        if (toggle != null) {
            FrameLayout button = new FrameLayout(context);
            button.setBackground(scrim(dp(16)));
            button.addView(PodcastMediaHeader.icon(context, subscribed ? ".button.unsubscribe" : ".button.subscribe",
                    subscribed ? "heart_filled" : "heart", toggle), new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(32), dp(32), Gravity.TOP | Gravity.END);
            lp.setMargins(0, pad, pad, 0);
            art.addView(button, lp);
        }
        addView(art, new LayoutParams(MATCH_PARENT, dp(160)));

        LinearLayout titleRow = new LinearLayout(context);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.setPadding(dp(2), dp(8), dp(2), dp(2));
        MusicPlatformIcon.prepend(titleRow, 14).bindReference(reference);
        TextView title = PodcastMediaHeader.text(context, Theme.TEXT_SIZE_NORMAL, Theme.EMPHASIZE_TEXT_COLOR);
        title.setText(name);
        title.setTextStyle(TextPaint.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(title, new LayoutParams(0, WRAP_CONTENT, 1));
        addView(titleRow, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        if (!byline.isBlank()) {
            TextView subtitle = PodcastMediaHeader.text(context, Theme.TEXT_SIZE_SMALL, Theme.SECONDARY_TEXT_COLOR);
            subtitle.setSingleLine(true);
            subtitle.setEllipsize(TextUtils.TruncateAt.END);
            subtitle.setText(byline);
            subtitle.setPadding(dp(2), 0, dp(2), 0);
            addView(subtitle, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        Tooltip.attach(this, description.isBlank() ? name : name + "\n" + description);
    }

    private static ShapeDrawable scrim(int radius) {
        ShapeDrawable background = new ShapeDrawable();
        background.setCornerRadius(radius);
        background.setColor(0xAA101014);
        return background;
    }
}
