# RankedSMP (private remake)

Paper 26.3 plugin, Java 25. Written from the feature description of the RankedSMP
plugin on Modrinth; no code from it is used.

## Install
Put `RankedSMP-1.1.0.jar` in the server's `plugins` folder, restart, then run `/rankedsmp start`.

## Commands
| Command | Who | What it does |
|---|---|---|
| `/rankedsmp help` | everyone | Help |
| `/rankedsmp start` | op | Random ranks 1-20 for online players |
| `/rankedsmp manage` | op | Rank menu |
| `/rankedsmp rank set <player> <1-20>` | op | Set a rank |
| `/rankedsmp rank remove <player>` | op | Remove a rank |
| `/rankedsmp give mace <player>` | op | HierArchy Hammer |
| `/extrainventory`, `/ei`, `/einv` | ranks 1-10 | Extra inventory |
| `/itemlimit add <item> <amount>` | op | Set a limit |
| `/itemlimit remove <item>` | op | Remove a limit |
| `/itemlimit list` | op | Show limits |
| `/spear` | rank #1 or op | Restore the spear to rank #1 |

## Item limits
One total across inventory, armor, offhand, cursor, crafting grid, extra inventory,
and shulker boxes or bundles being carried. Ender chest is not counted. Extras are
dropped. Creative, spectator and `itemlimit.bypass` are exempt. The hammer and the
rank items are never limited.

## Ranks 1-5
`/rankedsmp start` only hands out ranks 6-20. Only the owner (`owner` in config.yml)
can give, move or remove ranks 1-5.

| Rank | Item (all unbreakable) |
|---|---|
| 1 | Netherite Spear: Lunge III, Sharpness V, Knockback II, Looting III |
| 2 | Netherite Chestplate: Protection IV, Curse of Binding |
| 3 | Netherite Leggings: Protection IV, Swift Sneak III, Curse of Binding |
| 4 | Netherite Boots: Protection IV, Depth Strider III, Feather Falling IV, Soul Speed III, Curse of Binding |
| 5 | Netherite Helmet: Protection IV, Aqua Affinity, Respiration III, Curse of Binding |

Armor is equipped automatically. A ranked player who kills the holder takes the item;
it goes back to the rank when that rank changes hands. Rank items can't be dropped.
To replace a lost one, the owner runs `rank set` with the same rank again (`/spear` for #1).

**Elytra (rank 2):** right-click an elytra while wearing the chestplate to attach wings.
Keep the elytra in your inventory; it wears out as you fly. Right-click again to detach.

## Server-wide rules
Other netherite armor becomes diamond. Protection is capped at III, Sharpness at V,
and Lunge is removed from everything except the rank 1 spear.

## Source layout
    build.gradle.kts
    settings.gradle.kts
    .github/workflows/build.yml
    src/main/resources/plugin.yml
    src/main/resources/config.yml
    src/main/java/rankedsmp/*.java
