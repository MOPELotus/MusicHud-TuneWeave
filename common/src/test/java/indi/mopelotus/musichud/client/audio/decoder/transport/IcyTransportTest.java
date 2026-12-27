package indi.mopelotus.musichud.client.audio.decoder.transport;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IcyTransportTest {
  @TempDir Path temporary;

  @Test
  void preservesIcyStatusAndDecodedMetadataIntervalsWithStrictBoundaries() throws Exception {
    IcyTransportChecks.main(new String[] {temporary.toString()});
  }

  @Test
  void shutdownInterruptsEveryPendingPrefixAndRejectsLateRequests() throws Exception {
    try (var server = new ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"));
        var workers = Executors.newVirtualThreadPerTaskExecutor();
        var client = IcyTransportChecks.transport(SSLContext.getDefault())) {
      server.setSoTimeout(3000);
      URI uri = URI.create("http://media.test:" + server.getLocalPort() + "/radio");
      Runnable open =
          () ->
              assertThrows(
                  IOException.class,
                  () -> client.open(uri, Map.of(), false, null, new MediaTransport.Cancellation()));
      var first = workers.submit(open);
      var second = workers.submit(open);
      try (Socket a = server.accept(); Socket b = server.accept()) {
        stallStatus(a);
        stallStatus(b);
        client.close();
        first.get(1, TimeUnit.SECONDS);
        second.get(1, TimeUnit.SECONDS);
        assertEquals(-1, a.getInputStream().read());
        assertEquals(-1, b.getInputStream().read());
        open.run();
      }
    }
  }

  private static void stallStatus(Socket peer) throws IOException {
    peer.setSoTimeout(3000);
    var request = peer.getInputStream();
    int tail = 0;
    while (tail != 0x0d0a0d0a) {
      int next = request.read();
      assertNotEquals(-1, next, "Request ended before the header terminator");
      tail = (tail << 8) | next;
    }
    peer.getOutputStream().write("ICY ".getBytes(StandardCharsets.US_ASCII));
    peer.getOutputStream().flush();
  }
}
