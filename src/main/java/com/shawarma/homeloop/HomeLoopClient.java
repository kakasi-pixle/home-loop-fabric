package com.shawarma.homeloop;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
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
    private static final long CLICK_INTERVAL_MS = 6_000L;
    private static final long MENU_WAIT_WARNING_MS = 15_000L;
    private static final String HOME_COMMAND = "home";

    private static KeyBinding toggleKey;
    private static boolean enabled;
    private static long nextClickAt;
    private static long startedAt;
    private static boolean menuDetected;
    private static boolean waitWarningShown;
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

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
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
            message(client, "تم إيقاف التشغيل.");
            return;
        }

        long now = System.currentTimeMillis();
        startedAt = now;
        nextClickAt = now;
        menuDetected = false;
        waitWarningShown = false;
        bedWarningShown = false;

        if (client.player.networkHandler != null) {
            client.player.networkHandler.sendChatCommand(HOME_COMMAND);
            message(client, "تم إرسال /home. في انتظار القائمة والسرير...");
        } else {
            enabled = false;
            message(client, "تعذر إرسال /home: اتصال اللاعب غير جاهز.");
        }
    }

    private static void tickAutomation(MinecraftClient client) {
        if (client.player == null || client.world == null || client.interactionManager == null) {
            enabled = false;
            return;
        }

        long now = System.currentTimeMillis();

        if (!(client.currentScreen instanceof HandledScreen<?>)) {
            if (!menuDetected && !waitWarningShown && now - startedAt >= MENU_WAIT_WARNING_MS) {
                waitWarningShown = true;
                message(client, "أمر /home لم يفتح قائمة حتى الآن. تأكد أن الأمر يفتح قائمة على السيرفر.");
            }
            return;
        }

        if (!menuDetected) {
            menuDetected = true;
            message(client, "تم فتح القائمة. جاري البحث عن سرير...");
        }

        if (now < nextClickAt) {
            return;
        }

        var handler = client.player.currentScreenHandler;
        Slot bedSlot = findBedSlot(handler.slots, true);

        if (bedSlot == null) {
            bedSlot = findBedSlot(handler.slots, false);
        }

        if (bedSlot == null) {
            nextClickAt = now + CLICK_INTERVAL_MS;
            if (!bedWarningShown) {
                bedWarningShown = true;
                message(client, "القائمة مفتوحة لكن لم أجد أي سرير في خاناتها. سأواصل البحث كل 6 ثوانٍ.");
            }
            return;
        }

        bedWarningShown = false;
        client.interactionManager.clickSlot(
                handler.syncId,
                bedSlot.id,
                0,
                SlotActionType.PICKUP,
                client.player
        );
        nextClickAt = now + CLICK_INTERVAL_MS;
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
