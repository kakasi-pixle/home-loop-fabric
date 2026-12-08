package com.shawarma.homeloop;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public final class HeadlessBotManager {
    private static final String[] ACCOUNTS = {
            "THEnniihhak",
            "JJUIDkddn",
            "ksadiuUU",
            "mmanhhfu",
            "IAMdhhaoo"
    };

    private static final String TOKEN = UUID.randomUUID().toString();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();
    private static final AtomicBoolean STATUS_REQUEST_ACTIVE = new AtomicBoolean(false);

    private static volatile JsonObject cachedStatus = new JsonObject();
    private static volatile String engineStatus = "Not started";
    private static volatile String lastError = "";
    private static volatile boolean setupDone;
    private static volatile boolean installStarted;
    private static volatile boolean serverLaunched;
    private static volatile long installStartedAt;
    private static volatile long lastPollAt;
    private static volatile int serverPort;

    private static Path engineDir;
    private static Path installStatusFile;

    private HeadlessBotManager() {
    }

    public static String[] accounts() {
        return ACCOUNTS.clone();
    }

    public static String engineStatus() {
        return engineStatus;
    }

    public static String errorMessage() {
        return lastError;
    }

    public static synchronized void ensureStarted() {
        if (!isWindows()) {
            engineStatus = "This headless helper currently requires Windows.";
            return;
        }

        try {
            if (!setupDone) {
                prepareFiles();
                setupDone = true;
            }

            if (installStarted) {
                checkInstallResult();
            }

            if (!serverLaunched && !installStarted) {
                if (Files.isDirectory(engineDir.resolve("node_modules").resolve("mineflayer"))) {
                    launchServer();
                } else {
                    startInstall();
                }
            }

            refresh();
        } catch (Exception exception) {
            lastError = safeMessage(exception);
            engineStatus = "Engine setup failed. Check the error below.";
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    private static void prepareFiles() throws IOException {
        engineDir = FabricLoader.getInstance().getConfigDir().resolve("homeloop-bots");
        Files.createDirectories(engineDir);

        copyResource("/homeloop-bots/package.json", engineDir.resolve("package.json"));
        copyResource("/homeloop-bots/server.js", engineDir.resolve("server.js"));
        copyResource("/homeloop-bots/launch.vbs", engineDir.resolve("launch.vbs"));

        installStatusFile = engineDir.resolve("install.status");
    }

    private static void copyResource(String resource, Path destination) throws IOException {
        try (InputStream input = HeadlessBotManager.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IOException("Missing bundled helper resource: " + resource);
            }
            Files.copy(input, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void startInstall() throws IOException {
        Files.deleteIfExists(installStatusFile);
        String command = "cmd.exe /d /s /c \"npm install --omit=dev --no-audit --no-fund > install.log 2>&1 && echo READY > install.status || echo ERROR > install.status\"";
        launchHidden(command);
        installStarted = true;
        installStartedAt = System.currentTimeMillis();
        engineStatus = "Installing the background bot engine...";
        lastError = "Node.js 22 or newer and npm must be installed and available in PATH.";
    }

    private static void checkInstallResult() throws IOException {
        if (!Files.exists(installStatusFile)) {
            if (System.currentTimeMillis() - installStartedAt > 300_000L) {
                engineStatus = "Installation is taking too long. Check install.log.";
                lastError = engineDir.resolve("install.log").toString();
            }
            return;
        }

        String result = Files.readString(installStatusFile, StandardCharsets.UTF_8).trim();
        installStarted = false;

        if (result.equalsIgnoreCase("READY")
                && Files.isDirectory(engineDir.resolve("node_modules").resolve("mineflayer"))) {
            lastError = "";
            launchServer();
        } else {
            engineStatus = "Bot engine installation failed.";
            lastError = "Open " + engineDir.resolve("install.log") + " for details. Install Node.js 22+ if it is missing.";
        }
    }

    private static void launchServer() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            serverPort = socket.getLocalPort();
        }

        String command = "cmd.exe /d /s /c \"node server.js " + TOKEN + " " + serverPort + " > server.log 2>&1\"";
        launchHidden(command);
        serverLaunched = true;
        engineStatus = "Starting local bot engine...";
        lastError = "";
    }

    private static void launchHidden(String command) throws IOException {
        Process process = new ProcessBuilder(
                "wscript.exe",
                engineDir.resolve("launch.vbs").toString(),
                engineDir.toString(),
                command
        ).start();
        process.getInputStream().close();
        process.getErrorStream().close();
        process.getOutputStream().close();
    }

    public static void refresh() {
        if (!serverLaunched) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now - lastPollAt < 900L || !STATUS_REQUEST_ACTIVE.compareAndSet(false, true)) {
            return;
        }

        lastPollAt = now;
        HttpRequest request = requestBuilder("/status")
                .GET()
                .build();

        HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .whenComplete((response, error) -> {
                    STATUS_REQUEST_ACTIVE.set(false);
                    if (error != null) {
                        engineStatus = "Connecting to local bot engine...";
                        return;
                    }
                    if (response.statusCode() == 200) {
                        try {
                            cachedStatus = JsonParser.parseString(response.body()).getAsJsonObject();
                            engineStatus = "Bot engine ready";
                            lastError = "";
                        } catch (RuntimeException parseError) {
                            engineStatus = "Invalid response from bot engine.";
                            lastError = safeMessage(parseError);
                        }
                    } else {
                        engineStatus = "Bot engine is not responding.";
                        lastError = "HTTP " + response.statusCode();
                    }
                });
    }

    public static String statusFor(String username) {
        JsonObject accounts = cachedStatus.has("accounts") && cachedStatus.get("accounts").isJsonObject()
                ? cachedStatus.getAsJsonObject("accounts")
                : null;

        if (accounts == null || !accounts.has(username) || !accounts.get(username).isJsonObject()) {
            return "Disconnected";
        }

        JsonObject account = accounts.getAsJsonObject(username);
        String state = stringValue(account, "state", "Disconnected");
        boolean looping = account.has("looping") && account.get("looping").getAsBoolean();
        String detail = stringValue(account, "detail", "");

        String result = state;
        if (looping) {
            result += " | HOME LOOP ON";
        }
        if (!detail.isBlank()) {
            result += " | " + detail;
        }
        return result;
    }

    public static boolean isLooping(String username) {
        JsonObject accounts = cachedStatus.has("accounts") && cachedStatus.get("accounts").isJsonObject()
                ? cachedStatus.getAsJsonObject("accounts")
                : null;
        if (accounts == null || !accounts.has(username) || !accounts.get(username).isJsonObject()) {
            return false;
        }
        JsonObject account = accounts.getAsJsonObject(username);
        return account.has("looping") && account.get("looping").getAsBoolean();
    }

    private static String stringValue(JsonObject object, String key, String fallback) {
        return object.has(key) && !object.get(key).isJsonNull()
                ? object.get(key).getAsString()
                : fallback;
    }

    public static void connect(String username, String host, int port) {
        JsonObject body = new JsonObject();
        body.addProperty("username", username);
        body.addProperty("host", host);
        body.addProperty("port", port);
        post("/connect", body);
    }

    public static void connectAll(String host, int port) {
        JsonObject body = new JsonObject();
        body.addProperty("host", host);
        body.addProperty("port", port);
        post("/connect-all", body);
    }

    public static void disconnect(String username) {
        JsonObject body = new JsonObject();
        body.addProperty("username", username);
        post("/disconnect", body);
    }

    public static void disconnectAll() {
        post("/disconnect-all", new JsonObject());
    }

    public static void setLoop(String username, boolean enabled) {
        JsonObject body = new JsonObject();
        body.addProperty("username", username);
        body.addProperty("enabled", enabled);
        post("/loop", body);
    }

    public static void setAllLoops(boolean enabled) {
        JsonObject body = new JsonObject();
        body.addProperty("enabled", enabled);
        post("/loop-all", body);
    }

    private static void post(String path, JsonObject body) {
        if (!serverLaunched) {
            engineStatus = "Bot engine is not ready yet.";
            return;
        }

        HttpRequest request = requestBuilder(path)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();

        HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .whenComplete((response, error) -> {
                    if (error != null) {
                        lastError = safeMessage(error);
                        engineStatus = "Could not reach the local bot engine.";
                    } else if (response.statusCode() >= 400) {
                        lastError = "HTTP " + response.statusCode() + ": " + response.body();
                    }
                });
    }

    private static HttpRequest.Builder requestBuilder(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path))
                .timeout(Duration.ofSeconds(5))
                .header("X-HomeLoop-Token", TOKEN);
    }

    public static void retryEngine() {
        synchronized (HeadlessBotManager.class) {
            setupDone = false;
            installStarted = false;
            serverLaunched = false;
            cachedStatus = new JsonObject();
            engineStatus = "Restarting bot engine...";
            lastError = "";
        }
        ensureStarted();
    }

    public static void shutdown() {
        if (serverLaunched) {
            JsonObject empty = new JsonObject();
            HttpRequest request = requestBuilder("/shutdown")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(empty.toString()))
                    .build();
            HTTP.sendAsync(request, HttpResponse.BodyHandlers.discarding());
            serverLaunched = false;
        }
    }

    private static String safeMessage(Throwable throwable) {
        Throwable cause = throwable;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        String message = cause.getMessage();
        return message == null || message.isBlank() ? cause.getClass().getSimpleName() : message;
    }
}
