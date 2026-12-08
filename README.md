# Home Loop + Alt Manager (Fabric 1.21.11)

Client-side Fabric mod for Minecraft 1.21.11.

## Build
Use Java 21 or newer:

```bash
gradle clean build
```

Install `build/libs/home-loop-1.1.2.jar` from the GitHub Actions artifact. Do not install the `-sources.jar` or `-dev-shadow.jar`.

## Home Loop
- Join a server and press `=`.
- The mod sends `/home`, clicks a bed from the menu, closes it after 0.5 seconds, and repeats after 8 seconds.
- If the menu or bed is missing, it retries `/home` after 3 seconds.
- Press `=` again to stop.

## Alt Manager
1. Join the target server in Minecraft first.
2. Press `F8` once to start the Alt Manager.
3. After joining, the client sends `/reg kilo kilo`, waits 7 seconds, selects hotbar slot 1, and right-clicks it.
4. After the selector opens, it waits 5 seconds and clicks fixed slot `39` (zero-based), matching row 5, column 4 in the supplied menu image.
5. It waits for an actual teleport/entry signal. If none is received within 30 seconds, it stops and reports the current stage and diagnostic flags rather than sending TPA.
6. After entry is detected, it waits 20 seconds and sends `/tpa mr_nelo` once.
7. It switches to the next unique username. After five successful accounts, it waits 40 seconds before starting another batch.

## F8 controls
- First press: start the Alt Manager.
- Second press: enable live diagnostics. Incoming server chat and packet events appear in game chat and the Java console.
- Third press: stop the Alt Manager.

Diagnostics are also written to `config/homeloop-alt-debug.log`. Used usernames are stored in `config/homeloop-alt-used-names.txt`.

## Resource packs
When the server offers a resource pack, the Alt Manager automatically accepts it, downloads it over HTTP/HTTPS (up to 128 MiB), verifies its SHA-1 when supplied, then reports download completion.

## Requirements
- The server must allow offline-mode username connections and provide a `/reg` command.
- The first hotbar slot must contain the selector item.
- The selector layout must match the supplied image, with the target at zero-based slot 39.
- This manager creates offline-mode player names, not Microsoft/Mojang accounts. It is intended for servers you administer.
- The client bots are background network sessions, not separate controllable Minecraft windows.
