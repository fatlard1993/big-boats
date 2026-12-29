# Ferries

A copper golem or an NPC can take the helm and sail a ship to a place by name, with a passenger aboard: click it, pay, and be taken there. Golems come with [Copper Golem Workers](https://github.com/fatlard1993/copper-golem-workers) and NPCs with [NPCD](https://github.com/fatlard1993/npcd). Either will do, and Pandorical 15.57.0 or newer is needed.

## Name the berths

A berth is where a docked ship lies. Dock a ship where the ferry should come in, stand on her and name it:

| Command | Permission | Description |
|---------|-----------|-------------|
| `/ship-berth name <name>` | everyone | Names the berth the ship you are on, or nearest to, lies in. You must be allowed to sail her. A name of yours already in use moves here |
| `/ship-berth forget <name>` | everyone | Forgets a berth you named; an op may forget any |
| `/ship-berth list` | everyone | Every berth, where it is and who named it |

Name one at each end. Leave a block of water between her and the pier, since a ship touching the shore is aground, and room outside for her to turn.

## Write the program

```
on click with emerald
  ask Where to?
  choice Harbour Town
    take 1 emerald from clicker
    sail to Harbour Town
    put emerald into nearest chest
  choice Lighthouse
    take 1 emerald from clicker
    sail to Lighthouse
    put emerald into nearest chest
  end
end
```

Put the helmsman on her deck near the helm, with a chest for the fares. `take emerald from clicker` takes the whole stack the player holds; `take 1 emerald` takes one. Put the fare away after the sailing, not before: a fare already in a chest is not given back.

## Call her over

A ferry is no use on the other shore. With Pandorical 15.58.0 or newer, a goat horn brings her:

```
on horn ponder
  sail to Harbour Town
end
on horn sing
  sail to Lighthouse
end
```

Blow a Ponder horn at Harbour Town and she comes there, a Sing horn at Lighthouse and she comes there. Anybody's horn will do. Put these lines in the same program as the `on click` ones and the helmsman does both.

She comes empty: nobody is waited for, and whoever called is told nothing. Blow the horn aboard her and you are her passenger, as if you had clicked. A horn blown while she is sailing does nothing, so nobody ashore can turn her round under a passenger.

**She has to hear it.** A horn carries 256 blocks, and a helmsman in chunks no player is near hears nothing at all, however loud the horn. The game stands still past the server's simulation distance (10 chunks, 160 blocks, unless it was changed). On a crossing wider than that, `/forceload` the chunks round each berth and the water between, or keep a ship and a helmsman at each end.

## The voyage

The helmsman sails the ship it stands on, or the nearest one docked close by. It waits half a minute for the passenger to come aboard, works her out of the harbour, finds its own way over the water, and docks her in the berth facing the way she lay when it was named. Walk about the deck as you like. A player whose Pandorical is too old to walk a deck has to take a seat on a cushion.

It works with its owner's rights, or its maker's, and no more: a ship locked against them is locked against it.

She does not plough through things. Under a helmsman nothing gives way to her, not even what a player's hull would knock aside. With something ahead she slows, waits for it to clear and looks for a way round.

## When she does not get there

The helmsman gives up after about half a minute with no way on, or with another ship in the berth, and docks her in the nearest clear water. It says why. The same happens if the passenger goes overboard or leaves the game, if the helmsman is lost, if its program is taken away, or if the server stops.

**The fare is paid on arrival.** Until then it is held for the passenger, and whenever the voyage fails they get it back, at once or when they are next in the game.

## What to know

- She stays where she last went. A busy crossing wants a ship and a helmsman at each end.
- The way is found as she goes, over water she can fit through. A long winding river or a deep bay may beat her; put a berth nearer the open water.
- A berth must be in the same dimension.
- A [Windborne](items.md) ship keeps her own height on the way and comes to the berth's height outside it.
