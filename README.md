# Potion Auto Use

A client-side Fabric mod for Minecraft **26.4** and **26.4.1** (Java 25).

> **Notice:** This mod is not designed as a cheat. Do not use it on multiplayer servers without the server's permission.
> It automates normal player actions that the vanilla server accepts from any client. Many servers treat automation like this as cheating.
> Use it in singleplayer, on your own server, or on a server that has given you permission.

Press one key to use one potion of each configured type from your inventory, in list order. One type covers all of its durations, strengths, and normal, splash, and lingering forms. For example, `swiftness` covers Potion of Swiftness, Long Swiftness, Strong Swiftness, and their splash and lingering versions.

Normal potions are drunk. Splash and lingering potions are thrown in the direction you are looking, so stand where you want them to land. The selected hotbar slot does not change. Each potion is swapped into that slot, used, and swapped back. The consumed potion (or the rest of its stack) ends up in the slot it came from, and every other item stays where it was.

## Requirements

- Minecraft 26.4 or 26.4.1
- Fabric Loader 0.20.1 or newer
- Fabric API for your game version: `0.169.4+26.4` for 26.4, or `0.170.0+26.4.1` for 26.4.1
- Java 25

## Build

```bash
./gradlew build
```

Put `build/libs/potion-autouse-1.0.0.jar` and the Fabric API build for your game version into your Minecraft `mods/` folder.

The project builds against 26.4 by default. To build against the 26.4.1 patch release, run:

```bash
./gradlew build -Pminecraft_version=26.4.1 -Pfabric_api_version=0.170.0+26.4.1
```

## Use

- Default use key: **K**.
- Default throw key: **U** (throws harmful potions at others).
- Default config menu key: **J**.
- Change all three in **Options > Controls > Key Binds > Potion Auto Use**.
- Press the use key while no menu is open. The mod uses the first matching potion stack in the hotbar, then the main inventory. Any strength, duration, or potion form of the configured type matches.
- If a configured potion is missing, the mod skips it.
- If you already have any effect that a potion type grants, the mod skips that type while the effect has more time left than the refresh limit. For example, with the default limit of 10 seconds, it skips `swiftness` while Speed has more than 10 seconds left, and uses the potion again when Speed has 10 seconds or less left. A limit of 0 means it never uses the potion while its effect is active. An infinite effect always skips the potion.
- Potions in the offhand are not used.
- If a menu or another container is open between potions, the mod waits until it closes.
- If the held slot changes during a drink, the mod cancels that drink and swaps the items back.
- If the inventory was changed by hand during a drink, the mod does not overwrite your changes.

## Throw harmful potions at others

Press **U** in a world. The mod finds the nearest other player or mob within the attack range that it can see, then throws one splash or lingering potion of each type in the attack list at that target. It skips normal drinkable potions. If no target is in range, it does nothing and shows a message.

Instant-effect potions, such as harming, do not stack as an effect. The mod throws `instant_count` of them at the target before it moves on to the next type (default 3). It throws only as many as you have.

The player is aimed at the target only for the throw and turned back at once, so the camera does not move. The mod waits the throw delay in ticks between throws. It stops when no target is in range or no potion of the list is left.

The mod uses normal vanilla actions (inventory swap, use item, release use item), so the server does not need the mod.

## Config menu

Press **J** in a world to open the in-game config menu.

- Each potion type in a list has a small potion bottle icon.
- **Add Potion** opens a list of potion types that have an effect. Click a type to add it to the end of the list. Selected types stay in the picker and turn gray. Use **Back** to return to the config list. The type covers all of its durations, strengths, and potion forms.
- Use the **up** and **down** arrow buttons to change the order.
- Use **X** to remove a potion from the list.
- Use **Prev** and **Next** to change pages.
- The field at the top sets the refresh limit in seconds. It is the amount of time left on an effect at which the mod uses the potion anyway.
- **Attack...** opens the attack list and its settings. **Add Potion** there lists only potion types with a harmful effect. The **Range** field sets the target range in blocks (1 to 32). The **Throw delay** field sets the pause between throws in ticks (0 to 100). The **Instant potions per target** field sets how many instant-effect potions, such as harming, to throw at one target (1 to 16, default 3). The **Players** and **Mobs** buttons choose what the mod targets. **Save** writes both lists and all settings.
- **Save** writes the list to `config/potionautouse.json` and closes the menu.
- **Cancel** or **Esc** closes the menu without saving.
- The menu cannot be opened while a potion sequence is running.
- The menu works in singleplayer and on servers. Only the client config changes.

## Config file

The config file is created on first launch at `config/potionautouse.json` in your Minecraft folder. The menu edits this same file:

```json
{
  "refresh_seconds": 10,
  "potions": [
    "minecraft:fire_resistance",
    "minecraft:water_breathing",
    "minecraft:night_vision",
    "minecraft:swiftness",
    "minecraft:strength",
    "minecraft:regeneration",
    "minecraft:healing"
  ],
  "attack": {
    "range": 16,
    "throw_delay_ticks": 10,
    "target_players": true,
    "target_mobs": true,
    "instant_count": 3,
    "potions": [
      "minecraft:harming",
      "minecraft:slowness",
      "minecraft:weakness",
      "minecraft:poison"
    ]
  }
}
```

- `refresh_seconds` is the refresh limit in seconds (0 to 3600, default 10). It is optional. A potion type is skipped while any effect it grants is active and has more than this many seconds left.
- `attack` holds the settings for the throw keybind. `range` is the target range in blocks (1 to 32, default 16). `throw_delay_ticks` is the pause between throws in ticks (0 to 100, default 10). `target_players` and `target_mobs` turn the two target kinds on or off. `instant_count` is how many instant-effect potions (1 to 16, default 3) are thrown at one target before the next type. `attack.potions` uses the same base potion type format as `potions`. Only splash and lingering potions of those types are thrown.
- Each string is a **base potion type**: `minecraft:strength`, `minecraft:swiftness`, `minecraft:healing`, and so on. The `minecraft:` prefix can be left out.
- `swiftness` matches Potion of Swiftness, Long Swiftness, Strong Swiftness, and all splash and lingering versions. The first matching stack in slot order is used.
- Do not list `long_` or `strong_` names. The mod converts old entries such as `minecraft:long_swiftness` or `minecraft:strong_swiftness` to `minecraft:swiftness` when it loads the file.
- Do not list item ids such as `minecraft:potion`, `minecraft:splash_potion`, or `minecraft:lingering_potion`. They are not potion types and are ignored.
- The list is deduplicated by type. Entries are used in the order written.
- The file is read again when it changes on disk. Unknown or invalid entries are logged and skipped.
- An empty or fully invalid list makes the key show a message and do nothing.

## How it works

- `PotionAutoUseClient` registers the keybinds and client tick handler.
- `PotionConfig` reads, validates and saves the config.
- `PotionConfigScreen` and `PotionPickerScreen` are the in-game config menu.
- `PotionUseManager` runs the use sequence and restores the slots. Normal potions are drunk over time; splash and lingering potions are thrown at once.
- `MinecraftMixin` stops vanilla from releasing a normal potion when the right-click key is not held during the automatic drink.

If the server does not finish a normal potion within 10 seconds, the mod releases it and restores the slots.
