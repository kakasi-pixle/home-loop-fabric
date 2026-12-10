package com.shawarma.homeloop;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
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

public final class HomeLoopClient implements ClientModInitializer {
    private static final String HOME_COMMAND = "home";
    private static final int MAX_LOG_LINES = 40;

    private enum CycleState {
        IDLE, WAITING_FOR_MENU, WAITING_FOR_BED_CLICK, CLOSE_MENU, WAITING_TO_RETRY, WAITING_BEFORE_HOME
    }

    private static final Deque<String> LOG_LINES = new ArrayDeque<>();
    private static KeyBinding toggleKey;
    private static KeyBinding settingsKey;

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

        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of("homeloop", "general"));
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.homeloop.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_EQUAL, category));
        settingsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.homeloop.settings", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F7, category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleKey.wasPressed()) toggleAutomation(client);
            while (settingsKey.wasPressed()) openSettings(client);

            tickDeathHome(client);
            if (enabled || deathFlow) tickAutomation(client);

            if (AutoHomeConfig.autoHomeEnabled && !enabled && !deathFlow
                    && client.player != null && client.world != null) {
                enabled = true;
                addLog("[Info] Auto Home resumed.");
                sendHome(client, false, false);
            }
        });
    }

    private static void openSettings(MinecraftClient client) {
        client.setScreen(new AutoHomeSettingsScreen(client.currentScreen));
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
            pendingBedSlot = -1;
            if (!deathFlow) state = CycleState.IDLE;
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
        while (LOG_LINES.size() > MAX_LOG_LINES) LOG_LINES.removeFirst();
    }

    public static synchronized List<String> recentLogs(int maximum) {
        int skip = Math.max(0, LOG_LINES.size() - Math.max(0, maximum));
        List<String> result = new ArrayList<>();
        int index = 0;
        for (String line : LOG_LINES) if (index++ >= skip) result.add(line);
        return result;
    }

    public static long homePressCount() {
        return AutoHomeConfig.homePressCount;
    }

    private static void toggleAutomation(MinecraftClient client) {
        if (client.player == null || client.world == null) return;
        enabled = !enabled;
        AutoHomeConfig.autoHomeEnabled = enabled;
        AutoHomeConfig.save();

        if (!enabled) {
            pendingBedSlot = -1;
            bedMissingSince = 0L;
            if (!deathFlow) state = CycleState.IDLE;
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
            } else {
                deathFlow = false;
            }
            state = CycleState.IDLE;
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
            if (!fromDeath) {
                enabled = false;
                AutoHomeConfig.autoHomeEnabled = false;
                AutoHomeConfig.save();
            } else {
                deathFlow = false;
            }
        }
    }

    private static void tickDeathHome(MinecraftClient client) {
        if (client.player == null || client.world == null || client.player.networkHandler == null) return;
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
        if (client.currentScreen instanceof HandledScreen<?> && client.player != null) {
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
            if (!deathFlow) state = CycleState.IDLE;
            return;
        }
        if (client.interactionManager == null && state == CycleState.WAITING_FOR_BED_CLICK) return;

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
                    } else if (enabled) sendHome(client, false, false);
                    else state = CycleState.IDLE;
                }
            }
            case WAITING_BEFORE_HOME -> {
                if (now >= stateDeadline && enabled) sendHome(client, true, false);
            }
            case IDLE -> { }
        }
    }

    private static void waitForMenuAndClickBed(MinecraftClient client, long now) {
        if (now - waitingStartedAt < AutoHomeConfig.waitMs()) return;
        if (!(client.currentScreen instanceof HandledScreen<?>)) {
            retryHome(client);
            return;
        }

        Slot bedSlot = findBedSlot(client.player.currentScreenHandler.slots, true);
        if (bedSlot == null) bedSlot = findBedSlot(client.player.currentScreenHandler.slots, false);
        if (bedSlot == null) {
            if (bedMissingSince == 0L) bedMissingSince = now;
            else if (now - bedMissingSince >= AutoHomeConfig.waitMs()) retryHome(client);
            return;
        }

        bedMissingSince = 0L;
        retryNoticeShown = false;
        pendingBedSlot = bedSlot.id;
        state = CycleState.WAITING_FOR_BED_CLICK;
        stateDeadline = now + AutoHomeConfig.bedClickMs();
        addLog("[Info] Bed found in slot " + pendingBedSlot + "; click scheduled.");
        if (AutoHomeConfig.bedClickMs() == 0L) clickPendingBed(client, now);
    }

    private static void clickPendingBed(MinecraftClient client, long now) {
        if (now < stateDeadline || client.interactionManager == null) return;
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

        client.interactionManager.clickSlot(client.player.currentScreenHandler.syncId,
                selected.id, 0, SlotActionType.PICKUP, client.player);
        addLog("[Stat] Bed clicked · slot " + selected.id);
        state = CycleState.CLOSE_MENU;
        stateDeadline = now + AutoHomeConfig.closeMs();
    }

    private static void closeMenu(MinecraftClient client, long now) {
        if (now < stateDeadline) return;
        if (client.currentScreen instanceof HandledScreen<?> && client.player != null) {
            client.player.closeHandledScreen();
        }
        if (deathFlow) {
            deathFlow = false;
            if (!enabled) state = CycleState.IDLE;
            addLog("[Info] Death Home selection completed.");
            return;
        }
        if (enabled) {
            state = CycleState.WAITING_BEFORE_HOME;
            stateDeadline = now + AutoHomeConfig.cooldownMs();
            addLog("[Info] Menu closed. Next /home in " + AutoHomeConfig.cooldownSeconds + " sec.");
        } else {
            state = CycleState.IDLE;
        }
    }

    private static Slot findBedSlot(List<Slot> slots, boolean redOnly) {
        for (Slot slot : slots) {
            if (slot.inventory instanceof PlayerInventory || !isBed(slot.getStack())) continue;
            Identifier id = Registries.ITEM.getId(slot.getStack().getItem());
            if (!redOnly || id.equals(Identifier.of("minecraft", "red_bed"))) return slot;
        }
        return null;
    }

    private static boolean isBed(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        return Registries.ITEM.getId(stack.getItem()).getPath().endsWith("_bed");
    }

    private static void message(MinecraftClient client, String text) {
        if (client != null && client.player != null) client.player.sendMessage(Text.literal("[Home Loop] " + text), false);
        addLog("[Info] " + text);
    }
}
