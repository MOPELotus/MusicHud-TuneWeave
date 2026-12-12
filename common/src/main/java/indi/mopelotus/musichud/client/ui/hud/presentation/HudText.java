package indi.mopelotus.musichud.client.ui.hud.presentation;

import java.util.Locale;
import java.util.regex.Pattern;

/** One immutable text snapshot shared by measurement and drawing. */
public record HudText(String title, String artists, String album, boolean idle, long played, long duration,
                      String playTime, String totalTime, String remainingTime) {
    // A short custom template can repeat long titles. Bound the expanded string before shaping.
    private static final int MAX_LENGTH = 4096;
    private static final Pattern TOKEN = Pattern.compile("\\{(name|artists|album|play_time|total_time|remaining_time)\\}");
    public static final HudText EMPTY = new HudText("", "", "", true, 0, 0, "", "", "");

    public static HudText track(String title, String artists, String album, long seconds) {
        long duration = Math.max(0, seconds);
        String total = clock(duration, duration >= 3600);
        return new HudText(safe(title), safe(artists), safe(album), false, 0, duration,
                clock(0, duration >= 3600), total, total);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    public HudText at(long seconds) {
        long next = Math.clamp(seconds, 0L, duration);
        if (idle || next == played) return this;
        return new HudText(title, artists, album, false, next, duration, clock(next, duration >= 3600),
                totalTime, clock(duration - next, duration >= 3600));
    }

    public HudText withIdleTitle(String label) {
        if (idle && title.equals(label)) return this;
        return new HudText(label, "", "", true, 0, 0, "", "", "");
    }

    private static String clock(long seconds, boolean hours) {
        return hours
                ? String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
                : String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    /** Track metadata is literal; a title containing another token must never be expanded again. */
    public String resolve(String template) {
        if (template == null || template.isEmpty()) return "";
        var match = TOKEN.matcher(template);
        StringBuilder result = new StringBuilder(Math.min(template.length(), MAX_LENGTH));
        int index = 0;
        while (result.length() < MAX_LENGTH && match.find()) {
            append(result, template, index, match.start());
            String literal = switch (match.group(1)) {
                case "name" -> title;
                case "artists" -> artists;
                case "album" -> album;
                case "play_time" -> playTime;
                case "total_time" -> totalTime;
                case "remaining_time" -> remainingTime;
                default -> match.group();
            };
            append(result, literal, 0, literal.length());
            index = match.end();
        }
        append(result, template, index, template.length());
        if (!result.isEmpty() && Character.isHighSurrogate(result.charAt(result.length() - 1))) {
            result.setLength(result.length() - 1);
        }
        return result.toString();
    }

    private static void append(StringBuilder result, String text, int first, int end) {
        result.append(text, first, first + Math.min(end - first, MAX_LENGTH - result.length()));
    }
}
