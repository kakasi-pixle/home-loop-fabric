package com.shawarma.homeloop;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;

public final class AccountManagerScreen extends Screen {
    private final MultiAccountManager manager;
    private final String serverAddress;
    private final Set<String> selected = new LinkedHashSet<>();
    private final Map<String, ButtonWidget> accountButtons = new HashMap<>();
    private List<String> renderedAccounts = List.of();

    private String focusedAccount = MultiAccountManager.ACCOUNTS.getFirst();
    private int panelX;
    private int panelY;
    private int panelWidth;
    private int panelHeight;
    private double scale;
    private TextFieldWidget commandField;
    private ButtonWidget homeButton;

    public AccountManagerScreen(MultiAccountManager manager, String serverAddress) {
        super(Text.literal("Homes Client · Account Center"));
        this.manager = manager;
        this.serverAddress = serverAddress;
    }

    @Override
    protected void init() {
        renderedAccounts = List.copyOf(MultiAccountManager.ACCOUNTS);
        scale = Math.min(1.0, Math.min((width - 16.0) / 740.0, (height - 16.0) / 420.0));
        scale = Math.max(0.55, scale);
        panelWidth = scaled(740);
        panelHeight = scaled(420);
        panelX = Math.max(8, (width - panelWidth) / 2);
        panelY = Math.max(8, (height - panelHeight) / 2);

        int left = panelX + scaled(14);
        int gridTop = panelY + scaled(52);
        int gap = scaled(6);
        int columnWidth = (panelWidth - scaled(40) - gap * 2) / 3;
        int rowHeight = scaled(23);

        accountButtons.clear();
        for (int i = 0; i < MultiAccountManager.ACCOUNTS.size(); i++) {
            String username = MultiAccountManager.ACCOUNTS.get(i);
            int column = i % 3;
            int row = i / 3;
            int x = left + column * (columnWidth + gap);
            int y = gridTop + row * rowHeight;
            ButtonWidget button = ButtonWidget.builder(accountLabel(username), b -> {
                focusedAccount = username;
                if (!selected.add(username)) selected.remove(username);
                refreshAccountButtons();
                refreshHomeButton();
            }).dimensions(x, y, columnWidth, scaled(20)).build();
            accountButtons.put(username, button);
            addDrawableChild(button);
        }

        int selectY = panelY + scaled(174);
        int selectGap = scaled(6);
        int selectWidth = (panelWidth - scaled(28) - selectGap * 3) / 4;
        addDrawableChild(ButtonWidget.builder(Text.literal("تحديد الكل"), b -> selectAll())
                .dimensions(left, selectY, selectWidth, scaled(21)).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("تحديد النصف"), b -> selectHalf())
                .dimensions(left + selectWidth + selectGap, selectY, selectWidth, scaled(21)).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("عشوائي"), b -> selectRandom())
                .dimensions(left + (selectWidth + selectGap) * 2, selectY, selectWidth, scaled(21)).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("إلغاء التحديد"), b -> {
            selected.clear();
            refreshAccountButtons();
        }).dimensions(left + (selectWidth + selectGap) * 3, selectY, selectWidth, scaled(21)).build());

        int actionsY = panelY + scaled(202);
        int actionGap = scaled(6);
        int actionWidth = (panelWidth - scaled(28) - actionGap * 2) / 3;
        addDrawableChild(ButtonWidget.builder(Text.literal("تشغيل تدوير 6 حسابات"), b -> {
            manager.startRotation(serverAddress);
        }).dimensions(left, actionsY, actionWidth, scaled(23)).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("فصل المحدد"), b -> {
            manager.stopSelected(Set.copyOf(selected));
        }).dimensions(left + actionWidth + actionGap, actionsY, actionWidth, scaled(23)).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("فصل الكل"), b -> manager.stopAll())
                .dimensions(left + (actionWidth + actionGap) * 2, actionsY, actionWidth, scaled(23)).build());

        int commandY = panelY + scaled(233);
        commandField = new TextFieldWidget(textRenderer, left, commandY,
                panelWidth - scaled(130), scaled(23), Text.literal("Command"));
        commandField.setMaxLength(256);
        commandField.setPlaceholder(Text.literal("اكتب أمرًا للحساب المحدد، مثل: home"));
        addDrawableChild(commandField);
        addDrawableChild(ButtonWidget.builder(Text.literal("إرسال الأمر"), b -> sendCommand())
                .dimensions(panelX + panelWidth - scaled(108), commandY, scaled(94), scaled(23)).build());

        homeButton = ButtonWidget.builder(homeLabel(), b -> {
            HomeLoopClient.toggleHomeLoopForAccount(client, manager, focusedAccount);
            refreshHomeButton();
        }).dimensions(left, panelY + scaled(264), panelWidth - scaled(28), scaled(23)).build();
        addDrawableChild(homeButton);

        addDrawableChild(ButtonWidget.builder(Text.literal("إعدادات Homes Client"), b ->
                client.setScreen(new AutoHomeSettingsScreen(this)))
                .dimensions(left, panelY + scaled(376), (panelWidth - scaled(40)) / 2, scaled(23)).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("إغلاق"), b -> close())
                .dimensions(panelX + panelWidth - scaled(14) - (panelWidth - scaled(40)) / 2,
                        panelY + scaled(376), (panelWidth - scaled(40)) / 2, scaled(23)).build());

        refreshAccountButtons();
        refreshHomeButton();
    }

    private void selectAll() {
        selected.clear();
        selected.addAll(MultiAccountManager.ACCOUNTS);
        refreshAccountButtons();
    }

    private void selectHalf() {
        ArrayList<String> pool = new ArrayList<>(MultiAccountManager.ACCOUNTS);
        Collections.shuffle(pool);
        selected.clear();
        selected.addAll(pool.subList(0, (pool.size() + 1) / 2));
        focusedAccount = pool.getFirst();
        refreshAccountButtons();
        refreshHomeButton();
    }

    private void selectRandom() {
        ArrayList<String> pool = new ArrayList<>(MultiAccountManager.ACCOUNTS);
        Collections.shuffle(pool);
        selected.clear();
        int count = Math.max(1, (int) Math.ceil(pool.size() * 0.35));
        selected.addAll(pool.subList(0, count));
        focusedAccount = pool.getFirst();
        refreshAccountButtons();
        refreshHomeButton();
    }

    private Text accountLabel(String username) {
        String mark = selected.contains(username) ? "✓ " : "  ";
        String focus = username.equals(focusedAccount) ? "▶ " : "";
        return Text.literal(focus + mark + username + "  [" + manager.shortStatus(username) + "]");
    }

    private Text homeLabel() {
        boolean enabled = HomeLoopClient.isHomeLoopEnabledForAccount(client, manager, focusedAccount);
        return Text.literal((enabled ? "إيقاف" : "تشغيل") + " Home Loop للحساب المحدد: " + focusedAccount
                + " · السرير مفعّل");
    }

    private void refreshHomeButton() {
        if (homeButton != null) homeButton.setMessage(homeLabel());
    }

    private void refreshAccountButtons() {
        for (Map.Entry<String, ButtonWidget> entry : accountButtons.entrySet()) {
            entry.getValue().setMessage(accountLabel(entry.getKey()));
        }
    }

    private void sendCommand() {
        if (commandField == null || commandField.getText().isBlank()) return;
        manager.sendCommand(focusedAccount, commandField.getText());
        commandField.setText("");
    }

    private int scaled(int value) {
        return Math.max(12, (int) Math.round(value * scale));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        List<String> latestAccounts = MultiAccountManager.ACCOUNTS;
        if (!latestAccounts.equals(renderedAccounts)) {
            AccountManagerScreen refreshed = new AccountManagerScreen(manager, serverAddress);
            if (latestAccounts.contains(focusedAccount)) refreshed.focusedAccount = focusedAccount;
            refreshed.selected.addAll(selected);
            client.setScreen(refreshed);
            return;
        }
        context.fill(0, 0, width, height, 0xB8070B12);
        context.fill(panelX, panelY, panelX + panelWidth, panelY + panelHeight, 0xF019222D);
        context.fill(panelX, panelY, panelX + panelWidth, panelY + scaled(3), 0xFF45C6B0);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("HOMES CLIENT  ·  ACCOUNT CENTER"),
                width / 2, panelY + scaled(13), 0xFFF4F7FA);
        context.drawCenteredTextWithShadow(textRenderer,
                Text.literal("Server: " + serverAddress + "  |  Online: " + manager.activeCount()
                        + "  |  Active limit: 6  |  Random account rotation"),
                width / 2, panelY + scaled(32), 0xFF9DB4C5);

        refreshAccountButtons();
        refreshHomeButton();
        super.render(context, mouseX, mouseY, delta);

        String last = manager.lastMessage(focusedAccount);
        if (last.length() > 95) last = last.substring(0, 92) + "...";
        context.drawCenteredTextWithShadow(textRenderer,
                Text.literal(focusedAccount + "  ·  " + manager.status(focusedAccount)),
                width / 2, panelY + scaled(304), 0xFFE7EDF3);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal(last),
                width / 2, panelY + scaled(324), 0xFFB2C1CE);
        context.drawCenteredTextWithShadow(textRenderer,
                Text.literal("After /tpa: 15s online · 2s replacement cooldown · fresh names every 15 accounts"),
                width / 2, panelY + scaled(350), 0xFF8397A8);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
