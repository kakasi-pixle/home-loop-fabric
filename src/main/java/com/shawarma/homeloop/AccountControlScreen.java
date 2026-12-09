package com.shawarma.homeloop;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.Set;

public final class AccountControlScreen extends Screen {
    private final Screen parent;
    private final MultiAccountManager manager;
    private final String username;
    private final String serverAddress;

    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;

    private TextFieldWidget compassSlotField;
    private TextFieldWidget emeraldSlotField;
    private TextFieldWidget commandField;

    public AccountControlScreen(Screen parent, MultiAccountManager manager, String username, String serverAddress) {
        super(Text.literal("Account Control"));
        this.parent = parent;
        this.manager = manager;
        this.username = username;
        this.serverAddress = serverAddress;
    }

    @Override
    protected void init() {
        panelWidth = Math.min(540, this.width - 20);
        panelHeight = 322;
        panelX = (this.width - panelWidth) / 2;
        panelY = Math.max(8, (this.height - panelHeight) / 2);

        int left = panelX + 18;
        int right = panelX + panelWidth - 18;
        int half = (panelWidth - 42) / 2;

        compassSlotField = new TextFieldWidget(this.textRenderer,
                left, panelY + 68, half, 22, Text.literal("Compass slot"));
        compassSlotField.setMaxLength(1);
        compassSlotField.setText("1");
        compassSlotField.setPlaceholder(Text.literal("1-9"));
        addDrawableChild(compassSlotField);

        emeraldSlotField = new TextFieldWidget(this.textRenderer,
                left + half + 6, panelY + 68, half, 22, Text.literal("Emerald menu slot"));
        emeraldSlotField.setMaxLength(3);
        emeraldSlotField.setText("39");
        emeraldSlotField.setPlaceholder(Text.literal("-1 auto, 0-127 manual"));
        addDrawableChild(emeraldSlotField);

        addDrawableChild(ButtonWidget.builder(Text.literal("دخول المود: Compass → Emerald"), b -> joinGame())
                .dimensions(left, panelY + 101, panelWidth - 36, 24).build());

        commandField = new TextFieldWidget(this.textRenderer,
                left, panelY + 137, panelWidth - 126, 22, Text.literal("Manual command"));
        commandField.setMaxLength(256);
        commandField.setPlaceholder(Text.literal("اكتب الأمر بدون /، مثال: spawn"));
        addDrawableChild(commandField);

        addDrawableChild(ButtonWidget.builder(Text.literal("إرسال"), b -> sendCommand())
                .dimensions(right - 92, panelY + 137, 92, 22).build());

        int third = (panelWidth - 48) / 3;
        addDrawableChild(ButtonWidget.builder(Text.literal("Home Loop"), b -> {
            HomeLoopClient.toggleHomeLoopForAccount(this.client, manager, username);
        }).dimensions(left, panelY + 171, third, 23).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("إعادة تشغيل"), b -> {
            manager.restartSelected(Set.of(username), serverAddress, manager.maxConnections());
        }).dimensions(left + third + 6, panelY + 171, third, 23).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("فصل الحساب"), b -> {
            manager.stopSelected(Set.of(username));
        }).dimensions(left + (third + 6) * 2, panelY + 171, third, 23).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("تحكم مباشر بنفس النافذة"), b -> {
            SameWindowAccountSwitcher.beginControl(this.client, manager, username, serverAddress);
        }).dimensions(left, panelY + 211, panelWidth - 36, 24).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("رجوع"), b -> this.client.setScreen(parent))
                .dimensions(left, panelY + 244, panelWidth - 36, 22).build());
    }

    private void joinGame() {
        try {
            int compassSlot = Integer.parseInt(compassSlotField.getText().trim());
            int emeraldSlot = Integer.parseInt(emeraldSlotField.getText().trim());
            if (compassSlot < 1 || compassSlot > 9 || emeraldSlot < -1 || emeraldSlot > 127) {
                throw new NumberFormatException("Out of range");
            }
            manager.joinGame(username, compassSlot, emeraldSlot);
        } catch (NumberFormatException exception) {
            if (this.client != null && this.client.player != null) {
                this.client.player.sendMessage(Text.literal("[Account Center] Compass: 1-9, Emerald: -1 for auto-detect or 0-127 for a fixed slot."), false);
            }
        }
    }

    private void sendCommand() {
        manager.sendCommand(username, commandField.getText());
        commandField.setText("");
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, 0x99000000);
        context.fill(panelX, panelY, panelX + panelWidth, panelY + panelHeight, 0xEE151B26);
        context.fill(panelX, panelY, panelX + panelWidth, panelY + 2, 0xFF42A5F5);

        context.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal("ACCOUNT CONTROL  •  " + username),
                this.width / 2, panelY + 17, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal("Nova: " + serverAddress + "   |   " + manager.status(username)),
                this.width / 2, panelY + 39, 0xFFB9C8D8);

        context.drawTextWithShadow(this.textRenderer,
                Text.literal("مكان Compass في الشريط السفلي (1-9)"),
                panelX + 18, panelY + 54, 0xFFE5E7EB);
        context.drawTextWithShadow(this.textRenderer,
                Text.literal("خانة Emerald: -1 تلقائي أو رقم خانة يبدأ من 0"),
                panelX + 18 + (panelWidth - 42) / 2 + 6, panelY + 54, 0xFFE5E7EB);

        String lastMessage = manager.lastMessage(username);
        if (lastMessage.length() > 72) lastMessage = lastMessage.substring(0, 69) + "...";
        context.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal("F9 = رجوع للحساب الأساسي"),
                this.width / 2, panelY + 283, 0xFF8ECDF7);
        context.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal(lastMessage),
                this.width / 2, panelY + 300, 0xFFB9C8D8);

        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
