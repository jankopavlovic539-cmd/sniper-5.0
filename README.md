# Sniper (Fabric, Minecraft 1.21.11, client-side)

Open the menu with **K** (rebind in Controls) or type `//sniper` (double slash, never sent to the server). Also `//sniper on|off|safe|rage`.

## Build
Needs JDK 21 and Gradle 9.2+.
    gradle build
The jar is in build/libs/ (use `sniper-1.0.0.jar`, not the -sources jar).

No Gradle? Push this folder to a GitHub repo; the Actions workflow builds the jar and uploads it as an artifact.

## Notes
- Menu tabs: Trade, Presets (Safe / Custom / Rage), Delays, Commands (editable), Features, Stats. `J` is a panic key that toggles the bot.
- HUD: a movable profit overlay (HUD tab > Move & resize). Tax (default 2%) is charged on every buy and every sell.
- Prices are read from item tooltips ("Price: $20M" style). If it never finds deals, adjust PRICE_LINE in SniperBot.java.
- Confirm screens are detected by lime glass pane / "confirm" in the name.
- Only the first AH page is scanned and listings are assumed to be single items.
- Config file: config/sniper.json. The bot always starts OFF.
