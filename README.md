# Big Boats

<a href="https://fatlard1993.github.io/ender-index/mod/github/fatlard1993/big-boats"><img src="https://fatlard1993.github.io/ender-index/badge.svg" alt="Get it on ender index"></a>

Build a ship out of ordinary blocks, put a helm on it, christen it with a bottle and sail the whole thing away as one vessel.

![A ship built out of blocks, riding at anchor: hull, mast, sail and the wheel on its raised stern](ship.png)
![The same ship christened and under way, with somebody at the wheel](sailing.png)

## Ship building
- **Build any structure** using standard Minecraft blocks
- A plain helm holds a ship of up to **100 blocks**; the **Tonnage** enchantment on the helm raises that to 400, 1,000 and **2,000 blocks**
- A ship is at least **two blocks**: the helm and one more
- Supports **block entities** (chests, furnaces, signs); contents persist
- **Item frames and paintings** travel with the ship and restore on dock
- **Doors, trapdoors, and fence gates** remain interactive while sailing
- **Cushions** stay aboard while sailing, and sitting on one is a way to ride as a passenger. Docked, each is back on the block it was placed on, whichever way the ship now faces
- With [Chest Utils](https://github.com/fatlard1993/chest-utils) installed, a **painted chest** keeps its colour through a voyage

## The helm
- Craft and place a **Ship's Helm** as your ship's wheel
- The helm determines the ship's forward direction
- Right-click the helm to board your ship; right-click it again while piloting to stop and dock
- Enchant the helm with **Tonnage** to command a bigger ship, and **Ram** to plough through more of the sea floor
- Use a **breeze rod** on a placed helm to make it **Windborne**: her pilot can climb into the air and dive under the sea

## Christening
- Craft a **Christening Bottle** to launch your ship
- Throw the bottle at any part of your ship structure
- Name the bottle in an anvil to name your ship

## Sailing
- Ships have **momentum-based physics**; they accelerate and coast
- **Speed builds on open water**: a ship reaches harbour speed (about 3.6 blocks a second) in a second or so, handy for channels and docks, and keeps gathering speed while W stays held, to about 16 blocks a second after some sixteen seconds of clear water. Let go and it slows back to harbour speed in three or four seconds. Reversing tops out at harbour speed
- A keel: a ship barely slides sideways, so at speed it turns where it points rather than drifting
- At the helm the view goes to third person and pulls back with the size of the ship, from 6 blocks to 20; on a cushion it pulls back 4
- **Collision detection** stops ships at terrain and other ships (breaks through plants, coral, brittle ice and loose rock; more with **Ram**)
- Ships **snap to grid** when you dismount for clean docking
- Anyone standing on the deck is carried along, through the snap to the grid included. You walk the deck you see: your client holds you on it and moves you with it. Mobs and dropped items stand on every block of her, cabins and inner walls included
- **Coral and loose rock give way**: coral, coral fans and sea pickles are knocked aside like kelp, and natural terrain (coral block, stone, dirt, sand, gravel, clay, sandstone, magma) held on by no more than two faces breaks when the hull hits it, so reefs and shallows can be threaded. Anything more firmly set, or built rather than grown, stops the ship
- A ship holds the height it was christened at
- **A dry hold**: below the waterline she is air, not sea. Walk the hold, see across it and breathe in it while she sails; an open boat stays dry too, as long as her sides stand above the water, and what was dry at sea is still dry when she docks

### Controls

| Key | Action |
|-----|--------|
| W | Accelerate forward |
| S | Accelerate backward |
| A | Rotate left |
| D | Rotate right |
| Shift | Dismount (docks the ship) |
| Space | Climb (Windborne helm) |
| Space, looking down | Dive (Windborne helm) |

## Working at sea
A ship at sea is still a working ship. Walk her deck and use what is on it the way you would ashore:
- **Doors, trapdoors and fence gates** open and shut
- **Chests, barrels, shulker boxes, dispensers, droppers, hoppers, crafters and lecterns** open, and what you put in comes ashore with her
- **Crafting tables, anvils, stonecutters, smithing tables, grindstones, looms and cartography tables** work, and an **enchanting table** counts the bookshelves aboard
- **Furnaces, smokers, blast furnaces and brewing stands** keep cooking while she sails, and **hoppers** keep feeding them
- **Bells** ring and **note blocks** play
- **Ladders and vines** climb
- A chest locked with [Chest Utils](https://github.com/fatlard1993/chest-utils) 1.1.1 or newer stays locked at sea and is still locked to its owner wherever she docks, and a [Loot Ender](https://github.com/fatlard1993/loot-ender) loot chest aboard opens as each player's own copy

A block its own mod draws as something else through Pandorical's structure drawings, such as a [Minicraft](https://github.com/fatlard1993/minicraft) miniature showing its little build, is drawn that way at sea too.

## Docking

Board and she casts off; step off and she docks, her blocks set back in the world. Something small touching her may come along when she sets out. She will not sail while joined to a large landmass, or while she is broken. Touching means the shapes meet: a slab beside a slab of the other half, or a block a step above a bottom slab, is not a connection. One pilot at a time.

## Learning it

The helm turns up in your recipe book as soon as you are holding planks, a stick or an iron ingot, and the christening bottle as soon as you hold a glass bottle. Those are the only hints the game gives you on its own. Nothing points at ships: no ore to find, no structure to stumble on, and no way to guess that a helm and a bottle turn the hull around them into a boat.

So with [Village Quests](https://github.com/fatlard1993/village-quests) installed, a fisherman who holds you in esteem will sell you the makings: 32 oak planks, a helm and a christening bottle for 24 emeralds, and the two recipes to go with them.

The kit is deliberately not a ship: enough to make the idea concrete, nowhere near enough to skip the building.

## A slip in the village

With [Village Builder](https://github.com/fatlard1993/village-builder) installed, a village by the water may build a boatwright's slip, one at most. Builders offer it only to a village with somewhere for it: a stretch of shore within about forty blocks of the village's middle where open water runs straight out eight blocks, eight wide, and deep enough that a keel floats clear of the bed. A village with no shore is never set gathering for one.

![A boatwright's slip on a pond: the jetty on its piles with lanterns at the end and timber stacked by the workbench, and the little sailing boat moored alongside](screenshots/slip.png)

The slip is a jetty in the village's own wood, run out from the shore on log piles, with the boatwright's workbench, a stack of timber and a chest of the yard's stores at its landward end, and two bollards with a rope strung between them. Moored alongside is a little sailing boat of three dozen blocks, a real ship with a plain helm: whoever takes her helm first sails her away and owns her, just as if they had christened her themselves. The village builds one slip and one boat; once she is gone, she is gone.

## Items

### Christening Bottle
Throw it at a ship you have built and she is launched. Stacks to 16.

**Recipe** (shapeless):
- 1x Glass Bottle

A christening that fails drops the bottle back with the reason.

### Ship's Helm
The ship's wheel, required for every ship. Place it facing the direction you want to sail.

**Recipe:**
```
    [S]
[S][I][S]
[P][P][P]
```
S = Stick, I = Iron Ingot, P = Any Planks

### Tonnage
An enchantment for the helm, from the enchanting table, books, loot and trades. It sets how large a ship the helm can hold together, including blocks absorbed later:

| Helm | Ship size |
|------|-----------|
| Plain | 100 blocks |
| Tonnage I | 400 blocks |
| Tonnage II | 1,000 blocks |
| Tonnage III | 2,000 blocks |

The rating is kept when the helm is placed, and a broken helm drops with its Tonnage. A bottle thrown at a ship too big for its helm is refused, with a message saying so.

### Ram
An enchantment for the helm, from the same places as Tonnage. A hull always breaks plants, coral, brittle ice, and natural rock, sand or earth held on by two faces or fewer: a spur of reef, a lone rock. Each level of Ram lets one more face hold and the block still gives:

| Helm | Knocks loose |
|------|--------------|
| Plain | coral, brittle ice, and terrain held on 2 faces or fewer |
| Ram I | terrain held on 3 faces, and ice and wild leaves however they are held: an icebreaker |
| Ram II | terrain held on 4 faces: through ridges and ledges |
| Ram III | terrain held on 5 faces: anything with a face open to the water, so she can bore into a cliff |

Every block of terrain she knocks loose costs speed by its hardness: a rock of sand is barely felt, a cliff of stone brings her to a crawl, and deepslate slower still. At most 12 go in one move. No level breaks a block somebody built, ores, packed or blue ice, or leaves that were placed. Turning never breaks anything, so she cannot swing her hull into a cliff. Ice broken over water goes back to water.

Brittle ice, which cracks under a footstep, is never part of a ship and gives way to any hull. Blue ice can be: the sea freezes into brittle ice against it wherever she is built or docks, and she leaves that ring behind when she sails.

### Windborne
Use a **breeze rod** on a placed helm, moored ship or not, and the rod binds into it, standing out of the pedestal like a lever, at sea as well as moored, and on the helm item once it is broken. Her pilot then climbs with **jump**, and dives with **jump while looking down**, about three blocks a second, and she keeps whatever height she is left at. She can moor in the sky or on the seabed. Under the sea she keeps the water out of everything her sides enclose, up to her highest block, so whoever is aboard breathes. The helm shows Windborne on its tooltip and keeps it when broken. Nothing else grants it.

## Commands

| Command | Permission | Description |
|---------|-----------|-------------|
| `/ship-lock lock` | everyone | Locks the ship you are on, or nearest to, so only you and your crew can sail it |
| `/ship-lock unlock` | everyone | Opens it to anyone again |
| `/ship-lock share <player>` | everyone | Lets someone else sail it |
| `/ship-lock unshare <player>` | everyone | Takes that back |
| `/ship-lock list` | everyone | Who owns it, whether it is locked, and who it is shared with; a locked ship tells only its owner and crew |

Whoever throws the christening bottle owns the ship, and she starts unlocked: anyone can sail her until the owner locks her, and only the owner can lock, unlock or share. Locked, only the owner and those she is shared with can break her blocks or her helm, or have her absorb what she touches when she sets out; making her public opens the helm to everyone, not the hull. On a Pandorical client the same lock is a **Ship** action menu: Who has it, Lock and Unlock, and Share and Unshare, which ask who by face.

## On the map

Every ship near enough to somebody to be loaded shows on [Map++](https://github.com/fatlard1993/map-plus-plus)'s minimap where she is, as a small wood-coloured square. A ship far from everyone is not loaded and not shown.

## Known limitations

- Blocks that need a redstone signal, or that grow, wait until she docks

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
