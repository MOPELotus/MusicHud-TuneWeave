package indi.mopelotus.musichud.server.api;

import com.sun.net.httpserver.HttpServer;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient.TuneWeaveException;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.*;

class TuneWeaveRetryPolicyTest {
    private static final class Endpoint implements AutoCloseable {
        final AtomicInteger calls = new AtomicInteger();
        final HttpServer server;
        Endpoint(int status, IntFunction<String> responses) throws Exception {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/v1/search", exchange -> {
                int call = calls.incrementAndGet();
                byte[] bytes = responses.apply(call).getBytes(StandardCharsets.UTF_8);
                exchange.getRequestBody().readAllBytes();
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                try (var output = exchange.getResponseBody()) { output.write(bytes); }
            });
            server.start();
        }
        TuneWeaveApiClient.TuneWeaveResponse request(String method) {
            return TuneWeaveApiClient.requestAt("http://127.0.0.1:" + server.getAddress().getPort(),
                    method, "/v1/search", Map.of(), null, List.of());
        }
        @Override public void close() { server.stop(0); }
    }

    private static String error(String flag) {
        return "{\"ok\":false,\"error\":{\"code\":\"upstream_error\",\"message\":\"Unavailable\""
                + flag + ",\"details\":{\"upstream_response_empty\":true}},\"meta\":{}}";
    }

    @Test void explicitFalseOverridesRetryableHttpStatuses() throws Exception {
        for (int status : new int[]{408, 429, 502}) {
            try (var endpoint = new Endpoint(status, ignored -> error(",\"retryable\":false"))) {
                var failure = assertThrows(TuneWeaveException.class, () -> endpoint.request("GET"));
                assertFalse(failure.isRetryable());
                assertEquals(status, failure.getStatusCode());
                assertEquals("upstream_error", failure.getCode());
                assertTrue(failure.getDetails().getAsJsonObject().get("upstream_response_empty").getAsBoolean());
                assertEquals(1, endpoint.calls.get());
            }
        }
    }

    @Test void explicitTrueRetriesGetEvenOnOrdinarilyTerminalStatusButIsBounded() throws Exception {
        try (var endpoint = new Endpoint(400, ignored -> error(",\"retryable\":true"))) {
            assertTrue(assertThrows(TuneWeaveException.class, () -> endpoint.request("GET")).isRetryable());
            assertEquals(3, endpoint.calls.get());
        }
    }

    @Test void retryableGetStopsAsSoonAsItSucceeds() throws Exception {
        try (var endpoint = new Endpoint(200, call -> call == 1
                ? error(",\"retryable\":true") : "{\"ok\":true,\"data\":{\"value\":1},\"meta\":{}}")) {
            assertEquals(1, endpoint.request("GET").data().getAsJsonObject().get("value").getAsInt());
            assertEquals(2, endpoint.calls.get());
        }
    }

    @Test void missingAndNullFlagsUseHttpCompatibilityDefaults() throws Exception {
        for (String flag : new String[]{"", ",\"retryable\":null"}) {
            for (int status : new int[]{400, 408, 429, 502}) {
                try (var endpoint = new Endpoint(status, ignored -> error(flag))) {
                    boolean expected = status != 400;
                    assertEquals(expected, assertThrows(TuneWeaveException.class,
                            () -> endpoint.request("GET")).isRetryable());
                    assertEquals(expected ? 3 : 1, endpoint.calls.get());
                }
            }
        }
    }

    @Test void malformedFlagsFailClosedWithoutCoercionOrHttpRetry() throws Exception {
        for (String flag : new String[]{"\"true\"", "\"false\"", "0", "1", "{}", "[]"}) {
            try (var endpoint = new Endpoint(502, ignored -> error(",\"retryable\":" + flag))) {
                var failure = assertThrows(TuneWeaveApiClient.MalformedDataException.class,
                        () -> endpoint.request("GET"));
                assertFalse(failure.isRetryable());
                assertEquals(1, endpoint.calls.get());
            }
        }
    }

    @Test void nonGetRequestsNeverRepeatEvenWhenServiceAllowsRetry() throws Exception {
        for (String method : new String[]{"POST", "PUT", "PATCH", "DELETE"}) {
            try (var endpoint = new Endpoint(502, ignored -> error(",\"retryable\":true"))) {
                assertTrue(assertThrows(TuneWeaveException.class, () -> endpoint.request(method)).isRetryable());
                assertEquals(1, endpoint.calls.get());
            }
        }
    }
}
