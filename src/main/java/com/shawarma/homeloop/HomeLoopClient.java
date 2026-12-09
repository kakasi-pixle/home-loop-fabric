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

public final class HomeLoopClient implements ClientModInitializer {
    private static final long MENU_CLOSE_DELAY_MS = 500L;
    private static final long HOME_REPEAT_DELAY_MS = 8_000L;
    private static final long BED_RETRY_DELAY_MS = 3_000L;
    private static final String HOME_COMMAND = "home";

    private enum CycleState {
        IDLE,
        WAITING_FOR_MENU,
        CLOSE_MENU,
        WAITING_BEFORE_HOME
    }

    private static KeyBinding toggleKey;
    private static KeyBinding altToggleKey;
    private static KeyBinding returnMainKey;
    private static MultiAccountManager accountManager;
    private static boolean enabled;
    private static CycleState state = CycleState.IDLE;
    private static long stateDeadline;
    private static long waitingStartedAt;
    private static long bedMissingSince;
    private static boolean retryNoticeShown;

    @Override
    public void onInitializeClient() {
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

        accountManager = new MultiAccountManager(
                FabricLoader.getInstance().getConfigDir(),
                status -> MinecraftClient.getInstance().execute(() -> {
                    MinecraftClient client = MinecraftClient.getInstance();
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

            SameWindowAccountSwitcher.tick(client);

            if (enabled) {
                tickAutomation(client);
            }
        });
    }

    static void stopAutomationForAccountSwitch(MinecraftClient client) {
        enabled = false;
        state = CycleState.IDLE;
        bedMissingSince = 0L;
        waitingStartedAt = 0L;
        stateDeadline = 0L;
        retryNoticeShown = false;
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
            manager.stopSelected(java.util.Set.of(username));
            toggleAutomation(client);
            return;
        }
        manager.toggleHomeLoop(username);
    }

    private static void toggleAutomation(MinecraftClient client) {
        if (client.player == null || client.world == null) {
            return;
        }

        enabled = !enabled;

        if (!enabled) {
            state = CycleState.IDLE;
            bedMissingSince = 0L;
            message(client, "Automation stopped.");
            return;
        }

        retryNoticeShown = false;
        bedMissingSince = 0L;
        sendHome(client, true);
    }

    private static void sendHome(MinecraftClient client, boolean announce) {
        if (client.player == null || client.player.networkHandler == null) {
            enabled = false;
            state = CycleState.IDLE;
            message(client, "Could not send /home: player connection is not ready.");
            return;
        }

        client.player.networkHandler.sendChatCommand(HOME_COMMAND);
        state = CycleState.WAITING_FOR_MENU;
        waitingStartedAt = System.currentTimeMillis();
        bedMissingSince = 0L;

        if (announce) {
            retryNoticeShown = false;
            message(client, "Sent /home. Waiting for a bed...");
        }
    }

    private static void retryHome(MinecraftClient client) {
        if (!retryNoticeShown) {
            retryNoticeShown = true;
            message(client, "No bed found. Retrying /home after 3 seconds...");
        }

        if (client.currentScreen instanceof HandledScreen<?>) {
            client.player.closeHandledScreen();
        }

        sendHome(client, false);
    }

    private static void tickAutomation(MinecraftClient client) {
        if (client.player == null || client.world == null || client.interactionManager == null) {
            enabled = false;
            state = CycleState.IDLE;
            return;
        }

        long now = System.currentTimeMillis();

        switch (state) {
            case WAITING_FOR_MENU -> waitForMenuAndClickBed(client, now);
            case CLOSE_MENU -> closeMenu(client, now);
            case WAITING_BEFORE_HOME -> {
                if (now >= stateDeadline) {
                    sendHome(client, true);
                }
            }
            case IDLE -> {
                // Nothing to do while the automation is stopped.
            }
        }
    }

    private static void waitForMenuAndClickBed(MinecraftClient client, long now) {
        if (!(client.currentScreen instanceof HandledScreen<?>)) {
            if (now - waitingStartedAt >= BED_RETRY_DELAY_MS) {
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
            } else if (now - bedMissingSince >= BED_RETRY_DELAY_MS) {
                retryHome(client);
            }
            return;
        }

        bedMissingSince = 0L;
        retryNoticeShown = false;

        client.interactionManager.clickSlot(
                client.player.currentScreenHandler.syncId,
                bedSlot.id,
                0,
                SlotActionType.PICKUP,
                client.player
        );

        state = CycleState.CLOSE_MENU;
        stateDeadline = now + MENU_CLOSE_DELAY_MS;
        message(client, "Bed clicked. Closing the menu in 0.5 seconds...");
    }

    private static void closeMenu(MinecraftClient client, long now) {
        if (now < stateDeadline) {
            return;
        }

        if (client.currentScreen instanceof HandledScreen<?>) {
            client.player.closeHandledScreen();
        }

        state = CycleState.WAITING_BEFORE_HOME;
        stateDeadline = now + HOME_REPEAT_DELAY_MS;
        message(client, "Menu closed. Sending /home again in 8 seconds.");
    }

    private static Slot findBedSlot(java.util.List<Slot> slots, boolean redOnly) {
        for (Slot slot : slots) {
            if (slot.inventory instanceof PlayerInventory) {
                continue;
            }

            ItemStack stack = slot.getStack();
            if (stack.isEmpty()) {
                continue;
            }

            Identifier id = Registries.ITEM.getId(stack.getItem());
            String path = id.getPath();

            if (redOnly) {
                if (id.equals(Identifier.of("minecraft", "red_bed"))) {
                    return slot;
                }
            } else if (path.endsWith("_bed")) {
                return slot;
            }
        }

        return null;
    }

    private static void message(MinecraftClient client, String text) {
        if (client.player != null) {
            client.player.sendMessage(Text.literal("[Home Loop] " + text), false);
        }
    }
}
