package com.shawarma.homeloop;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class AutoHomeConfig {
    private static Path configFile;

    public static volatile boolean enabled = false;
    public static volatile double intervalSeconds = 6.0;
    public static volatile double guiScale = 0.90;

    private AutoHomeConfig() {
    }

    public static synchronized void load(Path directory) {
        configFile = directory.resolve("el-eswad-tpaccept.properties");
        if (!Files.exists(configFile)) {
            save();
            return;
        }

        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(configFile)) {
            properties.load(input);
            enabled = Boolean.parseBoolean(properties.getProperty("enabled", "false"));
            intervalSeconds = clamp(readDouble(properties, "intervalSeconds", 6.0), 1.0, 120.0);
            guiScale = clamp(readDouble(properties, "guiScale", 0.90), 0.65, 1.00);
            save();
        } catch (IOException exception) {
            System.err.println("[el_eswad client] Could not load TPACCEPT settings: "
                    + exception.getMessage());
        }
    }

    public static synchronized void save() {
        if (configFile == null) return;

        Properties properties = new Properties();
        properties.setProperty("enabled", Boolean.toString(enabled));
        properties.setProperty("intervalSeconds", Double.toString(intervalSeconds));
        properties.setProperty("guiScale", Double.toString(guiScale));

        try {
            Files.createDirectories(configFile.getParent());
            try (OutputStream output = Files.newOutputStream(configFile)) {
                properties.store(output, "el_eswad client - TPACCEPT only");
            }
        } catch (IOException exception) {
            System.err.println("[el_eswad client] Could not save TPACCEPT settings: "
                    + exception.getMessage());
        }
    }

    public static long intervalMs() {
        return Math.max(1000L, Math.round(intervalSeconds * 1000.0));
    }

    private static double readDouble(Properties properties, String key, double fallback) {
        try {
            return Double.parseDouble(properties.getProperty(key, Double.toString(fallback)));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static double clamp(double value, double minimum, double maximum) {
        if (!Double.isFinite(value)) return minimum;
        return Math.max(minimum, Math.min(maximum, value));
    }
}
