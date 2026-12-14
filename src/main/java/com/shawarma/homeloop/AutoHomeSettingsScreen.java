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

    public AutoHomeSettingsScreen(Screen parent) {
        super(Text.literal("el_eswad client"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        double fitWidth = Math.max(0.35, (width - 16.0) / 600.0);
        double fitHeight = Math.max(0.35, (height - 16.0) / 390.0);
        scale = Math.min(AutoHomeConfig.guiScale, Math.min(fitWidth, fitHeight));
        panelWidth = (int) Math.round(600 * scale);
        panelHeight = (int) Math.round(390 * scale);
        panelX = Math.max(8, (width - panelWidth) / 2);
        panelY = Math.max(8, (height - panelHeight) / 2);

        addDrawableChild(ButtonWidget.builder(automationLabel(), button -> {
            HomeLoopClient.setAutoHomeEnabled(client, !AutoHomeConfig.autoHomeEnabled);
            button.setMessage(automationLabel());
        }).dimensions(px(20), py(54), pw(270), ph(27)).build());

        addDrawableChild(ButtonWidget.builder(modeLabel(), button -> {
            AutoHomeConfig.intervalModeEnabled = !AutoHomeConfig.intervalModeEnabled;
            HomeLoopClient.onTriggerModeChanged(client);
            button.setMessage(modeLabel());
        }).dimensions(px(310), py(54), pw(270), ph(27)).build());

        addDrawableChild(ButtonWidget.builder(homeCommandLabel(), button -> {
            AutoHomeConfig.sendHomeCommand = !AutoHomeConfig.sendHomeCommand;
            AutoHomeConfig.save();
            button.setMessage(homeCommandLabel());
            HomeLoopClient.addLog("[Info] /home command " + (AutoHomeConfig.sendHomeCommand ? "enabled." : "disabled."));
        }).dimensions(px(20), py(88), pw(270), ph(25)).build());

        addDrawableChild(ButtonWidget.builder(townCommandLabel(), button -> {
            AutoHomeConfig.sendTownHomeCommand = !AutoHomeConfig.sendTownHomeCommand;
            AutoHomeConfig.save();
            button.setMessage(townCommandLabel());
            HomeLoopClient.addLog("[Info] /t home command " + (AutoHomeConfig.sendTownHomeCommand ? "enabled." : "disabled."));
        }).dimensions(px(310), py(88), pw(270), ph(25)).build());

        addSecondsSlider(20, 128, 270, "REPEAT INTERVAL", AutoHomeConfig.repeatIntervalSeconds, 1.0, 120.0,
                value -> AutoHomeConfig.repeatIntervalSeconds = value);
        addSecondsSlider(310, 128, 270, "RETRY IF NO BED", AutoHomeConfig.retrySeconds, 0.1, 5.0,
                value -> AutoHomeConfig.retrySeconds = value);
        addSecondsSlider(20, 170, 270, "MENU WAIT", AutoHomeConfig.waitSeconds, 0.1, 5.0,
                value -> AutoHomeConfig.waitSeconds = value);
        addSecondsSlider(310, 170, 270, "BED CLICK DELAY", AutoHomeConfig.bedClickSeconds, 0.0, 2.0,
                value -> AutoHomeConfig.bedClickSeconds = value);
        addSecondsSlider(20, 212, 270, "MENU CLOSE DELAY", AutoHomeConfig.closeSeconds, 0.0, 2.0,
                value -> AutoHomeConfig.closeSeconds = value);
        addSecondsSlider(310, 212, 270, "DEATH DELAY", AutoHomeConfig.deathDelaySeconds, 0.0, 10.0,
                value -> AutoHomeConfig.deathDelaySeconds = value);

        addDrawableChild(ButtonWidget.builder(Text.literal("SET HOME"), button -> {
            HomeLoopClient.sendPlayerCommand(client, "sethome home");
        }).dimensions(px(20), py(272), pw(125), ph(22)).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("DELETE HOME"), button -> {
            HomeLoopClient.sendPlayerCommand(client, "delhome home");
        }).dimensions(px(155), py(272), pw(135), ph(22)).build());

        addDrawableChild(new DecimalSlider(
                px(20), py(320), pw(270), ph(22),
                "GUI SCALE", AutoHomeConfig.guiScale, 0.65, 1.00,
                value -> AutoHomeConfig.guiScale = value, true
        ));

        addDrawableChild(ButtonWidget.builder(Text.literal("LOG OUT"), button -> {
            HomeLoopClient.logout(client);
        }).dimensions(px(310), py(319), pw(82), ph(25)).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("APPLY"), button -> {
            AutoHomeConfig.save();
            HomeLoopClient.addLog("[Info] Settings saved.");
            client.setScreen(new AutoHomeSettingsScreen(parent));
        }).dimensions(px(400), py(319), pw(82), ph(25)).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("CLOSE"), button -> {
            AutoHomeConfig.save();
            client.setScreen(parent);
        }).dimensions(px(490), py(319), pw(90), ph(25)).build());
    }

    private void addSecondsSlider(
            int x, int y, int width, String name, double initial,
            double minimum, double maximum, DoubleConsumer consumer
    ) {
        addDrawableChild(new DecimalSlider(
                px(x), py(y), pw(width), ph(22),
                name, initial, minimum, maximum, consumer, false
        ));
    }

    private Text automationLabel() {
        return Text.literal("AUTO HOME  ·  " + (AutoHomeConfig.autoHomeEnabled ? "ON" : "OFF"));
    }

    private Text modeLabel() {
        return Text.literal("TRIGGER  ·  " + (AutoHomeConfig.intervalModeEnabled
                ? "EVERY " + format(AutoHomeConfig.repeatIntervalSeconds) + "s"
                : "ON DEATH ONLY"));
    }

    private Text homeCommandLabel() {
        return Text.literal("/home  ·  " + (AutoHomeConfig.sendHomeCommand ? "ON" : "OFF"));
    }

    private Text townCommandLabel() {
        return Text.literal("/t home  ·  " + (AutoHomeConfig.sendTownHomeCommand ? "ON" : "OFF"));
    }

    private static String format(double value) {
        return String.format(Locale.US, "%.1f", value);
    }

    private int px(int value) {
        return panelX + scaled(value);
    }

    private int py(int value) {
        return panelY + scaled(value);
    }

    private int pw(int value) {
        return scaled(value);
    }

    private int ph(int value) {
        return Math.max(14, scaled(value));
    }

    private int scaled(int value) {
        return Math.max(10, (int) Math.round(value * scale));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0xB8070B12);
        context.fill(panelX, panelY, panelX + panelWidth, panelY + panelHeight, 0xF018202B);
        context.fill(panelX, panelY, panelX + panelWidth, panelY + scaled(3), 0xFF45C6B0);
        context.fill(panelX + scaled(18), panelY + scaled(43),
                panelX + panelWidth - scaled(18), panelY + scaled(44), 0xFF354655);

        context.drawCenteredTextWithShadow(textRenderer, Text.literal("el_eswad client"),
                width / 2, py(16), 0xFFF4F7FA);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("AUTO HOME  /  CONTROL CENTER"),
                width / 2, py(31), 0xFF8DA5B8);

        int statusX = px(310);
        int statusY = py(260);
        int statusW = pw(270);
        int statusH = ph(52);
        context.fill(statusX, statusY, statusX + statusW, statusY + statusH, 0xFF101720);
        context.fill(statusX, statusY, statusX + statusW, statusY + scaled(2), 0xFF45C6B0);
        context.drawTextWithShadow(textRenderer,
                Text.literal("COMMANDS SENT  " + HomeLoopClient.homePressCount()),
                statusX + scaled(10), statusY + scaled(8), 0xFFB9E9DF);
        String selected = (AutoHomeConfig.sendHomeCommand ? "/home " : "")
                + (AutoHomeConfig.sendTownHomeCommand ? "/t home" : "");
        if (selected.isBlank()) selected = "No command selected";
        context.drawTextWithShadow(textRenderer, Text.literal("ACTIVE  " + selected),
                statusX + scaled(10), statusY + scaled(24), 0xFF9BAFBE);
        context.drawTextWithShadow(textRenderer, Text.literal("LICENSE  ACTIVE"),
                statusX + scaled(10), statusY + scaled(37), 0xFF75D8B8);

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
            String displayed = percent
                    ? Math.round(current * 100.0) + "%"
                    : String.format(Locale.US, "%.1f sec", current);
            setMessage(Text.literal(label + "  " + displayed));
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
