package com.shawarma.homeloop;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public final class HomeLoopClient implements ClientModInitializer {
    private static KeyBinding toggleKey;
    private static KeyBinding settingsKey;
    private static long nextSendAt;

    @Override
    public void onInitializeClient() {
        AutoHomeConfig.load(FabricLoader.getInstance().getConfigDir());
        nextSendAt = 0L;

        KeyBinding.Category category = KeyBinding.Category.create(
                Identifier.of("el_eswad_client", "general"));

        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.el_eswad_client.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_EQUAL,
                category
        ));

        settingsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.el_eswad_client.settings",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_F7,
                category
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleKey.wasPressed()) {
                setEnabled(client, !AutoHomeConfig.enabled);
            }
            while (settingsKey.wasPressed()) {
                client.setScreen(new AutoHomeSettingsScreen(client.currentScreen));
            }

            if (!AutoHomeConfig.enabled) return;

            if (client.player == null || client.world == null
                    || client.player.networkHandler == null) {
                // Resume with a fresh immediate send after joining/rejoining a server.
                nextSendAt = 0L;
                return;
            }

            long now = System.currentTimeMillis();
            if (nextSendAt == 0L || now >= nextSendAt) {
                sendTpAccept(client, now);
            }
        });
    }

    static void setEnabled(MinecraftClient client, boolean enabled) {
        AutoHomeConfig.enabled = enabled;
        AutoHomeConfig.save();
        nextSendAt = enabled ? 0L : 0L;

        if (client != null && client.player != null) {
            client.player.sendMessage(Text.literal(enabled
                    ? "[el_eswad] TPACCEPT enabled · every "
                    + formatSeconds(AutoHomeConfig.intervalSeconds) + "s"
                    : "[el_eswad] TPACCEPT disabled"), false);
        }
    }

    static void onIntervalChanged() {
        if (AutoHomeConfig.enabled) {
            nextSendAt = System.currentTimeMillis() + AutoHomeConfig.intervalMs();
        }
    }

    private static void sendTpAccept(MinecraftClient client, long now) {
        try {
            client.player.networkHandler.sendChatCommand("tpaccept");
            nextSendAt = now + AutoHomeConfig.intervalMs();
        } catch (RuntimeException exception) {
            // Avoid a per-tick retry loop if the connection rejects a send.
            nextSendAt = now + AutoHomeConfig.intervalMs();
            System.err.println("[el_eswad client] Could not send /tpaccept: "
                    + exception.getMessage());
        }
    }

    private static String formatSeconds(double seconds) {
        return String.format(java.util.Locale.US, "%.0f", seconds);
    }
}
