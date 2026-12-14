package com.shawarma.homeloop;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.MinecraftClient;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class LicenseManager {
    private static final String MANIFEST_URL =
            "https://raw.githubusercontent.com/kakasi-pixle/home-loop-fabric/main/licenses/active.json";
    private static final String PUBLIC_KEY_BASE64 =
            "MCowBQYDK2VwAyEA4+dOIJdmmkxy+q825lz6NZi6kPd/GCK5a92RQ6807Kw=";
    private static final long CHECK_INTERVAL_MS = 30_000L;
    private static final long OFFLINE_GRACE_MS = 120_000L;
    private static final int MIN_ITERATIONS = 100_000;
    private static final int MAX_ITERATIONS = 1_000_000;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "el-eswad-license-check");
        thread.setDaemon(true);
        return thread;
    });

    private static volatile boolean authenticated;
    private static volatile boolean requestInFlight;
    private static volatile String activeLicenseId;
    private static volatile String statusMessage = "Enter your access key.";
    private static volatile long lastVerifiedAt;
    private static volatile long nextCheckAt;

    private LicenseManager() {
    }

    public static boolean isAuthenticated() {
        return authenticated;
    }

    public static String statusMessage() {
        return statusMessage;
    }

    public static void activate(String input, MinecraftClient client, Consumer<String> callback) {
        String code = normalizeCode(input == null ? "" : input);
        if (code.isBlank()) {
            callback.accept("Enter your access key first.");
            return;
        }

        synchronized (LicenseManager.class) {
            if (requestInFlight) {
                callback.accept("A check is already running.");
                return;
            }
            requestInFlight = true;
        }
        statusMessage = "Checking key with GitHub...";
        WORKER.execute(() -> {
            String matchedId = null;
            String error = null;
            try {
                JsonObject payload = fetchVerifiedPayload();
                JsonArray licenses = payload.getAsJsonArray("licenses");
                long now = System.currentTimeMillis();
                for (JsonElement element : licenses) {
                    JsonObject license = element.getAsJsonObject();
                    long expiresAt = getLong(license, "expiresAt", 0L);
                    if (expiresAt > 0L && expiresAt <= now) continue;
                    if (matches(code, license)) {
                        matchedId = license.get("id").getAsString();
                        break;
                    }
                }
                if (matchedId == null) error = "Key is invalid, expired, or revoked.";
            } catch (Exception exception) {
                error = friendlyError(exception);
            }

            final String licenseId = matchedId;
            final String resultError = error;
            client.execute(() -> {
                requestInFlight = false;
                if (licenseId != null) {
                    authenticated = true;
                    activeLicenseId = licenseId;
                    lastVerifiedAt = System.currentTimeMillis();
                    nextCheckAt = lastVerifiedAt + CHECK_INTERVAL_MS;
                    statusMessage = "Access granted.";
                    callback.accept(null);
                } else {
                    authenticated = false;
                    activeLicenseId = null;
                    statusMessage = resultError == null ? "Activation failed." : resultError;
                    callback.accept(statusMessage);
                }
            });
        });
    }

    public static void tick(MinecraftClient client) {
        if (!authenticated || requestInFlight) return;
        long now = System.currentTimeMillis();
        if (now < nextCheckAt) return;

        synchronized (LicenseManager.class) {
            if (!authenticated || requestInFlight) return;
            requestInFlight = true;
        }
        WORKER.execute(() -> {
            boolean stillActive = false;
            String failure = null;
            try {
                JsonObject payload = fetchVerifiedPayload();
                JsonArray licenses = payload.getAsJsonArray("licenses");
                long currentTime = System.currentTimeMillis();
                for (JsonElement element : licenses) {
                    JsonObject license = element.getAsJsonObject();
                    if (!activeLicenseId.equals(getString(license, "id"))) continue;
                    long expiresAt = getLong(license, "expiresAt", 0L);
                    stillActive = expiresAt == 0L || expiresAt > currentTime;
                    break;
                }
            } catch (Exception exception) {
                failure = friendlyError(exception);
            }

            final boolean valid = stillActive;
            final String checkFailure = failure;
            client.execute(() -> {
                requestInFlight = false;
                long checkedAt = System.currentTimeMillis();
                if (checkFailure == null) {
                    if (valid) {
                        lastVerifiedAt = checkedAt;
                        nextCheckAt = checkedAt + CHECK_INTERVAL_MS;
                        statusMessage = "License active.";
                    } else {
                        revoke(client, "This access key was removed or expired.");
                    }
                } else if (checkedAt - lastVerifiedAt >= OFFLINE_GRACE_MS) {
                    revoke(client, "Cannot verify access with GitHub. Please reconnect and activate again.");
                } else {
                    statusMessage = "GitHub check unavailable; retrying...";
                    nextCheckAt = checkedAt + 10_000L;
                }
            });
        });
    }

    public static void logout() {
        authenticated = false;
        activeLicenseId = null;
        lastVerifiedAt = 0L;
        nextCheckAt = 0L;
        statusMessage = "Logged out.";
    }

    private static void revoke(MinecraftClient client, String reason) {
        logout();
        statusMessage = reason;
        HomeLoopClient.onLicenseRevoked(client, reason);
    }

    private static JsonObject fetchVerifiedPayload() throws Exception {
        String url = MANIFEST_URL + "?nocache=" + System.nanoTime();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(12))
                .header("User-Agent", "el_eswad-client/1.9.0")
                .header("Cache-Control", "no-cache, no-store, max-age=0")
                .header("Pragma", "no-cache")
                .GET()
                .build();
        HttpResponse<String> response = HTTP.send(request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            throw new IllegalStateException("GitHub returned HTTP " + response.statusCode());
        }

        JsonObject envelope = JsonParser.parseString(response.body()).getAsJsonObject();
        byte[] payloadBytes = Base64.getDecoder().decode(envelope.get("payload").getAsString());
        byte[] signatureBytes = Base64.getDecoder().decode(envelope.get("signature").getAsString());

        byte[] publicKeyBytes = Base64.getDecoder().decode(PUBLIC_KEY_BASE64);
        PublicKey publicKey = KeyFactory.getInstance("Ed25519")
                .generatePublic(new X509EncodedKeySpec(publicKeyBytes));
        Signature verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(publicKey);
        verifier.update(payloadBytes);
        if (!verifier.verify(signatureBytes)) {
            throw new SecurityException("License list signature is invalid.");
        }

        JsonObject payload = JsonParser.parseString(
                new String(payloadBytes, StandardCharsets.UTF_8)).getAsJsonObject();
        if (getLong(payload, "schema", -1L) != 1L
                || !payload.has("licenses") || !payload.get("licenses").isJsonArray()) {
            throw new IllegalStateException("Unsupported license-list format.");
        }
        return payload;
    }

    private static boolean matches(String code, JsonObject license) throws Exception {
        int iterations = (int) getLong(license, "iterations", -1L);
        if (iterations < MIN_ITERATIONS || iterations > MAX_ITERATIONS) return false;
        byte[] salt = Base64.getDecoder().decode(license.get("salt").getAsString());
        byte[] expected = Base64.getDecoder().decode(license.get("hash").getAsString());
        PBEKeySpec spec = new PBEKeySpec(code.toCharArray(), salt, iterations, 256);
        byte[] actual;
        try {
            actual = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
        return MessageDigest.isEqual(expected, actual);
    }

    private static String normalizeCode(String value) {
        return value.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    private static long getLong(JsonObject object, String key, long fallback) {
        try {
            return object.has(key) ? object.get(key).getAsLong() : fallback;
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private static String getString(JsonObject object, String key) {
        try {
            return object.has(key) ? object.get(key).getAsString() : "";
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private static String friendlyError(Exception exception) {
        if (exception instanceof java.net.ConnectException
                || exception instanceof java.net.UnknownHostException
                || exception instanceof java.net.http.HttpTimeoutException) {
            return "Cannot reach GitHub. Check your internet connection.";
        }
        return "License check failed: " + exception.getMessage();
    }
}
