# RankedSMP (private remake)

Paper 26.3 plugin, Java 25. Written from the feature description of the RankedSMP
plugin on Modrinth; no code from it is used.

## Install
Put `RankedSMP-1.0.0.jar` in the server's `plugins` folder, restart, then run `/rankedsmp start`.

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
rank #1 spear are never limited.

## Champion's Spear
Rank #1 receives an unbreakable Netherite Spear with Lunge III. It cannot be dropped
and stays with its owner on death, moving on only if #1 changes. Old copies are
deleted. Other Lunge III spears and books are lowered to Lunge II when a player has them.

## Source layout
    build.gradle.kts
    settings.gradle.kts
    .github/workflows/build.yml
    src/main/resources/plugin.yml
    src/main/resources/config.yml
    src/main/java/rankedsmp/*.java
