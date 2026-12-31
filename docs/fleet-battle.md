# Fleet battle

With [PvP Dimensions](https://github.com/fatlard1993/pvp-dimensions) on the server, Big Boats brings a game for two teams: a ship each, moored at either end of an open sea, and a fight to the last helm.

![The red team's sloop at sea, seen over her pilot's shoulder at the helm: TNT has blown a gap through her deck amidships, her red sail is alight with flames and smoke rising from it, and the hotbar holds a bucket of water, TNT and a flint and steel](../screenshots/fleet_battle.jpg)

An admin starts one as a preset, under **From other mods** among the kinds of match, or **Played for: Fleet battle** in the editor. A new preset starts on a patch of ocean five chunks across, red against blue, ten minutes long.

## How it's played

Both ships are built and christened before anyone arrives: real ships, sailed like any other. You start on your own ship's deck, and come back to it when you die, wherever she has sailed.

- **Sailing.** Anyone on your team can take the helm, and everyone standing on the deck is carried along. The other team can't steer your ship. The open water ends at the arena's border, and she stops there as she would on a shore.
- **Your helm is the target.** It holds out for 20 hits. A plain arrow is one, a burning arrow two, and TNT going off right beside it breaks it outright; a blast further off does less the further it is, and nothing from five blocks away. While your ship is moored a boarder can hack at it with whatever they hold, a blow a swing. At sea, fire wears it down too. Nothing else breaks it.
- **Your hull.** In port your ship is blocks like any other: the other team can break them, and TNT and fire take them. At sea her blocks are hers alone, but they still feel it. An arrow that flies into her hull stops there, a burning arrow sets the plank or sail it hits alight, and TNT going off beside her takes what it would have in port.
- **Fire.** A plank alight burns away in ten seconds or so, and the fire catches what it touches. At sea the wind of her going fans it: the faster she sails, the faster it takes, and fastest towards her stern. Whoever stands in it catches too. Throw a bucket of water on it to put it out. Fire stays with her: alight at sea, she brings it into port, and alight in port, she carries it out to sea.
- **Repairs.** Your own team can't break your ship. Planks you set against her while she's moored are taken aboard when she next sets sail, up to what her helm can hold.

A ship is lost when her helm breaks, or when less than a third of her hull is left. When time runs out, the less battered ship wins, her helm and her hull counting half each.

Your line in the corner of the screen shows your helm's strength and how much of your hull is left, and the same for theirs.

## What you carry

A bow and 64 arrows, an iron axe for boarding, 32 oak planks for repairs, some cooked cod and a bucket of water for fires. With TNT allowed, four TNT and a flint and steel. With [Fire Arrows](https://github.com/fatlard1993/fire-arrows) installed, eight fire arrows too. You're handed it all again each time you come back.

## Cannons

With [Block Cannon](https://github.com/fatlard1993/block-cannon) installed, both ships have cannons in their rails and every sailor carries gunpowder and iron blocks for them. What each shot does to a ship is on [its own page](https://github.com/fatlard1993/block-cannon#in-a-fleet-battle). A switch on the preset's Game tab leaves them out.

## Settings

On the Game tab of the editor, beside the built-in ones:

| Setting | Default | |
|---|---|---|
| Ships | Sloops | **Sloops**: nine blocks long, one mast, 78 blocks. **Ships**: fifteen long, two masts and a keel, 254 blocks, on a helm with one level of Tonnage |
| TNT | on | Every sailor carries TNT and flint and steel |

Another mod may add settings of its own under these, as Block Cannon does. Everything else is the arena's own: the ground, its size, the time, the teams and the kit are all set in the preset like any other.

## Ground

The ships want open water. On ground that isn't, each ship's place is dug out to a pool five blocks deep, and she can sail only as far as that.

## Adding to it from another mod

A mod can fit out both ships, add to the kit and hurt a ship with shots of its own. It names a class in its `fabric.mod.json`:

```json
"entrypoints": { "big-boats-fleet-battle": ["com.example.mymod.MyFitting"] }
```

The class implements `FleetFitting`: `settings()` for switches on the Game tab (each with a key of `big-boats-justfatlard:<your mod>_<name>`, as settings of this game), `fitOut` to change the blocks of a ship before she is christened, and `equip` for the kit. When a shot of the mod's lands, `Broadside.on` gives the enemy ship it struck, to knock blocks out of, set alight or take helm strength from; asked about a creature, it gives the ship whose helm they are at. It gives nothing for the gunner's own ship or for a ship in no battle. `Broadside.blast` does what TNT does there, to any ship near. The class is made only where PvP Dimensions is installed.
