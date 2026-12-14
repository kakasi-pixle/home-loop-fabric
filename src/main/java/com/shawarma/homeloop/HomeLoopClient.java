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
    private static final int MAX_LOG_LINES = 40;
    private static final long NEXT_COMMAND_DELAY_MS = 350L;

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
    private static KeyBinding accountManagerKey;
    private static MultiAccountManager accountManager;

    private static boolean enabled;
    private static boolean wasDead;
    private static boolean deathTriggeredThisLife;
    private static long deathNextAttemptAt;
    private static boolean sequenceFromDeath;
    private static boolean retryNoticeShown;
    private static boolean activationPromptShown;

    private static CycleState state = CycleState.IDLE;
    private static long stateDeadline;
    private static long waitingStartedAt;
    private static long bedMissingSince;
    private static long nextCycleAt;

    private static int pendingBedSlot = -1;
    private static int commandIndex;
    private static int nextCommandIndex;
    private static boolean advanceCommandOnRetryTimeout;
    private static List<String> activeCommands = List.of();

    @Override
    public void onInitializeClient() {
        AutoHomeConfig.load(FabricLoader.getInstance().getConfigDir());
        enabled = false;
        AutoHomeConfig.autoHomeEnabled = false;
        AutoHomeConfig.save();
        nextCycleAt = 0L;
        addLog("[Info] Homes Client loaded.");

        KeyBinding.Category category = KeyBinding.Category.create(Identifier.of("homes_client", "general"));
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.homes_client.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_EQUAL, category));
        settingsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.homes_client.settings", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F7, category));
        accountManagerKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.homes_client.account_manager", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F8, category));

        accountManager = new MultiAccountManager(
                FabricLoader.getInstance().getConfigDir(),
                status -> MinecraftClient.getInstance().execute(() -> {
                    MinecraftClient current = MinecraftClient.getInstance();
                    addLog("[Accounts] " + status);
                    if (current.player != null) {
                        current.player.sendMessage(Text.literal("[Homes Client] " + status), false);
                    } else if (current.inGameHud != null) {
                        current.inGameHud.getChatHud().addMessage(Text.literal("[Homes Client] " + status));
                    }
                })
        );
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (accountManager != null) accountManager.shutdown();
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            LicenseManager.tick(client);
            if (accountManager != null) {
                accountManager.updatePrimarySessionUsername(client.getSession().getUsername());
            }
            while (toggleKey.wasPressed()) toggleAutomation(client);
            while (settingsKey.wasPressed()) openSettings(client);

            if (!LicenseManager.isAuthenticated()) {
                while (accountManagerKey.wasPressed()) {
                    client.setScreen(new ActivationScreen(client.currentScreen));
                }
                if (enabled) {
                    enabled = false;
                    AutoHomeConfig.autoHomeEnabled = false;
                    AutoHomeConfig.save();
                    clearSequence();
                }
                if (!activationPromptShown && client.currentScreen != null && client.world == null) {
                    activationPromptShown = true;
                    client.setScreen(new ActivationScreen(client.currentScreen));
                }
                return;
            }

            while (accountManagerKey.wasPressed()) openAccountManager(client);
            if (client.player == null || client.world == null) return;

            long now = System.currentTimeMillis();
            boolean dead = client.player.isDead() || client.player.getHealth() <= 0.0F;

            if (dead && !wasDead) {
                wasDead = true;
                deathTriggeredThisLife = false;
                deathNextAttemptAt = now + AutoHomeConfig.deathDelayMs();
                addLog("[Info] Death detected; trigger delay "
                        + AutoHomeConfig.deathDelaySeconds + "s.");
            } else if (!dead && wasDead) {
                wasDead = false;
                deathTriggeredThisLife = false;
                deathNextAttemptAt = 0L;
                addLog("[Info] Player respawned.");
            }

            if (enabled && !AutoHomeConfig.intervalModeEnabled && wasDead
                    && !deathTriggeredThisLife && state == CycleState.IDLE
                    && now >= deathNextAttemptAt) {
                deathTriggeredThisLife = true;
                startSequence(client, true, true);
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


    private static void openAccountManager(MinecraftClient client) {
        if (!LicenseManager.isAuthenticated()) {
            client.setScreen(new ActivationScreen(client.currentScreen));
            return;
        }
        if (accountManager == null) {
            message(client, "Account Center is not ready.");
            return;
        }
        if (client.player == null || client.world == null) {
            message(client, "ادخل السيرفر أولًا، ثم اضغط F8 لفتح مدير الحسابات.");
            return;
        }
        var server = client.getCurrentServerEntry();
        if (server == null || server.address == null || server.address.isBlank()) {
            message(client, "لم أستطع قراءة عنوان السيرفر الحالي.");
            return;
        }
        client.setScreen(new AccountManagerScreen(accountManager, server.address));
    }

    static boolean isHomeLoopEnabledForAccount(
            MinecraftClient client, MultiAccountManager manager, String username
    ) {
        if (client != null && client.getSession().getUsername().equalsIgnoreCase(username)) {
            return enabled;
        }
        return manager.isHomeLoopEnabled(username);
    }

    static void toggleHomeLoopForAccount(
            MinecraftClient client, MultiAccountManager manager, String username
    ) {
        if (client != null && client.getSession().getUsername().equalsIgnoreCase(username)) {
            if (client.player == null || client.world == null) {
                message(client, "الحساب الأساسي غير متصل حاليًا.");
                return;
            }
            toggleAutomation(client);
            return;
        }
        manager.toggleHomeLoop(username);
    }

    private static void openSettings(MinecraftClient client) {
        if (!LicenseManager.isAuthenticated()) {
            client.setScreen(new ActivationScreen(client.currentScreen));
            return;
        }
        client.setScreen(new AutoHomeSettingsScreen(client.currentScreen));
    }

    static void onLicenseRevoked(MinecraftClient client, String reason) {
        if (accountManager != null) accountManager.stopAll();
        enabled = false;
        AutoHomeConfig.autoHomeEnabled = false;
        AutoHomeConfig.save();
        clearSequence();
        addLog("[License] Access revoked: " + reason);
        if (client != null) {
            activationPromptShown = true;
            client.setScreen(new ActivationScreen(client.currentScreen, reason));
        }
    }

    static void logout(MinecraftClient client) {
        if (accountManager != null) accountManager.stopAll();
        LicenseManager.logout();
        enabled = false;
        AutoHomeConfig.autoHomeEnabled = false;
        AutoHomeConfig.save();
        clearSequence();
        activationPromptShown = true;
        addLog("[License] User logged out.");
        if (client != null) client.setScreen(new ActivationScreen(null, "You have been logged out."));
    }

    static void setAutoHomeEnabled(MinecraftClient client, boolean value) {
        if (value && !LicenseManager.isAuthenticated()) {
            message(client, "Enter a valid access key to use Homes Client.");
            client.setScreen(new ActivationScreen(client.currentScreen));
            return;
        }
        enabled = value;
        AutoHomeConfig.autoHomeEnabled = value;
        AutoHomeConfig.save();

        if (!value) {
            clearSequence();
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
            if (client != null && client.player != null
                    && (client.player.isDead() || client.player.getHealth() <= 0.0F)) {
                wasDead = false;
                deathTriggeredThisLife = false;
            }
        }
    }

    static void onTriggerModeChanged(MinecraftClient client) {
        nextCycleAt = AutoHomeConfig.intervalModeEnabled ? 0L : Long.MAX_VALUE;
        AutoHomeConfig.save();
        addLog("[Info] Trigger mode: " + (AutoHomeConfig.intervalModeEnabled ? "INTERVAL" : "DEATH ONLY"));
        message(client, AutoHomeConfig.intervalModeEnabled
                ? "Interval mode selected."
                : "Death-only mode selected.");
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
        if (!LicenseManager.isAuthenticated()) {
            client.setScreen(new ActivationScreen(client.currentScreen));
            return;
        }
        if (client.player == null || client.world == null) {
            message(client, "Join a server first.");
            return;
        }
        setAutoHomeEnabled(client, !enabled);
    }

    private static void startSequence(MinecraftClient client, boolean fromDeath, boolean announce) {
        if (!enabled || client == null || client.player == null || client.player.networkHandler == null) {
            return;
        }

        List<String> commands = new ArrayList<>(2);
        if (AutoHomeConfig.sendHomeCommand) commands.add("home");
        if (AutoHomeConfig.sendTownHomeCommand) commands.add("t home");

        if (commands.isEmpty()) {
            state = CycleState.IDLE;
            addLog("[Warn] No home commands are enabled.");
            if (announce) message(client, "Enable /home or /t home in settings.");
            nextCycleAt = System.currentTimeMillis() + AutoHomeConfig.repeatIntervalMs();
            return;
        }

        activeCommands = List.copyOf(commands);
        commandIndex = 0;
        nextCommandIndex = 0;
        advanceCommandOnRetryTimeout = false;
        sequenceFromDeath = fromDeath;
        retryNoticeShown = false;
        bedMissingSince = 0L;
        pendingBedSlot = -1;

        addLog("[Info] Started " + (fromDeath ? "death" : "interval") + " home sequence ("
                + activeCommands.size() + " command(s)).");
        sendCurrentCommand(client, announce);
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

            state = CycleState.WAITING_FOR_MENU;
            waitingStartedAt = System.currentTimeMillis();
            bedMissingSince = 0L;
            pendingBedSlot = -1;
            retryNoticeShown = false;

            addLog("[Stat] Sent /" + command + " · total " + AutoHomeConfig.homePressCount);
            if (announce) message(client, "Sent /" + command + ". Looking for a bed...");
        } catch (RuntimeException exception) {
            addLog("[Error] /" + command + " · " + exception.getMessage());
            scheduleRetry(client, "Command send failed.");
        }
    }

    private static void advanceAfterNoMenuOrRetry(MinecraftClient client, long now) {
        if (activeCommands.size() > 1) {
            nextCommandIndex = (commandIndex + 1) % activeCommands.size();
            advanceCommandOnRetryTimeout = true;
            state = CycleState.WAITING_BEFORE_NEXT_COMMAND;
            stateDeadline = now + AutoHomeConfig.retryMs();

            if (!retryNoticeShown) {
                retryNoticeShown = true;
                addLog("[Retry] No selector from /" + activeCommands.get(commandIndex)
                        + "; trying /" + activeCommands.get(nextCommandIndex) + " in "
                        + String.format(java.util.Locale.US, "%.1f", AutoHomeConfig.retrySeconds) + "s.");
                message(client, "No menu. Trying the other home command in "
                        + AutoHomeConfig.retrySeconds + "s.");
            }
        } else {
            scheduleRetry(client, "The selector menu did not open.");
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

        if (commandIndex + 1 < activeCommands.size()) {
            commandIndex++;
            advanceCommandOnRetryTimeout = false;
            state = CycleState.WAITING_BEFORE_NEXT_COMMAND;
            stateDeadline = now + NEXT_COMMAND_DELAY_MS;
            addLog("[Info] First command completed; moving to /" + activeCommands.get(commandIndex) + ".");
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
            client.player.sendMessage(Text.literal("[Homes Client] " + text), false);
        }
        addLog("[Info] " + text);
    }
}
