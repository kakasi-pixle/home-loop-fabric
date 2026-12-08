# Home Loop + Alt Manager (Fabric 1.21.11)

## Alt Manager diagnostic build 1.1.4
- Starts one test connection only, then stops after the single TPA attempt.
- After the destination-entry signal, waits the configured 20-second TPA delay and sends exactly one command.
- The displayed command is `/tpa mr_nelo`. For Minecraft 1.21.11, the protocol packet's command field must omit the slash, so the network payload is `tpa mr_nelo`.
- Keeps that test connection open for 15 seconds after queueing the command.
- Server system-chat messages are converted to readable plain text and saved in `config/homeloop-alt-debug.log`.
- The log records the exact outgoing command, its protocol payload, and all server messages received during the 15-second response window.
- This is a one-account diagnostic run; it does not launch another account automatically afterward.

## F8 controls
- First press: start the single-account diagnostic.
- Second press: enable live diagnostics in the game chat and console.
- Third press: stop the test immediately.

## Build
Java 21, Minecraft 1.21.11, Fabric Loader and Fabric API.
