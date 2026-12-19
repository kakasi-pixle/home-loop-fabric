package com.shawarma.homeloop;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.Locale;
import java.util.function.DoubleConsumer;

public final class AutoHomeSettingsScreen extends Screen {
    private final Screen parent;

    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    private double scale;
    private TextFieldWidget tpaNameField;

    public AutoHomeSettingsScreen(Screen parent) {
        super(Text.literal("el_eswad client"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        double fitWidth = Math.max(0.35, (width - 16.0) / 640.0);
        double fitHeight = Math.max(0.35, (height - 16.0) / 440.0);
        scale = Math.min(AutoHomeConfig.guiScale, Math.min(fitWidth, fitHeight));
        panelWidth = (int) Math.round(640 * scale);
        panelHeight = (int) Math.round(440 * scale);
        panelX = Math.max(8, (width - panelWidth) / 2);
        panelY = Math.max(8, (height - panelHeight) / 2);

        addDrawableChild(ButtonWidget.builder(automationLabel(), button -> {
            HomeLoopClient.setAutoHomeEnabled(client, !AutoHomeConfig.autoHomeEnabled);
            button.setMessage(automationLabel());
        }).dimensions(px(20), py(50), pw(290), ph(26)).build());

        addDrawableChild(ButtonWidget.builder(modeLabel(), button -> {
            AutoHomeConfig.intervalModeEnabled = !AutoHomeConfig.intervalModeEnabled;
            HomeLoopClient.onTriggerModeChanged(client);
            button.setMessage(modeLabel());
        }).dimensions(px(330), py(50), pw(290), ph(26)).build());

        addDrawableChild(ButtonWidget.builder(homeCommandLabel(), button -> {
            AutoHomeConfig.sendHomeCommand = !AutoHomeConfig.sendHomeCommand;
            AutoHomeConfig.save();
            button.setMessage(homeCommandLabel());
        }).dimensions(px(20), py(82), pw(290), ph(25)).build());

        addDrawableChild(ButtonWidget.builder(townCommandLabel(), button -> {
            AutoHomeConfig.sendTownHomeCommand = !AutoHomeConfig.sendTownHomeCommand;
            AutoHomeConfig.save();
            button.setMessage(townCommandLabel());
        }).dimensions(px(330), py(82), pw(290), ph(25)).build());

        addDrawableChild(ButtonWidget.builder(tpaCommandLabel(), button -> {
            AutoHomeConfig.sendTpaCommand = !AutoHomeConfig.sendTpaCommand;
            AutoHomeConfig.save();
            button.setMessage(tpaCommandLabel());
        }).dimensions(px(20), py(112), pw(290), ph(25)).build());

        addDrawableChild(ButtonWidget.builder(tpAcceptLabel(), button -> {
            AutoHomeConfig.autoTpAcceptEnabled = !AutoHomeConfig.autoTpAcceptEnabled;
            HomeLoopClient.onTpAcceptToggleChanged();
            AutoHomeConfig.save();
            button.setMessage(tpAcceptLabel());
        }).dimensions(px(330), py(112), pw(290), ph(25)).build());

        tpaNameField = new TextFieldWidget(textRenderer, px(20), py(150), pw(600), ph(23),
                Text.literal("TPA player name"));
        tpaNameField.setMaxLength(16);
        tpaNameField.setPlaceholder(Text.literal("Enter player name (e.g. el_eswad)"));
        tpaNameField.setText(AutoHomeConfig.tpaPlayerName);
        tpaNameField.setChangedListener(value -> {
            AutoHomeConfig.tpaPlayerName = value.trim();
            AutoHomeConfig.save();
        });
        addDrawableChild(tpaNameField);

        addSecondsSlider(20, 184, 290, "REPEAT CYCLE", AutoHomeConfig.repeatIntervalSeconds, 1.0, 120.0,
                value -> AutoHomeConfig.repeatIntervalSeconds = value);
        addSecondsSlider(330, 184, 290, "TPACCEPT EVERY", AutoHomeConfig.tpAcceptIntervalSeconds, 0.5, 60.0,
                value -> AutoHomeConfig.tpAcceptIntervalSeconds = value);
        addSecondsSlider(20, 220, 290, "TPA SEND DELAY", AutoHomeConfig.tpaDelaySeconds, 0.0, 5.0,
                value -> AutoHomeConfig.tpaDelaySeconds = value);
        addSecondsSlider(330, 220, 290, "RETRY IF NO BED", AutoHomeConfig.retrySeconds, 0.1, 5.0,
                value -> AutoHomeConfig.retrySeconds = value);
        addSecondsSlider(20, 256, 290, "MENU WAIT", AutoHomeConfig.waitSeconds, 0.1, 5.0,
                value -> AutoHomeConfig.waitSeconds = value);
        addSecondsSlider(330, 256, 290, "BED CLICK DELAY", AutoHomeConfig.bedClickSeconds, 0.0, 2.0,
                value -> AutoHomeConfig.bedClickSeconds = value);
        addSecondsSlider(20, 292, 290, "MENU CLOSE DELAY", AutoHomeConfig.closeSeconds, 0.0, 2.0,
                value -> AutoHomeConfig.closeSeconds = value);
        addSecondsSlider(330, 292, 290, "DEATH DELAY", AutoHomeConfig.deathDelaySeconds, 0.0, 10.0,
                value -> AutoHomeConfig.deathDelaySeconds = value);

        addDrawableChild(ButtonWidget.builder(Text.literal("SET HOME"), button -> {
            HomeLoopClient.sendPlayerCommand(client, "sethome home");
        }).dimensions(px(20), py(330), pw(130), ph(24)).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("DELETE HOME"), button -> {
            HomeLoopClient.sendPlayerCommand(client, "delhome home");
        }).dimensions(px(160), py(330), pw(150), ph(24)).build());

        addDrawableChild(new DecimalSlider(
                px(20), py(374), pw(290), ph(23),
                "GUI SCALE", AutoHomeConfig.guiScale, 0.65, 1.00,
                value -> AutoHomeConfig.guiScale = value, true
        ));

        addDrawableChild(ButtonWidget.builder(Text.literal("APPLY"), button -> {
            AutoHomeConfig.save();
            HomeLoopClient.addLog("[Info] Settings saved.");
            client.setScreen(new AutoHomeSettingsScreen(parent));
        }).dimensions(px(330), py(372), pw(130), ph(26)).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("CLOSE"), button -> {
            AutoHomeConfig.save();
            client.setScreen(parent);
        }).dimensions(px(480), py(372), pw(140), ph(26)).build());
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
        return Text.literal("AUTO  ·  " + (AutoHomeConfig.autoHomeEnabled ? "ON" : "OFF"));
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

    private Text tpaCommandLabel() {
        return Text.literal("/tpa  ·  " + (AutoHomeConfig.sendTpaCommand ? "ON" : "OFF"));
    }

    private Text tpAcceptLabel() {
        return Text.literal("/tpaccept  ·  " + (AutoHomeConfig.autoTpAcceptEnabled ? "ON" : "OFF"));
    }

    private static String format(double value) {
        return String.format(Locale.US, "%.1f", value);
    }

    private int px(int value) { return panelX + scaled(value); }
    private int py(int value) { return panelY + scaled(value); }
    private int pw(int value) { return scaled(value); }
    private int ph(int value) { return Math.max(14, scaled(value)); }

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
                width / 2, py(14), 0xFFF4F7FA);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("HOME  ·  TPA  ·  TPACCEPT CONTROL"),
                width / 2, py(29), 0xFF8DA5B8);
        context.drawTextWithShadow(textRenderer, Text.literal("TPA PLAYER NAME"),
                px(20), py(139), 0xFFB9E9DF);

        int statusX = px(330);
        int statusY = py(330);
        int statusW = pw(290);
        int statusH = ph(30);
        context.fill(statusX, statusY, statusX + statusW, statusY + statusH, 0xFF101720);
        String selected = (AutoHomeConfig.sendHomeCommand ? "/home  " : "")
                + (AutoHomeConfig.sendTownHomeCommand ? "/t home  " : "")
                + (AutoHomeConfig.sendTpaCommand ? "/tpa " + safeDisplayName() + "  " : "");
        if (selected.isBlank()) selected = "No cycle command selected";
        context.drawTextWithShadow(textRenderer, Text.literal("CYCLE  " + selected),
                statusX + scaled(8), statusY + scaled(9), 0xFFB9E9DF);
        context.drawTextWithShadow(textRenderer,
                Text.literal("TPACCEPT  " + (AutoHomeConfig.autoTpAcceptEnabled
                        ? format(AutoHomeConfig.tpAcceptIntervalSeconds) + "s loop" : "OFF")),
                px(330), py(410), 0xFF9BAFBE);

        super.render(context, mouseX, mouseY, delta);
    }

    private static String safeDisplayName() {
        String name = AutoHomeConfig.tpaPlayerName == null ? "" : AutoHomeConfig.tpaPlayerName.trim();
        return name.isEmpty() ? "(name missing)" : name;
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
