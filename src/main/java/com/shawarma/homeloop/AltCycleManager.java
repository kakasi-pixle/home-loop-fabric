package com.shawarma.homeloop;

import net.kyori.adventure.text.Component;
import org.geysermc.mcprotocollib.auth.SessionService;
import org.geysermc.mcprotocollib.network.ClientSession;
import org.geysermc.mcprotocollib.network.Session;
import org.geysermc.mcprotocollib.network.event.session.DisconnectedEvent;
import org.geysermc.mcprotocollib.network.event.session.SessionAdapter;
import org.geysermc.mcprotocollib.network.factory.ClientNetworkSessionFactory;
import org.geysermc.mcprotocollib.network.packet.Packet;
import org.geysermc.mcprotocollib.protocol.MinecraftConstants;
import org.geysermc.mcprotocollib.protocol.MinecraftProtocol;
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.Hand;
import org.geysermc.mcprotocollib.protocol.data.game.inventory.ClickItemAction;
import org.geysermc.mcprotocollib.protocol.data.game.inventory.ContainerActionType;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundLoginPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundRespawnPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundSystemChatPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.player.ClientboundPlayerPositionPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundContainerSetContentPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundContainerSetSlotPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundOpenScreenPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.ServerboundChatCommandPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.inventory.ServerboundContainerClickPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.ServerboundSetCarriedItemPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.ServerboundUseItemPacket;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class AltCycleManager {
    private static final String REGISTRATION_COMMAND = "reg kilo kilo";
    private static final String TPA_COMMAND = "tpa mr_nelo";
    private static final String USERNAME_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789";

    // Screenshot layout: Emerald is row 5, column 4 in a nine-column menu.
    // Slot indices are zero-based: (4 * 9) + 3 = 39.
    private static final int EMERALD_MENU_SLOT = 39;
    private static final int FIRST_HOTBAR_SLOT = 0;

    private static final long REGISTER_DELAY_MS = 1_200L;
    private static final long USE_FIRST_SLOT_DELAY_MS = 1_000L;
    private static final long MENU_TIMEOUT_MS = 20_000L;
    private static final long ENTRY_TIMEOUT_MS = 18_000L;
    private static final long BATCH_BREAK_MS = 40_000L;
    private static final long ACCOUNT_SWITCH_DELAY_MS = 2_000L;

    private enum Stage {
        IDLE,
        CONNECTING,
        WAITING_REGISTER,
        WAITING_MENU,
        WAITING_ENTRY,
        WAITING_TPA
    }

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "HomeLoop-AltManager");
        thread.setDaemon(true);
        return thread;
    });
    private final Consumer<String> status;
    private final SecureRandom random = new SecureRandom();
    private final Set<String> usedNames = new HashSet<>();
    private final Path namesFile;

    private volatile boolean running;
    private ClientSession session;
    private ScheduledFuture<?> stageTimeout;
    private Stage stage = Stage.IDLE;

    private String host;
    private int port;
    private String currentUsername;

    private int completedInBatch;
    private int currentMenuId = -1;
    private int currentMenuStateId;
    private int sequence;

    private boolean loginSeen;
    private boolean itemUsed;
    private boolean menuSlotClicked;
    private boolean entryDetected;
    private boolean tpaSent;

    public AltCycleManager(Path configDirectory, Consumer<String> status) {
        this.status = status;
        this.namesFile = configDirectory.resolve("homeloop-alt-used-names.txt");
        loadUsedNames();
    }

    public boolean isRunning() {
        return running;
    }

    public void start(String serverAddress) {
        scheduler.execute(() -> {
            if (running) {
                return;
            }

            try {
                InetSocketAddress address = parseAddress(serverAddress);
                host = address.getHostString();
                port = address.getPort();
            } catch (RuntimeException exception) {
                status.accept("Invalid server address: " + serverAddress);
                return;
            }

            running = true;
            completedInBatch = 0;
            status.accept("Alt cycle started for " + host + ":" + port + ".");
            connectNext();
        });
    }

    public void stop() {
        scheduler.execute(() -> {
            if (!running) {
                return;
            }

            running = false;
            cancelStageTimeout();
            disconnectCurrent("Alt cycle stopped.");
            stage = Stage.IDLE;
            status.accept("Alt cycle stopped.");
        });
    }

    private void connectNext() {
        if (!running) {
            return;
        }

        resetAccountState();
        currentUsername = generateUniqueUsername();
        stage = Stage.CONNECTING;
        status.accept("Account " + (completedInBatch + 1) + "/5: connecting as " + currentUsername + ".");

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
                            handlePacket(packet);
                        }
                    });
                }

                @Override
                public void disconnected(DisconnectedEvent event) {
                    scheduler.execute(() -> {
                        if (running && session == nextSession) {
                            fail("Disconnected before finishing " + currentUsername + ".");
                        }
                    });
                }
            });

            timeoutAfter(30_000L, Stage.CONNECTING,
                    () -> fail("Connection timed out. Check that the server is reachable and accepts offline-mode clients."));
            nextSession.connect();
        } catch (Exception exception) {
            fail("Could not connect: " + safeMessage(exception));
        }
    }

    private void handlePacket(Packet packet) {
        if (packet instanceof ClientboundLoginPacket) {
            handleLogin();
            return;
        }

        if (packet instanceof ClientboundSystemChatPacket chatPacket) {
            handleChat(chatPacket);
            return;
        }

        if (packet instanceof ClientboundOpenScreenPacket openScreenPacket) {
            if (stage == Stage.WAITING_MENU) {
                currentMenuId = openScreenPacket.getContainerId();
                currentMenuStateId = 0;
                status.accept("Selector opened. Waiting for its inventory slots.");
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

        if (packet instanceof ClientboundRespawnPacket || packet instanceof ClientboundPlayerPositionPacket) {
            if (stage == Stage.WAITING_ENTRY) {
                markEntered();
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
        status.accept(currentUsername + " joined. Sending /reg kilo kilo.");

        scheduler.schedule(() -> {
            if (!running || session == null || stage != Stage.WAITING_REGISTER) {
                return;
            }

            session.send(new ServerboundChatCommandPacket(REGISTRATION_COMMAND));
            stage = Stage.WAITING_MENU;
            status.accept("Registration command sent. Selecting hotbar slot 1 and right-clicking it.");

            timeoutAfter(MENU_TIMEOUT_MS, Stage.WAITING_MENU,
                    () -> fail("The selector menu did not open after using hotbar slot 1."));

            scheduler.schedule(() -> {
                if (!running || session == null || stage != Stage.WAITING_MENU || itemUsed) {
                    return;
                }

                itemUsed = true;
                session.send(new ServerboundSetCarriedItemPacket(FIRST_HOTBAR_SLOT));
                scheduler.schedule(() -> {
                    if (!running || session == null || stage != Stage.WAITING_MENU) {
                        return;
                    }

                    // This packet is the main-hand use action (right-click).
                    session.send(new ServerboundUseItemPacket(Hand.MAIN_HAND, sequence++, 0.0f, 0.0f));
                    status.accept("Right-clicked the item in hotbar slot 1.");
                }, 350L, TimeUnit.MILLISECONDS);
            }, USE_FIRST_SLOT_DELAY_MS, TimeUnit.MILLISECONDS);
        }, REGISTER_DELAY_MS, TimeUnit.MILLISECONDS);
    }

    private void handleChat(ClientboundSystemChatPacket packet) {
        String message = packet.getContent().toString().toLowerCase(Locale.ROOT);

        if ((stage == Stage.WAITING_REGISTER || stage == Stage.WAITING_MENU)
                && isAlreadyRegistered(message)) {
            status.accept(currentUsername + " is already registered. Skipping and generating a new username.");
            continueWithNext(1_000L, false);
            return;
        }

        if (stage == Stage.WAITING_ENTRY && isEntryMessage(message)) {
            markEntered();
        }
    }

    private void handleContainerContents(ClientboundContainerSetContentPacket packet) {
        if (stage != Stage.WAITING_MENU || packet.getContainerId() != currentMenuId || menuSlotClicked) {
            return;
        }

        currentMenuStateId = packet.getStateId();
        if (packet.getItems().length <= EMERALD_MENU_SLOT) {
            fail("The selector inventory has fewer than 40 slots; fixed slot 39 is not available.");
            return;
        }

        clickFixedEmeraldSlot();
    }

    private void handleContainerSlot(ClientboundContainerSetSlotPacket packet) {
        if (stage != Stage.WAITING_MENU
                || packet.getContainerId() != currentMenuId
                || packet.getSlot() != EMERALD_MENU_SLOT
                || menuSlotClicked) {
            return;
        }

        currentMenuStateId = packet.getStateId();
        clickFixedEmeraldSlot();
    }

    private void clickFixedEmeraldSlot() {
        if (!running || session == null || menuSlotClicked || currentMenuId < 0) {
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

        stage = Stage.WAITING_ENTRY;
        status.accept("Clicked fixed selector slot 39 (row 5, column 4). Waiting for entry.");
        timeoutAfter(ENTRY_TIMEOUT_MS, Stage.WAITING_ENTRY, this::markEntered);
    }

    private void markEntered() {
        if (!running || session == null || stage != Stage.WAITING_ENTRY || entryDetected) {
            return;
        }

        entryDetected = true;
        stage = Stage.WAITING_TPA;
        cancelStageTimeout();
        status.accept("Destination entered. Sending /tpa mr_nelo in 7 seconds.");

        scheduler.schedule(() -> {
            if (!running || session == null || stage != Stage.WAITING_TPA || tpaSent) {
                return;
            }

            session.send(new ServerboundChatCommandPacket(TPA_COMMAND));
            tpaSent = true;
            status.accept("Sent /tpa mr_nelo from " + currentUsername + ".");
            completedInBatch++;
            continueWithNext(ACCOUNT_SWITCH_DELAY_MS, completedInBatch >= 5);
        }, 7_000L, TimeUnit.MILLISECONDS);
    }

    private void continueWithNext(long delayMs, boolean startNewBatch) {
        if (!running) {
            return;
        }

        cancelStageTimeout();
        disconnectCurrent("Switching alt accounts.");

        if (startNewBatch) {
            status.accept("Five accounts completed. Waiting 40 seconds before the next batch.");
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

        running = false;
        cancelStageTimeout();
        disconnectCurrent("Alt manager stopped after an error.");
        stage = Stage.IDLE;
        status.accept("Alt manager stopped: " + reason);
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
        sequence = 0;
        loginSeen = false;
        itemUsed = false;
        menuSlotClicked = false;
        entryDetected = false;
        tpaSent = false;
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

    private static boolean isEntryMessage(String message) {
        return message.contains("welcome")
                || message.contains("joined the server")
                || message.contains("connected to")
                || message.contains("server joined")
                || message.contains("مرحبا")
                || message.contains("اهلا")
                || message.contains("تم دخول");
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
