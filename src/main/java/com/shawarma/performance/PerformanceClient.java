package com.shawarma.performance;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.network.message.ChatVisibility;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.util.Properties;

public final class PerformanceClient implements ClientModInitializer {
    private static final Path STATE_FILE =
            FabricLoader.getInstance().getConfigDir().resolve("el-eswad-performance.properties");

    private static KeyBinding toggleKey;
    private static volatile boolean enabled;
    private static volatile boolean hideWorldBlocks;
    private static volatile BlockPos supportBlock;

    private static Snapshot snapshot;
    private static BlockPos lastSupportBlock;

    private record Snapshot(
            int viewDistance,
            int simulationDistance,
            double masterVolume,
            ChatVisibility chatVisibility
    ) {}

    @Override
    public void onInitializeClient() {
        recoverInterruptedSession();

        KeyBinding.Category category =
                KeyBinding.Category.create(Identifier.of("el_eswad_performance", "general"));
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.el_eswad_performance.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_F6,
                category
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleKey.wasPressed()) {
                toggle(client);
            }

            if (!enabled) {
                hideWorldBlocks = false;
                supportBlock = null;
                lastSupportBlock = null;
                return;
            }

            enforceSettings(client);
            updateBlockVisibility(client);
        });
    }

    public static boolean isEnabled() {
        return enabled;
    }

    /**
     * Called by the block-render mixins. Full terrain hiding is deliberately
     * restricted to singleplayer; multiplayer worlds keep normal block rendering.
     */
    public static boolean shouldRenderWorldBlock(BlockPos pos) {
        if (!hideWorldBlocks) return true;
        BlockPos allowed = supportBlock;
        return allowed == null || allowed.equals(pos);
    }

    private static void toggle(MinecraftClient client) {
        if (enabled) {
            disable(client);
        } else {
            enable(client);
        }
    }

    private static void enable(MinecraftClient client) {
        if (client == null || client.options == null) return;

        snapshot = new Snapshot(
                client.options.getViewDistance().getValue(),
                client.options.getSimulationDistance().getValue(),
                client.options.getSoundVolumeOption(SoundCategory.MASTER).getValue(),
                client.options.getChatVisibility().getValue()
        );

        // Persist the original values before changing options, so a crash cannot
        // permanently leave the user's settings altered.
        saveState(true, snapshot);
        enabled = true;
        enforceSettings(client);
        updateBlockVisibility(client);

        if (client.player != null) {
            client.player.sendMessage(
                    Text.literal("§aEl Eswad Performance: ON §7(F6 to turn off)"),
                    true
            );
        }
    }

    private static void disable(MinecraftClient client) {
        enabled = false;
        hideWorldBlocks = false;
        supportBlock = null;

        if (client != null && client.options != null && snapshot != null) {
            restoreSnapshot(client, snapshot);
            client.options.write();
            client.options.sendClientSettings();
        }

        if (client != null && client.worldRenderer != null && client.world != null
                && client.isInSingleplayer()) {
            client.worldRenderer.reload();
        }

        snapshot = null;
        lastSupportBlock = null;
        saveState(false, null);

        if (client != null && client.player != null) {
            client.player.sendMessage(
                    Text.literal("§eEl Eswad Performance: OFF §7(settings restored)"),
                    true
            );
        }
    }

    private static void enforceSettings(MinecraftClient client) {
        if (client == null || client.options == null) return;

        boolean changed = false;
        if (client.options.getViewDistance().getValue() != 1) {
            client.options.getViewDistance().setValue(1);
            changed = true;
        }
        if (client.options.getSimulationDistance().getValue() != 1) {
            client.options.getSimulationDistance().setValue(1);
            changed = true;
        }
        if (client.options.getSoundVolumeOption(SoundCategory.MASTER).getValue() != 0.0D) {
            client.options.getSoundVolumeOption(SoundCategory.MASTER).setValue(0.0D);
            changed = true;
        }
        if (client.options.getChatVisibility().getValue() != ChatVisibility.HIDDEN) {
            client.options.getChatVisibility().setValue(ChatVisibility.HIDDEN);
            changed = true;
        }

        if (changed) {
            client.options.write();
            client.options.sendClientSettings();
        }
    }

    private static void updateBlockVisibility(MinecraftClient client) {
        boolean singleplayer = client != null
                && client.isInSingleplayer()
                && client.world != null
                && client.player != null;

        boolean wasHidingBlocks = hideWorldBlocks;
        hideWorldBlocks = singleplayer;
        if (!singleplayer) {
            supportBlock = null;
            lastSupportBlock = null;
            return;
        }

        PlayerEntity player = client.player;
        BlockPos nextSupport = player.getBlockPos().down().toImmutable();
        supportBlock = nextSupport;

        // Rebuild the nearby terrain once when entering singleplayer with this
        // profile active, so already-built chunk meshes obey the new filter.
        if (!wasHidingBlocks) {
            lastSupportBlock = nextSupport;
            if (client.worldRenderer != null) {
                client.worldRenderer.reload();
            }
            return;
        }

        if (!Objects.equals(lastSupportBlock, nextSupport)) {
            BlockPos previous = lastSupportBlock;
            lastSupportBlock = nextSupport;

            if (previous != null && client.worldRenderer != null) {
                int minX = Math.min(previous.getX(), nextSupport.getX()) - 1;
                int minY = Math.min(previous.getY(), nextSupport.getY()) - 1;
                int minZ = Math.min(previous.getZ(), nextSupport.getZ()) - 1;
                int maxX = Math.max(previous.getX(), nextSupport.getX()) + 1;
                int maxY = Math.max(previous.getY(), nextSupport.getY()) + 1;
                int maxZ = Math.max(previous.getZ(), nextSupport.getZ()) + 1;
                client.worldRenderer.scheduleBlockRenders(minX, minY, minZ, maxX, maxY, maxZ);
            }
        }
    }

    private static void recoverInterruptedSession() {
        if (!Files.isRegularFile(STATE_FILE)) return;

        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(STATE_FILE)) {
            properties.load(input);
        } catch (IOException exception) {
            System.err.println("[El Eswad Performance] Could not read saved settings: " + exception.getMessage());
            return;
        }

        if (!Boolean.parseBoolean(properties.getProperty("active", "false"))) return;

        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.options == null) return;

        try {
            Snapshot previous = new Snapshot(
                    Integer.parseInt(properties.getProperty("viewDistance")),
                    Integer.parseInt(properties.getProperty("simulationDistance")),
                    Double.parseDouble(properties.getProperty("masterVolume")),
                    ChatVisibility.valueOf(properties.getProperty("chatVisibility"))
            );
            restoreSnapshot(client, previous);
            client.options.write();
            client.options.sendClientSettings();
            saveState(false, null);
        } catch (RuntimeException exception) {
            System.err.println("[El Eswad Performance] Could not restore saved settings: " + exception.getMessage());
        }
    }

    private static void restoreSnapshot(MinecraftClient client, Snapshot previous) {
        client.options.getViewDistance().setValue(previous.viewDistance());
        client.options.getSimulationDistance().setValue(previous.simulationDistance());
        client.options.getSoundVolumeOption(SoundCategory.MASTER).setValue(previous.masterVolume());
        client.options.getChatVisibility().setValue(previous.chatVisibility());
    }

    private static void saveState(boolean active, Snapshot saved) {
        Properties properties = new Properties();
        properties.setProperty("active", Boolean.toString(active));

        if (saved != null) {
            properties.setProperty("viewDistance", Integer.toString(saved.viewDistance()));
            properties.setProperty("simulationDistance", Integer.toString(saved.simulationDistance()));
            properties.setProperty("masterVolume", Double.toString(saved.masterVolume()));
            properties.setProperty("chatVisibility", saved.chatVisibility().name());
        }

        try {
            Files.createDirectories(STATE_FILE.getParent());
            try (OutputStream output = Files.newOutputStream(
                    STATE_FILE,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.WRITE
            )) {
                properties.store(output, "El Eswad Performance recovery state");
            }
        } catch (IOException exception) {
            System.err.println("[El Eswad Performance] Could not save state: " + exception.getMessage());
        }
    }
}
