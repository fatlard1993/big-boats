# Sailing
- Ships have **momentum-based physics**; they accelerate and coast
- **Speed builds on open water**: a ship reaches harbour speed (about 3.6 blocks a second) in a second or so, handy for channels and docks, and keeps gathering speed while W stays held, to about 16 blocks a second after some sixteen seconds of clear water. Let go and it slows back to harbour speed in three or four seconds. Reversing tops out at harbour speed
- **Docking** lines her up with the block grid, which can swing a long ship's bow by several blocks. Anyone in the water beside her or under her is moved clear of the hull
- A keel: a ship barely slides sideways, so at speed it turns where it points rather than drifting
- At the helm the view goes to third person and pulls back with the size of the ship, from 6 blocks to 20; on a cushion it pulls back 4. **Y** switches the pilot to the helm view, seeing what the helmsman sees, and back; the choice holds for the next helm you take
- **Collision detection** stops ships at terrain and other ships (breaks through plants, coral, brittle ice and loose rock; more with **Ram**)
- Ships **snap to grid** when you dismount for clean docking
- Anyone standing on the deck is carried along, through the snap to the grid included. You walk the deck you see: your client holds you on it and moves you with it. Mobs and dropped items stand on every block of her, cabins and inner walls included
- **Coral and loose rock give way**: coral, coral fans and sea pickles are knocked aside like kelp, and natural terrain (coral block, stone, dirt, sand, gravel, clay, sandstone, magma) held on by no more than two faces breaks when the hull hits it, so reefs and shallows can be threaded. Anything more firmly set, or built rather than grown, stops the ship
- A ship holds the height it was christened at
- **A dry hold**: below the waterline she is air, not sea. Walk the hold, see across it and breathe in it while she sails; an open boat stays dry too, as long as her sides stand above the water, and what was dry at sea is still dry when she docks. Water the sea soaked into her fences, stairs and slabs stays in the sea when she leaves; water you put aboard yourself, a basin on the deck, goes with her
- **She sounds like a ship**, with Pandorical's richer ambience on: her timbers creak, and while she sits in the water it laps at her hull, louder the faster she goes, heard at the helm and on her deck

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

## Docking

Board and she casts off; step off and she docks, her blocks set back in the world. Something small touching her may come along when she sets out. She will not sail while joined to a large landmass, or while she is broken. Touching means the shapes meet: a slab beside a slab of the other half, or a block a step above a bottom slab, is not a connection. One pilot at a time.
