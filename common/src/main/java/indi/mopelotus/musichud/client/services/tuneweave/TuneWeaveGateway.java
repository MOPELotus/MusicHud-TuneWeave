package indi.mopelotus.musichud.client.services.tuneweave;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.EnumMap;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

/** Owns TuneWeave client-mode transport and credential persistence. */
final class TuneWeaveGateway {
    private static final String CREDENTIAL_FORMAT = "tuneweave_credential_v1";
    private static final String CREDENTIAL_PREFIX = "twc1_";

    private final ClientConfig config;
    @FunctionalInterface
    interface Transport {
        TuneWeaveApiClient.TuneWeaveResponse request(String baseUrl, String method, String path,
                Map<String, String> query, JsonElement body, List<String> credentials);
    }
    private final Transport transport;
    private final Map<TuneWeavePlatform, CredentialState> states = new EnumMap<>(TuneWeavePlatform.class);
    private static final class CredentialState {
        volatile String value;
        CredentialState(String value) { this.value = value; }
    }
    private synchronized CredentialState state(TuneWeavePlatform platform) {
        String value = config.getTuneWeaveCredential(platform.apiName());
        CredentialState state = states.get(platform);
        if (state == null || !state.value.equals(value)) {
            state = new CredentialState(value);
            states.put(platform, state);
        }
        return state;
    }
    synchronized Object accountIdentity(TuneWeavePlatform platform) { return state(platform); }
    synchronized void publishIfAccountCurrent(TuneWeavePlatform platform, Object identity, Runnable publish) {
        if (state(platform) != identity) throw new CancellationException("TuneWeave account changed");
        publish.run();
    }
    private final ThreadLocal<RequestContext> boundContext = new ThreadLocal<>();
    private final ThreadLocal<PendingCredential> pendingCredential = new ThreadLocal<>();

    /** Uncommitted login credential, scoped to profile verification on this thread. */
    private static final class PendingCredential {
        final TuneWeavePlatform platform;
        String value;
        PendingCredential(TuneWeavePlatform platform, String value) { this.platform = platform; this.value = value; }
    }
    static final class VerifiedLogin<T> {
        final String credential;
        final T profile;
        VerifiedLogin(String credential, T profile) { this.credential = credential; this.profile = profile; }
    }

    <T> VerifiedLogin<T> verifyLogin(TuneWeavePlatform platform, JsonElement credential, Supplier<T> loadProfile) {
        return verifySession(platform, parseCredential(platform, credential), loadProfile);
    }

    // A restored session may rotate its credential during either profile request.
    // Keep both updates private until the selected user and request epoch are verified.
    <T> VerifiedLogin<T> verifySession(TuneWeavePlatform platform, String credential, Supplier<T> loadProfile) {
        PendingCredential previous = pendingCredential.get();
        PendingCredential pending = new PendingCredential(platform, credential);
        pendingCredential.set(pending);
        try {
            T profile = capture(loadProfile).get();
            return new VerifiedLogin<>(pending.value, profile);
        } finally {
            if (previous == null) pendingCredential.remove(); else pendingCredential.set(previous);
        }
    }


    TuneWeaveGateway() { this(ClientConfig.getInstance()); }
    TuneWeaveGateway(ClientConfig config) { this(config, TuneWeaveApiClient::requestAt); }
    TuneWeaveGateway(ClientConfig config, Transport transport) {
        this.config = Objects.requireNonNull(config);
        this.transport = Objects.requireNonNull(transport);
    }

    /** Client-local only; deliberately not a record so secrets never appear in generated toString. */
    private static final class RequestContext {
        final String baseUrl;
        final TuneWeavePlatform platform;
        final Map<TuneWeavePlatform, CredentialState> credentials;
        RequestContext(String baseUrl, TuneWeavePlatform platform, Map<TuneWeavePlatform, CredentialState> credentials) {
            this.baseUrl = baseUrl;
            this.platform = platform;
            this.credentials = Map.copyOf(credentials);
        }
    }

    private synchronized RequestContext snapshot() {
        RequestContext active = boundContext.get();
        if (active == null) {
            Map<TuneWeavePlatform, CredentialState> credentials = new EnumMap<>(TuneWeavePlatform.class);
            for (TuneWeavePlatform platform : TuneWeavePlatform.values()) {
                credentials.put(platform, state(platform));
            }
            active = new RequestContext(config.getTuneWeaveBaseUrl(), defaultPlatform(), credentials);
        }
        return active;
    }

    <T> Supplier<T> capture(Supplier<T> operation) {
        RequestContext context = snapshot();
        return () -> within(context, operation);
    }

    <T, R> java.util.function.Function<T, R> captureFunction(java.util.function.Function<T, R> operation) {
        RequestContext context = snapshot();
        return value -> within(context, () -> operation.apply(value));
    }

    private <T> T within(RequestContext context, Supplier<T> operation) {
            RequestContext previous = boundContext.get();
            boundContext.set(context);
            try {
                requireCurrentContext();
                T result = operation.get();
                requireCurrentContext();
                return result;
            } finally {
                if (previous == null) boundContext.remove(); else boundContext.set(previous);
            }
    }

    private void requireCurrentContext() {
        RequestContext context = boundContext.get();
        if (context == null) return;
        requireCurrentContext(context);
    }

    private void requireCurrentContext(RequestContext context) {
        if (!context.baseUrl.equals(config.getTuneWeaveBaseUrl())) {
            throw new CancellationException("TuneWeave endpoint changed during request");
        }
        for (var credential : context.credentials.entrySet()) {
            if (credential.getValue() != state(credential.getKey())) {
                throw new CancellationException("TuneWeave account changed during request");
            }
        }
    }

    TuneWeavePlatform defaultPlatform() {
        if (boundContext.get() != null) return boundContext.get().platform;
        return TuneWeavePlatform.fromApiName(config.getDefaultMusicPlatform());
    }

    void setDefaultPlatform(TuneWeavePlatform platform) {
        config.setDefaultMusicPlatform(Objects.requireNonNull(platform).apiName());
        config.save();
    }

    boolean isAvailable() {
        return TuneWeaveApiClient.isAvailableAt(config.getTuneWeaveBaseUrl());
    }

    boolean hasCredential(TuneWeavePlatform platform) {
        return !credential(platform).isBlank();
    }

    String credential(TuneWeavePlatform platform) {
        requireCurrentContext();
        if (boundContext.get() != null) return boundContext.get().credentials.get(platform).value;
        return config.getTuneWeaveCredential(Objects.requireNonNull(platform).apiName());
    }

    TuneWeaveApiClient.TuneWeaveResponse requestForPlatform(
            TuneWeavePlatform platform, String method, String path,
            Map<String, String> query, JsonElement body) {
        PendingCredential pending = pendingCredential.get();
        if (pending != null && pending.platform == platform)
            return requestPending(pending, method, path, query, body);
        // beta.1 exposes these catalog reads only in public scope. Never apply this to
        // account libraries, playlists, track authorization, or mutations.
        if ("GET".equals(method) && (platform == TuneWeavePlatform.KUGOU || platform == TuneWeavePlatform.KUWO || platform == TuneWeavePlatform.MIGU)
                && (path.startsWith("/v1/albums/") || path.startsWith("/v1/artists/")))
            return requestWithoutCredential(method, path, query, body);
        return capture(() -> {
            String value = credential(platform);
            List<String> credentials = value.isBlank() ? List.of() : List.of(value);
            return request(method, path, query, body, credentials);
        }).get();
    }

    TuneWeaveApiClient.TuneWeaveResponse requestWithAllCredentials(
            String method, String path, Map<String, String> query, JsonElement body) {
        List<String> credentials = new ArrayList<>(TuneWeavePlatform.values().length);
        for (TuneWeavePlatform platform : TuneWeavePlatform.values()) {
            String value = credential(platform);
            if (!value.isBlank()) credentials.add(value);
        }
        return request(method, path, query, body, credentials);
    }

    TuneWeaveApiClient.TuneWeaveResponse requestWithoutCredential(
            String method, String path, Map<String, String> query, JsonElement body) {
        return request(method, path, query, body, List.of());
    }

    private static String parseCredential(TuneWeavePlatform expectedPlatform, JsonElement element) {
        JsonObject meta = new JsonObject(); meta.add("caller_credential", element);
        var values = indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveCredentialUpdates.parse(meta, List.of());
        String value = values.get(expectedPlatform.apiName());
        if (value == null || values.size() != 1) throw new TuneWeaveApiClient.TuneWeaveException("Unexpected credential platform", false);
        return value;
    }

    synchronized void saveVerifiedLogin(TuneWeavePlatform platform, VerifiedLogin<TuneWeaveSession> verified) {
        var profile = verified.profile;
        config.storeLoginAccount(platform.apiName(), verified.credential, profile.userId(), profile.nickname(), profile.avatarUrl());
        states.put(platform, new CredentialState(verified.credential));
        config.setDefaultMusicPlatform(platform.apiName());
        config.save();
    }

    synchronized void saveVerifiedRefresh(TuneWeavePlatform platform, VerifiedLogin<TuneWeaveSession> verified) {
        for (var account : config.getSavedAccounts(platform.apiName())) {
            if (account.selected() && !account.userId().isBlank() && !account.userId().equals(verified.profile.userId()))
                throw new TuneWeaveApiClient.TuneWeaveException("Session identity does not match selected account", false);
        }
        CredentialState state = state(platform);
        boolean rotated = !state.value.equals(verified.credential);
        if (rotated) {
            config.setTuneWeaveCredential(platform.apiName(), verified.credential);
            state.value = verified.credential;
        }
        rememberProfile(verified.profile);
        if (rotated) config.save();
    }

    private TuneWeaveApiClient.TuneWeaveResponse requestPending(PendingCredential pending, String method,
            String path, Map<String, String> query, JsonElement body) {
        RequestContext context = snapshot();
        requireCurrentContext(context);
        try {
            var response = transport.request(context.baseUrl, method, path, query, body, List.of(pending.value));
            requireCurrentContext(context);
            for (var update : response.credentialUpdates().entrySet()) {
                if (!pending.platform.apiName().equals(update.getKey()))
                    throw new TuneWeaveApiClient.TuneWeaveException("Unexpected login credential update platform", false);
                pending.value = update.getValue();
            }
            return response;
        } catch (TuneWeaveApiClient.TuneWeaveException error) {
            requireCurrentContext(context);
            // A failed candidate must never mutate or erase the selected saved account.
            throw error;
        }
    }

    synchronized java.util.List<indi.mopelotus.musichud.beans.user.SavedAccount> savedAccounts(TuneWeavePlatform platform) {
        return config.getSavedAccounts(platform.apiName());
    }

    synchronized void switchAccountStorage(boolean shared) {
        config.setUseGlobalCredentials(shared);
        // Separate identities even on first opt-in (identical credentials) or a rapid round trip.
        states.clear();
    }

    synchronized void selectAccount(TuneWeavePlatform platform, String id) {
        config.selectSavedAccount(platform.apiName(), id);
        // Replace identity even for A -> B -> A before any queued request runs.
        states.put(platform, new CredentialState(config.getTuneWeaveCredential(platform.apiName())));
    }

    synchronized void rememberProfile(TuneWeaveSession session) {
        if (session != null && session.authenticated()) config.storeAccountProfile(session.platform().apiName(),
                session.userId(), session.nickname(), session.avatarUrl());
    }

    synchronized void clearCredential(TuneWeavePlatform platform) {
        config.clearTuneWeaveCredential(Objects.requireNonNull(platform).apiName());
        states.put(platform, new CredentialState(""));
        config.save();
    }

    synchronized boolean clearCredentialIfCurrent(TuneWeavePlatform platform, Object expected, Runnable clearSession) {
        if (state(platform) != expected) return false;
        clearSession.run();
        clearCredential(platform);
        return true;
    }

    synchronized boolean clearCredentialIfUnchanged(TuneWeavePlatform platform, String expected, Runnable clearSession) {
        if (!Objects.equals(config.getTuneWeaveCredential(platform.apiName()), expected)) return false;
        clearSession.run();
        clearCredential(platform);
        return true;
    }

    synchronized void publishIfCredentialUnchanged(TuneWeavePlatform platform, String expected, Runnable publish) {
        if (!Objects.equals(config.getTuneWeaveCredential(platform.apiName()), expected)) {
            throw new CancellationException("TuneWeave account changed before profile publication");
        }
        publish.run();
    }

    private TuneWeaveApiClient.TuneWeaveResponse request(
            String method, String path, Map<String, String> query,
            JsonElement body, List<String> credentials) {
        requireCurrentContext();
        RequestContext context = snapshot();
        Map<TuneWeavePlatform, String> sent = new EnumMap<>(TuneWeavePlatform.class);
        synchronized (this) {
            requireCurrentContext(context);
            context.credentials.forEach((platform, state) -> {
                if (!state.value.isBlank() && credentials.contains(state.value)) sent.put(platform, state.value);
            });
            if (!sent.values().containsAll(credentials))
                throw new CancellationException("TuneWeave credential changed before request");
        }
        try {
            var response = transport.request(context.baseUrl, method, path, query, body, credentials);
            applyUpdates(context, sent, response.credentialUpdates(), false, null);
            requireCurrentContext(context);
            return response;
        } catch (TuneWeaveApiClient.TuneWeaveException error) {
            boolean invalid = "authentication_required".equals(error.getCode()) || "conflict".equals(error.getCode());
            applyUpdates(context, sent, error.getCredentialUpdates(), invalid, error.getPlatform());
            throw error;
        }
    }

    private synchronized void applyUpdates(RequestContext context, Map<TuneWeavePlatform, String> sent,
                                           Map<String, String> updates, boolean invalid, TuneWeavePlatform affected) {
        requireCurrentContext(context);
        // Even a late failed request must never delete or overwrite a newer login/rotation.
        for (var entry : sent.entrySet()) {
            if (!state(entry.getKey()).value.equals(entry.getValue()))
                throw new CancellationException("TuneWeave credential changed during request");
        }
        if (invalid) {
            if (affected != null) {
                if (sent.containsKey(affected)) clearCredential(affected);
            } else if (sent.size() == 1) clearCredential(sent.keySet().iterator().next());
            return;
        }
        for (var entry : updates.entrySet()) {
            TuneWeavePlatform platform = TuneWeavePlatform.requireApiName(entry.getKey());
            if (!sent.containsKey(platform))
                throw new TuneWeaveApiClient.TuneWeaveException("Unexpected TuneWeave credential update platform", false);
        }
        for (var entry : updates.entrySet()) {
            TuneWeavePlatform platform = TuneWeavePlatform.requireApiName(entry.getKey());
            config.setTuneWeaveCredential(platform.apiName(), entry.getValue());
            context.credentials.get(platform).value = entry.getValue();
        }
        if (!updates.isEmpty()) config.save();
    }
}
