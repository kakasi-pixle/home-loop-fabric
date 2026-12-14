package com.shawarma.homeloop;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

public final class ActivationScreen extends Screen {
    private final Screen parent;
    private String message;
    private boolean busy;
    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    private TextFieldWidget keyField;

    public ActivationScreen(Screen parent) {
        this(parent, "Enter your el_eswad access key.");
    }

    public ActivationScreen(Screen parent, String message) {
        super(Text.literal("el_eswad client activation"));
        this.parent = parent;
        this.message = message;
    }

    @Override
    protected void init() {
        panelWidth = Math.min(360, width - 24);
        panelHeight = 188;
        panelX = (width - panelWidth) / 2;
        panelY = (height - panelHeight) / 2;

        keyField = new TextFieldWidget(textRenderer, panelX + 24, panelY + 66,
                panelWidth - 48, 22, Text.literal("Access key"));
        keyField.setMaxLength(96);
        addDrawableChild(keyField);
        setInitialFocus(keyField);

        addDrawableChild(ButtonWidget.builder(Text.literal("ACTIVATE"), button -> activate())
                .dimensions(panelX + 24, panelY + 112, (panelWidth - 56) / 2, 24).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("CLOSE"), button -> client.setScreen(parent))
                .dimensions(panelX + 32 + (panelWidth - 56) / 2, panelY + 112,
                        (panelWidth - 56) / 2, 24).build());
    }

    private void activate() {
        if (busy || keyField == null || client == null) return;
        busy = true;
        message = "Checking access key with GitHub...";
        LicenseManager.activate(keyField.getText(), client, error -> {
            busy = false;
            if (error == null) {
                message = "Access granted. Welcome.";
                client.setScreen(parent);
            } else {
                message = error;
            }
        });
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (input.key() == GLFW.GLFW_KEY_ENTER || input.key() == GLFW.GLFW_KEY_KP_ENTER) {
            activate();
            return true;
        }
        return super.keyPressed(input);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, width, height, 0xC8070B12);
        context.fill(panelX, panelY, panelX + panelWidth, panelY + panelHeight, 0xF019222D);
        context.fill(panelX, panelY, panelX + panelWidth, panelY + 3, 0xFF45C6B0);
        context.fill(panelX + 20, panelY + 51, panelX + panelWidth - 20, panelY + 52, 0xFF354655);

        context.drawCenteredTextWithShadow(textRenderer, Text.literal("el_eswad client"),
                width / 2, panelY + 17, 0xFFF4F7FA);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("LICENSE ACTIVATION"),
                width / 2, panelY + 34, 0xFF8DA5B8);

        int color = busy ? 0xFFFFD27A
                : (LicenseManager.isAuthenticated() ? 0xFF75D8B8 : 0xFFB9C7D3);
        context.drawCenteredTextWithShadow(textRenderer,
                Text.literal(busy ? "CONTACTING GITHUB..." : message),
                width / 2, panelY + 151, color);
        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
