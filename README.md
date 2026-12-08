# Home Loop (Fabric 1.21.11)

A client-side mod for single-player and multiplayer servers. It includes the original Home Loop for the main Minecraft player and a multi-account panel that controls five headless offline-mode accounts from the same visible Minecraft window.

## Requirements
- Minecraft Java 1.21.11, Fabric Loader, and Fabric API.
- Windows.
- Node.js 22 or newer with npm available in PATH. The mod installs its Mineflayer helper package into `.minecraft/config/homeloop-bots` automatically the first time the account manager is opened.
- The target server must allow offline-mode accounts and permit the additional connections. Use this only on servers where multiple automated accounts are allowed.

## Multi-Account Manager
1. Join the server in your normal Minecraft window.
2. Press `O` to open the Multi-Account Manager.
3. Enter the server address and port.
4. Use Connect All or connect accounts individually.
5. Use each row's Toggle Loop button, or Start All Loops / Stop All Loops.
6. Press Escape or Close to return to Minecraft. The five connections remain active in the background while the game is open.
7. Closing Minecraft disconnects the background accounts.

The preconfigured offline usernames are:
- `THEnniihhak`
- `JJUIDkddn`
- `ksadiuUU`
- `mmanhhfu`
- `IAMdhhaoo`

Each account runs its own Home Loop: send `/home`, wait for a container menu, click a red bed if present (otherwise the first bed), wait 0.5 seconds, close the menu, wait 7 seconds, and repeat.

## Original main-account Home Loop
Press `=` to start or stop Home Loop for the main Minecraft account.

## Build
Use Java 21 or newer:

```bash
gradle clean build
```

The distributable file is `build/libs/home-loop-1.0.3.jar`. Do not install the `-sources.jar`.
