package com.shawarma.homeloop;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;

public final class HomeLoopClient implements ClientModInitializer {
    private static final String HOME_COMMAND = "home";
    private static final int MAX_LOG_LINES = 40;

    private enum CycleState {
        IDLE,
        WAITING_FOR_MENU,
        WAITING_FOR_BED_CLICK,
        CLOSE_MENU,
        WAITING_TO_RETRY,
        WAITING_BEFORE_HOME
    }

    private static final Deque<String> LOG_LINES = new ArrayDeque<>();

    private static KeyBinding toggleKey;
    private static KeyBinding altToggleKey;
    private static KeyBinding returnMainKey;
    private static KeyBinding settingsKey;
    private static MultiAccountManager accountManager;

    private static boolean enabled;
    private static boolean wasDead;
    private static boolean deathFlow;
    private static int deathFlowAttempts;
    private static long deathNextAttemptAt;

    private static CycleState state = CycleState.IDLE;
    private static long stateDeadline;
    private static long waitingStartedAt;
    private static long bedMissingSince;
    private static boolean retryNoticeShown;
    private static int pendingBedSlot = -1;

    @Override
    public void onInitializeClient() {
        AutoHomeConfig.load(FabricLoader.getInstance().getConfigDir());
        addLog("[Info] Home Loop loaded.");

        KeyBinding.Category category = KeyBinding.Category.create(
                Identifier.of("homeloop", "general")
        );

        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.homeloop.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_EQUAL,
                category
        ));
        altToggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.homeloop.account_manager",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_F8,
                category
        ));
        returnMainKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.homeloop.return_main",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_F9,
                category
        ));
        settingsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.homeloop.settings",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_F7,
                category
        ));

        accountManager = new MultiAccountManager(
                FabricLoader.getInstance().getConfigDir(),
                status -> MinecraftClient.getInstance().execute(() -> {
                    MinecraftClient client = MinecraftClient.getInstance();
                    addLog("[Info] " + status);
                    if (client.player != null) {
                        client.player.sendMessage(Text.literal("[Account Center] " + status), false);
                    }
                })
        );
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> accountManager.shutdown());

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (accountManager != null) {
                accountManager.updatePrimarySessionUsername(client.getSession().getUsername());
            }

            while (toggleKey.wasPressed()) {
                toggleAutomation(client);
            }
            while (altToggleKey.wasPressed()) {
                toggleAltAutomation(client);
            }
            while (returnMainKey.wasPressed()) {
                SameWindowAccountSwitcher.returnToMain(client);
            }
            while (settingsKey.wasPressed()) {
                openSettings(client);
            }

            SameWindowAccountSwitcher.tick(client);
            tickDeathHome(client);

            if (enabled || deathFlow) {
                tickAutomation(client);
            }

            if (AutoHomeConfig.autoHomeEnabled && !enabled && !deathFlow
                    && client.player != null && client.world != null
                    && !SameWindowAccountSwitcher.isControlling()) {
                enabled = true;
                addLog("[Info] Auto Home resumed.");
                sendHome(client, false, false);
            }
        });
    }

    static void stopAutomationForAccountSwitch(MinecraftClient client) {
        enabled = false;
        AutoHomeConfig.autoHomeEnabled = false;
        AutoHomeConfig.save();
        state = CycleState.IDLE;
        deathFlow = false;
        pendingBedSlot = -1;
        bedMissingSince = 0L;
        waitingStartedAt = 0L;
        stateDeadline = 0L;
        retryNoticeShown = false;
    }

    private static void openSettings(MinecraftClient client) {
        client.setScreen(new AutoHomeSettingsScreen(client.currentScreen));
    }

    private static void toggleAltAutomation(MinecraftClient client) {
        if (accountManager == null) {
            message(client, "Account Center is not ready.");
            return;
        }
        if (client.player == null || client.world == null) {
            message(client, "ادخل سيرفر Minecraft أولًا ثم افتح Account Center.");
            return;
        }
        var server = client.getCurrentServerEntry();
        if (server == null || server.address == null || server.address.isBlank()) {
            message(client, "لم أستطع قراءة عنوان السيرفر الحالي.");
            return;
        }
        client.setScreen(new AccountManagerScreen(accountManager, server.address));
    }

    static boolean isHomeLoopEnabledForAccount(MinecraftClient client, MultiAccountManager manager, String username) {
        if (client != null && client.getSession().getUsername().equalsIgnoreCase(username)) {
            return enabled;
        }
        return manager.isHomeLoopEnabled(username);
    }

    static void toggleHomeLoopForAccount(MinecraftClient client, MultiAccountManager manager, String username) {
        if (client != null && client.getSession().getUsername().equalsIgnoreCase(username)) {
            if (client.player == null || client.world == null) {
                message(client, "الحساب الأساسي غير متصل حاليًا.");
                return;
            }
            manager.stopSelected(Set.of(username));
            toggleAutomation(client);
            return;
        }
        manager.toggleHomeLoop(username);
    }

    static void setAutoHomeEnabled(MinecraftClient client, boolean value) {
        AutoHomeConfig.autoHomeEnabled = value;
        AutoHomeConfig.save();
        addLog("[Info] Auto Home " + (value ? "enabled." : "disabled."));

        if (value) {
            if (client != null && client.player != null && client.world != null) {
                enabled = true;
                retryNoticeShown = false;
                sendHome(client, false, false);
            }
        } else {
            enabled = false;
            state = CycleState.IDLE;
            pendingBedSlot = -1;
        }
    }

    static void sendPlayerCommand(MinecraftClient client, String command) {
        if (client == null || client.player == null || client.player.networkHandler == null) {
            addLog("[Warn] Command not sent: player is not connected.");
            message(client, "لازم تكون داخل السيرفر لإرسال الأمر.");
            return;
        }
        try {
            client.player.networkHandler.sendChatCommand(command);
            addLog("[Info] Sent /" + command);
            message(client, "Sent /" + command);
        } catch (RuntimeException exception) {
            addLog("[Error] /" + command + " · " + exception.getMessage());
            message(client, "فشل إرسال الأمر: " + exception.getMessage());
        }
    }

    public static synchronized void addLog(String line) {
        LOG_LINES.addLast(line);
        while (LOG_LINES.size() > MAX_LOG_LINES) {
            LOG_LINES.removeFirst();
        }
    }

    public static synchronized List<String> recentLogs(int maximum) {
        int skip = Math.max(0, LOG_LINES.size() - Math.max(0, maximum));
        List<String> result = new ArrayList<>();
        int index = 0;
        for (String line : LOG_LINES) {
            if (index++ >= skip) result.add(line);
        }
        return result;
    }

    public static long homePressCount() {
        return AutoHomeConfig.homePressCount;
    }

    private static void toggleAutomation(MinecraftClient client) {
        if (client.player == null || client.world == null) {
            return;
        }

        enabled = !enabled;
        AutoHomeConfig.autoHomeEnabled = enabled;
        AutoHomeConfig.save();

        if (!enabled) {
            state = CycleState.IDLE;
            deathFlow = false;
            pendingBedSlot = -1;
            bedMissingSince = 0L;
            message(client, "Auto Home stopped.");
            addLog("[Info] Auto Home disabled.");
            return;
        }

        retryNoticeShown = false;
        bedMissingSince = 0L;
        addLog("[Info] Auto Home enabled.");
        sendHome(client, true, false);
    }

    private static void sendHome(MinecraftClient client, boolean announce, boolean fromDeath) {
        if (client.player == null || client.player.networkHandler == null) {
            if (!fromDeath) {
                enabled = false;
                AutoHomeConfig.autoHomeEnabled = false;
                AutoHomeConfig.save();
            }
            state = CycleState.IDLE;
            deathFlow = false;
            addLog("[Warn] Could not send /home: connection is not ready.");
            message(client, "Could not send /home: player connection is not ready.");
            return;
        }

        try {
            client.player.networkHandler.sendChatCommand(HOME_COMMAND);
            AutoHomeConfig.homePressCount++;
            AutoHomeConfig.save();
            addLog("[Stat] /home sent · total " + AutoHomeConfig.homePressCount);
            state = CycleState.WAITING_FOR_MENU;
            waitingStartedAt = System.currentTimeMillis();
            bedMissingSince = 0L;
            pendingBedSlot = -1;

            if (fromDeath) deathFlow = true;
            if (announce) {
                retryNoticeShown = false;
                message(client, "Sent /home. Waiting for a bed...");
            }
        } catch (RuntimeException exception) {
            addLog("[Error] /home · " + exception.getMessage());
            message(client, "Could not send /home: " + exception.getMessage());
            if (!fromDeath) enabled = false;
        }
    }

    private static void tickDeathHome(MinecraftClient client) {
        if (client.player == null || client.world == null || client.player.networkHandler == null) {
            wasDead = false;
            return;
        }

        boolean dead = client.player.isDead() || client.player.getHealth() <= 0.0F;
        long now = System.currentTimeMillis();

        if (!dead) {
            if (wasDead) {
                wasDead = false;
                deathFlowAttempts = 0;
                if (deathFlow && !(client.currentScreen instanceof HandledScreen<?>)) {
                    deathFlow = false;
                    if (!enabled) state = CycleState.IDLE;
                    addLog("[Info] Death Home ended after respawn.");
                }
            }
            return;
        }

        if (!wasDead) {
            wasDead = true;
            deathFlowAttempts = 0;
            deathNextAttemptAt = now + AutoHomeConfig.deathDelayMs();
            addLog("[Info] Death detected. Home scheduled in "
                    + String.format(java.util.Locale.US, "%.1f", AutoHomeConfig.deathDelaySeconds) + " sec.");
        }

        if (AutoHomeConfig.homeOnDeathEnabled && deathFlowAttempts == 0 && now >= deathNextAttemptAt) {
            deathFlowAttempts = 1;
            deathFlow = true;
            sendHome(client, false, true);
        }
    }

    private static void retryHome(MinecraftClient client) {
        if (client.currentScreen instanceof HandledScreen<?>) {
            client.player.closeHandledScreen();
        }

        if (deathFlow) {
            if (deathFlowAttempts < 2 && wasDead) {
                state = CycleState.WAITING_TO_RETRY;
                stateDeadline = System.currentTimeMillis() + AutoHomeConfig.retryMs();
                addLog("[Warn] Death Home failed. Retry in " + AutoHomeConfig.retrySeconds + " sec.");
                return;
            }
            deathFlow = false;
            if (!enabled) state = CycleState.IDLE;
            addLog("[Warn] Death Home stopped after retry.");
            return;
        }

        if (!retryNoticeShown) {
            retryNoticeShown = true;
            message(client, "No bed found. Retrying /home after " + AutoHomeConfig.retrySeconds + " seconds...");
            addLog("[Warn] No bed found. Retry scheduled.");
        }
        state = CycleState.WAITING_TO_RETRY;
        stateDeadline = System.currentTimeMillis() + AutoHomeConfig.retryMs();
    }

    private static void tickAutomation(MinecraftClient client) {
        if (client.player == null || client.world == null) {
            enabled = false;
            state = CycleState.IDLE;
            return;
        }
        if (client.interactionManager == null && state == CycleState.WAITING_FOR_BED_CLICK) {
            return;
        }

        long now = System.currentTimeMillis();
        switch (state) {
            case WAITING_FOR_MENU -> waitForMenuAndClickBed(client, now);
            case WAITING_FOR_BED_CLICK -> clickPendingBed(client, now);
            case CLOSE_MENU -> closeMenu(client, now);
            case WAITING_TO_RETRY -> {
                if (now >= stateDeadline) {
                    if (deathFlow) {
                        if (wasDead && deathFlowAttempts < 2) {
                            deathFlowAttempts++;
                            sendHome(client, false, true);
                        } else {
                            deathFlow = false;
                            if (!enabled) state = CycleState.IDLE;
                        }
                    } else {
                        sendHome(client, false, false);
                    }
                }
            }
            case WAITING_BEFORE_HOME -> {
                if (now >= stateDeadline) {
                    sendHome(client, true, false);
                }
            }
            case IDLE -> {
                // Nothing to do while automation is stopped.
            }
        }
    }

    private static void waitForMenuAndClickBed(MinecraftClient client, long now) {
        if (now - waitingStartedAt < AutoHomeConfig.waitMs()) {
            return;
        }

        if (!(client.currentScreen instanceof HandledScreen<?>)) {
            if (now - waitingStartedAt >= AutoHomeConfig.waitMs() + AutoHomeConfig.retryMs()) {
                retryHome(client);
            }
            return;
        }

        Slot bedSlot = findBedSlot(client.player.currentScreenHandler.slots, true);
        if (bedSlot == null) {
            bedSlot = findBedSlot(client.player.currentScreenHandler.slots, false);
        }

        if (bedSlot == null) {
            if (bedMissingSince == 0L) {
                bedMissingSince = now;
            } else if (now - bedMissingSince >= AutoHomeConfig.retryMs()) {
                retryHome(client);
            }
            return;
        }

        bedMissingSince = 0L;
        retryNoticeShown = false;
        pendingBedSlot = bedSlot.id;
        state = CycleState.WAITING_FOR_BED_CLICK;
        stateDeadline = now + AutoHomeConfig.bedClickMs();
        addLog("[Info] Bed found in slot " + pendingBedSlot + "; click scheduled.");
        if (AutoHomeConfig.bedClickMs() == 0L) {
            clickPendingBed(client, now);
        }
    }

    private static void clickPendingBed(MinecraftClient client, long now) {
        if (now < stateDeadline) return;
        if (client.interactionManager == null) return;
        if (!(client.currentScreen instanceof HandledScreen<?>)) {
            retryHome(client);
            return;
        }

        Slot selected = null;
        for (Slot slot : client.player.currentScreenHandler.slots) {
            if (slot.id == pendingBedSlot && isBed(slot.getStack())) {
                selected = slot;
                break;
            }
        }
        if (selected == null) {
            retryHome(client);
            return;
        }

        client.interactionManager.clickSlot(
                client.player.currentScreenHandler.syncId,
                selected.id,
                0,
                SlotActionType.PICKUP,
                client.player
        );

        addLog("[Stat] Bed clicked · slot " + selected.id);
        state = CycleState.CLOSE_MENU;
        stateDeadline = now + AutoHomeConfig.closeMs();
    }

    private static void closeMenu(MinecraftClient client, long now) {
        if (now < stateDeadline) return;

        if (client.currentScreen instanceof HandledScreen<?>) {
            client.player.closeHandledScreen();
        }

        if (deathFlow) {
            deathFlow = false;
            if (!enabled) state = CycleState.IDLE;
            addLog("[Info] Death Home selection completed.");
            return;
        }

        state = CycleState.WAITING_BEFORE_HOME;
        stateDeadline = now + AutoHomeConfig.cooldownMs();
        addLog("[Info] Menu closed. Next /home in " + AutoHomeConfig.cooldownSeconds + " sec.");
    }

    private static Slot findBedSlot(java.util.List<Slot> slots, boolean redOnly) {
        for (Slot slot : slots) {
            if (slot.inventory instanceof PlayerInventory) continue;
            if (!isBed(slot.getStack())) continue;

            Identifier id = Registries.ITEM.getId(slot.getStack().getItem());
            if (!redOnly || id.equals(Identifier.of("minecraft", "red_bed"))) return slot;
        }
        return null;
    }

    private static boolean isBed(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        Identifier id = Registries.ITEM.getId(stack.getItem());
        return id.getPath().endsWith("_bed");
    }

    private static void message(MinecraftClient client, String text) {
        if (client != null && client.player != null) {
            client.player.sendMessage(Text.literal("[Home Loop] " + text), false);
        }
        addLog("[Info] " + text);
    }
}
