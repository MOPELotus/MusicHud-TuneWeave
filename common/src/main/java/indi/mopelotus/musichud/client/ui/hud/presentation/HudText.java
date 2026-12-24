package indi.mopelotus.musichud.client.ui.hud.presentation;

import java.util.regex.Pattern;

/** Bounded, literal metadata interpolation shared by HUD measurement and drawing. */
public final class HudText {
    private static final int MAX_LENGTH = 4096;
    private static final Pattern TOKEN = Pattern.compile("\\{(name|artists|album|play_time|total_time|remaining_time)\\}");

    private HudText() {}

    /** Track metadata is literal; a title containing another token must never be expanded again. */
    public static String resolve(String template, String title, String artists, String album,
                                 String playTime, String totalTime, String remainingTime) {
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
            if (literal == null) literal = "";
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
