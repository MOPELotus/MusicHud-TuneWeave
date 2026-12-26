package indi.mopelotus.musichud.client.utils.lyrics;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.beans.music.LyricInfo;
import indi.mopelotus.musichud.client.ui.dto.LyricLine;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.ui.dto.MetaInfoLine;
import org.apache.logging.log4j.Logger;

import java.time.Duration;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class WordByWordLyricParser {
    private static final Pattern mainPattern = Pattern.compile("((?:\\[[0-9]+,[0-9]+])+)(.*)");
    private static final Pattern timestampPattern = Pattern.compile("\\[([0-9]+),([0-9]+)]");
    /** Accept both NetEase YRC (three numeric fields) and QQ QRC (two fields). */
    private static final Pattern phraseTimestampPattern = Pattern.compile(
            "\\((\\d+),(\\d+)(?:,(\\d+))?\\)");
    private static final Pattern krcTimestampPattern = Pattern.compile("<(\\d+),(\\d+),(-?\\d+)>");
    private static final Duration emptyLineIgnoreDuration = Duration.ofSeconds(10);
    private static final Logger logger = MusicHud.getLogger(FullLineLyricParser.class);

    public static ArrayDeque<LyricLine> parse(MusicDetail musicDetail) {
        LyricInfo lyricInfo = musicDetail.getLyricInfo();
        String lyric = lyricInfo.getWordByWordLyric().getLyric();
        ArrayDeque<LyricLine> voiceTranscript = parseVoiceTranscript(lyric);
        if (voiceTranscript != null) {
            return voiceTranscript;
        }
        String translatedLyric = lyricInfo.getWordByWordTranslatedLyric().getLyric();
        if (translatedLyric == null || translatedLyric.isBlank()) {
            translatedLyric = lyricInfo.getTranslatedLyric().getLyric();
        }
        LinkedHashMap<Duration, LyricLine> map = new LinkedHashMap<>();
        List<LyricLine> lyricLinesWithoutValidTimestamp = new ArrayList<>(0);
        String source = musicDetail.getSourceRef();
        matchLine(lyric, source, (metaData) -> {
            Duration startTime = metaData.startTime();
            LyricLine lyricLine = map.get(startTime);
            String lyricString = metaData.phraseEndingOffsetMap() == null
                    ? LyricsNormalizer.normalize(metaData.lyric()) : metaData.lyric();
            int appendedTextOffset = 0;
            if (lyricLine == null) {
                // Remove duration for smooth transition between lines
                lyricLine = LyricLine.builder()
                        .startTime(startTime)
                        .text(lyricString)
                        .type(metaData.type()).build();
                if (startTime == null && lyricLine.getText() != null && !lyricLine.getText().startsWith("}")) {
                    lyricLinesWithoutValidTimestamp.add(lyricLine);
                }
            } else if (!lyricString.isEmpty()) {
                appendedTextOffset = lyricLine.getText().length() + 1;
                lyricLine.setText(lyricLine.getText() + "\n" + lyricString);
            }
            if (metaData.phraseEndingOffsetMap != null) {
                for (var phrase : metaData.phraseEndingOffsetMap.entrySet()) {
                    lyricLine.getPhraseEndingOffsetMap().put(phrase.getKey(), appendedTextOffset + phrase.getValue());
                }
                lyricLine.setWordByWord(true);
            }
            map.put(startTime, lyricLine);
        });
        if (!lyricInfo.getLyric().getLyric().isBlank()
                && map.values().stream().noneMatch(line -> LyricLine.isBodyLine(line) && !line.getText().isBlank())) {
            return FullLineLyricParser.parse(musicDetail);
        }
        attachTranslations(map, lyricLinesWithoutValidTimestamp, translatedLyric, source);
        ArrayDeque<LyricLine> lyricLines = new ArrayDeque<>(lyricLinesWithoutValidTimestamp);
        lyricLines.addAll(map.values());
        List<LyricLine> list = lyricLines.stream().sorted(Comparator.comparing(LyricLine::getStartTime)).toList();
        lyricLines.clear();
        int nextIndex = 1;
        LyricLine lastLyricLine = null;
        LyricLine firstNormalLyricLine = null;
        for (LyricLine lyricLine : list) {
            if (firstNormalLyricLine == null && lyricLine.getType() == LyricLine.Type.NORMAL) {
                firstNormalLyricLine = lyricLine;
                if (lastLyricLine == null || lastLyricLine.getType() == LyricLine.Type.META_DATA) {
                    Duration oneSec = Duration.ofSeconds(1);
                    Duration rhythmStartTime = lastLyricLine == null ? oneSec : lastLyricLine.getStartTime().plus(oneSec);
                    Duration rhythmDuration = lyricLine.getStartTime().minus(rhythmStartTime);
                    if (rhythmDuration.compareTo(emptyLineIgnoreDuration) > 0) {
                        if (lastLyricLine != null) {
                            lastLyricLine.setDuration(oneSec);
                        }
                        LyricLine rhythmLine = LyricLine.builder()
                                .startTime(rhythmStartTime)
                                .previous(lastLyricLine)
                                .type(LyricLine.Type.RHYTHM)
                                .text("")
                                .build();
                        lastLyricLine = rhythmLine;
                        lyricLines.add(rhythmLine);
                    }
                }
            }
            if (lastLyricLine != null) {
                if (lastLyricLine.getDuration() == null) {
                    lastLyricLine.setDuration(lyricLine.getStartTime().minus(lastLyricLine.getStartTime()));
                }
                lastLyricLine.setNext(lyricLine);
                lyricLine.setPrevious(lastLyricLine);
            }
            lastLyricLine = lyricLine;
            String text = lyricLine.getText();
            if (text == null || text.isEmpty()) {
                String translatedText = lyricLine.getTranslatedText();
                if (translatedText == null || translatedText.isEmpty()) {
                    if (nextIndex < list.size()) {
                        Duration minus = list.get(nextIndex).getStartTime().minus(lyricLine.getStartTime());
                        if (minus.compareTo(emptyLineIgnoreDuration) > 0) {
                            lyricLine.setType(LyricLine.Type.RHYTHM);
                            lyricLine.setText("");
                            lyricLines.add(lyricLine);
                        } else {
                            logger.debug("An empty lyric line is ignored due to its duration ({} s)", minus.toSeconds());
                        }
                    } else {
                        logger.debug("An empty lyric line is ignored due to its position (last one)");
                    }
                }
            } else {
                lyricLines.add(lyricLine);
            }
            nextIndex += 1;
        }
        if (lastLyricLine != null && lastLyricLine.getDuration() == null) {
            lastLyricLine.setDuration(Duration.ofMillis(musicDetail.getDurationMillis()).minus(lastLyricLine.getStartTime()));
        }
        return lyricLines;
    }


    private static void attachTranslations(Map<Duration, LyricLine> map,
                                           List<LyricLine> lyricLinesWithoutValidTimestamp,
                                           String translatedLyric, String source) {
        if (translatedLyric == null || translatedLyric.isBlank()) return;
        List<LyricLineMetaData> translations = new ArrayList<>();
        matchLine(translatedLyric, source, metaData -> {
            if (metaData.type() == LyricLine.Type.NORMAL) translations.add(metaData);
        });
        if (translations.isEmpty()) {
            FullLineLyricParser.matchLine(translatedLyric, metaData -> {
                if (metaData.type() == LyricLine.Type.NORMAL) {
                    translations.add(new LyricLineMetaData(metaData.startTime(), null, metaData.lyric(), metaData.type(), null));
                }
            });
        }
        for (LyricLineMetaData metaData : translations) {
            String text = LyricsNormalizer.normalize(metaData.lyric());
            if (LyricTiming.isPlaceholderTranslation(text)) continue;
            Duration startTime = metaData.startTime();
            Duration matched = startTime == null ? null
                    : LyricTiming.nearest(startTime, map.keySet(), LyricTiming.TRANSLATION_MATCH_TOLERANCE_MILLIS);
            LyricLine lyricLine = matched == null ? null : map.get(matched);
            if (lyricLine == null) {
                lyricLine = LyricLine.builder().startTime(startTime).build();
                if (startTime != null) {
                    map.put(startTime, lyricLine);
                } else {
                    lyricLinesWithoutValidTimestamp.add(lyricLine);
                }
            }
            lyricLine.setTranslatedText(text);
        }
    }
    private static ArrayDeque<LyricLine> parseVoiceTranscript(String lyric) {
        if (lyric == null || !lyric.stripLeading().startsWith("{")) return null;
        try {
            JsonObject document = JsonParser.parseString(lyric).getAsJsonObject();
            JsonElement sentencesValue = document.get("sents");
            if (sentencesValue == null || !sentencesValue.isJsonArray()) return null;
            ArrayDeque<LyricLine> result = new ArrayDeque<>();
            LyricLine previous = null;
            for (JsonElement value : sentencesValue.getAsJsonArray()) {
                if (!value.isJsonObject()) continue;
                JsonObject sentence = value.getAsJsonObject();
                if (!sentence.has("beg") || !sentence.has("name")) continue;
                long begin = sentence.get("beg").getAsLong();
                long end = sentence.has("end") && !sentence.get("end").isJsonNull()
                        ? sentence.get("end").getAsLong() : begin;
                LyricLine line = LyricLine.builder()
                        .startTime(Duration.ofMillis(Math.max(0, begin)))
                        .duration(Duration.ofMillis(Math.max(0, end - begin)))
                        .text(LyricsNormalizer.normalize(sentence.get("name").getAsString()))
                        .type(LyricLine.Type.NORMAL)
                        .build();
                if (line.getText().isEmpty()) continue;
                line.setPrevious(previous);
                if (previous != null) previous.setNext(line);
                result.add(line);
                previous = line;
            }
            return result.isEmpty() ? null : result;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    static void matchLine(String lyric, String source, Consumer<LyricLineMetaData> matchedConsumer) {
        boolean yrcSource = source.startsWith("netease:") || source.startsWith("163:");
        boolean krcSource = source.startsWith("kugou:") || source.startsWith("soda:");
        List<MetaInfoLine> metaInfoLines = RegexJsonExtractor.extractJsonObjectsSafely(lyric, MetaInfoLine.class);
        metaInfoLines.forEach(metaInfoLine -> {
            matchedConsumer.accept(new LyricLineMetaData(metaInfoLine.getTimestampDuration(), null, metaInfoLine.getText(), LyricLine.Type.META_DATA, null));
        });
        Matcher lineMatcher = mainPattern.matcher(lyric);
        Duration lastLineEnd = Duration.ZERO;
        while (lineMatcher.find()) {
            String timestampGroups = lineMatcher.group(1);
            String lineRawText = lineMatcher.group(2);
            boolean krc = krcSource && lineRawText.stripLeading().startsWith("<");
            Matcher timestampMatcher = timestampPattern.matcher(timestampGroups);
            long sourceLineStartMillis = -1;
            lineHeader:
            while (timestampMatcher.find()) {
                try {
                    long lineStartMillis = Long.parseLong(timestampMatcher.group(1));
                    long rawDurationMillis = Long.parseLong(timestampMatcher.group(2));
                    if (sourceLineStartMillis < 0) {
                        sourceLineStartMillis = lineStartMillis;
                    }
                    Duration lineStart = Duration.ofMillis(lineStartMillis);

                    Matcher phraseMatcher = (krc ? krcTimestampPattern : phraseTimestampPattern).matcher(lineRawText);
                    List<PhraseTimestamp> timestamps = new ArrayList<>();
                    while (phraseMatcher.find()) {
                        timestamps.add(new PhraseTimestamp(
                                phraseMatcher.start(), phraseMatcher.end(),
                                Long.parseLong(phraseMatcher.group(1)),
                                Long.parseLong(phraseMatcher.group(2)), phraseMatcher.group(3) != null));
                    }
                    if (krc && timestamps.isEmpty()) continue;
                    Map<Duration, Integer> phrases = new LinkedHashMap<>();
                    StringBuilder lineText = new StringBuilder();
                    Duration lastPhraseEnd = lineStart;
                    if (!timestamps.isEmpty()) {
                        boolean timestampsFollowText = !LyricsNormalizer.normalize(
                                lineRawText.substring(0, timestamps.getFirst().start())).isEmpty();
                        // YRC advances from the line start by each phrase's duration. QRC uses absolute times.
                        boolean yrc = yrcSource && !timestampsFollowText && timestamps.stream().allMatch(PhraseTimestamp::threeFields);
                        if (krc && timestampsFollowText) continue;
                        for (int index = 0; index < timestamps.size(); index++) {
                            PhraseTimestamp timestamp = timestamps.get(index);
                            int textStart;
                            int textEnd;
                            if (timestampsFollowText) {
                                textStart = index == 0 ? 0 : timestamps.get(index - 1).end();
                                textEnd = timestamp.start();
                            } else {
                                textStart = timestamp.end();
                                textEnd = index + 1 < timestamps.size()
                                        ? timestamps.get(index + 1).start() : lineRawText.length();
                            }
                            String phraseText = lineRawText.substring(textStart, textEnd);
                            lineText.append(phraseText);
                            Duration phraseEnd;
                            if (yrc) {
                                phraseEnd = Duration.ofMillis(Math.addExact(lastPhraseEnd.toMillis(), timestamp.durationMillis()));
                            } else if (krc) {
                                // KRC offsets are relative to the current line, including repeated line headers.
                                long offsetEnd = Math.addExact(timestamp.startMillis(), timestamp.durationMillis());
                                if (offsetEnd > rawDurationMillis || phraseText.isEmpty() || phraseText.indexOf('<') >= 0
                                        || index > 0 && timestamp.startMillis() < timestamps.get(index - 1).startMillis())
                                    continue lineHeader;
                                phraseEnd = Duration.ofMillis(Math.addExact(lineStartMillis, offsetEnd));
                            } else {
                                long relativePhraseEndMillis = Math.subtractExact(
                                        Math.addExact(timestamp.startMillis(), timestamp.durationMillis()), sourceLineStartMillis);
                                phraseEnd = Duration.ofMillis(Math.addExact(lineStartMillis, relativePhraseEndMillis));
                            }
                            phrases.put(phraseEnd, lineText.length());
                            if (phraseEnd.compareTo(lastPhraseEnd) > 0) {
                                lastPhraseEnd = phraseEnd;
                            }
                        }
                    }
                    Duration lineDuration = Duration.ofMillis(rawDurationMillis);
                    Duration phraseDuration = lastPhraseEnd.minus(lineStart);
                    if (!timestamps.isEmpty() && phraseDuration.compareTo(lineDuration) < 0) {
                        lineDuration = phraseDuration;
                    }
                    LyricsNormalizer.Normalized normalized = LyricsNormalizer.withOffsets(lineText.toString());
                    phrases.replaceAll((time, offset) -> normalized.offset(offset));
                    Duration interval = lineStart.minus(lastLineEnd);
                    if (interval.compareTo(emptyLineIgnoreDuration) > 0) {
                        matchedConsumer.accept(new LyricLineMetaData(lastLineEnd, interval, "", LyricLine.Type.RHYTHM, null));
                    }
                    matchedConsumer.accept(new LyricLineMetaData(lineStart, lineDuration, normalized.text(), LyricLine.Type.NORMAL, phrases));
                    lastLineEnd = lineStart.plus(lineDuration);
                } catch (NumberFormatException | ArithmeticException malformedTimestamp) {
                    logger.debug("Ignoring overflowing lyric timestamp", malformedTimestamp);
                }
            }
        }
    }

    private record PhraseTimestamp(int start, int end, long startMillis, long durationMillis, boolean threeFields) {
    }

    record LyricLineMetaData(Duration startTime, Duration lineDuration, String lyric, LyricLine.Type type,
                             Map<Duration, Integer> phraseEndingOffsetMap) {
    }
}
