package com.shawarma.homeloop;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class AutoHomeConfig {
    private static Path configFile;

    public static volatile double guiScale = 0.90;
    public static volatile boolean autoHomeEnabled = false;
    public static volatile boolean intervalModeEnabled = false;
    public static volatile boolean sendHomeCommand = true;
    public static volatile boolean sendTownHomeCommand = true;
    public static volatile boolean sendTpaCommand = false;
    public static volatile boolean autoTpAcceptEnabled = false;
    public static volatile String tpaPlayerName = "";

    public static volatile double repeatIntervalSeconds = 7.0;
    public static volatile double tpAcceptIntervalSeconds = 1.0;
    public static volatile double tpaDelaySeconds = 0.2;
    public static volatile double retrySeconds = 1.0;
    public static volatile double waitSeconds = 0.3;
    public static volatile double bedClickSeconds = 0.2;
    public static volatile double closeSeconds = 0.3;
    public static volatile double deathDelaySeconds = 0.0;
    public static volatile long homePressCount = 0L;

    private AutoHomeConfig() {
    }

    public static synchronized void load(Path directory) {
        Path currentFile = directory.resolve("el-eswad-client.properties");
        Path legacyFile = directory.resolve("homeloop-auto-home.properties");
        configFile = currentFile;

        Path source = Files.exists(currentFile) ? currentFile : legacyFile;
        if (!Files.exists(source)) {
            save();
            return;
        }

        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(source)) {
            properties.load(input);
            guiScale = clamp(readDouble(properties, "guiScale", 0.90), 0.65, 1.00);
            autoHomeEnabled = Boolean.parseBoolean(properties.getProperty("autoHomeEnabled", "false"));
            intervalModeEnabled = Boolean.parseBoolean(properties.getProperty("intervalModeEnabled", "false"));
            sendHomeCommand = Boolean.parseBoolean(properties.getProperty("sendHomeCommand", "true"));
            sendTownHomeCommand = Boolean.parseBoolean(properties.getProperty("sendTownHomeCommand", "true"));
            sendTpaCommand = Boolean.parseBoolean(properties.getProperty("sendTpaCommand", "false"));
            autoTpAcceptEnabled = Boolean.parseBoolean(properties.getProperty("autoTpAcceptEnabled", "false"));
            tpaPlayerName = properties.getProperty("tpaPlayerName", "").trim();

            int settingsSchemaVersion = readInt(properties, "settingsSchemaVersion", 1);
            repeatIntervalSeconds = clamp(readDouble(properties, "repeatIntervalSeconds", 7.0), 1.0, 120.0);
            // Upgrade the old untouched 8s default once, while preserving future user-selected values.
            if (settingsSchemaVersion < 2
                    && Math.abs(repeatIntervalSeconds - 8.0) < 0.0001) repeatIntervalSeconds = 7.0;
            tpAcceptIntervalSeconds = clamp(readDouble(properties, "tpAcceptIntervalSeconds", 1.0), 0.5, 60.0);
            tpaDelaySeconds = clamp(readDouble(properties, "tpaDelaySeconds", 0.2), 0.0, 5.0);
            retrySeconds = clamp(readDouble(properties, "retrySeconds", 1.0), 0.1, 5.0);
            waitSeconds = clamp(readDouble(properties, "waitSeconds", 0.3), 0.1, 5.0);
            bedClickSeconds = clamp(readDouble(properties, "bedClickSeconds", 0.2), 0.0, 2.0);
            closeSeconds = clamp(readDouble(properties, "closeSeconds", 0.3), 0.0, 2.0);
            deathDelaySeconds = clamp(readDouble(properties, "deathDelaySeconds", 0.0), 0.0, 10.0);
            homePressCount = Math.max(0L, readLong(properties, "homePressCount", 0L));
            save();
        } catch (IOException exception) {
            System.err.println("[el_eswad client] Could not load settings: " + exception.getMessage());
        }
    }

    public static synchronized void save() {
        if (configFile == null) return;

        Properties properties = new Properties();
        properties.setProperty("settingsSchemaVersion", "2");
        properties.setProperty("guiScale", Double.toString(guiScale));
        properties.setProperty("autoHomeEnabled", Boolean.toString(autoHomeEnabled));
        properties.setProperty("intervalModeEnabled", Boolean.toString(intervalModeEnabled));
        properties.setProperty("sendHomeCommand", Boolean.toString(sendHomeCommand));
        properties.setProperty("sendTownHomeCommand", Boolean.toString(sendTownHomeCommand));
        properties.setProperty("sendTpaCommand", Boolean.toString(sendTpaCommand));
        properties.setProperty("autoTpAcceptEnabled", Boolean.toString(autoTpAcceptEnabled));
        properties.setProperty("tpaPlayerName", tpaPlayerName == null ? "" : tpaPlayerName.trim());
        properties.setProperty("repeatIntervalSeconds", Double.toString(repeatIntervalSeconds));
        properties.setProperty("tpAcceptIntervalSeconds", Double.toString(tpAcceptIntervalSeconds));
        properties.setProperty("tpaDelaySeconds", Double.toString(tpaDelaySeconds));
        properties.setProperty("retrySeconds", Double.toString(retrySeconds));
        properties.setProperty("waitSeconds", Double.toString(waitSeconds));
        properties.setProperty("bedClickSeconds", Double.toString(bedClickSeconds));
        properties.setProperty("closeSeconds", Double.toString(closeSeconds));
        properties.setProperty("deathDelaySeconds", Double.toString(deathDelaySeconds));
        properties.setProperty("homePressCount", Long.toString(homePressCount));

        try {
            Files.createDirectories(configFile.getParent());
            try (OutputStream output = Files.newOutputStream(configFile)) {
                properties.store(output, "el_eswad client settings");
            }
        } catch (IOException exception) {
            System.err.println("[el_eswad client] Could not save settings: " + exception.getMessage());
        }
    }

    public static long repeatIntervalMs() { return toMillis(repeatIntervalSeconds); }
    public static long tpAcceptIntervalMs() { return toMillis(tpAcceptIntervalSeconds); }
    public static long tpaDelayMs() { return toMillis(tpaDelaySeconds); }
    public static long retryMs() { return toMillis(retrySeconds); }
    public static long waitMs() { return toMillis(waitSeconds); }
    public static long bedClickMs() { return toMillis(bedClickSeconds); }
    public static long closeMs() { return toMillis(closeSeconds); }
    public static long deathDelayMs() { return toMillis(deathDelaySeconds); }

    private static long toMillis(double seconds) {
        return Math.max(0L, Math.round(seconds * 1000.0));
    }

    private static double readDouble(Properties properties, String key, double fallback) {
        try {
            return Double.parseDouble(properties.getProperty(key, Double.toString(fallback)));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static int readInt(Properties properties, String key, int fallback) {
        try {
            return Integer.parseInt(properties.getProperty(key, Integer.toString(fallback)));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static long readLong(Properties properties, String key, long fallback) {
        try {
            return Long.parseLong(properties.getProperty(key, Long.toString(fallback)));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static double clamp(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }
}
