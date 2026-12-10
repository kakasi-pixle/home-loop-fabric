# Home Loop — Fabric 1.21.11

Single-account client mod for the Minecraft player currently active in the game window.

## Features
- `=` toggles Auto Home.
- `F7` opens Auto Home Settings.
- Adjustable Home cooldown, bed-click delay, menu wait, retry delay, close delay, and death delay.
- Timing controls use 0.1-second increments.
- Optional Home on Death with a configurable initial delay and retry.
- Compact settings UI with adjustable GUI size.
- Console log with a persistent total count of `/home` sends.
- Quick commands: `/sethome home` and `/delhome home`.
- Settings are saved in `.minecraft/config/homeloop-auto-home.properties`.

## Account scope
This mod only controls the account already logged into the current Minecraft window. It has no alt-account list, background account connections, account switching, or account manager.

## Build
Java 21, Minecraft 1.21.11, Fabric Loader and Fabric API.
