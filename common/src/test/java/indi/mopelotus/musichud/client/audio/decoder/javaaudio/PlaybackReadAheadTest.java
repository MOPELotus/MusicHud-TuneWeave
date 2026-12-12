package indi.mopelotus.musichud.client.audio.decoder.javaaudio;

import static org.junit.jupiter.api.Assertions.*;

import indi.mopelotus.musichud.client.audio.decoder.transport.MediaTransport;
import java.io.*;
import java.net.URI;
import java.nio.channels.ClosedChannelException;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(10)
class PlaybackReadAheadTest {
  @TempDir Path directory;
  private final AtomicInteger requests = new AtomicInteger();

  private CursorMediaResource resource(InputStream body, long length, int icy, Runnable cancel)
      throws IOException {
    URI uri = URI.create("https://example.test/audio");
    return new CursorMediaResource(
        () ->
            new CursorMediaResource.Attempt() {
              public MediaTransport.Response open(
                  Long first, MediaTransport.ExpectedRepresentation expected) {
                assertNull(first);
                requests.incrementAndGet();
                return new MediaTransport.Response(
                    uri, 200, length, body,
                    new MediaTransport.Representation(uri, length, null, null, null, true), icy);
              }

              public void cancel() {
                cancel.run();
              }
            },
        directory,
        1L << 30);
  }

  @Test
  void pausedDecoderStillCompletesItsOriginalResponseAndCanReadItAgain() throws Exception {
    Path unrelated = Files.writeString(directory.resolve("cursor-owned-user.cache"), "keep");
    byte[] bytes = new byte[300_000];
    new java.util.Random(14).nextBytes(bytes);
    try (var resource = resource(new ByteArrayInputStream(bytes), bytes.length, 0, () -> {});
        var cursor = resource.openCursor()) {
      assertEquals(bytes[0] & 255, cursor.read());
      cursor.startReadAhead(Runnable::run);
      assertTrue(resource.hasCompletedSnapshot());
      assertEquals(1, cursor.position());
      cursor.position(0);
      assertArrayEquals(bytes, cursor.readAllBytes());
      assertEquals(1, requests.get());
    }
    try (var files = Files.list(directory)) {
      assertEquals(List.of(unrelated), files.toList());
    }
  }

  @Test
  void truncatedPrefixRemainsPlayableButNeverBecomesACompleteSnapshot() throws Exception {
    try (var resource = resource(new ByteArrayInputStream(new byte[] {8, 9}), 3, 0, () -> {});
        var cursor = resource.openCursor()) {
      cursor.startReadAhead(Runnable::run);
      assertEquals(8, cursor.read());
      assertEquals(9, cursor.read());
      assertInstanceOf(EOFException.class, assertThrows(IOException.class, cursor::read).getCause());
      assertFalse(resource.hasCompletedSnapshot());
      assertEquals(1, requests.get());
    }
  }

  @Test
  void liveUnknownLargeAndRejectedTransfersKeepDemandDrivenReads() throws Exception {
    for (long length : new long[] {-1, 300L << 20, 1}) {
      try (var resource = resource(new ByteArrayInputStream(new byte[] {42}), length,
              length == 1 ? 4 : 0, () -> {});
          var cursor = resource.openCursor()) {
        cursor.startReadAhead(task -> fail("Ineligible response must never be prefetched"));
        assertEquals(42, cursor.read());
      }
    }
    try (var resource = resource(new ByteArrayInputStream(new byte[] {42}), 1, 0, () -> {});
        var cursor = resource.openCursor()) {
      cursor.startReadAhead(task -> { throw new RejectedExecutionException(); });
      assertEquals(42, cursor.read());
    }
  }

  @Test
  void stopUnblocksWaitingReaderAndLateProducerCannotPublishItsRetiredCache() throws Exception {
    var reading = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    InputStream body = new InputStream() {
      @Override public int read() throws IOException {
        reading.countDown();
        try {
          release.await();
          return 1;
        } catch (InterruptedException interrupted) {
          throw new InterruptedIOException();
        }
      }
    };
    try (var executor = Executors.newVirtualThreadPerTaskExecutor();
        var resource = resource(body, 1, 0, release::countDown)) {
      var cursor = resource.openCursor();
      cursor.startReadAhead(executor);
      assertTrue(reading.await(3, TimeUnit.SECONDS));
      Future<?> waiter = executor.submit(() -> assertThrows(ClosedChannelException.class, cursor::read));
      cursor.close();
      waiter.get(3, TimeUnit.SECONDS);
      assertFalse(resource.hasCompletedSnapshot());
    } finally {
      release.countDown();
    }
    try (var files = Files.list(directory)) {
      assertEquals(0, files.count());
    }
  }
}
