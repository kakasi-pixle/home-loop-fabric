package com.shawarma.homeloop;

import net.minecraft.client.MinecraftClient;

import java.net.ConnectException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class LicenseManager {
    private static final String KEYS_URL =
            "https://raw.githubusercontent.com/kakasi-pixle/home-loop-fabric/main/keys.txt";
    private static final long CHECK_INTERVAL_MS = Duration.ofHours(6).toMillis();
    private static final long RETRY_INTERVAL_MS = Duration.ofMinutes(5).toMillis();

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "homes-client-key-check");
        thread.setDaemon(true);
        return thread;
    });

    private static volatile boolean authenticated;
    private static volatile boolean requestInFlight;
    private static volatile String activeKeyHash;
    private static volatile String statusMessage = "Enter your access key.";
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

        statusMessage = "Checking access key...";
        WORKER.execute(() -> {
            String keyHash = null;
            String error = null;
            try {
                String candidate = sha256(code);
                if (fetchActiveKeyHashes().contains(candidate)) {
                    keyHash = candidate;
                } else {
                    error = "Invalid or revoked access key.";
                }
            } catch (Exception exception) {
                error = friendlyError(exception);
            }

            final String acceptedHash = keyHash;
            final String resultError = error;
            client.execute(() -> {
                requestInFlight = false;
                if (acceptedHash != null) {
                    authenticated = true;
                    activeKeyHash = acceptedHash;
                    nextCheckAt = System.currentTimeMillis() + CHECK_INTERVAL_MS;
                    statusMessage = "Access granted.";
                    callback.accept(null);
                } else {
                    authenticated = false;
                    activeKeyHash = null;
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
            Set<String> activeHashes = null;
            Exception failure = null;
            try {
                activeHashes = fetchActiveKeyHashes();
            } catch (Exception exception) {
                failure = exception;
            }

            final Set<String> checkedHashes = activeHashes;
            final Exception checkFailure = failure;
            client.execute(() -> {
                requestInFlight = false;
                long checkedAt = System.currentTimeMillis();

                if (checkFailure instanceof MissingKeyFileException) {
                    revoke(client, "The key file was deleted. Please activate again.");
                } else if (checkFailure != null) {
                    statusMessage = "Can't reach GitHub. Retrying in 5 minutes.";
                    nextCheckAt = checkedAt + RETRY_INTERVAL_MS;
                } else if (checkedHashes != null && checkedHashes.contains(activeKeyHash)) {
                    statusMessage = "License active.";
                    nextCheckAt = checkedAt + CHECK_INTERVAL_MS;
                } else {
                    revoke(client, "Your access key was removed. Please enter a new key.");
                }
            });
        });
    }

    public static void logout() {
        authenticated = false;
        activeKeyHash = null;
        nextCheckAt = 0L;
        statusMessage = "Logged out.";
    }

    private static void revoke(MinecraftClient client, String reason) {
        logout();
        statusMessage = reason;
        HomeLoopClient.onLicenseRevoked(client, reason);
    }

    private static Set<String> fetchActiveKeyHashes() throws Exception {
        String url = KEYS_URL + "?v=" + System.currentTimeMillis();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(8))
                .header("User-Agent", "homes-client/1.11.0")
                .header("Cache-Control", "no-cache")
                .header("Pragma", "no-cache")
                .GET()
                .build();

        HttpResponse<String> response = HTTP.send(request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

        if (response.statusCode() == 404 || response.statusCode() == 410) {
            throw new MissingKeyFileException();
        }
        if (response.statusCode() != 200) {
            throw new IllegalStateException("GitHub returned HTTP " + response.statusCode());
        }

        Set<String> hashes = new HashSet<>();
        for (String line : response.body().split("\\R")) {
            String value = line.trim();
            if (value.isEmpty() || value.startsWith("#")) continue;
            if (value.regionMatches(true, 0, "SHA256:", 0, 7)) {
                value = value.substring(7).trim();
            }
            if (value.matches("(?i)[0-9a-f]{64}")) {
                hashes.add(value.toLowerCase(Locale.ROOT));
            }
        }
        return hashes;
    }

    private static String sha256(String code) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(code.getBytes(StandardCharsets.UTF_8));
        StringBuilder result = new StringBuilder(64);
        for (byte value : digest) result.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return result.toString();
    }

    private static String normalizeCode(String value) {
        return value.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    private static String friendlyError(Exception exception) {
        if (exception instanceof MissingKeyFileException) {
            return "The key file is missing. Please contact the owner.";
        }
        if (exception instanceof ConnectException
                || exception instanceof UnknownHostException
                || exception instanceof java.net.http.HttpTimeoutException) {
            return "Cannot reach GitHub. Check your internet connection.";
        }
        return "Key check failed: " + exception.getMessage();
    }

    private static final class MissingKeyFileException extends Exception {
        private static final long serialVersionUID = 1L;
    }
}
