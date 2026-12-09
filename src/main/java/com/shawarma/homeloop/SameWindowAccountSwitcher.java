package com.shawarma.homeloop;

import com.shawarma.homeloop.mixin.MinecraftClientSessionAccessor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.session.Session;
import net.minecraft.text.Text;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class SameWindowAccountSwitcher {
    private enum Stage {
        IDLE,
        WAITING_FOR_ALT_DISCONNECT,
        CONNECTING_ALT,
        CONTROLLING_ALT,
        WAITING_FOR_MAIN_DISCONNECT,
        CONNECTING_MAIN
    }

    private static Stage stage = Stage.IDLE;
    private static Session originalSession;
    private static ServerInfo originalServerInfo;
    private static String serverAddress;
    private static String controlledUsername;
    private static MultiAccountManager accountManager;
    private static long connectStartedAt;
    private static boolean timeoutNotified;

    private SameWindowAccountSwitcher() {
    }

    public static void beginControl(
            MinecraftClient client,
            MultiAccountManager manager,
            String username,
            String address
    ) {
        if (stage != Stage.IDLE) {
            notify(client, "يوجد تبديل حسابات قيد التنفيذ بالفعل.");
            return;
        }

        if (client.player == null || client.world == null || client.getNetworkHandler() == null) {
            notify(client, "لازم تكون داخل السيرفر قبل التحكم في حساب إضافي.");
            return;
        }

        if (username == null || username.isBlank() || !ServerAddress.isValid(address)) {
            notify(client, "اسم الحساب أو عنوان السيرفر غير صالح.");
            return;
        }

        if (username.equalsIgnoreCase(client.getSession().getUsername())) {
            notify(client, "ده الحساب الحالي بالفعل؛ تقدر تتحكم فيه مباشرة.");
            return;
        }

        originalSession = client.getSession();
        originalServerInfo = client.getCurrentServerEntry();
        serverAddress = address;
        controlledUsername = username;
        accountManager = manager;
        timeoutNotified = false;

        HomeLoopClient.stopAutomationForAccountSwitch(client);
        manager.stopSelected(Set.of(username));

        stage = Stage.WAITING_FOR_ALT_DISCONNECT;
        notify(client, "جارٍ تبديل النافذة إلى الحساب " + username + "...");
        client.disconnectWithProgressScreen();
    }

    public static void returnToMain(MinecraftClient client) {
        if (stage == Stage.IDLE) {
            notify(client, "أنت بالفعل على الحساب الأساسي.");
            return;
        }

        if (stage == Stage.WAITING_FOR_MAIN_DISCONNECT || stage == Stage.CONNECTING_MAIN) {
            return;
        }

        HomeLoopClient.stopAutomationForAccountSwitch(client);
        stage = Stage.WAITING_FOR_MAIN_DISCONNECT;
        timeoutNotified = false;
        notify(client, "جارٍ الرجوع للحساب الأساسي...");
        client.disconnectWithProgressScreen();
    }

    public static void tick(MinecraftClient client) {
        if (stage == Stage.IDLE) {
            return;
        }

        boolean disconnected = client.getNetworkHandler() == null && client.world == null;

        if (stage == Stage.WAITING_FOR_ALT_DISCONNECT && disconnected) {
            setSession(client, createOfflineSession(controlledUsername));
            connect(client, controlledUsername);
            stage = Stage.CONNECTING_ALT;
            connectStartedAt = System.currentTimeMillis();
            return;
        }

        if (stage == Stage.CONNECTING_ALT && client.player != null && client.world != null) {
            stage = Stage.CONTROLLING_ALT;
            notify(client, "أنت تتحكم الآن في " + controlledUsername
                    + ". استخدم WASD والماوس، واضغط F9 للرجوع.");
            return;
        }

        if (stage == Stage.WAITING_FOR_MAIN_DISCONNECT && disconnected) {
            setSession(client, originalSession);
            connect(client, originalSession.getUsername());
            stage = Stage.CONNECTING_MAIN;
            connectStartedAt = System.currentTimeMillis();
            return;
        }

        if (stage == Stage.CONNECTING_MAIN && client.player != null && client.world != null) {
            String altToReconnect = controlledUsername;
            String addressToReconnect = serverAddress;
            MultiAccountManager managerToUse = accountManager;

            stage = Stage.IDLE;
            originalSession = null;
            originalServerInfo = null;
            serverAddress = null;
            controlledUsername = null;
            accountManager = null;
            timeoutNotified = false;

            notify(client, "رجعت للحساب الأساسي. جاري إعادة اتصال الحساب الإضافي بالخلفية.");
            if (managerToUse != null && altToReconnect != null && addressToReconnect != null) {
                managerToUse.startSelected(Set.of(altToReconnect), addressToReconnect,
                        managerToUse.maxConnections());
            }
            return;
        }

        if ((stage == Stage.CONNECTING_ALT || stage == Stage.CONNECTING_MAIN)
                && !timeoutNotified
                && System.currentTimeMillis() - connectStartedAt > 45_000L) {
            timeoutNotified = true;
            notify(client, "الاتصال أخذ وقتًا طويلًا. لو لم يدخل الحساب، اضغط F9 للرجوع.");
        }
    }

    public static boolean isControlling() {
        return stage == Stage.CONTROLLING_ALT || stage == Stage.CONNECTING_ALT;
    }

    private static void connect(MinecraftClient client, String displayName) {
        ServerInfo info = originalServerInfo;
        if (info == null) {
            info = new ServerInfo("Home Loop - " + displayName, serverAddress, ServerInfo.ServerType.OTHER);
        }

        ConnectScreen.connect(
                new TitleScreen(),
                client,
                ServerAddress.parse(serverAddress),
                info,
                false,
                null
        );
    }

    private static void setSession(MinecraftClient client, Session session) {
        ((MinecraftClientSessionAccessor) client).homeloop$setSession(session);
    }

    private static Session createOfflineSession(String username) {
        UUID uuid = UUID.nameUUIDFromBytes(
                ("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8)
        );
        return new Session(username, uuid, "", Optional.empty(), Optional.empty());
    }

    private static void notify(MinecraftClient client, String message) {
        Text text = Text.literal("[Home Loop] " + message);
        if (client.player != null) {
            client.player.sendMessage(text, false);
        } else if (client.inGameHud != null) {
            client.inGameHud.getChatHud().addMessage(text);
        }
    }
}
