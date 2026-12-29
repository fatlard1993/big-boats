# Owning a ship, and the map

## Commands

| Command | Permission | Description |
|---------|-----------|-------------|
| `/ship-lock lock` | everyone | Locks the ship you are on, or nearest to, so only you and your crew can sail it or break its blocks |
| `/ship-lock unlock` | everyone | Opens it to anyone again, to sail and to break |
| `/ship-lock share <player>` | everyone | Lets someone else sail it and break its blocks |
| `/ship-lock unshare <player>` | everyone | Takes that back |
| `/ship-lock list` | everyone | Who owns it, whether it is locked, and who it is shared with; a locked ship tells only its owner and crew |

Whoever throws the christening bottle owns the ship, and she starts unlocked: anyone can sail her and break her blocks until the owner locks her, and only the owner can lock, unlock or share. Locked, only the owner and those she is shared with can do either. Whoever may sail her adds to her too: the blocks touching her as she sets out come along, up to what her helm holds, but never a piece of another ship moored beside her. A golem or an NPC [at the helm](ferries.md) adds nothing to a ship somebody owns; it has its owner's or maker's rights, and one with no owner sails only a ship that is open to anyone. On a Pandorical client the same lock is a **Ship** action menu: Who has it, Lock and Unlock, and Share and Unshare, which ask who by face.

## On the map

Every ship near enough to somebody to be loaded shows on [Map++](https://github.com/fatlard1993/map-plus-plus)'s minimap where she is, as a small wood-coloured square. A ship far from everyone is not loaded and not shown.

With [Web Map](https://github.com/fatlard1993/web-map) on the server, its page has a Ships layer too: each ship where she is while somebody is near her, and where she was last seen while nobody is, so a ship left at anchor far away is still on the map.
