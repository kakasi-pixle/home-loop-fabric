package com.shawarma.homeloop;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

public final class AccountManagerScreen extends Screen {
    private static final int PANEL_WIDTH = 590;
    private static final String[] ACCOUNTS = HeadlessBotManager.accounts();

    private TextFieldWidget hostField;
    private TextFieldWidget portField;
    private String hostValue = "";
    private String portValue = "25565";

    public AccountManagerScreen() {
        super(Text.literal("Home Loop - Account Manager"));
    }

    @Override
    protected void init() {
        HeadlessBotManager.ensureStarted();

        int left = (this.width - PANEL_WIDTH) / 2;
        int top = Math.max(16, (this.height - 390) / 2);

        this.hostField = new TextFieldWidget(this.textRenderer, left + 8, top + 34, 365, 20, Text.literal("Server address"));
        this.hostField.setPlaceholder(Text.literal("Server IP or hostname"));
        this.hostField.setText(this.hostValue);
        this.hostField.setMaxLength(255);
        this.addDrawableChild(this.hostField);

        this.portField = new TextFieldWidget(this.textRenderer, left + 382, top + 34, 78, 20, Text.literal("Port"));
        this.portField.setPlaceholder(Text.literal("25565"));
        this.portField.setText(this.portValue);
        this.portField.setMaxLength(5);
        this.portField.setTextPredicate(value -> value.isEmpty() || value.matches("\\d{1,5}"));
        this.addDrawableChild(this.portField);

        addButton("Connect All", left + 8, top + 65, 112, () -> {
            if (readServer()) {
                HeadlessBotManager.connectAll(hostValue, Integer.parseInt(portValue));
            }
        });
        addButton("Disconnect All", left + 126, top + 65, 112, HeadlessBotManager::disconnectAll);
        addButton("Start All Loops", left + 244, top + 65, 112, () -> HeadlessBotManager.setAllLoops(true));
        addButton("Stop All Loops", left + 362, top + 65, 112, () -> HeadlessBotManager.setAllLoops(false));
        addButton("Retry Engine", left + 480, top + 65, 102, HeadlessBotManager::retryEngine);

        int rowY = top + 116;
        for (int i = 0; i < ACCOUNTS.length; i++) {
            String username = ACCOUNTS[i];
            int y = rowY + i * 42;

            addButton("Connect", left + 268, y - 2, 76, () -> {
                if (readServer()) {
                    HeadlessBotManager.connect(username, hostValue, Integer.parseInt(portValue));
                }
            });
            addButton("Disconnect", left + 348, y - 2, 84, () -> HeadlessBotManager.disconnect(username));
            addButton("Toggle Loop", left + 436, y - 2, 100, () ->
                    HeadlessBotManager.setLoop(username, !HeadlessBotManager.isLooping(username)));
        }

        addButton("Close", this.width / 2 - 50, top + 340, 100, () -> this.close());
    }

    private void addButton(String label, int x, int y, int width, Runnable action) {
        this.addDrawableChild(ButtonWidget.builder(Text.literal(label), button -> action.run())
                .dimensions(x, y, width, 20)
                .build());
    }

    private boolean readServer() {
        hostValue = hostField.getText().trim();
        portValue = portField.getText().trim();

        if (hostValue.isBlank()) {
            hostField.setPlaceholder(Text.literal("Enter a server address first"));
            return false;
        }

        try {
            int port = Integer.parseInt(portValue);
            if (port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
            return true;
        } catch (NumberFormatException exception) {
            portField.setText("25565");
            portValue = "25565";
            return false;
        }
    }

    @Override
    public void tick() {
        super.tick();
        HeadlessBotManager.ensureStarted();
        HeadlessBotManager.refresh();
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        this.renderBackground(context, mouseX, mouseY, delta);

        int left = (this.width - PANEL_WIDTH) / 2;
        int top = Math.max(16, (this.height - 390) / 2);

        context.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, top + 10, 0xFFFFFF);
        context.drawTextWithShadow(this.textRenderer, "Server", left + 8, top + 23, 0xCFCFCF);
        context.drawTextWithShadow(this.textRenderer, "Port", left + 382, top + 23, 0xCFCFCF);

        context.drawTextWithShadow(
                this.textRenderer,
                "Engine: " + HeadlessBotManager.engineStatus(),
                left + 8,
                top + 93,
                0xA0E0A0
        );

        String error = HeadlessBotManager.errorMessage();
        if (!error.isBlank()) {
            String shown = error.length() > 82 ? error.substring(0, 79) + "..." : error;
            context.drawTextWithShadow(this.textRenderer, shown, left + 8, top + 105, 0xFFB080);
        }

        context.drawTextWithShadow(this.textRenderer, "ACCOUNT", left + 8, top + 110, 0xFFFFFF);
        context.drawTextWithShadow(this.textRenderer, "STATUS", left + 125, top + 110, 0xFFFFFF);

        int rowY = top + 127;
        for (int i = 0; i < ACCOUNTS.length; i++) {
            String username = ACCOUNTS[i];
            int y = rowY + i * 42;
            context.fill(left + 4, y - 5, left + PANEL_WIDTH - 4, y + 30, (i % 2 == 0) ? 0x55303030 : 0x44303030);
            context.drawTextWithShadow(this.textRenderer, username, left + 8, y + 4, 0xFFFFFF);

            String status = HeadlessBotManager.statusFor(username);
            if (status.length() > 25) {
                status = status.substring(0, 22) + "...";
            }
            context.drawTextWithShadow(this.textRenderer, status, left + 125, y + 4, 0xD0D0D0);
        }

        context.drawCenteredTextWithShadow(
                this.textRenderer,
                "Offline accounts | One Minecraft window | Press O to open this panel",
                this.width / 2,
                this.height - 18,
                0xA0A0A0
        );

        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
