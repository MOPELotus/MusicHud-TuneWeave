package indi.mopelotus.musichud.client.utils.lyrics;

import indi.mopelotus.musichud.beans.music.Lyric;
import indi.mopelotus.musichud.beans.music.LyricInfo;
import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.client.ui.dto.LyricLine;
import indi.mopelotus.musichud.client.ui.lyric.LyricHighlightCalculator;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class WordByWordLyricParserTest {
    @Test
    void parsesQqPostfixTimestampsWithoutDroppingFirstCharacter() {
        WordByWordLyricParser.LyricLineMetaData line = parseSingleLine(
                "[25486,4481]爱(25486,400)像(25886,385)是(26271,495)一(26766,465)场(27231,448)小(27679,631)雨(28310,1657)");

        assertEquals("爱像是一场小雨", line.lyric());
        assertEquals(1, line.phraseEndingOffsetMap().get(Duration.ofMillis(25886)));
        assertEquals(4, line.phraseEndingOffsetMap().get(Duration.ofMillis(27231)));
        assertEquals(7, line.phraseEndingOffsetMap().get(Duration.ofMillis(29967)));
    }

    @Test
    void keepsNeteaseYrcPrefixTimestamps() {
        WordByWordLyricParser.LyricLineMetaData line = parseSingleLine(
                "[21590,1190](21590,380,0)素(21970,230,0)胚(22200,280,0)勾(22480,300,0)勒");

        assertEquals("素胚勾勒", line.lyric());
        assertEquals(1, line.phraseEndingOffsetMap().get(Duration.ofMillis(21970)));
        assertEquals(4, line.phraseEndingOffsetMap().get(Duration.ofMillis(22780)));
    }

    @Test
    void yrcSweepAccumulatesDurationsFromEachLineStartWhileQrcRetainsAbsoluteTimes() {
        String rawYrc = "[1000,1400][3000,1400](1100,250,0)A(1800,400,0)B";
        var lines = parseTrack("netease:test", rawYrc, "");
        assertEquals(2, lines.size());
        for (var line : lines) {
            var start = line.getStartTime();
            var sweep = new LyricHighlightCalculator(line);
            assertEquals(1f, sweep.compute(start.plusMillis(250)).offset(), .0001f);
            assertEquals(2f, sweep.compute(start.plusMillis(650)).offset(), .0001f);
        }
        for (String raw : List.of("[1000,1400](1100,250)A(1800,400)B", "[1000,1400]A(1100,250)B(1800,400)", rawYrc)) {
            var qrc = parseTrack("qq:test", raw, "").getFirst();
            assertEquals(1, qrc.getPhraseEndingOffsetMap().get(Duration.ofMillis(1350)));
            assertEquals(2, qrc.getPhraseEndingOffsetMap().get(Duration.ofMillis(2200)));
        }
        assertEquals(1, parseTrack("netease:test", "[1000,1400](1100,250)A(1800,400)B", "")
                .getFirst().getPhraseEndingOffsetMap().get(Duration.ofMillis(1350)));
    }

    @Test
    void overflowingCumulativeTimeCannotPublishAPhantomRhythmGapOrBreakTheNextLine() {
        var lines = parseTrack("netease:test", "[20000,500](20000,9223372036854775807,0)x\n[1000,400](1000,400,0)y", "");
        assertEquals(1, lines.size());
        assertEquals("y", lines.getFirst().getText());
    }

    @Test
    void krcUsesLineRelativeOffsetsIncludingPausesRepeatedLinesAndInstantaneousSegments() {
        for (String source : List.of("kugou:test", "soda:test")) {
            var lines = parseTrack(source, "[1000,1400][3000,1400]<50,0,0>A<100,250,-1>B<800,400,0>C", "");
            assertEquals(2, lines.size());
            for (var line : lines) {
                var start = line.getStartTime();
                assertEquals("ABC", line.getText());
                var sweep = new LyricHighlightCalculator(line);
                assertEquals(1f, sweep.compute(start.plusMillis(50)).offset(), .0001f);
                assertEquals(2f, sweep.compute(start.plusMillis(350)).offset(), .0001f);
                assertEquals(3f, sweep.compute(start.plusMillis(1200)).offset(), .0001f);
            }
        }
    }

    @Test
    void unsupportedOrBrokenWordTimingKeepsTheSuppliedPlainTimeline() {
        String plain = "[00:01.000]A\n[00:02.000]B";
        for (String raw : List.of("[1000,500]<0,501,0>A", "[1000,500]<200,100,0>A<50,100,0>B",
                "[1000,500]<0,100,0>A<bad>B", "[1000,500]<9223372036854775807,100,0>A",
                "[1000,500]<0,500,0", "[1000,500]<0,100,0><200,100,0>B")) {
            var fallback = parseTrack("soda:test", raw, plain);
            assertEquals(List.of("A", "B"), fallback.stream().map(LyricLine::getText).toList());
            assertFalse(fallback.getFirst().isWordByWord());
        }
        var lrcx = parseTrack("kuwo:test", "[00:01.000]<0,100>A\n[00:02.000]<0,100>B", plain);
        assertEquals(List.of(Duration.ofSeconds(1), Duration.ofSeconds(2)),
                lrcx.stream().map(LyricLine::getStartTime).toList());
        var recovered = parseTrack("soda:test", "[20000,500]<0,500,0\n[1000,400]<0,400,0>A", "");
        assertEquals(List.of("A"), recovered.stream().map(LyricLine::getText).toList());
    }

    private static List<LyricLine> parseTrack(String source, String wordTiming, String plain) {
        var detail = MusicDetail.fromTuneWeave(1, source, "track", "fixture", 8000, null, List.of());
        detail.setLyricInfo(new LyricInfo(new Lyric(plain), Lyric.NONE, new Lyric(wordTiming), Lyric.NONE));
        return List.copyOf(WordByWordLyricParser.parse(detail));
    }

    @Test
    void keepsTwoFieldPrefixTimestamps() {
        WordByWordLyricParser.LyricLineMetaData line = parseSingleLine(
                "[0,1000](0,500)逐字(500,500)歌词");

        assertEquals("逐字歌词", line.lyric());
        assertEquals(2, line.phraseEndingOffsetMap().get(Duration.ofMillis(500)));
        assertEquals(4, line.phraseEndingOffsetMap().get(Duration.ofMillis(1000)));
    }

    @Test
    void expandsMultipleLineTimestampsAndShiftsPhraseTiming() {
        List<WordByWordLyricParser.LyricLineMetaData> lines = parseLines(
                "[0,1000][2000,1000](0,500)逐字(500,500)歌词");

        assertEquals(2, lines.size());
        assertEquals(Duration.ZERO, lines.get(0).startTime());
        assertEquals(Duration.ofMillis(2000), lines.get(1).startTime());
        assertEquals("逐字歌词", lines.get(1).lyric());
        assertEquals(2, lines.get(1).phraseEndingOffsetMap().get(Duration.ofMillis(2500)));
        assertEquals(4, lines.get(1).phraseEndingOffsetMap().get(Duration.ofMillis(3000)));
    }

    @Test
    void attachesQqLrcTranslationToNearbyQrcLinesAndIgnoresPlaceholders() {
        MusicDetail detail = MusicDetail.fromTuneWeave(1, "qq:004Nn9kj2qndCo", "track", "DAMIDAMI", 180000, null, List.of());
        detail.setLyricInfo(new LyricInfo(
                new Lyric(""),
                new Lyric("[ti:DAMIDAMI]\n[00:00.00]//\n[00:07.50]明月光，夜夜亮\n[00:09.05]让我来看看：有谁睡得不香？"),
                new Lyric("[7505,1546](7505,244)Moon's up high\n[9051,1823](9051,449)Counting sheep"),
                new Lyric("")
        ));

        List<LyricLine> lines = WordByWordLyricParser.parse(detail).stream()
                .filter(line -> line.getType() == LyricLine.Type.NORMAL)
                .toList();
        assertEquals(2, lines.size());
        assertEquals("Moon's up high", lines.get(0).getText());
        assertEquals("明月光，夜夜亮", lines.get(0).getTranslatedText());
        assertEquals("Counting sheep", lines.get(1).getText());
        assertEquals("让我来看看：有谁睡得不香？", lines.get(1).getTranslatedText());
    }

    @Test
    void normalizesAcrossPhraseBoundariesWithoutMovingAbsoluteTimings() {
        var line = parseSingleLine("[1000,2000](1000,500,0)  A,📀(1500,500,0)\u00a0 \t B  ");
        assertEquals("A, 📀 B", line.lyric());
        assertEquals(5, line.phraseEndingOffsetMap().get(Duration.ofMillis(1500)));
        assertEquals(7, line.phraseEndingOffsetMap().get(Duration.ofMillis(2000)));
        assertEquals("A, 📀", line.lyric().substring(0, 5));
    }

    @Test
    void preservesAstralCharactersAndOffsetsInRepeatedPostfixLines() {
        var lines = parseLines("[1000,1000][3000,1000]📀,(1000,500)\u00a0B (1500,500)");
        assertEquals(2, lines.size());
        for (var line : lines) {
            assertEquals("📀, B", line.lyric());
            assertEquals(4, line.phraseEndingOffsetMap().get(line.startTime().plusMillis(500)));
            assertEquals(5, line.phraseEndingOffsetMap().get(line.startTime().plusMillis(1000)));
        }
    }

    @Test
    void ignoresMalformedOverflowingTimestampsAndContinuesFollowingLines() {
        var lines = parseLines("[9999999999999999999999999,1](0,1)x\n[0,1000](0,500)a(500,500)b");
        assertEquals(1, lines.size());
        assertEquals("ab", lines.getFirst().lyric());
    }

    @Test
    void shiftsOffsetsWhenTwoRecordsShareOneLineTimestamp() {
        MusicDetail detail = MusicDetail.fromTuneWeave(1, "qq:test", "track", "album", 3000, null, List.of());
        detail.setLyricInfo(new LyricInfo(new Lyric(""), new Lyric(""),
                new Lyric("[0,1000](0,500)📀\n[0,1000](500,500)B"), new Lyric("")));
        var line = WordByWordLyricParser.parse(detail).getFirst();
        assertEquals("📀\nB", line.getText());
        assertEquals(2, line.getPhraseEndingOffsetMap().get(Duration.ofMillis(500)));
        assertEquals(4, line.getPhraseEndingOffsetMap().get(Duration.ofMillis(1000)));
    }

    @Test
    void mapsInsertedCommaSpaceAtTheOwningPhraseBoundary() {
        var line = parseSingleLine("[0,1000](0,500)A,(500,500)📀B");
        assertEquals("A, 📀B", line.lyric());
        assertEquals(3, line.phraseEndingOffsetMap().get(Duration.ofMillis(500)));
        assertEquals(6, line.phraseEndingOffsetMap().get(Duration.ofMillis(1000)));
        assertEquals("A, ", line.lyric().substring(0, 3));
    }

    @Test
    void collapsesWhitespaceAcrossPhrasesWithMonotonicBoundaries() {
        var line = parseSingleLine("[0,1000](0,500) A\u00a0(500,500)\t  B  ");
        assertEquals("A B", line.lyric());
        assertEquals(2, line.phraseEndingOffsetMap().get(Duration.ofMillis(500)));
        assertEquals(3, line.phraseEndingOffsetMap().get(Duration.ofMillis(1000)));
    }

    private static WordByWordLyricParser.LyricLineMetaData parseSingleLine(String lyric) {
        List<WordByWordLyricParser.LyricLineMetaData> lines = parseLines(lyric);
        assertEquals(1, lines.size());
        return lines.getFirst();
    }

    private static List<WordByWordLyricParser.LyricLineMetaData> parseLines(String lyric) {
        List<WordByWordLyricParser.LyricLineMetaData> lines = new ArrayList<>();
        WordByWordLyricParser.matchLine(lyric, "", line -> {
            if (line.type() == LyricLine.Type.NORMAL) {
                lines.add(line);
            }
        });
        return lines;
    }
}
