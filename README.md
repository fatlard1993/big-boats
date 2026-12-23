# Big Boats

<a href="https://fatlard1993.github.io/ender-index/mod/github/fatlard1993/big-boats"><img src="https://fatlard1993.github.io/ender-index/badge.svg" alt="Get it on ender index"></a>

Build a ship out of ordinary blocks, put a helm on it, christen it with a bottle and sail the whole thing away as one vessel.

![A small ship built of planks and logs under way on open water, its sail of white wool set on a log mast, and somebody standing at the wheel on the raised stern](screenshots/sailing.jpg)

## What it does

- **Build any structure** using standard Minecraft blocks, and place a **Ship's Helm** facing the direction you want to sail. A plain helm holds a ship of up to **100 blocks**; the **Tonnage** enchantment on the helm raises that to **2,000 blocks**.
- **Throw a Christening Bottle** at any part of your ship structure to launch her, and name the bottle in an anvil to name your ship.
- **Right-click the helm to board your ship**; right-click it again while piloting to stop and dock, her blocks set back in the world.
- **A ship at sea is still a working ship.** Chests, furnaces, crafting tables and doors aboard work while she sails, anyone standing on the deck is carried along, and below the waterline she is a dry hold.
- **Whoever throws the christening bottle owns the ship**, and can lock her with `/ship-lock lock`.
- Use a **breeze rod** on a placed helm to make it **Windborne**: her pilot can climb into the air and dive under the sea.

### Controls

| Key | Action |
|-----|--------|
| W | Accelerate forward |
| S | Accelerate backward |
| A | Rotate left |
| D | Rotate right |
| Shift | Dismount (docks the ship) |
| Y | Helm view or behind the ship |
| Space | Climb (Windborne helm) |
| Space, looking down | Dive (Windborne helm) |

## Fleet battle

With [PvP Dimensions](https://github.com/fatlard1993/pvp-dimensions) installed, two teams can fight it out at sea: a ship each, built and christened at either end of an open ocean, and the battle lost by whoever's helm breaks first or whose hull is shot and blasted to a third. An admin makes a preset of it under **From other mods**.

## Learn more

- [Building, the helm and christening](docs/building.md): what a ship can be made of and carry, the helm, and launching her.
- [Sailing](docs/sailing.md): speed, turning, the view, collisions, the controls, and docking.
- [Ferries](docs/ferries.md): a copper golem or an NPC at the helm, who takes a fare and sails you to a berth you named.
- [Working at sea](docs/working-at-sea.md): what aboard works while she sails, and what waits until she docks.
- [In the village](docs/villages.md): the shipbuilding kit a fisherman sells with [Village Quests](https://github.com/fatlard1993/village-quests), and the boatwright's slip [Village Builder](https://github.com/fatlard1993/village-builder) builds.
- [Items](docs/items.md): the christening bottle and the helm with their recipes, and the Tonnage, Ram and Windborne enchantments.
- [Fleet battle](docs/fleet-battle.md): the game for two teams with PvP Dimensions, how a ship is struck at sea and in port, and its settings.
- [Owning a ship, and the map](docs/owning.md): the `/ship-lock` commands, who can do what to a locked ship, and ships on [Map++](https://github.com/fatlard1993/map-plus-plus)'s minimap.
- [With other mods](docs/with-other-mods.md): pirate ships and tradeships to take, following a ship on a sloop of your own, chests that keep their paint and locks at sea, and ships on the web map.

## For server owners

### Village Quests standing

A fisherman sells the makings from 50 standing with his village, where Village Quests' Esteemed begins.

### Pandorical

Big Boats goes on the server only, with [Fabric API](https://modrinth.com/mod/fabric-api), and **[Pandorical](https://github.com/fatlard1993/pandorical) is required there and on every player's client**: the helm and the christening bottle are new items, and a client without Pandorical has no entry for them. Pandorical is also what draws a ship and carries a player on its deck, so a client without it, or with an older Pandorical, sees no ship at all. A client too old to walk structures cannot stand on her at sea; sit on a cushion instead.

### Blocks at sea from other mods

Clicking blocks at sea needs Pandorical on the client. Other mods' blocks join in through the `pandorical:usable_on_structures` block tag (to be clicked) and `big-boats-justfatlard:ticks_at_sea` (to keep running while she sails).

### Commands for ops

`/bigboats cleanup-lights` removes orphaned light blocks within 50 blocks of you. Active ships re-place theirs next tick.

### Technical details

- **Ship lighting**: Light-emitting blocks on ships place invisible light blocks that move with the ship
- Collision checks all block corners to prevent clipping
- Hull-only collision optimization skips interior blocks
- **Blocks at sea**: while a ship sails, her blocks answer from coordinates far above any build height (y 1600 and up, x from 30,000,000), one stretch per ship. Nothing is placed there and no chunk loads; it is where a log line about a block at sea will point
- **On other maps**: a ship shows on any map that reads Pandorical's map markers
- Crash recovery: ships sailing when the server stops are force-docked on restart with all blocks restored. A ship whose undock was interrupted part-way resolves to whichever side of that it had reached, rather than being saved mid-transition

### Mods that do the same job

Valkyrien Skies and Eureka! Ships sail ships built of blocks too. Each is listed as a conflict in this mod's manifest, so the loader says so at startup.

### Development

Installing, building and where to report problems are in [DEVELOPMENT.md](DEVELOPMENT.md).

### License

MIT, see [LICENSE](LICENSE).
