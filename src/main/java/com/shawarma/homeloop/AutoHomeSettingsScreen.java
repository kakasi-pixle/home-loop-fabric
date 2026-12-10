package com.shawarma.homeloop;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.text.Text;

import java.util.List;
import java.util.Locale;
import java.util.function.DoubleConsumer;

public final class AutoHomeSettingsScreen extends Screen {
    private final Screen parent;

    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    private double scale;

    private ButtonWidget autoHomeButton;
    private ButtonWidget homeOnDeathButton;

    public AutoHomeSettingsScreen(Screen parent) {
        super(Text.literal("Auto Home Settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        double fitWidth = Math.max(0.35, (width - 12.0) / 680.0);
        double fitHeight = Math.max(0.35, (height - 12.0) / 460.0);
        scale = Math.min(AutoHomeConfig.guiScale, Math.min(fitWidth, fitHeight));
        panelWidth = (int) Math.round(680 * scale);
        panelHeight = (int) Math.round(460 * scale);
        panelX = Math.max(6, (width - panelWidth) / 2);
        panelY = Math.max(6, (height - panelHeight) / 2);

        addDrawableChild(new DecimalSlider(
                panelX + scaled(18), panelY + scaled(47), panelWidth - scaled(36), scaled(22),
                "GUI SIZE", AutoHomeConfig.guiScale, 0.70, 1.10,
                value -> AutoHomeConfig.guiScale = value, true
        ));

        autoHomeButton = ButtonWidget.builder(autoHomeLabel(), button -> {
            HomeLoopClient.setAutoHomeEnabled(client, !AutoHomeConfig.autoHomeEnabled);
            button.setMessage(autoHomeLabel());
        }).dimensions(panelX + scaled(18), panelY + scaled(82), scaled(306), scaled(25)).build();
        addDrawableChild(autoHomeButton);

        homeOnDeathButton = ButtonWidget.builder(deathLabel(), button -> {
            AutoHomeConfig.homeOnDeathEnabled = !AutoHomeConfig.homeOnDeathEnabled;
            AutoHomeConfig.save();
            button.setMessage(deathLabel());
            HomeLoopClient.addLog("[Info] Home on Death " + (AutoHomeConfig.homeOnDeathEnabled ? "enabled" : "disabled"));
        }).dimensions(panelX + scaled(350), panelY + scaled(82), scaled(312), scaled(25)).build();
        addDrawableChild(homeOnDeathButton);

        addSecondsSlider(18, 126, 306, "HOME COOLDOWN", AutoHomeConfig.cooldownSeconds, 0.1, 30.0,
                value -> AutoHomeConfig.cooldownSeconds = value);
        addSecondsSlider(18, 174, 306, "BED CLICK DELAY", AutoHomeConfig.bedClickSeconds, 0.0, 5.0,
                value -> AutoHomeConfig.bedClickSeconds = value);
        addSecondsSlider(18, 222, 306, "WAIT DELAY", AutoHomeConfig.waitSeconds, 0.0, 5.0,
                value -> AutoHomeConfig.waitSeconds = value);
        addSecondsSlider(18, 270, 306, "RETRY DELAY", AutoHomeConfig.retrySeconds, 0.5, 15.0,
                value -> AutoHomeConfig.retrySeconds = value);
        addSecondsSlider(18, 318, 306, "CLOSE SPEED", AutoHomeConfig.closeSeconds, 0.0, 5.0,
                value -> AutoHomeConfig.closeSeconds = value);
        addSecondsSlider(350, 126, 312, "DEATH HOME DELAY", AutoHomeConfig.deathDelaySeconds, 0.0, 10.0,
                value -> AutoHomeConfig.deathDelaySeconds = value);

        addDrawableChild(ButtonWidget.builder(Text.literal("/sethome home"), button -> {
            HomeLoopClient.sendPlayerCommand(client, "sethome home");
        }).dimensions(panelX + scaled(350), panelY + scaled(174), scaled(148), scaled(27)).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("/delhome home"), button -> {
            HomeLoopClient.sendPlayerCommand(client, "delhome home");
        }).dimensions(panelX + scaled(512), panelY + scaled(174), scaled(150), scaled(27)).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("APPLY"), button -> {
            AutoHomeConfig.save();
            HomeLoopClient.addLog("[Info] Settings applied.");
            client.setScreen(new AutoHomeSettingsScreen(parent));
        }).dimensions(panelX + scaled(350), panelY + scaled(407), scaled(148), scaled(27)).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("CLOSE"), button -> {
            AutoHomeConfig.save();
            client.setScreen(parent);
        }).dimensions(panelX + scaled(512), panelY + scaled(407), scaled(150), scaled(27)).build());
    }

    private void addSecondsSlider(
            int x, int y, int width, String name, double initial,
            double minimum, double maximum, DoubleConsumer consumer
    ) {
        addDrawableChild(new DecimalSlider(
                panelX + scaled(x), panelY + scaled(y), scaled(width), scaled(23),
                name, initial, minimum, maximum, consumer, false
        ));
    }

    private Text autoHomeLabel() {
        return Text.literal("AUTO HOME  ·  " + (AutoHomeConfig.autoHomeEnabled ? "ON" : "OFF"));
    }

    private Text deathLabel() {
        return Text.literal("HOME ON DEATH  ·  " + (AutoHomeConfig.homeOnDeathEnabled ? "ON" : "OFF"));
    }

    private int scaled(int value) {
        return Math.max(14, (int) Math.round(value * scale));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        // Do not call Screen.renderBackground here: in 1.21.11 it can request
        // a second blur pass in the same frame and crash with
        // "Can only blur once per frame". Draw a simple dim overlay instead.
        context.fill(0, 0, width, height, 0x99070B12);
        context.fill(panelX, panelY, panelX + panelWidth, panelY + panelHeight, 0xF01A222D);
        context.fill(panelX, panelY, panelX + panelWidth, panelY + scaled(3), 0xFF58BFEA);
        context.fill(panelX + scaled(8), panelY + scaled(38),
                panelX + panelWidth - scaled(8), panelY + scaled(39), 0xFF526575);

        context.drawCenteredTextWithShadow(textRenderer, Text.literal("AUTO HOME SETTINGS"),
                width / 2, panelY + scaled(13), 0xFFF4F7FA);

        int logX = panelX + scaled(350);
        int logY = panelY + scaled(215);
        int logW = scaled(312);
        int logH = scaled(174);

        context.fill(logX, logY, logX + logW, logY + logH, 0xFF0E151D);
        context.fill(logX, logY, logX + logW, logY + scaled(2), 0xFF5ABEDC);
        context.drawTextWithShadow(textRenderer,
                Text.literal("CONSOLE  ·  HOME PRESSES: " + HomeLoopClient.homePressCount()),
                logX + scaled(9), logY + scaled(8), 0xFF8FD9F4);

        List<String> logs = HomeLoopClient.recentLogs(7);
        int lineY = logY + scaled(30);
        for (String line : logs) {
            String visible = line.length() > 43 ? line.substring(0, 40) + "..." : line;
            context.drawTextWithShadow(textRenderer, Text.literal(visible),
                    logX + scaled(9), lineY, 0xFFD6DEE7);
            lineY += scaled(19);
        }
        if (logs.isEmpty()) {
            context.drawTextWithShadow(textRenderer, Text.literal("[Info] Home Loop ready."),
                    logX + scaled(9), lineY, 0xFFB5C6D3);
        }

        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private static final class DecimalSlider extends SliderWidget {
        private final String label;
        private final double minimum;
        private final double maximum;
        private final DoubleConsumer consumer;
        private final boolean percent;

        private DecimalSlider(
                int x, int y, int width, int height, String label, double initial,
                double minimum, double maximum, DoubleConsumer consumer, boolean percent
        ) {
            super(x, y, width, height, Text.empty(), Math.max(0.0, Math.min(1.0,
                    (initial - minimum) / (maximum - minimum))));
            this.label = label;
            this.minimum = minimum;
            this.maximum = maximum;
            this.consumer = consumer;
            this.percent = percent;
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            double current = minimum + value * (maximum - minimum);
            if (percent) {
                setMessage(Text.literal(label + "  " + Math.round(current * 100.0) + "%"));
            } else {
                setMessage(Text.literal(label + "  " + String.format(Locale.US, "%.1f sec", current)));
            }
        }

        @Override
        protected void applyValue() {
            double current = minimum + value * (maximum - minimum);
            double step = percent ? 0.01 : 0.1;
            current = Math.round(current / step) * step;
            current = Math.max(minimum, Math.min(maximum, current));
            value = Math.max(0.0, Math.min(1.0, (current - minimum) / (maximum - minimum)));
            consumer.accept(current);
            AutoHomeConfig.save();
            updateMessage();
        }
    }
}
