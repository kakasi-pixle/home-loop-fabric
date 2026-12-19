package com.shawarma.homeloop;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.DeathScreen;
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
    private static final int MAX_LOG_LINES = 40;

    private enum CycleState {
        IDLE,
        WAITING_FOR_MENU,
        WAITING_FOR_BED_CLICK,
        CLOSE_MENU,
        WAITING_TO_RETRY,
        WAITING_BEFORE_NEXT_COMMAND
    }

    private static final Deque<String> LOG_LINES = new ArrayDeque<>();
    private static KeyBinding toggleKey;
    private static KeyBinding settingsKey;

    private static boolean enabled;
    private static boolean wasDead;
    private static boolean deathTriggeredThisLife;
    private static boolean pendingDeathTrigger;
    private static long deathNextAttemptAt;
    private static boolean sequenceFromDeath;
    private static boolean retryNoticeShown;

    private static CycleState state = CycleState.IDLE;
    private static long stateDeadline;
    private static long waitingStartedAt;
    private static long bedMissingSince;
    private static long nextCycleAt;
    private static long nextTpAcceptAt;

    private static int pendingBedSlot = -1;
    private static int commandIndex;
    private static int nextCommandIndex;
    private static boolean advanceCommandOnRetryTimeout;
    private static List<String> activeCommands = List.of();

    @Override
    public void onInitializeClient() {
        AutoHomeConfig.load(FabricLoader.getInstance().getConfigDir());
        enabled = AutoHomeConfig.autoHomeEnabled;
        nextCycleAt = 0L;
        addLog("[Info] el_eswad client loaded.");

        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of("el_eswad_client", "general"));
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.el_eswad_client.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_EQUAL, category));
        settingsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.el_eswad_client.settings", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F7, category));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (toggleKey.wasPressed()) toggleAutomation(client);
            while (settingsKey.wasPressed()) openSettings(client);

            long now = System.currentTimeMillis();
            boolean deathScreenOpen = client.currentScreen instanceof DeathScreen;
            boolean playerDead = client.player != null
                    && (client.player.isDead() || client.player.getHealth() <= 0.0F);
            boolean dead = deathScreenOpen || playerDead;

            // Record death even while the player/world reference is temporarily unavailable.
            if (dead && !wasDead) {
                wasDead = true;
                deathTriggeredThisLife = false;
                // Only deaths that happen while death-only automation is active
                // should queue a sequence. This prevents stale triggers after later enabling.
                pendingDeathTrigger = enabled && !AutoHomeConfig.intervalModeEnabled;
                deathNextAttemptAt = now + AutoHomeConfig.deathDelayMs();
                addLog("[Info] Death detected; trigger delay "
                        + AutoHomeConfig.deathDelaySeconds + "s.");
            } else if (!dead && wasDead) {
                wasDead = false;
                deathTriggeredThisLife = false;
                deathNextAttemptAt = 0L;
                // Keep an eligible death event if its configured delay has not elapsed yet,
                // but discard events recorded while automation was off or in interval mode.
                if (!enabled || AutoHomeConfig.intervalModeEnabled) {
                    pendingDeathTrigger = false;
                }
                addLog("[Info] Player respawned.");
            }

            // Do not consume the death event until a usable player connection exists.
            // This avoids losing the trigger when sendChatCommand cannot run on the death transition tick.
            if (enabled && !AutoHomeConfig.intervalModeEnabled && pendingDeathTrigger
                    && !deathTriggeredThisLife && state == CycleState.IDLE
                    && now >= deathNextAttemptAt && client.player != null && client.world != null
                    && client.player.networkHandler != null) {
                if (startSequence(client, true, true)) {
                    deathTriggeredThisLife = true;
                    pendingDeathTrigger = false;
                }
            }

            if (client.player == null || client.world == null) return;

            // /tpaccept runs on its own timer and can be enabled independently
            // from the home/death automation master switch.
            if (!AutoHomeConfig.autoTpAcceptEnabled) {
                nextTpAcceptAt = 0L;
            } else if (now >= nextTpAcceptAt) {
                sendTimedCommand(client, "tpaccept");
                nextTpAcceptAt = now + AutoHomeConfig.tpAcceptIntervalMs();
            }

            if (enabled && AutoHomeConfig.intervalModeEnabled && state == CycleState.IDLE
                    && now >= nextCycleAt) {
                startSequence(client, false, false);
            }

            if (enabled && state != CycleState.IDLE) {
                tickAutomation(client, now);
            }
        });
    }

    private static void openSettings(MinecraftClient client) {
        client.setScreen(new AutoHomeSettingsScreen(client.currentScreen));
    }

    static void setAutoHomeEnabled(MinecraftClient client, boolean value) {
        enabled = value;
        AutoHomeConfig.autoHomeEnabled = value;
        AutoHomeConfig.save();

        if (!value) {
            clearSequence();
            wasDead = false;
            addLog("[Info] Automation disabled.");
            message(client, "Automation stopped.");
            return;
        }

        nextCycleAt = 0L;
        addLog("[Info] Automation enabled.");
        if (AutoHomeConfig.intervalModeEnabled) {
            if (client != null && client.player != null && client.world != null) {
                startSequence(client, false, true);
            }
        } else {
            message(client, "Enabled. Waiting for your next death.");
            if (client != null && (client.currentScreen instanceof DeathScreen
                    || (client.player != null
                    && (client.player.isDead() || client.player.getHealth() <= 0.0F)))) {
                wasDead = false;
                deathTriggeredThisLife = false;
                pendingDeathTrigger = false;
            }
        }
    }

    static void onTriggerModeChanged(MinecraftClient client) {
        nextCycleAt = AutoHomeConfig.intervalModeEnabled ? 0L : Long.MAX_VALUE;
        pendingDeathTrigger = false;
        if (!AutoHomeConfig.intervalModeEnabled && client != null
                && (client.currentScreen instanceof DeathScreen
                || (client.player != null
                && (client.player.isDead() || client.player.getHealth() <= 0.0F)))) {
            wasDead = false;
            deathTriggeredThisLife = false;
        }
        AutoHomeConfig.save();
        addLog("[Info] Trigger mode: " + (AutoHomeConfig.intervalModeEnabled ? "INTERVAL" : "DEATH ONLY"));
        message(client, AutoHomeConfig.intervalModeEnabled
                ? "Interval mode selected."
                : "Death-only mode selected.");
    }

    static void onTpAcceptToggleChanged() {
        nextTpAcceptAt = 0L;
    }

    private static void sendTimedCommand(MinecraftClient client, String command) {
        if (client == null || client.player == null || client.player.networkHandler == null) return;
        try {
            client.player.networkHandler.sendChatCommand(command);
            AutoHomeConfig.homePressCount++;
            AutoHomeConfig.save();
            addLog("[Auto] Sent /" + command + " · total " + AutoHomeConfig.homePressCount);
        } catch (RuntimeException exception) {
            addLog("[Error] /" + command + " · " + exception.getMessage());
        }
    }

    static void sendPlayerCommand(MinecraftClient client, String command) {
        if (client == null || client.player == null || client.player.networkHandler == null) {
            addLog("[Warn] Command not sent: player is not connected.");
            message(client, "Join a server before sending a command.");
            return;
        }
        try {
            client.player.networkHandler.sendChatCommand(command);
            addLog("[Info] Sent /" + command);
            message(client, "Sent /" + command);
        } catch (RuntimeException exception) {
            addLog("[Error] /" + command + " · " + exception.getMessage());
            message(client, "Command failed: " + exception.getMessage());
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
            message(client, "Join a server first.");
            return;
        }
        setAutoHomeEnabled(client, !enabled);
    }

    private static boolean startSequence(MinecraftClient client, boolean fromDeath, boolean announce) {
        if (!enabled || client == null || client.player == null || client.world == null
                || client.player.networkHandler == null) {
            return false;
        }

        List<String> commands = new ArrayList<>(3);
        if (AutoHomeConfig.sendHomeCommand) commands.add("home");
        if (AutoHomeConfig.sendTownHomeCommand) commands.add("t home");

        String tpaName = validTpaPlayerName();
        if (AutoHomeConfig.sendTpaCommand && !tpaName.isEmpty()) {
            commands.add("tpa " + tpaName);
        } else if (AutoHomeConfig.sendTpaCommand) {
            addLog("[Warn] /tpa is enabled but its player name is missing or invalid.");
            if (announce) message(client, "Enter a valid player name for /tpa in F7 settings.");
        }

        if (commands.isEmpty()) {
            state = CycleState.IDLE;
            addLog("[Warn] No home or /tpa commands are ready.");
            if (announce) message(client, "Enable /home, /t home, or enter a /tpa player name.");
            nextCycleAt = System.currentTimeMillis() + AutoHomeConfig.repeatIntervalMs();
            return true;
        }

        activeCommands = List.copyOf(commands);
        commandIndex = 0;
        nextCommandIndex = 0;
        advanceCommandOnRetryTimeout = false;
        sequenceFromDeath = fromDeath;
        retryNoticeShown = false;
        bedMissingSince = 0L;
        pendingBedSlot = -1;

        addLog("[Info] Started " + (fromDeath ? "death" : "interval") + " command sequence ("
                + activeCommands.size() + " command(s)).");
        long firstDelay = commandDelayMs(activeCommands.get(0));
        if (firstDelay > 0L) {
            state = CycleState.WAITING_BEFORE_NEXT_COMMAND;
            stateDeadline = System.currentTimeMillis() + firstDelay;
        } else {
            sendCurrentCommand(client, announce);
        }
        return true;
    }

    private static void sendCurrentCommand(MinecraftClient client, boolean announce) {
        if (client.player == null || client.player.networkHandler == null
                || activeCommands.isEmpty() || commandIndex >= activeCommands.size()) {
            scheduleRetry(client, "Connection or command list is not ready.");
            return;
        }

        String command = activeCommands.get(commandIndex);
        try {
            client.player.networkHandler.sendChatCommand(command);
            AutoHomeConfig.homePressCount++;
            AutoHomeConfig.save();

            addLog("[Stat] Sent /" + command + " · total " + AutoHomeConfig.homePressCount);

            // /t home and /tpa are direct commands; only /home opens the bed selector.
            if (command.equalsIgnoreCase("t home") || command.startsWith("tpa ")) {
                addLog("[Info] /" + command + " sent directly without waiting for a menu.");
                if (announce) message(client, "Sent /" + command + ".");
                completeCurrentCommand(System.currentTimeMillis());
                return;
            }

            // /home waits for the selector, clicks a bed, and closes the menu.
            state = CycleState.WAITING_FOR_MENU;
            waitingStartedAt = System.currentTimeMillis();
            bedMissingSince = 0L;
            pendingBedSlot = -1;
            retryNoticeShown = false;
            if (announce) message(client, "Sent /home. Looking for a bed...");
        } catch (RuntimeException exception) {
            addLog("[Error] /" + command + " · " + exception.getMessage());
            scheduleRetry(client, "Command send failed.");
        }
    }

    private static String validTpaPlayerName() {
        String name = AutoHomeConfig.tpaPlayerName == null
                ? "" : AutoHomeConfig.tpaPlayerName.trim();
        return name.matches("[A-Za-z0-9_]{1,16}") ? name : "";
    }

    private static long commandDelayMs(String command) {
        // Direct commands stay fast; only /tpa uses its own configurable send delay.
        if (command.startsWith("tpa ")) return AutoHomeConfig.tpaDelayMs();
        return 0L;
    }

    private static void advanceAfterNoMenuOrRetry(MinecraftClient client, long now) {
        // Only /t home is a valid fallback for a server where /home has no bed selector.
        // Never mistake /tpa for another home command.
        int townHomeIndex = activeCommands.indexOf("t home");
        if (townHomeIndex >= 0 && townHomeIndex != commandIndex) {
            nextCommandIndex = townHomeIndex;
            advanceCommandOnRetryTimeout = true;
            state = CycleState.WAITING_BEFORE_NEXT_COMMAND;
            stateDeadline = now + AutoHomeConfig.retryMs();

            if (!retryNoticeShown) {
                retryNoticeShown = true;
                addLog("[Retry] No selector from /home; trying /t home in "
                        + String.format(java.util.Locale.US, "%.1f", AutoHomeConfig.retrySeconds) + "s.");
                message(client, "No menu. Trying /t home in "
                        + AutoHomeConfig.retrySeconds + "s.");
            }
        } else {
            scheduleRetry(client, "The /home selector menu did not open.");
        }
    }

    private static void scheduleRetry(MinecraftClient client, String reason) {
        if (client != null && client.currentScreen instanceof HandledScreen<?>
                && client.player != null) {
            client.player.closeHandledScreen();
        }
        pendingBedSlot = -1;
        bedMissingSince = 0L;
        state = CycleState.WAITING_TO_RETRY;
        stateDeadline = System.currentTimeMillis() + AutoHomeConfig.retryMs();

        if (!retryNoticeShown) {
            retryNoticeShown = true;
            String command = commandIndex < activeCommands.size()
                    ? "/" + activeCommands.get(commandIndex) : "home command";
            addLog("[Retry] " + reason + " Retrying " + command + " in "
                    + String.format(java.util.Locale.US, "%.1f", AutoHomeConfig.retrySeconds) + "s.");
            message(client, "No bed/menu. Retrying in " + AutoHomeConfig.retrySeconds + "s.");
        }
    }

    private static void tickAutomation(MinecraftClient client, long now) {
        if (client.player == null || client.world == null) return;

        switch (state) {
            case WAITING_FOR_MENU -> waitForMenuAndClickBed(client, now);
            case WAITING_FOR_BED_CLICK -> clickPendingBed(client, now);
            case CLOSE_MENU -> closeMenu(client, now);
            case WAITING_TO_RETRY -> {
                if (now >= stateDeadline) sendCurrentCommand(client, false);
            }
            case WAITING_BEFORE_NEXT_COMMAND -> {
                if (advanceCommandOnRetryTimeout && client.currentScreen instanceof HandledScreen<?>) {
                    // The previous command's menu arrived late; process it before switching commands.
                    advanceCommandOnRetryTimeout = false;
                    state = CycleState.WAITING_FOR_MENU;
                    waitingStartedAt = now - AutoHomeConfig.waitMs();
                    waitForMenuAndClickBed(client, now);
                } else if (now >= stateDeadline) {
                    if (advanceCommandOnRetryTimeout) {
                        commandIndex = nextCommandIndex;
                        advanceCommandOnRetryTimeout = false;
                    }
                    sendCurrentCommand(client, false);
                }
            }
            case IDLE -> { }
        }
    }

    private static void waitForMenuAndClickBed(MinecraftClient client, long now) {
        if (now - waitingStartedAt < AutoHomeConfig.waitMs()) return;

        if (!(client.currentScreen instanceof HandledScreen<?>)) {
            advanceAfterNoMenuOrRetry(client, now);
            return;
        }

        Slot bedSlot = findBedSlot(client.player.currentScreenHandler.slots, true);
        if (bedSlot == null) bedSlot = findBedSlot(client.player.currentScreenHandler.slots, false);

        if (bedSlot == null) {
            scheduleRetry(client, "No bed was found in the selector.");
            return;
        }

        bedMissingSince = 0L;
        pendingBedSlot = bedSlot.id;
        state = CycleState.WAITING_FOR_BED_CLICK;
        stateDeadline = now + AutoHomeConfig.bedClickMs();
        addLog("[Info] Bed found in slot " + pendingBedSlot + ".");
        if (AutoHomeConfig.bedClickMs() == 0L) clickPendingBed(client, now);
    }

    private static void clickPendingBed(MinecraftClient client, long now) {
        if (now < stateDeadline || client.interactionManager == null) return;
        if (!(client.currentScreen instanceof HandledScreen<?>)) {
            scheduleRetry(client, "Selector closed before bed selection.");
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
            scheduleRetry(client, "Selected bed is no longer available.");
            return;
        }

        client.interactionManager.clickSlot(client.player.currentScreenHandler.syncId,
                selected.id, 0, SlotActionType.PICKUP, client.player);
        addLog("[Stat] Clicked bed in slot " + selected.id + ".");
        state = CycleState.CLOSE_MENU;
        stateDeadline = now + AutoHomeConfig.closeMs();
    }

    private static void closeMenu(MinecraftClient client, long now) {
        if (now < stateDeadline) return;
        if (client.currentScreen instanceof HandledScreen<?> && client.player != null) {
            client.player.closeHandledScreen();
        }

        completeCurrentCommand(now);
    }

    private static void completeCurrentCommand(long now) {
        if (commandIndex + 1 < activeCommands.size()) {
            commandIndex++;
            advanceCommandOnRetryTimeout = false;
            state = CycleState.WAITING_BEFORE_NEXT_COMMAND;
            long delay = commandDelayMs(activeCommands.get(commandIndex));
            stateDeadline = now + delay;
            addLog("[Info] Command completed; moving to /" + activeCommands.get(commandIndex)
                    + " after " + delay + "ms.");
            return;
        }

        finishSequence(now);
    }

    private static void finishSequence(long now) {
        boolean wasDeathSequence = sequenceFromDeath;
        state = CycleState.IDLE;
        activeCommands = List.of();
        commandIndex = 0;
        nextCommandIndex = 0;
        advanceCommandOnRetryTimeout = false;
        pendingBedSlot = -1;
        bedMissingSince = 0L;
        sequenceFromDeath = false;
        retryNoticeShown = false;

        addLog("[Info] Home sequence completed.");
        if (wasDeathSequence) {
            addLog("[Info] Death-triggered home sequence finished.");
        }

        if (enabled && AutoHomeConfig.intervalModeEnabled) {
            nextCycleAt = now + AutoHomeConfig.repeatIntervalMs();
            addLog("[Info] Next sequence in " + AutoHomeConfig.repeatIntervalSeconds + "s.");
        } else {
            nextCycleAt = Long.MAX_VALUE;
        }
    }

    private static void clearSequence() {
        state = CycleState.IDLE;
        activeCommands = List.of();
        commandIndex = 0;
        nextCommandIndex = 0;
        advanceCommandOnRetryTimeout = false;
        pendingBedSlot = -1;
        bedMissingSince = 0L;
        sequenceFromDeath = false;
        retryNoticeShown = false;
        pendingDeathTrigger = false;
        deathTriggeredThisLife = false;
        nextCycleAt = Long.MAX_VALUE;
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
        if (client != null && client.player != null) {
            client.player.sendMessage(Text.literal("[el_eswad] " + text), false);
        }
        addLog("[Info] " + text);
    }
}
