package com.shawarma.homeloop;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.HashMap;

public final class AccountManagerScreen extends Screen {
    private final MultiAccountManager manager;
    private final String serverAddress;
    private final Set<String> selected = new LinkedHashSet<>();
    private final Map<String, ButtonWidget> accountButtons = new HashMap<>();

    private String focusedAccount = MultiAccountManager.ACCOUNTS.getFirst();
    private int maxActive = 10;
    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    private TextFieldWidget commandField;
    private ButtonWidget maxLabelButton;
    private ButtonWidget homeLoopButton;

    public AccountManagerScreen(MultiAccountManager manager, String serverAddress) {
        super(Text.literal("Home Loop Account Center"));
        this.manager = manager;
        this.serverAddress = serverAddress;
    }

    @Override
    protected void init() {
        panelWidth = Math.min(700, this.width - 24);
        panelHeight = 372;
        panelX = (this.width - panelWidth) / 2;
        panelY = Math.max(8, (this.height - panelHeight) / 2);

        int gridX = panelX + 12;
        int gridY = panelY + 48;
        int gap = 5;
        int columnWidth = (panelWidth - 24 - gap * 2) / 3;

        accountButtons.clear();
        for (int i = 0; i < MultiAccountManager.ACCOUNTS.size(); i++) {
            String username = MultiAccountManager.ACCOUNTS.get(i);
            int column = i % 3;
            int row = i / 3;
            int x = gridX + column * (columnWidth + gap);
            int y = gridY + row * 22;
            ButtonWidget button = ButtonWidget.builder(accountLabel(username), pressed -> {
                focusedAccount = username;
                if (!selected.add(username)) {
                    selected.remove(username);
                }
                updateAccountButtons();
                updateHomeLoopButton();
            }).dimensions(x, y, columnWidth, 20).build();
            accountButtons.put(username, button);
            addDrawableChild(button);
        }

        int center = panelX + panelWidth / 2;
        addDrawableChild(ButtonWidget.builder(Text.literal("−"), b -> {
            maxActive = Math.max(1, maxActive - 1);
            updateLimitButton();
        }).dimensions(center - 105, panelY + 163, 28, 20).build());

        maxLabelButton = ButtonWidget.builder(limitLabel(), b -> {}).dimensions(center - 72, panelY + 163, 144, 20).build();
        maxLabelButton.active = false;
        addDrawableChild(maxLabelButton);

        addDrawableChild(ButtonWidget.builder(Text.literal("+"), b -> {
            maxActive = Math.min(10, maxActive + 1);
            updateLimitButton();
        }).dimensions(center + 77, panelY + 163, 28, 20).build());

        int actionY = panelY + 190;
        int actionGap = 6;
        int actionWidth = (panelWidth - 24 - actionGap * 2) / 3;
        addDrawableChild(ButtonWidget.builder(Text.literal("تشغيل المحدد"), b -> {
            manager.startSelected(Set.copyOf(selected), serverAddress, maxActive);
        }).dimensions(panelX + 12, actionY, actionWidth, 22).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("إيقاف المحدد"), b -> {
            manager.stopSelected(Set.copyOf(selected));
        }).dimensions(panelX + 12 + actionWidth + actionGap, actionY, actionWidth, 22).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("إعادة تشغيل المحدد"), b -> {
            manager.restartSelected(Set.copyOf(selected), serverAddress, maxActive);
        }).dimensions(panelX + 12 + (actionWidth + actionGap) * 2, actionY, actionWidth, 22).build());

        int commandY = panelY + 222;
        commandField = new TextFieldWidget(this.textRenderer, panelX + 12, commandY, panelWidth - 126, 22, Text.literal("Command"));
        commandField.setMaxLength(256);
        commandField.setPlaceholder(Text.literal("اكتب أمرًا للحساب المحدد، مثال: home"));
        addDrawableChild(commandField);

        addDrawableChild(ButtonWidget.builder(Text.literal("إرسال"), b -> sendCommand())
                .dimensions(panelX + panelWidth - 106, commandY, 94, 22).build());

        int splitWidth = (panelWidth - 30) / 2;
        homeLoopButton = ButtonWidget.builder(homeLoopLabel(), b -> {
            HomeLoopClient.toggleHomeLoopForAccount(this.client, manager, focusedAccount);
            updateHomeLoopButton();
        }).dimensions(panelX + 12, panelY + 254, splitWidth, 22).build();
        addDrawableChild(homeLoopButton);

        addDrawableChild(ButtonWidget.builder(Text.literal("فتح تحكم الحساب"), b -> {
            this.client.setScreen(new AccountControlScreen(this, manager, focusedAccount, serverAddress));
        }).dimensions(panelX + 18 + splitWidth, panelY + 254, splitWidth, 22).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("إلغاء التحديد"), b -> {
            selected.clear();
            updateAccountButtons();
        }).dimensions(panelX + 12, panelY + 283, 130, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("إيقاف الكل"), b -> {
            manager.stopAll();
        }).dimensions(panelX + 148, panelY + 283, 110, 20).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("AUTO HOME SETTINGS"), b -> {
            this.client.setScreen(new AutoHomeSettingsScreen(this));
        }).dimensions(panelX + 12, panelY + 311, panelWidth - 24, 22).build());

        addDrawableChild(ButtonWidget.builder(Text.literal("إغلاق"), b -> close())
                .dimensions(panelX + panelWidth - 106, panelY + 283, 94, 20).build());

        updateLimitButton();
        updateAccountButtons();
        updateHomeLoopButton();
    }

    private Text accountLabel(String username) {
        String prefix = selected.contains(username) ? "✓ " : "  ";
        String focus = username.equals(focusedAccount) ? "▶ " : "";
        return Text.literal(focus + prefix + username + "  [" + manager.shortStatus(username) + "]");
    }

    private Text limitLabel() {
        return Text.literal("حد الحسابات: " + maxActive + " / 10");
    }

    private Text homeLoopLabel() {
        return Text.literal((HomeLoopClient.isHomeLoopEnabledForAccount(this.client, manager, focusedAccount) ? "إيقاف" : "تشغيل")
                + " Home Loop · " + focusedAccount);
    }

    private void updateLimitButton() {
        if (maxLabelButton != null) {
            maxLabelButton.setMessage(limitLabel());
        }
    }

    private void updateAccountButtons() {
        for (Map.Entry<String, ButtonWidget> entry : accountButtons.entrySet()) {
            entry.getValue().setMessage(accountLabel(entry.getKey()));
        }
    }

    private void updateHomeLoopButton() {
        if (homeLoopButton != null) {
            homeLoopButton.setMessage(homeLoopLabel());
        }
    }

    private void sendCommand() {
        manager.sendCommand(focusedAccount, commandField.getText());
        commandField.setText("");
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, 0x99000000);
        context.fill(panelX, panelY, panelX + panelWidth, panelY + panelHeight, 0xEE151B26);
        context.fill(panelX, panelY, panelX + panelWidth, panelY + 2, 0xFF42A5F5);

        context.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal("HOME LOOP  •  ACCOUNT CENTER"),
                this.width / 2, panelY + 10, 0xFFFFFFFF);
        context.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal("Nova: " + serverAddress + "    |    متصل: " + manager.activeCount() + "/" + maxActive
                        + "    |    المحدد: " + selected.size()),
                this.width / 2, panelY + 29, 0xFFB9C8D8);

        updateAccountButtons();
        updateHomeLoopButton();
        super.render(context, mouseX, mouseY, delta);

        String lastMessage = manager.lastMessage(focusedAccount);
        if (lastMessage.length() > 82) {
            lastMessage = lastMessage.substring(0, 79) + "...";
        }
        context.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal(focusedAccount + " · " + manager.status(focusedAccount)),
                this.width / 2, panelY + 342, 0xFFE5E7EB);
        context.drawCenteredTextWithShadow(this.textRenderer,
                Text.literal(lastMessage),
                this.width / 2, panelY + 356, 0xFF9CA3AF);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
