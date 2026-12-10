package com.shawarma.homeloop;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class AutoHomeConfig {
    private static Path configFile;

    public static volatile double guiScale = 0.85;
    public static volatile boolean autoHomeEnabled = false;
    public static volatile boolean homeOnDeathEnabled = true;

    public static volatile double cooldownSeconds = 1.1;
    public static volatile double bedClickSeconds = 1.1;
    public static volatile double waitSeconds = 1.1;
    public static volatile double retrySeconds = 3.0;
    public static volatile double closeSeconds = 1.1;
    public static volatile double deathDelaySeconds = 0.0;
    public static volatile long homePressCount = 0L;

    private AutoHomeConfig() {
    }

    public static synchronized void load(Path directory) {
        configFile = directory.resolve("homeloop-auto-home.properties");
        if (!Files.exists(configFile)) {
            save();
            return;
        }

        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(configFile)) {
            properties.load(input);
            guiScale = clamp(readDouble(properties, "guiScale", 0.85), 0.70, 1.10);
            autoHomeEnabled = Boolean.parseBoolean(properties.getProperty("autoHomeEnabled", "false"));
            homeOnDeathEnabled = Boolean.parseBoolean(properties.getProperty("homeOnDeathEnabled", "true"));
            cooldownSeconds = clamp(readDouble(properties, "cooldownSeconds", 1.1), 0.1, 30.0);
            bedClickSeconds = clamp(readDouble(properties, "bedClickSeconds", 1.1), 0.0, 5.0);
            waitSeconds = clamp(readDouble(properties, "waitSeconds", 1.1), 0.0, 5.0);
            retrySeconds = clamp(readDouble(properties, "retrySeconds", 3.0), 0.5, 15.0);
            closeSeconds = clamp(readDouble(properties, "closeSeconds", 1.1), 0.0, 5.0);
            deathDelaySeconds = clamp(readDouble(properties, "deathDelaySeconds", 0.0), 0.0, 10.0);
            homePressCount = Math.max(0L, readLong(properties, "homePressCount", 0L));
        } catch (IOException exception) {
            System.err.println("[Home Loop] Could not load settings: " + exception.getMessage());
        }
    }

    public static synchronized void save() {
        if (configFile == null) return;

        Properties properties = new Properties();
        properties.setProperty("guiScale", Double.toString(guiScale));
        properties.setProperty("autoHomeEnabled", Boolean.toString(autoHomeEnabled));
        properties.setProperty("homeOnDeathEnabled", Boolean.toString(homeOnDeathEnabled));
        properties.setProperty("cooldownSeconds", Double.toString(cooldownSeconds));
        properties.setProperty("bedClickSeconds", Double.toString(bedClickSeconds));
        properties.setProperty("waitSeconds", Double.toString(waitSeconds));
        properties.setProperty("retrySeconds", Double.toString(retrySeconds));
        properties.setProperty("closeSeconds", Double.toString(closeSeconds));
        properties.setProperty("deathDelaySeconds", Double.toString(deathDelaySeconds));
        properties.setProperty("homePressCount", Long.toString(homePressCount));

        try {
            Files.createDirectories(configFile.getParent());
            try (OutputStream output = Files.newOutputStream(configFile)) {
                properties.store(output, "Home Loop settings");
            }
        } catch (IOException exception) {
            System.err.println("[Home Loop] Could not save settings: " + exception.getMessage());
        }
    }

    public static long cooldownMs() {
        return toMillis(cooldownSeconds);
    }

    public static long bedClickMs() {
        return toMillis(bedClickSeconds);
    }

    public static long waitMs() {
        return toMillis(waitSeconds);
    }

    public static long retryMs() {
        return toMillis(retrySeconds);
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
