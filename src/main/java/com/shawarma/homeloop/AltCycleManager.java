package com.shawarma.homeloop;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.geysermc.mcprotocollib.auth.SessionService;
import org.geysermc.mcprotocollib.network.ClientSession;
import org.geysermc.mcprotocollib.network.Session;
import org.geysermc.mcprotocollib.network.event.session.DisconnectedEvent;
import org.geysermc.mcprotocollib.network.event.session.SessionAdapter;
import org.geysermc.mcprotocollib.network.factory.ClientNetworkSessionFactory;
import org.geysermc.mcprotocollib.network.packet.Packet;
import org.geysermc.mcprotocollib.protocol.MinecraftConstants;
import org.geysermc.mcprotocollib.protocol.MinecraftProtocol;
import org.geysermc.mcprotocollib.protocol.data.game.ResourcePackStatus;
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.Hand;
import org.geysermc.mcprotocollib.protocol.data.game.inventory.ClickItemAction;
import org.geysermc.mcprotocollib.protocol.data.game.inventory.ContainerActionType;
import org.geysermc.mcprotocollib.protocol.packet.common.clientbound.ClientboundResourcePackPushPacket;
import org.geysermc.mcprotocollib.protocol.packet.common.serverbound.ServerboundResourcePackPacket;
import org.geysermc.mcprotocollib.protocol.data.game.command.CommandNode;
import org.geysermc.mcprotocollib.protocol.data.game.command.CommandType;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundCommandsPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundDisguisedChatPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundLoginPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundPlayerChatPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundRespawnPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundSystemChatPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.player.ClientboundPlayerPositionPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundContainerSetContentPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundContainerSetSlotPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundOpenScreenPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.title.ClientboundSetActionBarTextPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.ServerboundChatCommandPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.inventory.ServerboundContainerClickPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.ServerboundSetCarriedItemPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.ServerboundUseItemPacket;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class AltCycleManager {
    private static final String REGISTRATION_COMMAND = "/reg kilo kilo";
    private static final String SHOP_COMMAND = "/shop";
    private static final String TPA_ESSENTIALS_COMMAND = "/essentials:tpa mr_nelo";
    private static final String TPA_COMMAND = "/tpa mr_nelo";
    private static final PlainTextComponentSerializer PLAIN_TEXT = PlainTextComponentSerializer.plainText();
    private static final String USERNAME_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789";

    // Screenshot layout: Emerald is row 5, column 4 in a nine-column menu.
    // Slot indices are zero-based: (4 * 9) + 3 = 39.
    private static final int EMERALD_MENU_SLOT = 39;
    private static final int FIRST_HOTBAR_SLOT = 0;

    private static final long REGISTER_DELAY_MS = 1_000L;
    private static final long AFTER_REGISTER_DELAY_MS = 7_000L;
    private static final long AFTER_COMPASS_DELAY_MS = 5_000L;
    private static final long MENU_OPEN_TIMEOUT_MS = 20_000L;
    private static final long ENTRY_TIMEOUT_MS = 30_000L;
    private static final long TPA_FIRST_DELAY_MS = 8_000L;
    private static final long TPA_REPEAT_INTERVAL_MS = 8_000L;
    private static final long TPA_FINAL_WAIT_MS = 10_000L;
    private static final int MAX_TPA_ATTEMPTS = 2;
    private static final long TPA_REJECTED_WAIT_MS = 10_000L;
    private static final long BATCH_BREAK_MS = 40_000L;
    private static final long ACCOUNT_SWITCH_DELAY_MS = 2_000L;
    private static final long MAX_RESOURCE_PACK_BYTES = 128L * 1024L * 1024L;

    private enum Stage {
        IDLE,
        CONNECTING,
        WAITING_REGISTER,
        WAITING_COMPASS,
        WAITING_MENU,
        WAITING_EMERALD_DELAY,
        WAITING_ENTRY,
        WAITING_TPA
    }

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "HomeLoop-AltManager");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService resourcePackExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "HomeLoop-ResourcePack");
        thread.setDaemon(true);
        return thread;
    });
    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    private final Consumer<String> status;
    private final SecureRandom random = new SecureRandom();
    private final Set<String> usedNames = new HashSet<>();
    private final Path namesFile;
    private final Path debugFile;

    private volatile boolean running;
    private volatile boolean verboseDebug;
    private ClientSession session;
    private ScheduledFuture<?> stageTimeout;
    private Stage stage = Stage.IDLE;

    private String host;
    private int port;
    private String currentUsername;

    private int completedInBatch;
    private int currentMenuId = -1;
    private int currentMenuStateId;
    private int currentMenuSlotCount;
    private int sequence;

    private boolean loginSeen;
    private boolean itemUsed;
    private boolean menuOpened;
    private boolean emeraldClickReady;
    private boolean menuContentsSeen;
    private boolean menuSlotClicked;
    private boolean entryDetected;
    private boolean teleportDetected;
    private boolean tpaSent;
    private boolean tpaResponseSeen;
    private boolean tpaCommandTreeSeen;
    private boolean tpaCommandListed;
    private boolean tpaCommandRejected;
    private boolean tpaContextLost;
    private int tpaAttemptsSent;
    private String lastTpaResponse = "";
    private String lastTpaResponseSource = "";
    private String activeDiagnosticCommand = "";
    private ScheduledFuture<?> tpaRetryFuture;
    private ScheduledFuture<?> tpaFinishFuture;

    public AltCycleManager(Path configDirectory, Consumer<String> status) {
        this.status = status;
        this.namesFile = configDirectory.resolve("homeloop-alt-used-names.txt");
        this.debugFile = configDirectory.resolve("homeloop-alt-debug.log");
        loadUsedNames();
    }

    public boolean isRunning() {
        return running;
    }

    public void setVerboseDebug(boolean enabled) {
        scheduler.execute(() -> {
            verboseDebug = enabled;
            String message = enabled
                    ? "Live diagnostics enabled. Incoming server messages and packet events will be shown."
                    : "Live diagnostics disabled.";
            status.accept(message);
            trace(message);
        });
    }

    public void start(String serverAddress) {
        if (running) {
            return;
        }

        running = true;
        scheduler.execute(() -> {
            if (!running) {
                return;
            }

            try {
                InetSocketAddress address = parseAddress(serverAddress);
                host = address.getHostString();
                port = address.getPort();
            } catch (RuntimeException exception) {
                running = false;
                status.accept("Invalid server address: " + serverAddress);
                trace("START FAILED: " + safeMessage(exception));
                return;
            }

            completedInBatch = 0;
            trace("=== Alt Manager build 1.2.4 ===");
            status.accept("Alt cycle started for " + host + ":" + port + ".");
            trace("Alt cycle started for " + host + ":" + port + ".");
            connectNext();
        });
    }

    public void stop() {
        if (!running) {
            return;
        }

        running = false;
        scheduler.execute(() -> {
            cancelStageTimeout();
            disconnectCurrent("Alt cycle stopped.");
            stage = Stage.IDLE;
            status.accept("Alt cycle stopped.");
            trace("Alt cycle stopped by user.");
        });
    }

    private void connectNext() {
        if (!running) {
            return;
        }

        resetAccountState();
        currentUsername = generateUniqueUsername();
        stage = Stage.CONNECTING;
        String accountMessage = "Account " + (completedInBatch + 1) + "/5: connecting as " + currentUsername + ".";
        status.accept(accountMessage);
        trace(accountMessage);

        try {
            MinecraftProtocol protocol = new MinecraftProtocol(currentUsername);
            ClientSession nextSession = ClientNetworkSessionFactory.factory()
                    .setRemoteSocketAddress(new InetSocketAddress(host, port))
                    .setProtocol(protocol)
                    .create();

            nextSession.setFlag(MinecraftConstants.SESSION_SERVICE_KEY, new SessionService());
            session = nextSession;

            nextSession.addListener(new SessionAdapter() {
                @Override
                public void packetReceived(Session source, Packet packet) {
                    scheduler.execute(() -> {
                        if (running && session == source) {
                            handlePacket(source, packet);
                        }
                    });
                }

                @Override
                public void disconnected(DisconnectedEvent event) {
                    scheduler.execute(() -> {
                        if (running && session == nextSession) {
                            fail("Disconnected before the account finished. Server reason: " + event.getReason());
                        }
                    });
                }
            });

            timeoutAfter(30_000L, Stage.CONNECTING,
                    () -> fail("Connection timed out. The server may reject offline-mode accounts or be unreachable."));
            nextSession.connect();
        } catch (Exception exception) {
            fail("Could not connect: " + safeMessage(exception));
        }
    }

    private void handlePacket(Session source, Packet packet) {
        if (packet instanceof ClientboundResourcePackPushPacket packPacket) {
            handleResourcePack(source, packPacket);
            return;
        }

        if (packet instanceof ClientboundLoginPacket) {
            handleLogin();
            return;
        }

        if (packet instanceof ClientboundSystemChatPacket chatPacket) {
            handleChat(chatPacket);
            return;
        }

        if (packet instanceof ClientboundDisguisedChatPacket chatPacket) {
            handleChat(chatPacket);
            return;
        }

        if (packet instanceof ClientboundPlayerChatPacket chatPacket) {
            handleChat(chatPacket);
            return;
        }

        if (packet instanceof ClientboundSetActionBarTextPacket actionBarPacket) {
            handleActionBar(actionBarPacket);
            return;
        }

        if (packet instanceof ClientboundCommandsPacket commandsPacket) {
            handleCommands(commandsPacket);
            return;
        }

        if (packet instanceof ClientboundOpenScreenPacket openScreenPacket) {
            if (stage == Stage.WAITING_MENU) {
                currentMenuId = openScreenPacket.getContainerId();
                currentMenuStateId = 0;
                currentMenuSlotCount = 0;
                menuOpened = true;
                menuContentsSeen = false;
                stage = Stage.WAITING_EMERALD_DELAY;

                String message = "Selector menu opened (container " + currentMenuId + "). Waiting 5 seconds before clicking slot 39.";
                status.accept(message);
                trace(message);

                timeoutAfter(12_000L, Stage.WAITING_EMERALD_DELAY,
                        () -> fail("Selector opened, but its inventory contents were not received in time."));

                if (emeraldClickReady && menuContentsSeen) {
                    clickFixedEmeraldSlot();
                }
            } else if (stage == Stage.WAITING_TPA && tpaSent) {
                String message = "SERVER OPEN SCREEN after command [" + activeDiagnosticCommand
                        + "]: container " + openScreenPacket.getContainerId() + ".";
                trace(message);
                if (SHOP_COMMAND.equals(activeDiagnosticCommand)) {
                    status.accept("SHOP CHECK: /shop opened a server menu (container "
                            + openScreenPacket.getContainerId() + ").");
                }
            }
            return;
        }

        if (packet instanceof ClientboundContainerSetContentPacket contentPacket) {
            handleContainerContents(contentPacket);
            return;
        }

        if (packet instanceof ClientboundContainerSetSlotPacket slotPacket) {
            handleContainerSlot(slotPacket);
            return;
        }

        if (packet instanceof ClientboundRespawnPacket) {
            if (stage == Stage.WAITING_TPA && menuSlotClicked) {
                trace("Respawn packet received after selector click; not treating it alone as game-mode entry.");
            }
            return;
        }

        if (packet instanceof ClientboundPlayerPositionPacket) {
            if (stage == Stage.WAITING_TPA && menuSlotClicked) {
                trace("Player position update received after selector click; it may belong to the server queue, so it is not an entry signal.");
            }
        }
    }

    private void handleLogin() {
        if (loginSeen || session == null) {
            return;
        }

        loginSeen = true;
        cancelStageTimeout();
        stage = Stage.WAITING_REGISTER;
        String message = currentUsername + " joined. Sending /reg kilo kilo.";
        status.accept(message);
        trace(message);

        scheduler.schedule(() -> {
            if (!running || session == null || stage != Stage.WAITING_REGISTER) {
                return;
            }

            sendChatCommand(session, REGISTRATION_COMMAND);
            stage = Stage.WAITING_COMPASS;
            status.accept("Registration command sent. Waiting 7 seconds before using hotbar slot 1.");
            trace("Sent /reg kilo kilo. Seven-second wait started.");

            timeoutAfter(25_000L, Stage.WAITING_COMPASS,
                    () -> fail("Registration was sent, but the next step did not complete. Check the /reg command and server response."));

            scheduler.schedule(() -> {
                if (!running || session == null || stage != Stage.WAITING_COMPASS || itemUsed) {
                    return;
                }

                itemUsed = true;
                session.send(new ServerboundSetCarriedItemPacket(FIRST_HOTBAR_SLOT));
                trace("Selected hotbar slot 1 (protocol slot 0).");

                scheduler.schedule(() -> {
                    if (!running || session == null || stage != Stage.WAITING_COMPASS) {
                        return;
                    }

                    // ServerboundUseItemPacket performs the main-hand right-click/use action.
                    session.send(new ServerboundUseItemPacket(Hand.MAIN_HAND, sequence++, 0.0f, 0.0f));
                    stage = Stage.WAITING_MENU;
                    status.accept("Used the item in hotbar slot 1 with right-click. Waiting 5 seconds before clicking slot 39.");
                    trace("Sent main-hand use packet for hotbar slot 1. Five-second Emerald timer started.");
                    timeoutAfter(MENU_OPEN_TIMEOUT_MS, Stage.WAITING_MENU,
                            () -> fail("Right-click was sent, but no selector menu opened. Check the first hotbar item and server menu."));

                    scheduler.schedule(() -> {
                        if (!running || session == null
                                || (stage != Stage.WAITING_MENU && stage != Stage.WAITING_EMERALD_DELAY)) {
                            return;
                        }

                        emeraldClickReady = true;
                        trace("Five seconds after using hotbar slot 1 have elapsed.");
                        if (stage == Stage.WAITING_EMERALD_DELAY && menuContentsSeen) {
                            clickFixedEmeraldSlot();
                        }
                    }, AFTER_COMPASS_DELAY_MS, TimeUnit.MILLISECONDS);
                }, 350L, TimeUnit.MILLISECONDS);
            }, AFTER_REGISTER_DELAY_MS, TimeUnit.MILLISECONDS);
        }, REGISTER_DELAY_MS, TimeUnit.MILLISECONDS);
    }

    private void handleChat(ClientboundSystemChatPacket packet) {
        handleServerMessage(PLAIN_TEXT.serialize(packet.getContent()), "SYSTEM CHAT");
    }

    private void handleChat(ClientboundDisguisedChatPacket packet) {
        handleServerMessage(PLAIN_TEXT.serialize(packet.getMessage()), "DISGUISED CHAT");
    }

    private void handleChat(ClientboundPlayerChatPacket packet) {
        String message = packet.getUnsignedContent() == null
                ? packet.getContent()
                : PLAIN_TEXT.serialize(packet.getUnsignedContent());
        handleServerMessage(message, "PLAYER CHAT");
    }

    private void handleActionBar(ClientboundSetActionBarTextPacket packet) {
        String message = PLAIN_TEXT.serialize(packet.getText()).trim();
        if (message.isEmpty()) {
            return;
        }

        trace("SERVER ACTION BAR: " + message);
        String lowerMessage = message.toLowerCase(Locale.ROOT);

        if (tpaSent && isTpaResponseMessage(lowerMessage)) {
            reportTpaResponse("Action Bar", message, lowerMessage);
        }

        if (stage == Stage.WAITING_TPA && menuSlotClicked && !tpaSent
                && isSpawnConfirmation(lowerMessage)) {
            markEntered("action bar: " + message);
        }
    }

    private void handleCommands(ClientboundCommandsPacket packet) {
        CommandNode[] nodes = packet.getNodes();
        int rootIndex = packet.getFirstNodeIndex();
        if (nodes == null || rootIndex < 0 || rootIndex >= nodes.length || nodes[rootIndex] == null) {
            trace("SERVER COMMAND TREE: invalid root node received.");
            return;
        }

        Set<String> rootCommands = new TreeSet<>();
        for (int childIndex : nodes[rootIndex].getChildIndices()) {
            if (childIndex < 0 || childIndex >= nodes.length) {
                continue;
            }

            CommandNode child = nodes[childIndex];
            if (child != null && child.getType() == CommandType.LITERAL
                    && child.getName() != null && !child.getName().isBlank()) {
                rootCommands.add(child.getName().toLowerCase(Locale.ROOT));
            }
        }

        boolean tpaWasListed = tpaCommandTreeSeen && tpaCommandListed;
        tpaCommandTreeSeen = true;
        tpaCommandListed = rootCommands.contains("tpa");
        String availability = tpaCommandListed ? "AVAILABLE" : "NOT LISTED";
        String commandTreeLine = "SERVER COMMAND TREE: /tpa " + availability
                + "; top-level commands=" + String.join(", ", rootCommands);
        trace(commandTreeLine);

        if (stage == Stage.WAITING_TPA && tpaWasListed && !tpaCommandListed && !tpaContextLost) {
            tpaContextLost = true;
            if (tpaRetryFuture != null) {
                tpaRetryFuture.cancel(false);
                tpaRetryFuture = null;
            }

            String message = "TPA command disappeared from the server command list. The account likely returned to the lobby; stopping queued TPA attempts.";
            status.accept(message);
            trace("TPA RETRIES STOPPED: command tree changed from GenPvP to a context without /tpa.");
            if (session != null) {
                scheduleTpaFinish(session, TPA_REJECTED_WAIT_MS);
            }
        } else if (stage == Stage.WAITING_TPA && !tpaCommandListed) {
            status.accept("Server command list does not show /tpa for this account/game mode.");
        }
    }

    private void reportTpaResponse(String source, String fullMessage, String lowerMessage) {
        String response = fullMessage == null ? "" : fullMessage.trim();
        if (response.isEmpty()) {
            return;
        }

        tpaResponseSeen = true;
        lastTpaResponse = response;
        lastTpaResponseSource = source;

        String commandLine = "COMMAND SENT: " + activeDiagnosticCommand;
        String responseLine = "FULL SERVER RESPONSE (" + source + "): " + response;
        status.accept(commandLine);
        status.accept(responseLine);
        trace("SERVER RESPONSE: command=[" + activeDiagnosticCommand + "] source=[" + source
                + "] full_message=[" + response + "]");

        if (isVerificationMessage(lowerMessage)) {
            tpaCommandRejected = true;
            cancelPendingTpaRetry();
            status.accept("SERVER VERIFICATION DETECTED (" + source + "): " + response
                    + ". Automation stopped; complete any required check manually.");
            trace("TPA STOPPED: server verification/security challenge detected; no bypass or automatic re-entry will be attempted.");
            if (session != null) {
                scheduleTpaFinish(session, TPA_REJECTED_WAIT_MS);
            }
            return;
        }

        if (isTimeoutMessage(lowerMessage)) {
            tpaCommandRejected = true;
            cancelPendingTpaRetry();
            status.accept("SERVER TIMEOUT DETECTED (" + source + "): " + response
                    + ". Automation stopped; check server/proxy logs for the timeout source.");
            trace("TPA STOPPED: server returned a timeout message; automatic re-entry is disabled.");
            if (session != null) {
                scheduleTpaFinish(session, 2_000L);
            }
            return;
        }

        if (isUnknownCommandMessage(lowerMessage) && TPA_COMMAND.equals(activeDiagnosticCommand)) {
            tpaCommandRejected = true;
            cancelPendingTpaRetry();

            status.accept("The server does not recognize " + TPA_COMMAND
                    + ". Remaining automatic TPA repeats have been stopped.");
            trace("TPA RETRIES STOPPED: server returned an unknown-command error for " + TPA_COMMAND);

            if (tpaAttemptsSent < MAX_TPA_ATTEMPTS && session != null) {
                ClientSession selectedSession = session;
                scheduleTpaFinish(selectedSession, TPA_REJECTED_WAIT_MS);
            }
        }
    }

    private void cancelPendingTpaRetry() {
        if (tpaRetryFuture != null) {
            tpaRetryFuture.cancel(false);
            tpaRetryFuture = null;
        }
    }

    private void scheduleTpaFinish(ClientSession selectedSession, long delayMs) {
        if (tpaFinishFuture != null) {
            tpaFinishFuture.cancel(false);
        }
        tpaFinishFuture = scheduler.schedule(
                () -> finishTpaSequence(selectedSession),
                delayMs,
                TimeUnit.MILLISECONDS
        );
    }

    private void handleServerMessage(String rawMessage, String source) {
        String message = rawMessage == null ? "" : rawMessage.trim();
        if (message.isEmpty()) {
            return;
        }

        String lowerMessage = message.toLowerCase(Locale.ROOT);
        trace("SERVER " + source + ": " + message);

        if (tpaSent) {
            if ("PLAYER CHAT".equals(source)) {
                trace("POST-DIAGNOSTIC PLAYER CHAT (not treated as command output): " + message);
            } else {
                status.accept("SERVER MESSAGE after " + activeDiagnosticCommand + " (" + source + "): " + message);
                trace("SERVER MESSAGE AFTER COMMAND [" + activeDiagnosticCommand + "] (" + source + "): " + message);
                if (isTpaResponseMessage(lowerMessage)) {
                    reportTpaResponse(source, message, lowerMessage);
                }
            }
        }

        if ((stage == Stage.WAITING_REGISTER || stage == Stage.WAITING_COMPASS)
                && isAlreadyRegistered(lowerMessage)) {
            fail("The generated test username is already registered on this server. This one-account diagnostic stopped without creating another account.");
            return;
        }

        if (stage == Stage.WAITING_REGISTER || stage == Stage.WAITING_COMPASS) {
            if (isRegistrationFailure(lowerMessage)) {
                fail("Registration response indicates a problem: " + message);
                return;
            }
        }

        if (stage == Stage.WAITING_TPA && isEntryMessage(lowerMessage)) {
            markEntered("server chat message: " + message);
        }
    }

    private void handleContainerContents(ClientboundContainerSetContentPacket packet) {
        if (stage == Stage.WAITING_TPA && tpaSent) {
            String message = "SERVER INVENTORY CONTENT after command [" + activeDiagnosticCommand
                    + "]: container " + packet.getContainerId()
                    + ", slots " + packet.getItems().length + ", state " + packet.getStateId() + ".";
            trace(message);
            if (SHOP_COMMAND.equals(activeDiagnosticCommand)) {
                status.accept("SHOP CHECK: server sent shop/menu inventory data (" + packet.getItems().length + " slots).");
            }
            return;
        }

        if (stage != Stage.WAITING_EMERALD_DELAY || packet.getContainerId() != currentMenuId) {
            return;
        }

        currentMenuStateId = packet.getStateId();
        currentMenuSlotCount = packet.getItems().length;
        menuContentsSeen = true;
        trace("Selector inventory received: " + currentMenuSlotCount + " slots; state id " + currentMenuStateId + ".");

        if (currentMenuSlotCount <= EMERALD_MENU_SLOT) {
            fail("Selector inventory has only " + currentMenuSlotCount + " slots. Fixed slot 39 does not exist.");
            return;
        }

        if (emeraldClickReady) {
            clickFixedEmeraldSlot();
        }
    }

    private void handleContainerSlot(ClientboundContainerSetSlotPacket packet) {
        if (stage == Stage.WAITING_EMERALD_DELAY && packet.getContainerId() == currentMenuId) {
            currentMenuStateId = packet.getStateId();
            trace("Selector slot update received for slot " + packet.getSlot() + ", state id " + currentMenuStateId + ".");
        } else if (stage == Stage.WAITING_TPA && tpaSent) {
            trace("SERVER INVENTORY SLOT UPDATE after command [" + activeDiagnosticCommand
                    + "]: container " + packet.getContainerId() + ", slot " + packet.getSlot() + ".");
        }
    }

    private void clickFixedEmeraldSlot() {
        if (!running || session == null || menuSlotClicked || currentMenuId < 0
                || !emeraldClickReady || !menuContentsSeen) {
            return;
        }

        if (currentMenuSlotCount <= EMERALD_MENU_SLOT) {
            fail("The selector does not contain slot 39. Received " + currentMenuSlotCount + " slots.");
            return;
        }

        menuSlotClicked = true;
        session.send(new ServerboundContainerClickPacket(
                currentMenuId,
                currentMenuStateId,
                EMERALD_MENU_SLOT,
                ContainerActionType.CLICK_ITEM,
                ClickItemAction.LEFT_CLICK,
                null,
                Map.of()
        ));

        stage = Stage.WAITING_TPA;
        String message = "Clicked fixed selector slot 39. Waiting for the destination spawn/welcome signal or resource-pack completion before sending /tpa mr_nelo.";
        status.accept(message);
        trace(message);
        timeoutAfter(ENTRY_TIMEOUT_MS, Stage.WAITING_TPA,
                () -> fail("Selector slot 39 was clicked, but no destination-entry signal arrived. No TPA command was sent."));
    }

    private void markEntered(String detectedBy) {
        if (!running || session == null || stage != Stage.WAITING_TPA || !menuSlotClicked || tpaSent) {
            return;
        }

        teleportDetected = true;
        cancelStageTimeout();
        String message = "Destination entry confirmed (" + detectedBy + "). Sending /shop first, then testing /essentials:tpa and /tpa.";
        status.accept(message);
        trace(message);
        ClientSession selectedSession = session;
        scheduler.schedule(() -> sendShopDiagnostic(selectedSession), 2_000L, TimeUnit.MILLISECONDS);
    }

    private void sendShopDiagnostic(ClientSession selectedSession) {
        if (!running || session != selectedSession || stage != Stage.WAITING_TPA
                || tpaCommandRejected || tpaContextLost) return;
        if (!selectedSession.isConnected()) {
            fail("Connection closed before the /shop diagnostic could be sent.");
            return;
        }
        try {
            activeDiagnosticCommand = SHOP_COMMAND;
            sendChatCommand(selectedSession, SHOP_COMMAND);
            tpaSent = true;
            status.accept("Diagnostic 1/3 sent: /shop. Waiting 3 seconds before the first TPA syntax test.");
            trace("DIAGNOSTIC COMMAND SENT: /shop");
            scheduler.schedule(() -> sendTpaAttempt(selectedSession), 3_000L, TimeUnit.MILLISECONDS);
        } catch (RuntimeException exception) {
            fail("Could not send /shop diagnostic: " + safeMessage(exception));
        }
    }

    private void sendTpaAttempt(ClientSession selectedSession) {
        if (!running || session != selectedSession || stage != Stage.WAITING_TPA
                || tpaCommandRejected || tpaContextLost
                || (tpaCommandTreeSeen && !tpaCommandListed)
                || tpaAttemptsSent >= MAX_TPA_ATTEMPTS) return;
        if (selectedSession == null || !selectedSession.isConnected()) {
            fail("Connection closed before the next TPA syntax test could be sent.");
            return;
        }
        String command = tpaAttemptsSent == 0 ? TPA_ESSENTIALS_COMMAND : TPA_COMMAND;
        try {
            activeDiagnosticCommand = command;
            sendChatCommand(selectedSession, command);
            tpaAttemptsSent++;
            String sent = "TPA syntax test " + tpaAttemptsSent + "/" + MAX_TPA_ATTEMPTS
                    + " sent: " + command + " from " + currentUsername + ".";
            status.accept(sent);
            trace("DIAGNOSTIC COMMAND SENT: " + command + " (" + tpaAttemptsSent + "/" + MAX_TPA_ATTEMPTS + ")");
            if (tpaAttemptsSent < MAX_TPA_ATTEMPTS) {
                tpaRetryFuture = scheduler.schedule(() -> sendTpaAttempt(selectedSession),
                        TPA_REPEAT_INTERVAL_MS, TimeUnit.MILLISECONDS);
                return;
            }
            status.accept("Both TPA syntax tests sent. Keeping the session open for 10 seconds to capture replies.");
            trace("Both TPA syntax tests sent. Waiting 10 seconds for server replies.");
            scheduleTpaFinish(selectedSession, TPA_FINAL_WAIT_MS);
        } catch (RuntimeException exception) {
            fail("Could not send " + command + ": " + safeMessage(exception));
        }
    }

    private void finishTpaSequence(ClientSession selectedSession) {
        if (!running || session != selectedSession) {
            return;
        }

        if (tpaResponseSeen) {
            status.accept("Last response to " + TPA_COMMAND + " (" + lastTpaResponseSource + "): " + lastTpaResponse);
            trace("TPA sequence finished with server response: " + lastTpaResponse);
        } else {
            status.accept("No TPA response was detected for " + TPA_COMMAND + ". See homeloop-alt-debug.log.");
            trace("TPA sequence finished without a recognized server response.");
        }

        if (tpaContextLost) {
            status.accept("TPA retries stopped because the server moved this session out of the game mode where /tpa was available.");
            trace("TPA sequence finished after the command tree changed to a server without /tpa.");
        } else if (tpaCommandTreeSeen && !tpaCommandListed) {
            status.accept("The server command tree did not list /tpa for this account/game mode.");
            trace("Server command tree confirms /tpa is not listed for this session.");
        }

        running = false;
        cancelStageTimeout();
        disconnectCurrent(tpaContextLost
                ? "TPA command became unavailable after server transition."
                : "TPA diagnostic completed.");
        stage = Stage.IDLE;
    }

    private void handleResourcePack(Session source, ClientboundResourcePackPushPacket packet) {
        String message = "Server offered a resource pack. Automatically accepting it.";
        status.accept(message);
        trace(message + " URL: " + packet.getUrl());

        source.send(new ServerboundResourcePackPacket(packet.getId(), ResourcePackStatus.ACCEPTED));

        resourcePackExecutor.execute(() -> {
            Path downloadedFile = null;
            try {
                URI uri = URI.create(packet.getUrl());
                String scheme = uri.getScheme();
                if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                    throw new IOException("Resource pack URL must use HTTP or HTTPS.");
                }

                HttpRequest request = HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(90))
                        .header("User-Agent", "HomeLoop-AltManager/1.1.2")
                        .GET()
                        .build();

                HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    response.body().close();
                    throw new IOException("Resource pack download returned HTTP " + response.statusCode() + ".");
                }

                downloadedFile = Files.createTempFile("homeloop-resource-pack-", ".zip");
                MessageDigest digest = MessageDigest.getInstance("SHA-1");
                long total = 0L;

                try (InputStream input = response.body();
                     OutputStream output = Files.newOutputStream(downloadedFile)) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = input.read(buffer)) != -1) {
                        total += read;
                        if (total > MAX_RESOURCE_PACK_BYTES) {
                            throw new IOException("Resource pack exceeds the 128 MiB safety limit.");
                        }
                        digest.update(buffer, 0, read);
                        output.write(buffer, 0, read);
                    }
                }

                String expectedHash = packet.getHash() == null ? "" : packet.getHash().trim().toLowerCase(Locale.ROOT);
                String actualHash = HexFormat.of().formatHex(digest.digest());
                if (!expectedHash.isEmpty() && !expectedHash.equals(actualHash)) {
                    throw new IOException("Resource pack SHA-1 mismatch.");
                }

                final long downloadedBytes = total;
                scheduler.execute(() -> {
                    if (running && session == source) {
                        source.send(new ServerboundResourcePackPacket(packet.getId(), ResourcePackStatus.DOWNLOADED));
                        source.send(new ServerboundResourcePackPacket(packet.getId(), ResourcePackStatus.SUCCESSFULLY_LOADED));
                        trace("Resource pack downloaded and acknowledged (" + downloadedBytes + " bytes).");
                        if (stage == Stage.WAITING_TPA && menuSlotClicked && !tpaSent) {
                            trace("Resource pack is loaded; waiting for the actual spawn confirmation before sending /tpa.");
                        }
                    }
                });
            } catch (Exception exception) {
                String error = "Resource pack could not be downloaded: " + safeMessage(exception);
                scheduler.execute(() -> {
                    if (session == source) {
                        source.send(new ServerboundResourcePackPacket(packet.getId(), ResourcePackStatus.FAILED_DOWNLOAD));
                        trace(error);
                        status.accept(error);
                    }
                });
            } finally {
                if (downloadedFile != null) {
                    try {
                        Files.deleteIfExists(downloadedFile);
                    } catch (IOException ignored) {
                        // The temporary pack is disposable after its status is sent.
                    }
                }
            }
        });
    }

    private void continueWithNext(long delayMs, boolean startNewBatch) {
        if (!running) {
            return;
        }

        cancelStageTimeout();
        disconnectCurrent("Switching alt accounts.");

        if (startNewBatch) {
            status.accept("Five accounts completed. Waiting 40 seconds before the next batch.");
            trace("Five accounts completed. Waiting 40 seconds before the next batch.");
            scheduler.schedule(() -> {
                if (!running) {
                    return;
                }
                completedInBatch = 0;
                status.accept("Starting a new batch of five fresh usernames.");
                connectNext();
            }, BATCH_BREAK_MS, TimeUnit.MILLISECONDS);
        } else {
            scheduler.schedule(() -> {
                if (running) {
                    connectNext();
                }
            }, delayMs, TimeUnit.MILLISECONDS);
        }
    }

    private void fail(String reason) {
        if (!running) {
            return;
        }

        String detail = "Alt account " + currentUsername + " failed at stage " + stage + ": " + reason
                + " [menuOpened=" + menuOpened
                + ", menuContentsSeen=" + menuContentsSeen
                + ", menuSlotCount=" + currentMenuSlotCount
                + ", clickedSlot39=" + menuSlotClicked
                + ", teleportDetected=" + teleportDetected
                + ", tpaSent=" + tpaSent + "]";
        running = false;
        cancelStageTimeout();
        disconnectCurrent("Alt manager stopped after an error.");
        stage = Stage.IDLE;
        status.accept(detail);
        trace(detail);
    }

    private void disconnectCurrent(String reason) {
        ClientSession oldSession = session;
        session = null;
        if (oldSession != null && oldSession.isConnected()) {
            oldSession.disconnect(Component.text(reason));
        }
    }

    private void resetAccountState() {
        cancelStageTimeout();
        stage = Stage.CONNECTING;
        currentMenuId = -1;
        currentMenuStateId = 0;
        currentMenuSlotCount = 0;
        sequence = 0;
        loginSeen = false;
        itemUsed = false;
        menuOpened = false;
        emeraldClickReady = false;
        menuContentsSeen = false;
        menuSlotClicked = false;
        entryDetected = false;
        teleportDetected = false;
        tpaSent = false;
        tpaResponseSeen = false;
        tpaCommandTreeSeen = false;
        tpaCommandListed = false;
        tpaCommandRejected = false;
        tpaContextLost = false;
        tpaAttemptsSent = 0;
        activeDiagnosticCommand = "";
        lastTpaResponse = "";
        lastTpaResponseSource = "";
        tpaRetryFuture = null;
        tpaFinishFuture = null;
    }

    private void timeoutAfter(long delayMs, Stage expectedStage, Runnable action) {
        cancelStageTimeout();
        stageTimeout = scheduler.schedule(() -> {
            if (running && stage == expectedStage) {
                action.run();
            }
        }, delayMs, TimeUnit.MILLISECONDS);
    }

    private void cancelStageTimeout() {
        if (stageTimeout != null) {
            stageTimeout.cancel(false);
            stageTimeout = null;
        }
    }

    private void trace(String message) {
        String line = "[" + currentUsername + "][" + stage + "] " + message;
        try {
            Files.createDirectories(debugFile.getParent());
            Files.writeString(
                    debugFile,
                    line + System.lineSeparator(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND
            );
        } catch (IOException ignored) {
            // Diagnostics must not interrupt the account cycle.
        }

        if (verboseDebug) {
            System.out.println("[Alt Manager] " + line);
            status.accept("DEBUG: " + line);
        }
    }

    private String generateUniqueUsername() {
        while (true) {
            int length = 5 + random.nextInt(5);
            StringBuilder name = new StringBuilder(length);
            for (int i = 0; i < length; i++) {
                name.append(USERNAME_CHARS.charAt(random.nextInt(USERNAME_CHARS.length())));
            }

            String candidate = name.toString();
            if (usedNames.add(candidate)) {
                saveUsedName(candidate);
                return candidate;
            }
        }
    }

    private void loadUsedNames() {
        try {
            Files.createDirectories(namesFile.getParent());
            if (Files.exists(namesFile)) {
                for (String line : Files.readAllLines(namesFile, StandardCharsets.UTF_8)) {
                    String name = line.trim();
                    if (!name.isEmpty()) {
                        usedNames.add(name);
                    }
                }
            }
        } catch (IOException exception) {
            status.accept("Could not load saved usernames: " + safeMessage(exception));
        }
    }

    private void saveUsedName(String name) {
        try {
            Files.writeString(
                    namesFile,
                    name + System.lineSeparator(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND
            );
        } catch (IOException exception) {
            status.accept("Could not save username history: " + safeMessage(exception));
        }
    }

    private static boolean isAlreadyRegistered(String message) {
        return message.contains("already registered")
                || message.contains("already exists")
                || message.contains("already taken")
                || message.contains("account is registered")
                || message.contains("مسجل بالفعل")
                || message.contains("مسجل مسبق")
                || message.contains("الاسم مستخدم");
    }

    private static boolean isRegistrationFailure(String message) {
        return message.contains("usage:")
                || message.contains("invalid password")
                || message.contains("password is too")
                || message.contains("registration failed")
                || message.contains("could not register")
                || message.contains("please register");
    }

    private void sendChatCommand(ClientSession targetSession, String command) {
        String normalized = stripLeadingSlash(command);
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("Chat command cannot be empty.");
        }

        trace("OUTGOING COMMAND: " + command + " [protocol payload: " + normalized + "]");
        targetSession.send(new ServerboundChatCommandPacket(normalized));
    }

    private static String stripLeadingSlash(String command) {
        String normalized = command == null ? "" : command.trim();
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        return normalized;
    }

    private static boolean isSpawnConfirmation(String message) {
        return message.startsWith("spawned")
                || message.contains("spawned.")
                || message.contains("you spawned")
                || message.contains("spawned at")
                || message.contains("spawn successful")
                || message.contains("spawn complete");
    }

    private static boolean isTimeoutMessage(String message) {
        return message.equals("timed out")
                || message.contains("connection timed out")
                || message.contains("server timed out")
                || message.contains("session timed out");
    }

    private static boolean isVerificationMessage(String message) {
        return message.contains("captcha")
                || message.contains("verification required")
                || message.contains("verify that you are human")
                || message.contains("verify you are human")
                || message.contains("anti-bot")
                || message.contains("antibot")
                || message.contains("bot verification")
                || message.contains("security verification")
                || message.contains("complete the verification");
    }

    private static boolean isUnknownCommandMessage(String message) {
        return message.contains("unknown command")
                || message.contains("unknown or incomplete command")
                || message.contains("unknown argument");
    }

    private static boolean isTpaResponseMessage(String message) {
        return isUnknownCommandMessage(message)
                || message.contains("teleport request sent")
                || message.contains("request sent to")
                || message.contains("sent a teleport request")
                || message.contains("has been sent")
                || message.contains("accepted your teleport")
                || message.contains("denied your teleport")
                || message.contains("request was denied")
                || message.contains("player is not online")
                || message.contains("player not found")
                || message.contains("teleport requests are disabled")
                || message.contains("you cannot teleport")
                || message.contains("you don't have permission")
                || message.contains("no permission")
                || message.contains("unknown command")
                || message.contains("cooldown")
                || isTimeoutMessage(message)
                || isVerificationMessage(message);
    }

    private boolean isEntryMessage(String message) {
        String username = currentUsername == null ? "" : currentUsername.toLowerCase(Locale.ROOT);
        return message.contains("welcome " + username + " to ")
                || message.contains(username + " joined the game")
                || message.contains("تم دخولك إلى اللعبة")
                || message.contains("تم دخولك الى اللعبة");
    }

    private static InetSocketAddress parseAddress(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Server address is empty.");
        }

        String input = value.trim();
        String parsedHost = input;
        int parsedPort = 25565;

        if (input.startsWith("[")) {
            int closingBracket = input.indexOf(']');
            if (closingBracket < 0) {
                throw new IllegalArgumentException("Invalid IPv6 server address.");
            }
            parsedHost = input.substring(1, closingBracket);
            if (closingBracket + 1 < input.length() && input.charAt(closingBracket + 1) == ':') {
                parsedPort = Integer.parseInt(input.substring(closingBracket + 2));
            }
        } else {
            int colon = input.lastIndexOf(':');
            if (colon > 0 && input.indexOf(':') == colon) {
                parsedHost = input.substring(0, colon);
                parsedPort = Integer.parseInt(input.substring(colon + 1));
            }
        }

        if (parsedHost.isBlank() || parsedPort < 1 || parsedPort > 65535) {
            throw new IllegalArgumentException("Invalid host or port.");
        }
        return new InetSocketAddress(parsedHost, parsedPort);
    }

    private static String safeMessage(Throwable throwable) {
        String message = throwable.getMessage();
        return message == null || message.isBlank()
                ? throwable.getClass().getSimpleName()
                : message;
    }
}
