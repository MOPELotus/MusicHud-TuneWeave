package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.text.SpannableString;
import icyllis.modernui.text.Spanned;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.widget.LinearLayout;
import icyllis.modernui.widget.TextView;
import indi.mopelotus.musichud.beans.music.Artist;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class ArtistCard extends LinearLayout {
    public static final int imageSize = 140;
    private final InsetBackgroundFactory backgroundFactory = InsetBackgroundFactory.builder()
            .cornerRadius(dp(12))
            .inset(dp(1))
            .padding(new InsetBackgroundFactory.Padding(dp(8), dp(8), dp(8), dp(8))).build();
    private UrlImageView albumImage;
    private MusicPlatformIcon platformIcon;
    private TextView artistName;
    private TextView productionsCounts;
    private Artist artist;

    public ArtistCard(Context context) {
        super(context);
        initView(context);
    }

    private void initView(Context context) {
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_VERTICAL);
        LayoutParams layoutParams = new LayoutParams(dp(imageSize + 20), WRAP_CONTENT);
        setLayoutParams(layoutParams);

        albumImage = new UrlImageView(context);
        albumImage.setCircular(true);
        addView(albumImage, new LayoutParams(dp(imageSize), dp(imageSize)));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(VERTICAL);
        texts.setGravity(Gravity.CENTER_HORIZONTAL);
        addView(texts);

        artistName = new TextView(context);
        artistName.setSingleLine(false);
        artistName.setMaxLines(4);
        artistName.setTextSize(Theme.TEXT_SIZE_NORMAL);
        artistName.setTextColor(Theme.NORMAL_TEXT_COLOR);
        artistName.setTextAlignment(TEXT_ALIGNMENT_CENTER);
        LinearLayout nameRow = new LinearLayout(context);
        nameRow.setGravity(Gravity.CENTER);
        platformIcon = MusicPlatformIcon.prepend(nameRow, 14);
        nameRow.addView(artistName, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        LayoutParams params = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.setMargins(0, dp(4), 0, 0);
        texts.addView(nameRow, params);

        productionsCounts = new TextView(context);
        productionsCounts.setTextSize(Theme.TEXT_SIZE_NORMAL);
        productionsCounts.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        productionsCounts.setTextAlignment(TEXT_ALIGNMENT_CENTER);
        texts.addView(productionsCounts);

        backgroundFactory.applyBackgroundTo(this);

        setClickable(true);
        setOnClickListener((view) -> {
            RouterContainer routerContainer = RouterContainer.getInstance();
            if (routerContainer != null && artist != null) {
                routerContainer.pushNavigate(
                        new ArtistDetailView(context, artist)
                );
            }
        });
    }

    public void bindData(Artist artist) {
        albumImage.loadUrl(artist.getAvatarThumbnailUrl(dp(imageSize)));
        platformIcon.bindReference(artist.getSourceRef());
        artistName.setText(artist.getName());
        int musicCount = artist.getMusicCount();
        String albumIcon = "\uD83D\uDDB8";
        String musicIcon = "♫";
        boolean showMusicCount = musicCount > 0;
        String string = albumIcon + " " + artist.getAlbumCount() + (showMusicCount ? ("  " + musicIcon + " " + musicCount) : "");
        SpannableString countsString = new SpannableString(string);

        Image albumIconImage = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/disc_album.png");
        if (albumIconImage != null) {
            int start = string.indexOf(albumIcon);
            if (start >= 0) {
                countsString.setSpan(ImageUtils.getIconSpan(albumIconImage), start, start + albumIcon.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        if (showMusicCount) {
            Image listIconImage = ImageUtils.getImageFromResource("/assets/musichud_tuneweave/textures/gui/icons/list_music.png");
            if (listIconImage != null) {
                int start = string.indexOf(musicIcon);
                if (start >= 0) {
                    countsString.setSpan(ImageUtils.getIconSpan(listIconImage), start, start + musicIcon.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
        }

        productionsCounts.setText(countsString);
        this.artist = artist;
    }
}