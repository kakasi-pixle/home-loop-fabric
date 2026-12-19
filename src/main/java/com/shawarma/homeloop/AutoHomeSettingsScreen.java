package com.shawarma.homeloop;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.text.Text;

import java.util.Locale;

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
        double fitWidth = Math.max(0.40, (width - 16.0) / 500.0);
        double fitHeight = Math.max(0.40, (height - 16.0) / 230.0);
        scale = Math.min(AutoHomeConfig.guiScale, Math.min(fitWidth, fitHeight));

        panelWidth = (int) Math.round(500 * scale);
        panelHeight = (int) Math.round(230 * scale);
        panelX = Math.max(8, (width - panelWidth) / 2);
        panelY = Math.max(8, (height - panelHeight) / 2);

        addDrawableChild(ButtonWidget.builder(toggleLabel(), button -> {
            HomeLoopClient.setEnabled(client, !AutoHomeConfig.enabled);
            button.setMessage(toggleLabel());
        }).dimensions(px(40), py(65), pw(200), ph(28)).build());

        addDrawableChild(new IntervalSlider(
                px(40), py(112), pw(420), ph(26),
                AutoHomeConfig.intervalSeconds
        ));

        addDrawableChild(ButtonWidget.builder(Text.literal("CLOSE"), button -> {
            AutoHomeConfig.save();
            client.setScreen(parent);
        }).dimensions(px(350), py(165), pw(110), ph(26)).build());
    }

    private Text toggleLabel() {
        return Text.literal("TPACCEPT  ·  " + (AutoHomeConfig.enabled ? "ON" : "OFF"));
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

        context.drawCenteredTextWithShadow(textRenderer,
                Text.literal("el_eswad client"), width / 2, py(18), 0xFFF4F7FA);
        context.drawCenteredTextWithShadow(textRenderer,
                Text.literal("TPACCEPT ONLY"), width / 2, py(37), 0xFF8DA5B8);
        context.drawTextWithShadow(textRenderer,
                Text.literal("SEND /tpaccept EVERY " + format(AutoHomeConfig.intervalSeconds) + " SECONDS"),
                px(40), py(96), 0xFFB9E9DF);

        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private static String format(double value) {
        return String.format(Locale.US, "%.0f", value);
    }

    private static final class IntervalSlider extends SliderWidget {
        private static final double MINIMUM = 1.0;
        private static final double MAXIMUM = 120.0;

        private IntervalSlider(int x, int y, int width, int height, double initial) {
            super(x, y, width, height, Text.empty(), toSliderValue(initial));
            updateMessage();
        }

        private static double toSliderValue(double seconds) {
            return Math.max(0.0, Math.min(1.0,
                    (seconds - MINIMUM) / (MAXIMUM - MINIMUM)));
        }

        @Override
        protected void updateMessage() {
            setMessage(Text.literal("SEND EVERY  " + format(currentSeconds()) + " sec"));
        }

        @Override
        protected void applyValue() {
            double current = Math.round(MINIMUM + value * (MAXIMUM - MINIMUM));
            current = Math.max(MINIMUM, Math.min(MAXIMUM, current));
            value = toSliderValue(current);
            AutoHomeConfig.intervalSeconds = current;
            AutoHomeConfig.save();
            HomeLoopClient.onIntervalChanged();
            updateMessage();
        }

        private double currentSeconds() {
            return Math.round(MINIMUM + value * (MAXIMUM - MINIMUM));
        }

        private static String format(double seconds) {
            return String.format(Locale.US, "%.0f", seconds);
        }
    }
}
