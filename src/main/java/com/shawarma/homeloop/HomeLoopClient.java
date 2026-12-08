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
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class HomeLoopClient implements ClientModInitializer {
    private static final long CLICK_INTERVAL_MS = 6_000L;
    private static final Path CONFIG_PATH = Path.of("config", "homeloop.properties");

    private static KeyBinding toggleKey;
    private static boolean enabled;
    private static String command = "home";
    private static String targetItemId = "";
    private static long nextClickAt;

    @Override
    public void onInitializeClient() {
        loadConfig();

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
                handleKey(client);
            }
            if (enabled) {
                tickAutomation(client);
            }
        });
    }

    private static void handleKey(MinecraftClient client) {
        if (client.player == null || client.world == null) {
            return;
        }

        // Hold Shift while pressing '=' to capture or replace the selected item.
        if (client.player.isSneaking()) {
            ItemStack held = client.player.getMainHandStack();
            if (held.isEmpty()) {
                message(client, "امسك العنصر في يدك الرئيسية، ثم اضغط Shift + = لاختياره.");
                return;
            }
            targetItemId = Registries.ITEM.getId(held.getItem()).toString();
            saveConfig();
            enabled = false;
            message(client, "تم حفظ العنصر: " + targetItemId + " | اضغط = للتشغيل.");
            return;
        }

        if (targetItemId.isBlank()) {
            ItemStack held = client.player.getMainHandStack();
            if (held.isEmpty()) {
                message(client, "امسك العنصر المطلوب ثم اضغط = لاختياره.");
                return;
            }
            targetItemId = Registries.ITEM.getId(held.getItem()).toString();
            saveConfig();
            message(client, "تم اختيار " + targetItemId + ". اضغط = مرة أخرى للتشغيل.");
            return;
        }

        enabled = !enabled;
        if (enabled) {
            nextClickAt = System.currentTimeMillis() + CLICK_INTERVAL_MS;
            String cmd = command.trim();
            if (cmd.startsWith("/")) {
                cmd = cmd.substring(1);
            }
            if (!cmd.isBlank() && client.player.networkHandler != null) {
                client.player.networkHandler.sendChatCommand(cmd);
            }
            message(client, "تم التشغيل. سيتم الضغط على العنصر المحدد كل 6 ثوانٍ عند فتح واجهة صندوق.");
        } else {
            message(client, "تم الإيقاف.");
        }
    }

    private static void tickAutomation(MinecraftClient client) {
        if (client.player == null || client.world == null || client.interactionManager == null) {
            enabled = false;
            return;
        }

        if (!(client.currentScreen instanceof HandledScreen<?>)) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now < nextClickAt) {
            return;
        }

        var handler = client.player.currentScreenHandler;
        for (var slot : handler.slots) {
            // Never click the player's own inventory; only inspect container slots.
            if (slot.inventory instanceof PlayerInventory) {
                continue;
            }

            ItemStack stack = slot.getStack();
            if (stack.isEmpty()) {
                continue;
            }

            String id = Registries.ITEM.getId(stack.getItem()).toString();
            if (targetItemId.equals(id)) {
                // A normal left click, exactly once per interval.
                client.interactionManager.clickSlot(
                        handler.syncId,
                        slot.id,
                        0,
                        SlotActionType.PICKUP,
                        client.player
                );
                nextClickAt = now + CLICK_INTERVAL_MS;
                return;
            }
        }

        // If the selected item is not in this container, check again in six seconds.
        nextClickAt = now + CLICK_INTERVAL_MS;
    }

    private static void message(MinecraftClient client, String text) {
        if (client.player != null) {
            client.player.sendMessage(Text.literal("[Home Loop] " + text), false);
        }
    }

    private static void loadConfig() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            if (!Files.exists(CONFIG_PATH)) {
                saveConfig();
                return;
            }

            Properties properties = new Properties();
            try (InputStream in = Files.newInputStream(CONFIG_PATH)) {
                properties.load(in);
            }
            command = properties.getProperty("command", "home").trim();
            targetItemId = properties.getProperty("item-id", "").trim();
            if (command.isBlank()) {
                command = "home";
            }
        } catch (IOException ignored) {
            command = "home";
            targetItemId = "";
        }
    }

    private static void saveConfig() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            Properties properties = new Properties();
            properties.setProperty("command", command);
            properties.setProperty("item-id", targetItemId);
            try (OutputStream out = Files.newOutputStream(CONFIG_PATH)) {
                properties.store(out, "Home Loop configuration. Set command=home or your server command.");
            }
        } catch (IOException ignored) {
        }
    }
}
