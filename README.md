# Homes Client — Fabric 1.21.11

Client-side home automation with simple GitHub text-file activation.

## Activation keys
- The active list is the root file `keys.txt`.
- It contains SHA-256 hashes, not the real access codes, because this repository is public.
- Give users one of the three access codes shared privately by the owner.
- Remove a hash line from `keys.txt` to revoke that code.
- The mod checks the key file at activation and every 6 hours while running.
- A deleted or empty key file disables activation; a removed key logs out at the next check.
- A temporary GitHub/network error is retried after 5 minutes without immediately logging out an active user.
- Keys are held in memory only. Users enter the code again after restarting Minecraft.

## Create a hash for a new key
Run:

```bash
python tools/key_hash.py "YOUR-NEW-ACCESS-CODE"
```

Copy the printed SHA-256 line into `keys.txt`. To revoke a key, delete its hash line and push the update.

## Controls
- `=` toggles automation.
- `F7` opens the compact settings panel.
- The settings panel has a LOG OUT button.

## Trigger modes
- **On death only**: starts a home sequence when the player dies.
- **Interval**: starts immediately, then repeats after the configured interval (8 seconds by default).

## Home commands
Both `/home` and `/t home` are enabled by default and sent sequentially. If a command does not open a selector, the other is tried after the retry delay.

## Retry behavior
When the selector or a bed is not found, the current command is retried after 1 second by default. Timing options are configurable in F7.

## Build
Java 21, Gradle 9.2, Minecraft 1.21.11, Fabric Loader, and Fabric API. GitHub Actions builds on pushes to `main`.

## Multi-account center
- Press `F8` while connected to a server to open the account center in the same Minecraft window.
- Select all accounts, a random half, or a random subset; the launch order is shuffled automatically.
- Start schedules one account every 5 seconds, then pauses 10 seconds after each group of 6 accounts.
- Each background account sends `/reg kilo kilo` once after login, selects hotbar slot 1, opens the server selector, clicks menu slot 39, then sends `/tpa el_eswad`.
- After sending the TPA, the account stays online for 20 seconds and disconnects. There is no automatic reconnect loop.
- Click one account to focus it, send a custom command to it, toggle its Home Loop, or stop only the selected accounts.
- Account names are the configured list in `MultiAccountManager.java`; the current pool contains the existing 15 usernames.
