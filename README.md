# Home Loop + Alt Manager (Fabric 1.21.11)

Client-side Fabric mod for Minecraft 1.21.11.

## Build
Use Java 21 or newer:

```bash
gradle clean build
```

Install `build/libs/home-loop-1.1.0.jar` from the GitHub Actions artifact. Do not install the `-sources.jar` or `-dev-shadow.jar`.

## Home Loop
1. Install Fabric Loader and Fabric API for Minecraft 1.21.11.
2. Join a server and press `=`.
3. The mod sends `/home`, waits for a container menu, clicks a red bed if present (otherwise the first bed), waits 0.5 seconds, and closes the menu.
4. It waits 8 seconds and sends `/home` again.
5. If the menu or bed does not appear, it retries `/home` after 3 seconds.
6. Press `=` again to stop.

## Alt Manager
1. Join the target server in Minecraft first.
2. Press `F8` to start or stop the Alt Manager.
3. The manager reads the connected server address and connects one offline-mode client at a time.
4. Each client gets a unique random username containing 5–9 lowercase English letters or digits. Used names are saved in `config/homeloop-alt-used-names.txt` and are not reused.
5. After joining, the client sends `/reg kilo kilo`, selects hotbar slot 1, right-clicks the compass, and selects the first emerald item in the opened menu.
6. After detecting entry (or a bounded 18-second fallback), it waits 7 seconds and sends `/tpa mr_nelo` once, then disconnects and proceeds to the next username.
7. After five successful accounts, it waits 40 seconds before starting another batch of five. Press `F8` to stop the cycle.

### Alt Manager requirements
- This mode is intended for a server you administer and must allow offline-mode username connections and a `/reg` command.
- It does not create Microsoft/Mojang accounts. It creates distinct offline-mode player names on servers configured to accept them.
- The compass must be in hotbar slot 1, and the selector option must use the vanilla emerald item ID (its display name may differ).
- If the server is online-mode only, or uses a different registration/menu flow, the Alt Manager will stop with a connection or timeout message.
- The client bots are separate background network sessions; they are not additional controllable windows.

## Keys
- `=`: Toggle Home Loop.
- `F8`: Toggle Alt Manager.
