# Home Loop + Alt Manager (Fabric 1.21.11)

## Alt Manager diagnostic build 1.1.5
- Starts one test connection only, then stops after the single TPA attempt.
- After selecting fixed selector slot 39, it waits for a destination-entry signal: a server teleport/welcome message or successful resource-pack download and acknowledgement.
- A generic player-position packet alone is not treated as final entry because it may occur while the server is still queueing the player.
- When entry is confirmed, the manager immediately queues `/tpa mr_nelo`.
- The displayed command includes `/`; the Minecraft 1.21.11 `chat_command` packet payload correctly omits it and contains `tpa mr_nelo`.
- Keeps the test account connected for 15 seconds after queueing the command.
- Server messages are converted to readable plain text and saved in `config/homeloop-alt-debug.log`.
- The log records the outgoing command, its protocol payload, and all server messages received during the response window.
- If no entry signal arrives within 30 seconds after clicking slot 39, the test stops without sending TPA.

## F8 controls
- First press: start the single-account diagnostic.
- Second press: enable live diagnostics in game chat and the Java console.
- Third press: stop the test immediately.

## Build
Java 21, Minecraft 1.21.11, Fabric Loader and Fabric API.
