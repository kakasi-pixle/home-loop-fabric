# Home Loop + Alt Manager (Fabric 1.21.11)

## Alt Manager update 1.1.3
- After the fixed selector slot 39 is clicked, the manager now waits exactly 20 seconds and sends the TPA command without depending on a respawn/position packet.
- The command packet contains `tpa mr_nelo` without a leading slash. This is the correct protocol representation of the in-game command `/tpa mr_nelo`.
- It keeps the connection open for another 3 seconds after sending, to allow the outgoing command to flush and the server response to arrive before switching accounts.
- Outgoing command attempts and incoming server chat are written to `config/homeloop-alt-debug.log`.
- Press F8 once to start, a second time to enable live diagnostics, and a third time to stop.

## Prior behavior retained
- After `/reg kilo kilo`, wait 7 seconds, use the first hotbar slot with right-click, wait 5 seconds, then click fixed selector slot 39.
- Resource pack requests are automatically accepted and downloaded.
- Unique offline-mode usernames are saved in `config/homeloop-alt-used-names.txt`.
- Five accounts per batch, then a 40-second pause.

## Build
Java 21, Minecraft 1.21.11, Fabric Loader and Fabric API.
