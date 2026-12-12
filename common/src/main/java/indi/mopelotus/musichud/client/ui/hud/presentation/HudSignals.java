package indi.mopelotus.musichud.client.ui.hud.presentation;

import indi.mopelotus.musichud.client.ui.hud.layout.doc.HudCondition;

import java.util.Locale;

/** Per-frame element visibility inputs. The document binds elements with {@code visibleWhen}. */
public record HudSignals(boolean title, boolean artists, boolean album, boolean lyrics,
                         boolean playerHead, boolean statusIcon, boolean nowPlaying, boolean platform) {
    public static final HudSignals ALL =
            new HudSignals(true, true, true, true, true, true, true, true);

    /** Resolves one signal name; unknown names stay false. */
    public boolean value(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "title" -> title;
            case "artists" -> artists;
            case "album" -> album;
            case "lyrics" -> lyrics;
            case "playerhead" -> playerHead;
            case "statusicon" -> statusIcon;
            case "platform" -> platform;
            case "nowplaying" -> nowPlaying;
            default -> false;
        };
    }

    public boolean test(String expression) {
        return HudCondition.parse(expression).test(this::value);
    }
}
