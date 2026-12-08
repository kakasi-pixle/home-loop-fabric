package com.shawarma.homeloop;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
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
                toggle(client);
            }

            if (enabled) {
                tickAutomation(client);
            }
        });
    }

    private static void toggle(MinecraftClient client) {
        if (client.player == null || client.world == null) {
            return;
        }

        if (targetItemId.isBlank()) {
            ItemStack held = client.player.getMainHandStack();
            if (held.isEmpty()) {
                message(client, "امسك العنصر المطلوب في يدك الرئيسية ثم اضغط =");
                return;
            }

            targetItemId = Registries.ITEM.getId(held.getItem()).toString();
            saveConfig();
            message(client, "تم اختيار العنصر: " + targetItemId + " | اضغط = للتشغيل");
            return;
        }

        enabled = !enabled;
        if (enabled) {
            nextClickAt = System.currentTimeMillis() + CLICK_INTERVAL_MS;
            String cmd = command.startsWith("/") ? command.substring(1) : command;
            if (!cmd.isBlank() && client.player.networkHandler != null) {
                client.player.networkHandler.sendChatCommand(cmd);
            }
            message(client, "Home Loop: تشغيل");
        } else {
            message(client, "Home Loop: إيقاف");
        }
    }

    private static void tickAutomation(MinecraftClient client) {
        if (client.player == null || client.world == null) {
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
        nextClickAt = now + CLICK_INTERVAL_MS;

        var handler = client.player.currentScreenHandler;
        for (var slot : handler.slots) {
            ItemStack stack = slot.getStack();
            if (stack.isEmpty()) {
                continue;
            }

            String id = Registries.ITEM.getId(stack.getItem()).toString();
            if (targetItemId.equals(id)) {
                client.interactionManager.clickSlot(
                        handler.syncId,
                        slot.id,
                        0,
                        SlotActionType.QUICK_MOVE,
                        client.player
                );
                return;
            }
        }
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
                properties.store(out, "Home Loop configuration");
            }
        } catch (IOException ignored) {
        }
    }
}
