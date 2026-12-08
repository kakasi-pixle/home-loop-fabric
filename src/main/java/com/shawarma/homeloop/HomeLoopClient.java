package com.shawarma.homeloop;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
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
    private static final long HOME_REPEAT_DELAY_MS = 7_000L;
    private static final long MENU_WAIT_WARNING_MS = 15_000L;
    private static final String HOME_COMMAND = "home";

    private enum CycleState {
        IDLE,
        WAITING_FOR_MENU,
        CLOSE_MENU,
        WAITING_BEFORE_HOME
    }

    private static KeyBinding toggleKey;
    private static KeyBinding accountsKey;
    private static boolean enabled;
    private static CycleState state = CycleState.IDLE;
    private static long stateDeadline;
    private static long waitingStartedAt;
    private static boolean menuWarningShown;
    private static boolean bedWarningShown;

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

        accountsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.homeloop.accounts",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_O,
                category
        ));

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> HeadlessBotManager.shutdown());

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (accountsKey.wasPressed()) {
                if (client.currentScreen == null) {
                    client.setScreen(new AccountManagerScreen());
                }
            }
            while (toggleKey.wasPressed()) {
                toggleAutomation(client);
            }

            if (enabled) {
                tickAutomation(client);
            }
        });
    }

    private static void toggleAutomation(MinecraftClient client) {
        if (client.player == null || client.world == null) {
            return;
        }

        enabled = !enabled;

        if (!enabled) {
            state = CycleState.IDLE;
            message(client, "Automation stopped.");
            return;
        }

        menuWarningShown = false;
        bedWarningShown = false;
        sendHome(client);
    }

    private static void sendHome(MinecraftClient client) {
        if (client.player == null || client.player.networkHandler == null) {
            enabled = false;
            state = CycleState.IDLE;
            message(client, "Could not send /home: player connection is not ready.");
            return;
        }

        client.player.networkHandler.sendChatCommand(HOME_COMMAND);
        state = CycleState.WAITING_FOR_MENU;
        waitingStartedAt = System.currentTimeMillis();
        menuWarningShown = false;
        bedWarningShown = false;
        message(client, "Sent /home. Waiting for the menu and a bed...");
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
                    sendHome(client);
                }
            }
            case IDLE -> {
                // Nothing to do while the automation is stopped.
            }
        }
    }

    private static void waitForMenuAndClickBed(MinecraftClient client, long now) {
        if (!(client.currentScreen instanceof HandledScreen<?>)) {
            if (!menuWarningShown && now - waitingStartedAt >= MENU_WAIT_WARNING_MS) {
                menuWarningShown = true;
                message(client, "The menu has not opened yet. Waiting for the /home menu...");
            }
            return;
        }

        Slot bedSlot = findBedSlot(client.player.currentScreenHandler.slots, true);
        if (bedSlot == null) {
            bedSlot = findBedSlot(client.player.currentScreenHandler.slots, false);
        }

        if (bedSlot == null) {
            if (!bedWarningShown) {
                bedWarningShown = true;
                message(client, "The menu opened, but no bed was found. Searching the menu...");
            }
            return;
        }

        bedWarningShown = false;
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

        // The server may already have closed the menu as a result of the bed click.
        if (client.currentScreen instanceof HandledScreen<?>) {
            client.player.closeHandledScreen();
        }

        state = CycleState.WAITING_BEFORE_HOME;
        stateDeadline = now + HOME_REPEAT_DELAY_MS;
        message(client, "Menu closed. Sending /home again in 7 seconds.");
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
