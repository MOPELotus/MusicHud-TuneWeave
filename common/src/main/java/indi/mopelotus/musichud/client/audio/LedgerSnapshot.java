package indi.mopelotus.musichud.client.audio;
// Ported from Ephern/MusicHud 7cd9e2fb (LGPL-3.0).

/**
 * Immutable byte-level state snapshot of a {@link PlaybackLedger}, exported
 * for external readers (progress queries, playback controls).
 */
public record LedgerSnapshot(
        long decodedBytes,
        long totalBytes,
        long fedBytes,
        long queuedBytes,
        long playbackBytes,
        long prefetchBytes) {
}
