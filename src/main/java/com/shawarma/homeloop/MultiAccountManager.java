package com.shawarma.homeloop;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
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
import org.geysermc.mcprotocollib.protocol.packet.common.clientbound.ClientboundPingPacket;
import org.geysermc.mcprotocollib.protocol.packet.common.clientbound.ClientboundResourcePackPushPacket;
import org.geysermc.mcprotocollib.protocol.packet.common.serverbound.ServerboundPongPacket;
import org.geysermc.mcprotocollib.protocol.packet.common.serverbound.ServerboundResourcePackPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundDisguisedChatPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundLoginPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundPlayerChatPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundSystemChatPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.player.ClientboundSetHealthPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundContainerSetContentPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundContainerSetSlotPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundOpenScreenPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.ServerboundChatCommandPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.ServerboundSetCarriedItemPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.ServerboundUseItemPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.inventory.ServerboundContainerClickPacket;
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.inventory.ServerboundContainerClosePacket;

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
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public final class MultiAccountManager {
    private static final int ACCOUNT_POOL_SIZE = 15;
    private static final int ACTIVE_ACCOUNT_SLOTS = 6;
    public static volatile List<String> ACCOUNTS = List.of();

    private static final int HARD_MAX_CONNECTIONS = ACTIVE_ACCOUNT_SLOTS;
    private static final long START_SPACING_MS = 5_000L;
    private static final int BATCH_SIZE = 6;
    private static final long BATCH_PAUSE_MS = 10_000L;
    private static final long RECONNECT_COOLDOWN_MS = 30_000L;
    private static final long DUPLICATE_LOGIN_COOLDOWN_MS = 60_000L;
    private static final long HOME_RETRY_MS = 3_000L;
    private static final long HOME_REPEAT_MS = 8_000L;
    private static final long MENU_CLOSE_DELAY_MS = 500L;
    private static final int MAX_HOME_RETRIES = 3;
    private static final long MAX_RESOURCE_PACK_BYTES = 128L * 1024L * 1024L;
    private static final PlainTextComponentSerializer PLAIN_TEXT = PlainTextComponentSerializer.plainText();
    private static final Set<Integer> BED_ITEM_IDS = createBedItemIds();

    private enum JoinState {
        OFF,
        WAITING_FOR_REGISTRATION,
        WAITING_FOR_SCREEN,
        WAITING_FOR_CONTENT,
        WAITING_FOR_ENTRY
    }

    private enum HomeState {
        OFF,
        WAITING_FOR_MENU,
        WAITING_FOR_BED_CLICK,
        CLOSING_MENU,
        WAITING_FOR_NEXT
    }

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "HomeLoop-MultiAccounts");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService resourcePackExecutor = Executors.newFixedThreadPool(HARD_MAX_CONNECTIONS, r -> {
        Thread thread = new Thread(r, "HomeLoop-AccountResourcePack");
        thread.setDaemon(true);
        return thread;
    });
    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    private final Map<String, AccountSession> accounts = new ConcurrentHashMap<>();
    private final Consumer<String> statusConsumer;
    private volatile int maxConnections = HARD_MAX_CONNECTIONS;
    private volatile String primarySessionUsername = "";
    private final List<String> generatedNamePool = new ArrayList<>();
    private int generatedNameIndex;
    private volatile boolean rotationEnabled;
    private volatile InetSocketAddress rotationAddress;
    private int rotationNextIndex;
    private long nextStartSlotAt;
    private int scheduledInBatch;
    private volatile boolean closed;

    public MultiAccountManager(Path configDirectory, Consumer<String> statusConsumer) {
        this.statusConsumer = statusConsumer;
        generatedNamePool.addAll(generateRandomAccounts(ACCOUNT_POOL_SIZE));
        List<String> initialAccounts = new ArrayList<>(ACTIVE_ACCOUNT_SLOTS);
        for (int i = 0; i < ACTIVE_ACCOUNT_SLOTS; i++) {
            String username = nextGeneratedUsername();
            initialAccounts.add(username);
            accounts.put(username, new AccountSession(username));
        }
        ACCOUNTS = List.copyOf(initialAccounts);
        scheduler.scheduleAtFixedRate(this::tickHomeLoops, 250L, 250L, TimeUnit.MILLISECONDS);
    }

    public void updatePrimarySessionUsername(String username) {
        String nextUsername = username == null ? "" : username.trim();
        String previous = primarySessionUsername;
        if (previous.equalsIgnoreCase(nextUsername)) return;
        primarySessionUsername = nextUsername;

        if (!nextUsername.isBlank()) {
            scheduler.execute(() -> {
                AccountSession account = accounts.get(nextUsername);
                if (account != null && account.connection != null) {
                    stopInternal(account, "Same username is now active in the main Minecraft window.");
                    notifyStatus(nextUsername + " مستخدم بالفعل في نافذة Minecraft الرئيسية؛ تم منع اتصال مكرر.");
                }
            });
        }
    }

    public void startSelected(Collection<String> selected, String serverAddress, int limit) {
        if (closed) return;
        final List<String> requested = normalizeSelection(selected);
        final int safeLimit = clampLimit(limit);
        scheduler.execute(() -> {
            maxConnections = safeLimit;
            InetSocketAddress address;
            try {
                address = parseAddress(serverAddress);
            } catch (RuntimeException exception) {
                notifyStatus("عنوان السيرفر غير صالح: " + safeMessage(exception));
                return;
            }
            startSelectedInternal(requested, address);
        });
    }

    public void startRotation(String serverAddress) {
        if (closed) return;
        scheduler.execute(() -> {
            InetSocketAddress address;
            try {
                address = parseAddress(serverAddress);
            } catch (RuntimeException exception) {
                notifyStatus("عنوان السيرفر غير صالح: " + safeMessage(exception));
                return;
            }

            if (rotationEnabled) {
                notifyStatus("التدوير التلقائي شغال بالفعل.");
                return;
            }
            if (activeCount() > 0) {
                notifyStatus("افصل الجلسات الحالية أولًا قبل بدء تدوير الحسابات.");
                return;
            }

            rotationAddress = address;
            rotationEnabled = true;
            rotationNextIndex = 0;
            maxConnections = ACTIVE_ACCOUNT_SLOTS;
            notifyStatus("بدأ تدوير 6 حسابات عشوائية. الحساب التالي يبدأ بعد إرسال تسجيل السابق.");
            launchNextRotationAccount();
        });
    }

    private void launchNextRotationAccount() {
        if (!rotationEnabled || rotationAddress == null || activeCount() >= ACTIVE_ACCOUNT_SLOTS) return;
        List<String> names = ACCOUNTS;
        while (rotationNextIndex < names.size()) {
            String username = names.get(rotationNextIndex++);
            AccountSession account = accounts.get(username);
            if (account != null && !account.isActive()) {
                startOne(account, rotationAddress);
                return;
            }
        }
    }

    public void stopSelected(Collection<String> selected) {
        if (closed) return;
        List<String> requested = normalizeSelection(selected);
        scheduler.execute(() -> {
            for (String username : requested) {
                stopInternal(accounts.get(username), "Stopped from account manager.");
            }
        });
    }

    public void restartSelected(Collection<String> selected, String serverAddress, int limit) {
        if (closed) return;
        List<String> requested = normalizeSelection(selected);
        int safeLimit = clampLimit(limit);
        scheduler.execute(() -> {
            InetSocketAddress address;
            try {
                address = parseAddress(serverAddress);
            } catch (RuntimeException exception) {
                notifyStatus("عنوان السيرفر غير صالح: " + safeMessage(exception));
                return;
            }

            maxConnections = safeLimit;
            long now = System.currentTimeMillis();
            long restartAt = now + RECONNECT_COOLDOWN_MS;

            for (String username : requested) {
                AccountSession account = accounts.get(username);
                if (account == null) continue;
                restartAt = Math.max(restartAt, account.nextConnectAllowedAt);
                stopInternal(account, "Restart requested; waiting for the previous server session to close.");
            }

            long delay = Math.max(1_000L, restartAt - now);
            for (String username : requested) {
                AccountSession account = accounts.get(username);
                if (account != null) {
                    account.nextConnectAllowedAt = Math.max(account.nextConnectAllowedAt, restartAt);
                    account.lastMessage = "إعادة التشغيل بعد " + ((delay + 999L) / 1000L)
                            + " ثانية لتجنب جلسة دخول مكررة.";
                    account.updatedAt = now;
                }
            }

            notifyStatus("تم إيقاف الجلسة القديمة. إعادة التشغيل بعد " + ((delay + 999L) / 1000L) + " ثانية.");
            scheduler.schedule(() -> {
                if (!closed) {
                    startSelectedInternal(requested, address);
                }
            }, delay, TimeUnit.MILLISECONDS);
        });
    }

    public void sendCommand(String username, String command) {
        if (closed) return;
        String safeUsername = normalizeUsername(username);
        String safeCommand = normalizeCommand(command);
        if (safeUsername == null || safeCommand == null) {
            notifyStatus("اختار حسابًا صحيحًا واكتب أمرًا لا يتجاوز 256 حرفًا.");
            return;
        }

        scheduler.execute(() -> {
            AccountSession account = accounts.get(safeUsername);
            if (account == null || account.connection == null || !account.loggedIn
                    || !account.connection.isConnected()) {
                notifyStatus(safeUsername + " ليس متصلًا داخل السيرفر.");
                return;
            }
            try {
                account.connection.send(new ServerboundChatCommandPacket(safeCommand));
                account.lastMessage = "أُرسل: /" + safeCommand;
                account.updatedAt = System.currentTimeMillis();
                trace(account, "MANUAL COMMAND: /" + safeCommand);
            } catch (RuntimeException exception) {
                account.lastMessage = "فشل إرسال الأمر: " + safeMessage(exception);
                trace(account, account.lastMessage);
                notifyStatus(account.lastMessage);
            }
        });
    }

    public void joinGame(String username, int compassHotbarSlot, int emeraldMenuSlot) {
        if (closed) return;
        String safeUsername = normalizeUsername(username);
        int safeCompassSlot = Math.max(1, Math.min(9, compassHotbarSlot));
        int safeEmeraldSlot = Math.max(-1, Math.min(127, emeraldMenuSlot));
        if (safeUsername == null) {
            notifyStatus("اختار حسابًا صحيحًا.");
            return;
        }

        scheduler.execute(() -> {
            AccountSession account = accounts.get(safeUsername);
            if (account == null || !account.loggedIn || account.connection == null
                    || !account.connection.isConnected()) {
                notifyStatus(safeUsername + " لازم يكون Online قبل تنفيذ Compass → Emerald.");
                return;
            }

            account.joinState = JoinState.WAITING_FOR_SCREEN;
            account.joinContainerId = -1;
            account.joinStateId = 0;
            account.joinMenuSlots = 0;
            account.joinEmeraldSlot = safeEmeraldSlot;
            account.joinClickAt = System.currentTimeMillis() + 5_000L;
            account.joinDeadline = System.currentTimeMillis() + 25_000L;
            account.interactionSequence = 0;
            account.lastMessage = "جارٍ استخدام Compass من خانة " + safeCompassSlot
                    + " ثم اختيار Emerald من خانة القائمة " + safeEmeraldSlot + ".";
            account.updatedAt = System.currentTimeMillis();

            ClientSession selectedSession = account.connection;
            try {
                selectedSession.send(new ServerboundSetCarriedItemPacket(safeCompassSlot - 1));
                scheduler.schedule(() -> {
                    if (account.connection != selectedSession || !selectedSession.isConnected()
                            || account.joinState != JoinState.WAITING_FOR_SCREEN) return;
                    try {
                        selectedSession.send(new ServerboundUseItemPacket(
                                Hand.MAIN_HAND, account.interactionSequence++, 0.0f, 0.0f
                        ));
                        account.lastMessage = "تم استخدام Compass. في انتظار قائمة السيرفر.";
                        account.updatedAt = System.currentTimeMillis();
                        trace(account, "JOIN FLOW: used compass in hotbar slot " + safeCompassSlot);
                    } catch (RuntimeException exception) {
                        stopJoinFlow(account, "فشل استخدام Compass: " + safeMessage(exception));
                    }
                }, 350L, TimeUnit.MILLISECONDS);
            } catch (RuntimeException exception) {
                stopJoinFlow(account, "فشل تحديد Compass: " + safeMessage(exception));
            }
        });
    }

    public void toggleHomeLoop(String username) {
        if (closed) return;
        String safeUsername = normalizeUsername(username);
        if (safeUsername == null) return;

        scheduler.execute(() -> {
            AccountSession account = accounts.get(safeUsername);
            if (account == null) return;
            if (isPrimarySessionAccount(safeUsername)) {
                notifyStatus(safeUsername + " متصل في نافذة Minecraft الرئيسية. استخدم زر Home Loop للتحكم في الحساب الحالي.");
                return;
            }
            if (!account.loggedIn || account.connection == null || !account.connection.isConnected()) {
                notifyStatus(safeUsername + " مش متصل في اتصال الخلفية حاليًا. الحالة: " + account.state);
                return;
            }

            if (account.homeState != HomeState.OFF) {
                account.homeState = HomeState.OFF;
                account.homeRetries = 0;
                account.homeContainerId = -1;
                account.lastMessage = "Home Loop متوقف";
                trace(account, "HOME LOOP STOPPED");
                notifyStatus("Home Loop اتوقف للحساب " + safeUsername);
            } else {
                account.homeRetries = 0;
                requestHome(account);
                notifyStatus("Home Loop اشتغل للحساب " + safeUsername);
            }
            account.updatedAt = System.currentTimeMillis();
        });
    }

    public void stopAll() {
        if (closed) return;
        rotationEnabled = false;
        rotationAddress = null;
        rotationNextIndex = 0;
        scheduler.execute(() -> {
            for (AccountSession account : accounts.values()) {
                stopInternal(account, "All accounts stopped.");
            }
        });
    }

    public String status(String username) {
        AccountSession account = accounts.get(username);
        if (account == null) return "غير معروف";
        if (isPrimarySessionAccount(username)) {
            return "متصل في نافذة Minecraft الرئيسية";
        }
        String value = account.state;
        if (account.homeState != HomeState.OFF) value += " · HOME";
        if (account.joinState != JoinState.OFF) value += " · JOIN";
        return value;
    }

    public String shortStatus(String username) {
        AccountSession account = accounts.get(username);
        if (account == null) return "—";
        if (isPrimarySessionAccount(username)) return "MAIN";
        if ("Online".equals(account.state)) {
            if (account.joinState != JoinState.OFF) return "JOIN";
            return account.homeState == HomeState.OFF ? "ONLINE" : "HOME";
        }
        if ("Connecting".equals(account.state)) return "…";
        if ("Error".equals(account.state)) return "ERROR";
        return "OFF";
    }

    public String lastMessage(String username) {
        AccountSession account = accounts.get(username);
        return account == null ? "" : account.lastMessage;
    }

    public boolean isHomeLoopEnabled(String username) {
        AccountSession account = accounts.get(username);
        return account != null && account.homeState != HomeState.OFF;
    }

    public long homePressCount(String username) {
        AccountSession account = accounts.get(username);
        return account == null ? 0L : account.homePressCount;
    }

    public int activeCount() {
        int count = 0;
        for (AccountSession account : accounts.values()) {
            if (account.isActive()) count++;
        }
        return count;
    }

    public int maxConnections() {
        return maxConnections;
    }

    public void shutdown() {
        if (closed) return;
        closed = true;
        rotationEnabled = false;
        rotationAddress = null;
        scheduler.execute(() -> {
            for (AccountSession account : accounts.values()) {
                stopInternal(account, "Minecraft client is closing.");
            }
            scheduler.shutdown();
            resourcePackExecutor.shutdownNow();
        });
    }

    private void startSelectedInternal(List<String> requested, InetSocketAddress address) {
        int active = activeCount();
        int queued = 0;
        int primarySkipped = 0;
        int cooldownSkipped = 0;
        long now = System.currentTimeMillis();
        Collections.shuffle(requested);

        for (String username : requested) {
            AccountSession account = accounts.get(username);
            if (account == null) continue;

            if (isPrimarySessionAccount(username)) {
                primarySkipped++;
                if (account.connection != null || account.isActive()) {
                    stopInternal(account, "Same username is active in the main Minecraft window.");
                }
                continue;
            }

            if (account.isActive()) continue;
            if (active >= maxConnections) break;

            if (now < account.nextConnectAllowedAt) {
                cooldownSkipped++;
                continue;
            }

            long startAt = Math.max(now, nextStartSlotAt);
            long delay = Math.max(0L, startAt - now);
            nextStartSlotAt = startAt + START_SPACING_MS;
            scheduledInBatch++;
            if (scheduledInBatch >= BATCH_SIZE) {
                nextStartSlotAt = startAt + BATCH_PAUSE_MS;
                scheduledInBatch = 0;
            }

            account.state = "Queued";
            account.lastMessage = delay == 0L
                    ? "جارٍ بدء الاتصال..."
                    : "في قائمة الاتصال؛ بدء بعد " + (delay / 1000L) + " ثانية.";
            account.updatedAt = now;

            scheduler.schedule(() -> startQueuedAccount(account, address), delay, TimeUnit.MILLISECONDS);
            active++;
            queued++;
        }

        if (queued == 0) {
            StringBuilder reason = new StringBuilder("لم يتم بدء اتصال جديد. المتصل/في الانتظار ")
                    .append(active).append("/").append(maxConnections).append(".");
            if (primarySkipped > 0) {
                reason.append(" ").append(primarySkipped)
                        .append(" حساب مستخدم بالفعل في نافذة Minecraft الرئيسية؛ استخدم Home Loop المحلي له.");
            }
            if (cooldownSkipped > 0) {
                reason.append(" ").append(cooldownSkipped)
                        .append(" حساب في مهلة أمان قبل إعادة المحاولة.");
            }
            notifyStatus(reason.toString());
        } else {
            notifyStatus("تمت جدولة " + queued + " حسابات بترتيب عشوائي: حساب كل 5 ثوانٍ، واستراحة 10 ثوانٍ بعد كل 6 حسابات. الحد الحالي "
                    + maxConnections + ".");
        }
    }

    private void startQueuedAccount(AccountSession account, InetSocketAddress address) {
        if (closed || account == null || !"Queued".equals(account.state)) return;

        if (isPrimarySessionAccount(account.username)) {
            account.state = "Stopped";
            account.lastMessage = "الحساب مستخدم في نافذة Minecraft الرئيسية؛ تم إلغاء الاتصال المكرر.";
            account.updatedAt = System.currentTimeMillis();
            notifyStatus(account.username + " موجود بالفعل في نافذة اللعبة؛ لن يتم تسجيل دخوله مرتين.");
            return;
        }

        long remaining = account.nextConnectAllowedAt - System.currentTimeMillis();
        if (remaining > 0L) {
            account.state = "Disconnected";
            account.lastMessage = "مهلة إعادة الاتصال: " + ((remaining + 999L) / 1000L) + " ثانية.";
            account.updatedAt = System.currentTimeMillis();
            notifyStatus(account.username + ": " + account.lastMessage);
            return;
        }

        startOne(account, address);
    }

    private boolean isPrimarySessionAccount(String username) {
        String primary = primarySessionUsername;
        return username != null && !primary.isBlank() && username.equalsIgnoreCase(primary);
    }

    private void startOne(AccountSession account, InetSocketAddress address) {
        if (account.connection != null && account.connection.isConnected()) {
            account.state = account.loggedIn ? "Online" : "Connecting";
            return;
        }
        if (account.connection != null) {
            stopInternal(account, "Replacing previous inactive connection.");
        }
        account.state = "Connecting";
        account.lastMessage = "جارٍ الاتصال بـ " + address.getHostString() + ":" + address.getPort();
        account.homeState = HomeState.OFF;
        account.loggedIn = false;
        account.homeRetries = 0;
        account.registrationFlowStarted = false;
        account.tpaSent = false;
        account.disconnectAfterTpaAt = 0L;
        account.updatedAt = System.currentTimeMillis();
        account.nextConnectAttemptAt = account.updatedAt;
        trace(account, "CONNECTING to " + address);

        try {
            MinecraftProtocol protocol = new MinecraftProtocol(account.username);
            ClientSession nextSession = ClientNetworkSessionFactory.factory()
                    .setRemoteSocketAddress(address)
                    .setProtocol(protocol)
                    .create();

            nextSession.setFlag(MinecraftConstants.SESSION_SERVICE_KEY, new SessionService());
            account.connection = nextSession;

            nextSession.addListener(new SessionAdapter() {
                @Override
                public void packetReceived(Session source, Packet packet) {
                    scheduler.execute(() -> {
                        if (!closed && account.connection == source) {
                            handlePacket(account, source, packet);
                        }
                    });
                }

                @Override
                public void disconnected(DisconnectedEvent event) {
                    scheduler.execute(() -> {
                        if (account.connection == nextSession) {
                            boolean shouldReplace = account.loggedIn || account.registrationFlowStarted;
                            account.connection = null;
                            account.loggedIn = false;
                            account.homeState = HomeState.OFF;
                            account.joinState = JoinState.OFF;
                            account.joinContainerId = -1;
                            account.joinDeadline = 0L;
                            account.state = "Disconnected";
                            String disconnectReason = plainReason(event.getReason());
                            long cooldown = isDuplicateLoginReason(disconnectReason)
                                    ? DUPLICATE_LOGIN_COOLDOWN_MS
                                    : RECONNECT_COOLDOWN_MS;
                            account.nextConnectAllowedAt = System.currentTimeMillis() + cooldown;
                            account.lastMessage = "Disconnected: " + disconnectReason
                                    + " | إعادة المحاولة بعد " + (cooldown / 1000L) + " ثانية.";
                            account.updatedAt = System.currentTimeMillis();
                            trace(account, account.lastMessage);
                            notifyStatus(account.username + " اتفصل: " + disconnectReason
                                    + ". تم إيقاف إعادة المحاولة لمدة " + (cooldown / 1000L) + " ثانية.");
                            if (rotationEnabled && shouldReplace) {
                                scheduleRotationReplacement(account);
                            }
                        }
                    });
                }
            });

            scheduler.schedule(() -> {
                if (account.connection == nextSession && !account.loggedIn && "Connecting".equals(account.state)) {
                    account.state = "Error";
                    account.nextConnectAllowedAt = System.currentTimeMillis() + RECONNECT_COOLDOWN_MS;
                    account.lastMessage = "انتهت مهلة الاتصال قبل تسجيل الدخول. إعادة المحاولة بعد 30 ثانية.";
                    trace(account, account.lastMessage);
                    nextSession.disconnect(Component.text("Login timeout."));
                    account.connection = null;
                }
            }, 35L, TimeUnit.SECONDS);

            nextSession.connect();
        } catch (Exception exception) {
            account.connection = null;
            account.state = "Error";
            account.nextConnectAllowedAt = System.currentTimeMillis() + RECONNECT_COOLDOWN_MS;
            account.lastMessage = "فشل الاتصال: " + safeMessage(exception) + " (مهلة إعادة المحاولة 30 ثانية)";
            account.updatedAt = System.currentTimeMillis();
            trace(account, account.lastMessage);
        }
    }

    private void handlePacket(AccountSession account, Session source, Packet packet) {
        // Modern Minecraft servers also use the common Ping/Pong packet.
        // MCProtocolLib automatically handles KeepAlive, but this client listener
        // must answer Ping explicitly so the server does not wait for a missing Pong.
        if (packet instanceof ClientboundPingPacket pingPacket) {
            try {
                source.send(new ServerboundPongPacket(pingPacket.getId()));
                trace(account, "PING RESPONSE SENT: " + pingPacket.getId());
            } catch (RuntimeException exception) {
                account.lastMessage = "فشل الرد على Ping من السيرفر: " + safeMessage(exception);
                account.updatedAt = System.currentTimeMillis();
                trace(account, account.lastMessage);
                notifyStatus(account.username + ": " + account.lastMessage);
            }
            return;
        }

        if (packet instanceof ClientboundResourcePackPushPacket packPacket) {
            handleResourcePack(account, source, packPacket);
            return;
        }

        if (packet instanceof ClientboundLoginPacket) {
            account.loggedIn = true;
            account.state = "Online";
            account.lastMessage = "تم تسجيل الدخول. بدء تسجيل الحساب ثم دخول السيرفر.";
            account.updatedAt = System.currentTimeMillis();
            trace(account, "LOGIN COMPLETE");
            if (!account.registrationFlowStarted) {
                account.registrationFlowStarted = true;
                beginRegistrationFlow(account);
            }
            return;
        }

        if (packet instanceof ClientboundSetHealthPacket healthPacket) {
            handleAccountHealth(account, healthPacket.getHealth());
            return;
        }

        if (packet instanceof ClientboundSystemChatPacket chatPacket) {
            handleServerMessage(account, PLAIN_TEXT.serialize(chatPacket.getContent()));
            return;
        }

        if (packet instanceof ClientboundDisguisedChatPacket chatPacket) {
            handleServerMessage(account, PLAIN_TEXT.serialize(chatPacket.getMessage()));
            return;
        }

        if (packet instanceof ClientboundPlayerChatPacket chatPacket) {
            String message = chatPacket.getUnsignedContent() == null
                    ? chatPacket.getContent()
                    : PLAIN_TEXT.serialize(chatPacket.getUnsignedContent());
            handleServerMessage(account, message);
            return;
        }

        if (packet instanceof ClientboundOpenScreenPacket openScreenPacket) {
            if (account.joinState == JoinState.WAITING_FOR_SCREEN) {
                account.joinContainerId = openScreenPacket.getContainerId();
                account.joinStateId = 0;
                account.joinMenuSlots = 0;
                account.joinState = JoinState.WAITING_FOR_CONTENT;
                account.joinDeadline = System.currentTimeMillis() + 15_000L;
                account.lastMessage = "قائمة السيرفر اتفتحت. في انتظار محتويات Emerald.";
                trace(account, "JOIN SELECTOR OPENED: container " + account.joinContainerId);
            } else if (account.homeState == HomeState.WAITING_FOR_MENU) {
                account.homeContainerId = openScreenPacket.getContainerId();
                account.homeStateId = 0;
                account.homeMenuOpenedAt = System.currentTimeMillis();
                account.homeDeadline = Math.max(account.homeDeadline,
                        account.homeMenuOpenedAt + AutoHomeConfig.waitMs());
                account.homeItemsSeen = false;
                trace(account, "HOME MENU OPENED: container " + account.homeContainerId);
            }
            return;
        }

        if (packet instanceof ClientboundContainerSetContentPacket contentPacket) {
            handleContainerContents(account, contentPacket);
            return;
        }

        if (packet instanceof ClientboundContainerSetSlotPacket slotPacket) {
            handleContainerSlot(account, slotPacket);
        }
    }

    private void handleAccountHealth(AccountSession account, float health) {
        if (health > 0.0F) {
            account.deathObserved = false;
            return;
        }
        if (!AutoHomeConfig.homeOnDeathEnabled || account.deathObserved || account.deathHomePending
                || account.connection == null || !account.loggedIn) return;

        account.deathObserved = true;
        account.deathHomePending = true;
        account.deathHomeAttempts = 1;
        ClientSession expectedSession = account.connection;
        account.lastMessage = "Death detected. /home scheduled after "
                + AutoHomeConfig.deathDelaySeconds + " sec.";
        trace(account, account.lastMessage);

        scheduler.schedule(() -> {
            if (closed || !AutoHomeConfig.homeOnDeathEnabled
                    || account.connection != expectedSession || !expectedSession.isConnected()
                    || !account.loggedIn || !account.deathHomePending) return;
            requestHome(account);
            notifyStatus(account.username + " مات؛ تم إرسال /home تلقائيًا.");
        }, AutoHomeConfig.deathDelayMs(), TimeUnit.MILLISECONDS);
    }

    private void handleServerMessage(AccountSession account, String rawMessage) {
        String message = rawMessage == null ? "" : rawMessage.trim();
        if (message.isEmpty()) return;
        account.lastMessage = message;
        account.updatedAt = System.currentTimeMillis();
        trace(account, "SERVER: " + message);

        String lower = message.toLowerCase(Locale.ROOT);
        String welcome = "welcome " + account.username.toLowerCase(Locale.ROOT) + " to ";
        if (account.joinState == JoinState.WAITING_FOR_ENTRY && lower.contains(welcome)) {
            account.lastMessage = "تم تأكيد دخول " + account.username + " إلى المود.";
            account.updatedAt = System.currentTimeMillis();
            trace(account, "JOIN FLOW CONFIRMED: " + message);
            sendTpaAndScheduleDisconnect(account);
        }
    }

    private void handleContainerContents(AccountSession account, ClientboundContainerSetContentPacket packet) {
        if (account.joinState == JoinState.WAITING_FOR_CONTENT
                && packet.getContainerId() == account.joinContainerId) {
            account.joinStateId = packet.getStateId();
            org.geysermc.mcprotocollib.protocol.data.game.item.ItemStack[] selectorItems = packet.getItems();
            account.joinMenuSlots = selectorItems == null ? 0 : selectorItems.length;

            if (account.joinEmeraldSlot == -1) {
                int emeraldItemId = Registries.ITEM.getRawId(Items.EMERALD);
                int detectedSlot = -1;
                if (selectorItems != null) {
                    for (int i = 0; i < selectorItems.length; i++) {
                        if (selectorItems[i] != null && selectorItems[i].getId() == emeraldItemId) {
                            detectedSlot = i;
                            break;
                        }
                    }
                }
                if (detectedSlot < 0) {
                    stopJoinFlow(account, "لم أجد Emerald في القائمة تلقائيًا. اكتب رقم الخانة يدويًا في إعدادات الحساب.");
                    return;
                }
                account.joinEmeraldSlot = detectedSlot;
                trace(account, "AUTO-DETECTED EMERALD MENU SLOT: " + detectedSlot);
            }

            if (account.joinMenuSlots == 0 || account.joinEmeraldSlot >= account.joinMenuSlots) {
                stopJoinFlow(account, "الخانة المختارة خارج القائمة. القائمة بها "
                        + account.joinMenuSlots + " خانة فقط.");
                return;
            }
            long delay = Math.max(0L, account.joinClickAt - System.currentTimeMillis());
            ClientSession selectedSession = account.connection;
            scheduler.schedule(() -> clickConfiguredEmerald(account, selectedSession), delay, TimeUnit.MILLISECONDS);
            account.lastMessage = "تم تحميل القائمة. سيتم اختيار Emerald من الخانة " + account.joinEmeraldSlot + ".";
            account.updatedAt = System.currentTimeMillis();
            trace(account, "JOIN SELECTOR CONTENT: slots=" + account.joinMenuSlots
                    + ", emeraldSlot=" + account.joinEmeraldSlot + ", delayMs=" + delay);
            return;
        }

        if ((account.homeState != HomeState.WAITING_FOR_MENU
                && account.homeState != HomeState.WAITING_FOR_BED_CLICK)
                || packet.getContainerId() != account.homeContainerId) return;

        account.homeStateId = packet.getStateId();
        account.homeItemsSeen = true;
        org.geysermc.mcprotocollib.protocol.data.game.item.ItemStack[] items = packet.getItems();
        if (items == null) return;

        for (int slot = 0; slot < items.length; slot++) {
            org.geysermc.mcprotocollib.protocol.data.game.item.ItemStack item = items[slot];
            if (item != null && BED_ITEM_IDS.contains(item.getId())) {
                scheduleHomeBedClick(account, slot);
                return;
            }
        }
    }

    private void handleContainerSlot(AccountSession account, ClientboundContainerSetSlotPacket packet) {
        if (account.joinState == JoinState.WAITING_FOR_CONTENT
                && packet.getContainerId() == account.joinContainerId) {
            account.joinStateId = packet.getStateId();
            return;
        }

        if ((account.homeState != HomeState.WAITING_FOR_MENU
                && account.homeState != HomeState.WAITING_FOR_BED_CLICK)
                || packet.getContainerId() != account.homeContainerId) return;

        account.homeStateId = packet.getStateId();
        org.geysermc.mcprotocollib.protocol.data.game.item.ItemStack item = packet.getItem();
        if (item != null && BED_ITEM_IDS.contains(item.getId())
                && account.homeState == HomeState.WAITING_FOR_MENU) {
            scheduleHomeBedClick(account, packet.getSlot());
        }
    }

    private void scheduleHomeBedClick(AccountSession account, int slot) {
        if (account.homeState != HomeState.WAITING_FOR_MENU) return;
        account.homePendingBedSlot = slot;
        account.homeState = HomeState.WAITING_FOR_BED_CLICK;
        long now = System.currentTimeMillis();
        long menuReadyAt = account.homeMenuOpenedAt + AutoHomeConfig.waitMs();
        long remainingWait = Math.max(0L, menuReadyAt - now);
        account.homeDeadline = now + remainingWait + AutoHomeConfig.bedClickMs();
        account.lastMessage = "تم العثور على السرير. الضغط بعد "
                + AutoHomeConfig.bedClickSeconds + " ثانية.";
        long scheduledDelay = remainingWait + AutoHomeConfig.bedClickMs();
        trace(account, "HOME BED CLICK SCHEDULED: slot " + slot
                + ", delayMs=" + scheduledDelay);
        if (scheduledDelay == 0L) {
            clickHomeBed(account, slot);
        }
    }

    private void clickHomeBed(AccountSession account, int slot) {
        if (account.homeState != HomeState.WAITING_FOR_BED_CLICK || account.connection == null
                || account.homeContainerId < 0 || !account.loggedIn) return;

        try {
            account.connection.send(new ServerboundContainerClickPacket(
                    account.homeContainerId,
                    account.homeStateId,
                    slot,
                    ContainerActionType.CLICK_ITEM,
                    ClickItemAction.LEFT_CLICK,
                    null,
                    Map.of()
            ));
            account.homeState = HomeState.CLOSING_MENU;
            account.homeDeadline = System.currentTimeMillis() + AutoHomeConfig.closeMs();
            account.homeRetries = 0;
            account.homePendingBedSlot = -1;
            account.lastMessage = "تم الضغط على السرير في القائمة.";
            trace(account, "HOME BED CLICKED: slot " + slot);
        } catch (RuntimeException exception) {
            stopHomeLoop(account, "فشل الضغط على السرير: " + safeMessage(exception));
        }
    }

    private void tickHomeLoops() {
        if (closed) return;
        long now = System.currentTimeMillis();
        for (AccountSession account : accounts.values()) {
            if (account.joinState != JoinState.OFF) {
                if (now >= account.joinDeadline) {
                    if (account.joinState == JoinState.WAITING_FOR_ENTRY) {
                        sendTpaAndScheduleDisconnect(account);
                    } else {
                        stopJoinFlow(account, "لم تكتمل قائمة slot 1 → slot 39 خلال المهلة. سيظل الحساب متصلًا دون إعادة دخول تلقائية.");
                    }
                }
            }

            if ((!account.homeLoopEnabled() && !account.deathHomePending)
                    || account.connection == null || !account.loggedIn) continue;

            if (account.homeState == HomeState.WAITING_FOR_MENU && now >= account.homeDeadline) {
                if (account.homeContainerId >= 0) {
                    closeContainer(account);
                }
                if (account.deathHomePending) {
                    if (account.deathHomeAttempts < 2) {
                        account.deathHomeAttempts++;
                        account.homeState = HomeState.WAITING_FOR_NEXT;
                        account.homeDeadline = now + AutoHomeConfig.retryMs();
                        account.lastMessage = "Death Home لم يفتح القائمة؛ إعادة المحاولة خلال "
                                + AutoHomeConfig.retrySeconds + " ثانية.";
                        trace(account, account.lastMessage);
                    } else {
                        account.deathHomePending = false;
                        account.homeState = HomeState.OFF;
                        account.lastMessage = "Death Home انتهى بعد محاولتين.";
                        trace(account, account.lastMessage);
                        notifyStatus(account.username + ": " + account.lastMessage);
                    }
                } else {
                    account.homeRetries++;
                    if (account.homeRetries > MAX_HOME_RETRIES) {
                        stopHomeLoop(account, "لم يظهر سرير في قائمة /home بعد عدة محاولات. تم إيقاف Home Loop.");
                    } else {
                        account.homeState = HomeState.WAITING_FOR_NEXT;
                        account.homeDeadline = now + AutoHomeConfig.retryMs();
                        account.lastMessage = "لم يظهر السرير. إعادة المحاولة " + account.homeRetries + "/"
                                + MAX_HOME_RETRIES + " بعد " + AutoHomeConfig.retrySeconds + " ثانية.";
                        trace(account, account.lastMessage);
                    }
                }
            } else if (account.homeState == HomeState.WAITING_FOR_BED_CLICK && now >= account.homeDeadline) {
                clickHomeBed(account, account.homePendingBedSlot);
            } else if (account.homeState == HomeState.CLOSING_MENU && now >= account.homeDeadline) {
                closeContainer(account);
                if (account.deathHomePending) {
                    account.deathHomePending = false;
                    account.deathHomeAttempts = 0;
                    account.homeState = HomeState.OFF;
                    account.lastMessage = "تم تنفيذ Home on Death للحساب.";
                    trace(account, account.lastMessage);
                } else {
                    account.homeState = HomeState.WAITING_FOR_NEXT;
                    account.homeDeadline = now + AutoHomeConfig.repeatIntervalMs();
                    account.lastMessage = "القائمة اتقفلت. المحاولة التالية بعد "
                            + AutoHomeConfig.repeatIntervalSeconds + " ثانية.";
                }
            } else if (account.homeState == HomeState.WAITING_FOR_NEXT && now >= account.homeDeadline) {
                requestHome(account);
            }
        }
    }


    private void beginRegistrationFlow(AccountSession account) {
        ClientSession expectedSession = account.connection;
        if (closed || expectedSession == null || !expectedSession.isConnected() || !account.loggedIn) return;
        account.joinState = JoinState.WAITING_FOR_REGISTRATION;
        account.joinDeadline = System.currentTimeMillis() + 45_000L;
        account.lastMessage = "إرسال /reg kilo kilo مرة واحدة لهذه الجلسة.";
        account.updatedAt = System.currentTimeMillis();
        try {
            expectedSession.send(new ServerboundChatCommandPacket("reg kilo kilo"));
            trace(account, "REGISTRATION COMMAND SENT");
            if (rotationEnabled) {
                scheduler.schedule(this::launchNextRotationAccount, 500L, TimeUnit.MILLISECONDS);
            }
            scheduler.schedule(() -> useFirstHotbarSlot(account, expectedSession), 1_500L, TimeUnit.MILLISECONDS);
        } catch (RuntimeException exception) {
            stopJoinFlow(account, "فشل إرسال أمر التسجيل: " + safeMessage(exception));
        }
    }

    private void useFirstHotbarSlot(AccountSession account, ClientSession expectedSession) {
        if (closed || account.connection != expectedSession || !expectedSession.isConnected()
                || !account.loggedIn || account.joinState != JoinState.WAITING_FOR_REGISTRATION) return;
        account.joinState = JoinState.WAITING_FOR_SCREEN;
        account.joinContainerId = -1;
        account.joinStateId = 0;
        account.joinMenuSlots = 0;
        account.joinEmeraldSlot = 39;
        account.joinClickAt = System.currentTimeMillis() + 5_000L;
        account.joinDeadline = System.currentTimeMillis() + 25_000L;
        account.interactionSequence = 0;
        account.lastMessage = "تم إرسال التسجيل. اختيار hotbar slot 1 ثم فتح القائمة.";
        account.updatedAt = System.currentTimeMillis();
        try {
            expectedSession.send(new ServerboundSetCarriedItemPacket(0));
            scheduler.schedule(() -> {
                if (account.connection != expectedSession || !expectedSession.isConnected()
                        || account.joinState != JoinState.WAITING_FOR_SCREEN) return;
                try {
                    expectedSession.send(new ServerboundUseItemPacket(
                            Hand.MAIN_HAND, account.interactionSequence++, 0.0f, 0.0f
                    ));
                    account.lastMessage = "تم استخدام slot 1. انتظار القائمة لاختيار slot 39.";
                    account.updatedAt = System.currentTimeMillis();
                    trace(account, "JOIN FLOW: selected hotbar slot 1 and used item");
                } catch (RuntimeException exception) {
                    stopJoinFlow(account, "فشل استخدام slot 1: " + safeMessage(exception));
                }
            }, 350L, TimeUnit.MILLISECONDS);
        } catch (RuntimeException exception) {
            stopJoinFlow(account, "فشل تحديد slot 1: " + safeMessage(exception));
        }
    }

    private void sendTpaAndScheduleDisconnect(AccountSession account) {
        if (closed || account == null || account.tpaSent || !account.loggedIn
                || account.connection == null || !account.connection.isConnected()) return;
        ClientSession expectedSession = account.connection;
        try {
            expectedSession.send(new ServerboundChatCommandPacket("tpa el_eswad"));
            account.tpaSent = true;
            account.joinState = JoinState.OFF;
            account.joinDeadline = 0L;
            account.disconnectAfterTpaAt = System.currentTimeMillis() + 15_000L;
            account.lastMessage = "تم إرسال /tpa el_eswad. سيظل الحساب متصلًا 15 ثانية ثم ينفصل.";
            account.updatedAt = System.currentTimeMillis();
            trace(account, "TPA SENT: /tpa el_eswad; disconnect scheduled in 15 seconds");
            notifyStatus(account.username + " أرسل /tpa el_eswad؛ الفصل بعد 15 ثانية.");
            scheduler.schedule(() -> {
                if (!closed && account.connection == expectedSession && expectedSession.isConnected()
                        && account.tpaSent) {
                    stopInternal(account, "تم الفصل بعد 15 ثانية من إرسال /tpa el_eswad.");
                    scheduleRotationReplacement(account);
                }
            }, 15L, TimeUnit.SECONDS);
        } catch (RuntimeException exception) {
            account.lastMessage = "فشل إرسال /tpa el_eswad: " + safeMessage(exception);
            account.updatedAt = System.currentTimeMillis();
            trace(account, account.lastMessage);
            notifyStatus(account.username + ": " + account.lastMessage);
        }
    }

    private void clickConfiguredEmerald(AccountSession account, ClientSession expectedSession) {
        if (closed || account.connection != expectedSession || expectedSession == null
                || !expectedSession.isConnected() || account.joinState != JoinState.WAITING_FOR_CONTENT
                || account.joinContainerId < 0) return;
        if (account.joinEmeraldSlot >= account.joinMenuSlots) {
            stopJoinFlow(account, "الخانة المحددة للـ Emerald غير موجودة في القائمة.");
            return;
        }

        try {
            expectedSession.send(new ServerboundContainerClickPacket(
                    account.joinContainerId,
                    account.joinStateId,
                    account.joinEmeraldSlot,
                    ContainerActionType.CLICK_ITEM,
                    ClickItemAction.LEFT_CLICK,
                    null,
                    Map.of()
            ));
            account.joinState = JoinState.WAITING_FOR_ENTRY;
            account.joinDeadline = System.currentTimeMillis() + 15_000L;
            account.lastMessage = "تم اختيار slot 39. سيتم إرسال /tpa el_eswad بعد ثانية.";
            account.updatedAt = System.currentTimeMillis();
            trace(account, "JOIN FLOW: clicked configured menu slot " + account.joinEmeraldSlot);
            scheduler.schedule(() -> sendTpaAndScheduleDisconnect(account), 1_000L, TimeUnit.MILLISECONDS);
        } catch (RuntimeException exception) {
            stopJoinFlow(account, "فشل اختيار Emerald: " + safeMessage(exception));
        }
    }

    private void stopJoinFlow(AccountSession account, String reason) {
        if (account.connection != null && account.joinContainerId >= 0) {
            try {
                account.connection.send(new ServerboundContainerClosePacket(account.joinContainerId));
            } catch (RuntimeException ignored) {
            }
        }
        if (rotationEnabled) {
            stopInternal(account, reason);
            scheduleRotationReplacement(account);
            return;
        }
        account.joinState = JoinState.OFF;
        account.joinContainerId = -1;
        account.joinDeadline = 0L;
        account.lastMessage = reason;
        account.updatedAt = System.currentTimeMillis();
        trace(account, "JOIN FLOW STOPPED: " + reason);
        notifyStatus(account.username + ": " + reason);
    }

    private void requestHome(AccountSession account) {
        if (account.connection == null || !account.connection.isConnected() || !account.loggedIn) {
            stopHomeLoop(account, "الاتصال غير جاهز لإرسال /home.");
            return;
        }
        try {
            account.connection.send(new ServerboundChatCommandPacket("home"));
            account.homeState = HomeState.WAITING_FOR_MENU;
            account.homeContainerId = -1;
            account.homeStateId = 0;
            account.homeItemsSeen = false;
            account.homeDeadline = System.currentTimeMillis() + AutoHomeConfig.waitMs();
            account.homePressCount++;
            AutoHomeConfig.homePressCount++;
            AutoHomeConfig.save();
            HomeLoopClient.addLog("[Stat] " + account.username + " /home · total " + AutoHomeConfig.homePressCount);
            account.lastMessage = "تم إرسال /home رقم " + account.homePressCount
                    + ". انتظار القائمة ثم إعادة المحاولة بعد "
                    + AutoHomeConfig.retrySeconds + " ثانية عند الفشل.";
            account.updatedAt = System.currentTimeMillis();
            trace(account, "HOME LOOP: sent /home, count=" + account.homePressCount
                    + ", waitMs=" + AutoHomeConfig.waitMs()
                    + ", retryMs=" + AutoHomeConfig.retryMs());
        } catch (RuntimeException exception) {
            stopHomeLoop(account, "فشل إرسال /home: " + safeMessage(exception));
        }
    }

    private void closeContainer(AccountSession account) {
        if (account.connection == null || account.homeContainerId < 0) return;
        try {
            account.connection.send(new ServerboundContainerClosePacket(account.homeContainerId));
        } catch (RuntimeException exception) {
            trace(account, "Could not close home menu: " + safeMessage(exception));
        }
        account.homeContainerId = -1;
    }

    private void stopHomeLoop(AccountSession account, String reason) {
        closeContainer(account);
        account.homeState = HomeState.OFF;
        account.homeRetries = 0;
        account.deathHomePending = false;
        account.deathHomeAttempts = 0;
        account.lastMessage = reason;
        account.updatedAt = System.currentTimeMillis();
        trace(account, "HOME LOOP STOPPED: " + reason);
        notifyStatus(account.username + ": " + reason);
    }

    private void handleResourcePack(AccountSession account, Session source, ClientboundResourcePackPushPacket packet) {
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
                        .header("User-Agent", "HomeLoop-MultiAccount/1.0")
                        .GET()
                        .build();
                HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    response.body().close();
                    throw new IOException("Resource pack download returned HTTP " + response.statusCode());
                }

                downloadedFile = Files.createTempFile("homeloop-account-pack-", ".zip");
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

                long bytes = total;
                scheduler.execute(() -> {
                    if (account.connection == source && source.isConnected()) {
                        source.send(new ServerboundResourcePackPacket(packet.getId(), ResourcePackStatus.DOWNLOADED));
                        source.send(new ServerboundResourcePackPacket(packet.getId(), ResourcePackStatus.SUCCESSFULLY_LOADED));
                        account.lastMessage = "تم تحميل حزمة موارد السيرفر (" + bytes + " بايت).";
                        account.updatedAt = System.currentTimeMillis();
                        trace(account, account.lastMessage);
                    }
                });
            } catch (Exception exception) {
                scheduler.execute(() -> {
                    if (account.connection == source) {
                        source.send(new ServerboundResourcePackPacket(packet.getId(), ResourcePackStatus.FAILED_DOWNLOAD));
                        account.lastMessage = "فشل تحميل حزمة الموارد: " + safeMessage(exception);
                        account.updatedAt = System.currentTimeMillis();
                        trace(account, account.lastMessage);
                    }
                });
            } finally {
                if (downloadedFile != null) {
                    try {
                        Files.deleteIfExists(downloadedFile);
                    } catch (IOException ignored) {
                    }
                }
            }
        });
    }

    private void scheduleRotationReplacement(AccountSession oldAccount) {
        if (!rotationEnabled || oldAccount == null || oldAccount.rotationReplacementScheduled) return;
        oldAccount.rotationReplacementScheduled = true;
        scheduler.schedule(() -> {
            if (!rotationEnabled) return;
            int slot = ACCOUNTS.indexOf(oldAccount.username);
            if (slot < 0) return;

            accounts.remove(oldAccount.username, oldAccount);
            String username = nextGeneratedUsername();
            AccountSession replacement = new AccountSession(username);
            List<String> updatedNames = new ArrayList<>(ACCOUNTS);
            updatedNames.set(slot, username);
            ACCOUNTS = List.copyOf(updatedNames);
            accounts.put(username, replacement);

            notifyStatus("تم استبدال " + oldAccount.username + " بحساب عشوائي جديد بعد مهلة ثانيتين.");
            InetSocketAddress address = rotationAddress;
            if (address != null && rotationEnabled) {
                startOne(replacement, address);
            }
        }, 2L, TimeUnit.SECONDS);
    }

    private String nextGeneratedUsername() {
        while (true) {
            if (generatedNameIndex >= generatedNamePool.size()) {
                generatedNamePool.clear();
                generatedNamePool.addAll(generateRandomAccounts(ACCOUNT_POOL_SIZE));
                generatedNameIndex = 0;
            }
            String candidate = generatedNamePool.get(generatedNameIndex++);
            if (!accounts.containsKey(candidate)
                    && !candidate.equalsIgnoreCase(primarySessionUsername)) {
                return candidate;
            }
        }
    }

    private void stopInternal(AccountSession account, String reason) {
        if (account == null) return;
        ClientSession oldSession = account.connection;
        account.connection = null;
        account.loggedIn = false;
        account.homeState = HomeState.OFF;
        account.joinState = JoinState.OFF;
        account.joinContainerId = -1;
        account.joinDeadline = 0L;
        account.homeContainerId = -1;
        account.homeRetries = 0;
        account.deathObserved = false;
        account.deathHomePending = false;
        account.deathHomeAttempts = 0;
        account.homePendingBedSlot = -1;
        account.tpaSent = false;
        account.disconnectAfterTpaAt = 0L;
        account.joinState = JoinState.OFF;
        if (oldSession != null && oldSession.isConnected()) {
            oldSession.disconnect(Component.text(reason));
        }
        account.state = "Stopped";
        account.lastMessage = reason;
        account.updatedAt = System.currentTimeMillis();
        trace(account, "STOPPED: " + reason);
    }

    private void trace(AccountSession account, String message) {
        // Keep activity logs in memory only; generated usernames are not persisted locally.
        HomeLoopClient.addLog("[Account] " + account.username + " · " + message);
    }

    private void notifyStatus(String message) {
        statusConsumer.accept(message);
    }

    private static boolean isDuplicateLoginReason(String reason) {
        if (reason == null) return false;
        String lower = reason.toLowerCase(Locale.ROOT);
        return lower.contains("already logged on")
                || lower.contains("already logged in")
                || lower.contains("logged on to this server");
    }

    private static int clampLimit(int limit) {
        return Math.max(1, Math.min(ACTIVE_ACCOUNT_SLOTS, limit));
    }

    private static List<String> normalizeSelection(Collection<String> selected) {
        if (selected == null || selected.isEmpty()) return List.of();
        Set<String> allowed = new HashSet<>(ACCOUNTS);
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String username : selected) {
            if (username != null && allowed.contains(username)) unique.add(username);
        }
        return new ArrayList<>(unique);
    }

    private static String normalizeUsername(String username) {
        return username != null && ACCOUNTS.contains(username) ? username : null;
    }

    private static String normalizeCommand(String command) {
        if (command == null) return null;
        String value = command.trim();
        while (value.startsWith("/")) value = value.substring(1);
        if (value.isEmpty() || value.length() > 256 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            return null;
        }
        return value;
    }

    private static List<String> generateRandomAccounts(int count) {
        SecureRandom random = new SecureRandom();
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        Set<String> generated = new LinkedHashSet<>();
        while (generated.size() < count) {
            StringBuilder username = new StringBuilder("Homes");
            for (int i = 0; i < 9; i++) {
                username.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            generated.add(username.toString());
        }
        return List.copyOf(generated);
    }

    private static Set<Integer> createBedItemIds() {
        List<net.minecraft.item.Item> beds = List.of(
                Items.WHITE_BED, Items.ORANGE_BED, Items.MAGENTA_BED, Items.LIGHT_BLUE_BED,
                Items.YELLOW_BED, Items.LIME_BED, Items.PINK_BED, Items.GRAY_BED,
                Items.LIGHT_GRAY_BED, Items.CYAN_BED, Items.PURPLE_BED, Items.BLUE_BED,
                Items.BROWN_BED, Items.GREEN_BED, Items.RED_BED, Items.BLACK_BED
        );
        Set<Integer> ids = new HashSet<>();
        for (net.minecraft.item.Item bed : beds) {
            ids.add(Registries.ITEM.getRawId(bed));
        }
        return Collections.unmodifiableSet(ids);
    }

    private static InetSocketAddress parseAddress(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Server address is empty.");
        String input = value.trim();
        String parsedHost = input;
        int parsedPort = 25565;

        if (input.startsWith("[")) {
            int closingBracket = input.indexOf(']');
            if (closingBracket < 0) throw new IllegalArgumentException("Invalid IPv6 address.");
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
            throw new IllegalArgumentException("Invalid server address or port.");
        }
        return new InetSocketAddress(parsedHost, parsedPort);
    }

    private static String plainReason(Component reason) {
        try {
            return reason == null ? "Connection closed." : PLAIN_TEXT.serialize(reason);
        } catch (RuntimeException ignored) {
            return "Connection closed.";
        }
    }

    private static String safeMessage(Throwable throwable) {
        String message = throwable.getMessage();
        return message == null || message.isBlank()
                ? throwable.getClass().getSimpleName()
                : message;
    }

    private static final class AccountSession {
        private final String username;
        private volatile ClientSession connection;
        private volatile String state = "Stopped";
        private volatile String lastMessage = "لم يبدأ الاتصال بعد.";
        private volatile boolean loggedIn;
        private volatile JoinState joinState = JoinState.OFF;
        private volatile int joinContainerId = -1;
        private volatile int joinStateId;
        private volatile int joinMenuSlots;
        private volatile int joinEmeraldSlot = 39;
        private volatile int interactionSequence;
        private volatile long joinClickAt;
        private volatile long joinDeadline;
        private volatile HomeState homeState = HomeState.OFF;
        private volatile int homeContainerId = -1;
        private volatile int homeStateId;
        private volatile int homeRetries;
        private volatile long homeDeadline;
        private volatile long homeMenuOpenedAt;
        private volatile boolean homeItemsSeen;
        private volatile long updatedAt;
        private volatile long homePressCount;
        private volatile int homePendingBedSlot = -1;
        private volatile boolean deathObserved;
        private volatile boolean deathHomePending;
        private volatile int deathHomeAttempts;
        private volatile long nextConnectAttemptAt;
        private volatile long nextConnectAllowedAt;
        private volatile boolean registrationFlowStarted;
        private volatile boolean tpaSent;
        private volatile long disconnectAfterTpaAt;
        private volatile boolean rotationReplacementScheduled;

        private AccountSession(String username) {
            this.username = username;
        }

        private boolean homeLoopEnabled() {
            return homeState != HomeState.OFF;
        }

        private boolean isActive() {
            return "Queued".equals(state) || "Connecting".equals(state) || "Online".equals(state);
        }
    }
}
