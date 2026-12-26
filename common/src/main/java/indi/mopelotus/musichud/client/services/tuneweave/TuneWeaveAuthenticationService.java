package indi.mopelotus.musichud.client.services.tuneweave;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeaveApiClient;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;

import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.object;
import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.requiredString;
import static indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveJson.string;

/** Owns authentication flows and the authenticated profile cache for each platform. */
final class TuneWeaveAuthenticationService {
    private final TuneWeaveGateway gateway;
    private final Map<TuneWeavePlatform, TuneWeaveSession> sessions;
    private final Map<TuneWeavePlatform, TuneWeaveLoginAttempt> attempts = new java.util.EnumMap<>(TuneWeavePlatform.class);
    private final Map<TuneWeavePlatform, Object> accountEpochs = new java.util.EnumMap<>(TuneWeavePlatform.class);
    private final Map<Object, TuneWeaveLoginAttempt> transactions = new java.util.IdentityHashMap<>();

    synchronized TuneWeaveLoginAttempt beginLogin(TuneWeavePlatform platform) {
        cancelPlatform(platform);
        var validation = gateway.capture(() -> null);
        var attempt = new TuneWeaveLoginAttempt(platform, gateway.credential(platform), () -> validation.get());
        attempt.accountIdentity = gateway.accountIdentity(platform);
        attempts.put(platform, attempt);
        return attempt;
    }

    synchronized void cancelLogin(TuneWeaveLoginAttempt attempt) {
        if (attempt != null && attempts.get(attempt.platform) == attempt) cancelPlatform(attempt.platform);
    }

    synchronized void cancelLogins() { for (var platform : TuneWeavePlatform.values()) cancelPlatform(platform); }

    private synchronized void cancelPlatform(TuneWeavePlatform platform) {
        accountEpochs.put(platform, new Object());
        attempts.remove(platform);
        transactions.values().removeIf(attempt -> attempt.platform == platform);
    }

    synchronized boolean isCurrent(TuneWeaveLoginAttempt attempt) {
        try { requireCurrent(attempt); return true; }
        catch (java.util.concurrent.CancellationException error) { return false; }
    }

    synchronized void publishLogin(TuneWeaveLoginAttempt attempt, Runnable publish) {
        requireCurrent(attempt); publish.run();
    }

    private synchronized void requireCurrent(TuneWeaveLoginAttempt attempt) {
        if (attempt == null || attempts.get(attempt.platform) != attempt)
            throw new java.util.concurrent.CancellationException("Login attempt expired");
        attempt.validateContext.run();
    }

    private synchronized TuneWeaveLoginAttempt transaction(Object session) {
        var attempt = transactions.get(session);
        requireCurrent(attempt);
        return attempt;
    }

    private synchronized <T> T bind(TuneWeaveLoginAttempt attempt, T session) {
        requireCurrent(attempt); transactions.put(session, attempt); return session;
    }

    private TuneWeaveSession commit(TuneWeaveLoginAttempt attempt, JsonElement credential) {
        return commit(attempt, credential, true);
    }

    private TuneWeaveSession commit(TuneWeaveLoginAttempt attempt, JsonElement credential, boolean newLogin) {
        Object expectedIdentity;
        synchronized (this) { requireCurrent(attempt); expectedIdentity = attempt.accountIdentity; }
        // Verify the candidate entirely in memory. Network failure leaves the old saved account intact.
        var verified = gateway.verifyLogin(attempt.platform, credential, () -> readSession(attempt.platform));
        if (verified.profile == null || !verified.profile.authenticated())
            throw new TuneWeaveApiClient.TuneWeaveException("Login did not return an authenticated profile", false);
        synchronized (this) {
            requireCurrent(attempt);
            gateway.publishIfAccountCurrent(attempt.platform, expectedIdentity, () -> {
                if (newLogin) gateway.saveVerifiedLogin(attempt.platform, verified);
                else gateway.saveVerifiedRefresh(attempt.platform, verified);
                sessions.put(attempt.platform, verified.profile);
            });
            attempt.expectedCredential = gateway.credential(attempt.platform);
            attempt.accountIdentity = gateway.accountIdentity(attempt.platform);
            var validation = gateway.capture(() -> null);
            attempt.validateContext = () -> validation.get();
            transactions.values().removeIf(value -> value == attempt);
        }
        return verified.profile;
    }

    TuneWeaveAuthenticationService(TuneWeaveGateway gateway,
                                   Map<TuneWeavePlatform, TuneWeaveSession> sessions) {
        this.gateway = Objects.requireNonNull(gateway);
        this.sessions = Objects.requireNonNull(sessions);
    }

    TuneWeaveSession cachedSession(TuneWeavePlatform platform) {
        return gateway.hasCredential(platform) ? sessions.get(platform) : null;
    }

    TuneWeaveQrSession startQrLogin(TuneWeavePlatform platform, String loginType) {
        return startQrLogin(beginLogin(platform), loginType);
    }

    TuneWeaveQrSession startQrLogin(TuneWeaveLoginAttempt attempt, String loginType) {
        requireCurrent(attempt);
        TuneWeavePlatform platform = attempt.platform;
        JsonObject body = clientModeBody(platform);
        if (loginType != null && !loginType.isBlank()) {
            body.addProperty("login_type", loginType.trim());
        }
        JsonObject data = object(gateway.requestWithoutCredential(
                "POST", "/v1/auth/qr", Map.of(), body).data());
        return bind(attempt, new TuneWeaveQrSession(platform, requiredString(data, "transaction_id"),
                string(data, "url"), string(data, "image_data_url"), string(data, "expires_at")));
    }

    TuneWeaveQrPoll pollQrLogin(TuneWeaveQrSession session) {
        var attempt = transaction(session);
        JsonObject data = object(gateway.requestWithoutCredential(
                "GET", "/v1/auth/qr/" + TuneWeaveApiClient.encodePathSegment(session.transactionId()),
                Map.of(), null).data());
        return qrProgress(attempt, data);
    }

    TuneWeaveQrPoll verifyQrLogin(TuneWeaveQrSession session, JsonObject action) {
        var attempt = transaction(session);
        JsonObject data = object(gateway.requestWithoutCredential("POST", "/v1/auth/qr/"
                + TuneWeaveApiClient.encodePathSegment(session.transactionId()) + "/verification", Map.of(), action).data());
        return qrProgress(attempt, data);
    }

    private TuneWeaveQrPoll qrProgress(TuneWeaveLoginAttempt attempt, JsonObject data) {
        requireCurrent(attempt);
        var progress = TuneWeaveLoginProgress.read(data, null);
        TuneWeaveSession profile = "confirmed".equals(progress.state()) ? commit(attempt, data.get("caller_credential")) : null;
        return new TuneWeaveQrPoll(progress.state(), string(data, "message"), profile, progress);
    }

    TuneWeaveSession importCredential(TuneWeaveLoginAttempt attempt, String cookie) {
        requireCurrent(attempt);
        if (cookie == null || cookie.isBlank() || cookie.length() > 65_536 || cookie.chars().anyMatch(c -> c < 32 || c == 127))
            throw new IllegalArgumentException("Invalid credential input");
        JsonObject body = clientModeBody(attempt.platform);
        JsonObject credential = new JsonObject();
        credential.addProperty("kind", "cookie"); credential.addProperty("value", cookie);
        body.add("credential", credential);
        JsonObject data = object(gateway.requestWithoutCredential("POST", "/v1/auth/import", Map.of(), body).data());
        return commit(attempt, data.get("caller_credential"));
    }

    TuneWeavePasswordSession startPasswordLogin(TuneWeaveLoginAttempt attempt, String principalType,
                                                String principal, String password) {
        requireCurrent(attempt);
        if (attempt.platform != TuneWeavePlatform.KUWO && attempt.platform != TuneWeavePlatform.MIGU)
            throw new IllegalArgumentException("Unsupported password login platform");
        if (!java.util.Set.of("username", "phone", "email").contains(principalType)
                || principal == null || principal.isBlank() || principal.length() > 512
                || password == null || password.isBlank() || password.length() > 4096)
            throw new IllegalArgumentException("Invalid password login input");
        JsonObject body = clientModeBody(attempt.platform);
        body.addProperty("principal_type", principalType); body.addProperty("principal", principal);
        body.addProperty("password", password); body.addProperty("password_format", "plain");
        if ("phone".equals(principalType)) body.addProperty("country_code", "86");
        JsonObject data = object(gateway.requestWithoutCredential("POST", "/v1/auth/password", Map.of(), body).data());
        var progress = passwordProgress(attempt, data);
        if ("confirmed".equals(progress.state())) return new TuneWeavePasswordSession(null, progress);
        return bind(attempt, new TuneWeavePasswordSession(requiredString(data, "transaction_id"), progress));
    }

    TuneWeaveLoginProgress advancePasswordLogin(TuneWeavePasswordSession session, JsonObject action) {
        var attempt = transaction(session);
        JsonObject data = object(gateway.requestWithoutCredential("POST", "/v1/auth/password/challenges/"
                + TuneWeaveApiClient.encodePathSegment(session.transactionId()) + "/verify", Map.of(), action).data());
        return passwordProgress(attempt, data);
    }

    private TuneWeaveLoginProgress passwordProgress(TuneWeaveLoginAttempt attempt, JsonObject data) {
        requireCurrent(attempt);
        if (data.has("caller_credential") && !data.get("caller_credential").isJsonNull()) {
            if (data.has("state") && !"confirmed".equals(requiredString(data, "state")))
                throw new IllegalArgumentException("Credential in unfinished password login");
            return new TuneWeaveLoginProgress("confirmed", null, java.util.List.of(), commit(attempt, data.get("caller_credential")));
        }
        var progress = TuneWeaveLoginProgress.read(data, null);
        if (!"verification_required".equals(progress.state()))
            throw new IllegalArgumentException("Invalid password login progress");
        return progress;
    }

    TuneWeaveSession loginWithPassword(TuneWeavePlatform platform, String principalType,
                                       String principal, String password, String passwordFormat,
                                       String countryCode) {
        var attempt = beginLogin(platform);
        JsonObject body = clientModeBody(platform);
        body.addProperty("principal_type", principalType);
        body.addProperty("principal", principal);
        body.addProperty("password", password);
        if (passwordFormat != null && !passwordFormat.isBlank()) {
            body.addProperty("password_format", passwordFormat);
        }
        if (countryCode != null && !countryCode.isBlank()) {
            body.addProperty("country_code", countryCode);
        }
        JsonObject data = object(gateway.requestWithoutCredential(
                "POST", "/v1/auth/password", Map.of(), body).data());
        return commit(attempt, data.get("caller_credential"));
    }

    TuneWeaveChallengeSession startSmsLogin(TuneWeavePlatform platform, String principal,
                                             String countryCode) {
        return startSmsLogin(beginLogin(platform), principal, countryCode);
    }

    TuneWeaveChallengeSession startSmsLogin(TuneWeaveLoginAttempt attempt, String principal, String countryCode) {
        return startSmsLogin(attempt, principal, countryCode, false);
    }

    TuneWeaveChallengeSession startSmsLogin(TuneWeaveLoginAttempt attempt, String principal, String countryCode, boolean allowAccountCreation) {
        requireCurrent(attempt);
        TuneWeavePlatform platform = attempt.platform;
        JsonObject body = clientModeBody(platform);
        body.addProperty("method", "sms");
        if (platform == TuneWeavePlatform.KUWO || platform == TuneWeavePlatform.KUGOU) {
            body.addProperty("backend", "standard");
            body.addProperty("allow_account_creation", allowAccountCreation);
        } else if (allowAccountCreation) throw new IllegalArgumentException("Unexpected account creation option");
        body.addProperty("principal", principal);
        body.addProperty("country_code", countryCode == null || countryCode.isBlank() ? "86" : countryCode);
        JsonObject data = object(gateway.requestWithoutCredential(
                "POST", "/v1/auth/challenges", Map.of(), body).data());
        return bind(attempt, new TuneWeaveChallengeSession(platform, requiredString(data, "transaction_id"), TuneWeaveLoginProgress.read(data, null)));
    }

    TuneWeaveSession verifySmsLogin(TuneWeaveChallengeSession session, String code) {
        JsonObject body = new JsonObject(); body.addProperty("code", code);
        var progress = advanceSmsLogin(session, body);
        if (!"confirmed".equals(progress.state())) throw new IllegalStateException("Additional login verification required");
        return progress.profile();
    }

    TuneWeaveLoginProgress advanceSmsLogin(TuneWeaveChallengeSession session, JsonObject body) {
        var attempt = transaction(session);
        JsonObject data = object(gateway.requestWithoutCredential("POST", "/v1/auth/challenges/"
                + TuneWeaveApiClient.encodePathSegment(session.transactionId()) + "/verify", Map.of(), body).data());
        requireCurrent(attempt);
        var progress = TuneWeaveLoginProgress.read(data, null);
        if (!"confirmed".equals(progress.state())) return progress;
        return new TuneWeaveLoginProgress(progress.state(), null, java.util.List.of(), commit(attempt, data.get("caller_credential")));
    }

    TuneWeaveSession loadSession(TuneWeavePlatform platform) {
        return prepareSessionLoad(platform).get();
    }

    synchronized Supplier<TuneWeaveSession> prepareSessionLoad(TuneWeavePlatform platform) {
        Object expectedEpoch = accountEpochs.get(platform);
        Object expected = gateway.accountIdentity(platform);
        return gateway.capture(() -> {
            requireEpoch(platform, expectedEpoch);
            String credential = gateway.credential(platform);
            if (credential.isBlank()) return null;
            TuneWeaveGateway.VerifiedLogin<TuneWeaveSession> verified;
            try {
                verified = gateway.verifySession(platform, credential, () -> readSession(platform));
            } catch (TuneWeaveApiClient.TuneWeaveException error) {
                if (("authentication_required".equals(error.getCode()) || "conflict".equals(error.getCode()))
                        && (error.getPlatform() == null || error.getPlatform() == platform)) {
                    publishSession(platform, expectedEpoch, expected, credential, () -> clearCredential(platform));
                }
                throw error;
            }
            publishSession(platform, expectedEpoch, expected, credential, () -> {
                if (verified.profile == null || !verified.profile.authenticated()) {
                    sessions.remove(platform);
                } else {
                    gateway.saveVerifiedRefresh(platform, verified);
                    sessions.put(platform, verified.profile);
                }
            });
            return verified.profile != null && verified.profile.authenticated() ? verified.profile : null;
        });
    }

    private synchronized void requireEpoch(TuneWeavePlatform platform, Object epoch) {
        if (accountEpochs.get(platform) != epoch)
            throw new java.util.concurrent.CancellationException("Authentication state changed during profile load");
    }

    private synchronized void publishSession(TuneWeavePlatform platform, Object epoch, Object identity,
                                             String credential, Runnable publish) {
        requireEpoch(platform, epoch);
        gateway.publishIfAccountCurrent(platform, identity,
                () -> gateway.publishIfCredentialUnchanged(platform, credential, publish));
    }

    private TuneWeaveSession readSession(TuneWeavePlatform platform) {
        JsonElement data = gateway.requestForPlatform(platform, "GET", "/v1/auth/session",
                Map.of("platform", platform.apiName()), null).data();
        TuneWeaveSession parsed = profile(data);
        if (parsed != null && parsed.platform() != platform)
            throw new TuneWeaveApiClient.TuneWeaveException("Session platform does not match requested platform", false);
        return enrichSessionProfile(parsed);
    }

    TuneWeaveSession refreshSession(TuneWeavePlatform platform) {
        var attempt = beginLogin(platform);
        JsonObject body = clientModeBody(platform);
        JsonObject data = object(gateway.requestForPlatform(
                platform, "POST", "/v1/auth/session/refresh", Map.of(), body).data());
        return commit(attempt, data.get("caller_credential"), false);
    }

    void logout(TuneWeavePlatform platform) {
        prepareLogout(platform).run();
    }

    synchronized Runnable prepareLogout(TuneWeavePlatform platform) {
        cancelPlatform(platform);
        Object logoutEpoch = accountEpochs.get(platform);
        String expected = gateway.credential(platform);
        Object identity = gateway.accountIdentity(platform);
        var request = gateway.capture(() -> gateway.requestForPlatform(platform, "DELETE", "/v1/auth/session",
                Map.of("platform", platform.apiName(), "credential_mode", "client"), null));
        return () -> {
            if (expected.isBlank()) return;
            synchronized (this) { if (accountEpochs.get(platform) != logoutEpoch) return; }
            try {
                request.get();
            } finally {
                synchronized (this) {
                    if (accountEpochs.get(platform) == logoutEpoch)
                        gateway.clearCredentialIfCurrent(platform, identity, () -> sessions.remove(platform));
                }
            }
        };
    }

    synchronized void switchAccountStorage(boolean shared) {
        synchronized (gateway) {
            gateway.switchAccountStorage(shared);
            cancelLogins();
            sessions.clear();
        }
    }

    synchronized void selectAccount(TuneWeavePlatform platform, String id) {
        gateway.selectAccount(platform, id);
        cancelPlatform(platform);
        sessions.remove(platform);
    }

    synchronized void clearCredential(TuneWeavePlatform platform) {
        cancelPlatform(platform);
        sessions.remove(platform);
        gateway.clearCredential(platform);
    }

    private TuneWeaveSession enrichSessionProfile(TuneWeaveSession session) {
        if (session == null || !session.authenticated()
                || (!isBlank(session.nickname()) && !isBlank(session.avatarUrl()))) {
            return session;
        }
        try {
            JsonObject detail = object(gateway.requestForPlatform(
                    session.platform(), "GET", "/v1/account/profile",
                    Map.of("platform", session.platform().apiName()), null).data());
            JsonObject user = detail.has("user") && detail.get("user").isJsonObject()
                    ? detail.getAsJsonObject("user") : new JsonObject();
            validateSupplementalUser(session, user);
            return withDisplayFields(session, string(user, "name"), string(user, "avatar_url"));
        } catch (TuneWeaveApiClient.TuneWeaveException error) {
            if (!error.getCredentialUpdates().isEmpty()
                    || (error.getPlatform() != null && error.getPlatform() != session.platform())
                    || !displayServiceUnavailable(error)) {
                throw error;
            }
            // /auth/session has already verified this account. Never borrow another user's display data.
            for (var saved : gateway.savedAccounts(session.platform())) {
                if (session.userId().equals(saved.userId()))
                    return withDisplayFields(session, saved.nickname(), saved.avatarUrl());
            }
            return session;
        }
    }

    private static boolean displayServiceUnavailable(TuneWeaveApiClient.TuneWeaveException error) {
        return switch (error.getCode()) {
            case "capability_not_supported" -> true;
            case "upstream_timeout", "rate_limited", "platform_unavailable", "upstream_error" -> error.isRetryable();
            case "client_error" -> error.isRetryable() && (error.getCause() instanceof java.net.ConnectException
                    || error.getCause() instanceof java.net.http.HttpTimeoutException);
            default -> false;
        };
    }

    private static TuneWeaveSession withDisplayFields(TuneWeaveSession session, String nickname, String avatarUrl) {
        return new TuneWeaveSession(session.platform(), session.userId(),
                prefer(session.nickname(), nickname), prefer(session.avatarUrl(), avatarUrl), session.authenticated());
    }

    private static void validateSupplementalUser(TuneWeaveSession session, JsonObject user) {
        if (session.platform() == TuneWeavePlatform.QQ) {
            // TuneWeave resolves the signed-in Music ID to an encrypted UIN for /account/profile.
            // Only the display fields use that public profile. The verified session owns the account ID.
            String platform = session.platform().apiName();
            String id = profileString(user, "id");
            if (id.isBlank() || id.length() > 512 || id.chars().anyMatch(Character::isISOControl)
                    || !platform.equals(profileString(user, "platform"))
                    || !(platform + ":" + id).equals(profileString(user, "ref")))
                throw new TuneWeaveApiClient.TuneWeaveException("Invalid QQ account profile reference", false);
            return;
        }
        String id = string(user, "id");
        if (!isBlank(id) && !TuneWeaveIdentity.userIdFromReference(session.platform(), id)
                .equals(TuneWeaveIdentity.userIdFromReference(session.platform(), session.userId()))) {
            throw new TuneWeaveApiClient.TuneWeaveException("Account profile does not match session", false);
        }
    }

    private static String profileString(JsonObject user, String key) {
        return user.get(key) instanceof JsonPrimitive value && value.isString() ? value.getAsString() : "";
    }

    private static JsonObject clientModeBody(TuneWeavePlatform platform) {
        JsonObject body = new JsonObject();
        body.addProperty("platform", platform.apiName());
        body.addProperty("credential_mode", "client");
        return body;
    }

    private static TuneWeaveSession profile(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return null;
        }
        JsonObject value = object(element);
        JsonElement flag = value.get("authenticated");
        if (flag != null && (!flag.isJsonPrimitive() || !flag.getAsJsonPrimitive().isBoolean()))
            throw new TuneWeaveApiClient.TuneWeaveException("Invalid session authentication flag", false);
        boolean authenticated = flag != null && flag.getAsBoolean();
        String userId = string(value, "user_id");
        if (authenticated && (isBlank(userId) || userId.length() > 512))
            throw new TuneWeaveApiClient.TuneWeaveException("Invalid authenticated session identity", false);
        return new TuneWeaveSession(
                TuneWeaveReference.requirePlatform(requiredString(value, "platform")),
                userId, string(value, "nickname"),
                string(value, "avatar_url"),
                authenticated);
    }

    private static String prefer(String primary, String fallback) {
        return isBlank(primary) ? Objects.requireNonNullElse(fallback, "") : primary;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
