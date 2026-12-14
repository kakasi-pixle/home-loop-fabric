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
    public static volatile boolean homeOnDeathEnabled = true;

    public static volatile double repeatIntervalSeconds = 8.0;
    public static volatile double retrySeconds = 1.0;
    public static volatile double waitSeconds = 0.3;
    public static volatile double bedClickSeconds = 0.2;
    public static volatile double closeSeconds = 0.3;
    public static volatile double deathDelaySeconds = 0.0;
    public static volatile long homePressCount = 0L;

    private AutoHomeConfig() {
    }

    public static synchronized void load(Path directory) {
        Path currentFile = directory.resolve("homes-client.properties");
        Path previousFile = directory.resolve("el-eswad-client.properties");
        Path legacyFile = directory.resolve("homeloop-auto-home.properties");
        configFile = currentFile;

        Path source = Files.exists(currentFile) ? currentFile
                : (Files.exists(previousFile) ? previousFile : legacyFile);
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
            homeOnDeathEnabled = Boolean.parseBoolean(properties.getProperty("homeOnDeathEnabled", "true"));

            // New timing defaults intentionally replace the old 1.1s cycle / 3s retry.
            repeatIntervalSeconds = clamp(readDouble(properties, "repeatIntervalSeconds", 8.0), 1.0, 120.0);
            retrySeconds = clamp(readDouble(properties, "retrySeconds", 1.0), 0.1, 5.0);
            waitSeconds = clamp(readDouble(properties, "waitSeconds", 0.3), 0.1, 5.0);
            bedClickSeconds = clamp(readDouble(properties, "bedClickSeconds", 0.2), 0.0, 2.0);
            closeSeconds = clamp(readDouble(properties, "closeSeconds", 0.3), 0.0, 2.0);
            deathDelaySeconds = clamp(readDouble(properties, "deathDelaySeconds", 0.0), 0.0, 10.0);
            homePressCount = Math.max(0L, readLong(properties, "homePressCount", 0L));

            // Preserve current settings while migrating from the previous filename.
            if (source.equals(legacyFile)) {
                retrySeconds = 1.0;
                repeatIntervalSeconds = 8.0;
            }
            if (!source.equals(currentFile)) save();
        } catch (IOException exception) {
            System.err.println("[Homes Client] Could not load settings: " + exception.getMessage());
        }
    }

    public static synchronized void save() {
        if (configFile == null) return;

        Properties properties = new Properties();
        properties.setProperty("guiScale", Double.toString(guiScale));
        properties.setProperty("autoHomeEnabled", Boolean.toString(autoHomeEnabled));
        properties.setProperty("intervalModeEnabled", Boolean.toString(intervalModeEnabled));
        properties.setProperty("sendHomeCommand", Boolean.toString(sendHomeCommand));
        properties.setProperty("sendTownHomeCommand", Boolean.toString(sendTownHomeCommand));
        properties.setProperty("homeOnDeathEnabled", Boolean.toString(homeOnDeathEnabled));
        properties.setProperty("repeatIntervalSeconds", Double.toString(repeatIntervalSeconds));
        properties.setProperty("retrySeconds", Double.toString(retrySeconds));
        properties.setProperty("waitSeconds", Double.toString(waitSeconds));
        properties.setProperty("bedClickSeconds", Double.toString(bedClickSeconds));
        properties.setProperty("closeSeconds", Double.toString(closeSeconds));
        properties.setProperty("deathDelaySeconds", Double.toString(deathDelaySeconds));
        properties.setProperty("homePressCount", Long.toString(homePressCount));

        try {
            Files.createDirectories(configFile.getParent());
            try (OutputStream output = Files.newOutputStream(configFile)) {
                properties.store(output, "Homes Client settings");
            }
        } catch (IOException exception) {
            System.err.println("[Homes Client] Could not save settings: " + exception.getMessage());
        }
    }

    public static long repeatIntervalMs() {
        return toMillis(repeatIntervalSeconds);
    }

    public static long retryMs() {
        return toMillis(retrySeconds);
    }

    public static long waitMs() {
        return toMillis(waitSeconds);
    }

    public static long bedClickMs() {
        return toMillis(bedClickSeconds);
    }

    public static long closeMs() {
        return toMillis(closeSeconds);
    }

    public static long deathDelayMs() {
        return toMillis(deathDelaySeconds);
    }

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
