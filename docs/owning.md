# Owning a ship, and the map

## Commands

| Command | Permission | Description |
|---------|-----------|-------------|
| `/ship-lock lock` | everyone | Locks the ship you are on, or nearest to, so only you and your crew can sail it |
| `/ship-lock unlock` | everyone | Opens it to anyone again |
| `/ship-lock share <player>` | everyone | Lets someone else sail it |
| `/ship-lock unshare <player>` | everyone | Takes that back |
| `/ship-lock list` | everyone | Who owns it, whether it is locked, and who it is shared with; a locked ship tells only its owner and crew |

Whoever throws the christening bottle owns the ship, and she starts unlocked: anyone can sail her until the owner locks her, and only the owner can lock, unlock or share. Locked, only the owner and those she is shared with can break her blocks or her helm, or have her absorb what she touches when she sets out; making her public opens the helm to everyone, not the hull. A golem or an NPC [at the helm](ferries.md) has its owner's or maker's rights, and one with no owner sails only a ship that is open to anyone. On a Pandorical client the same lock is a **Ship** action menu: Who has it, Lock and Unlock, and Share and Unshare, which ask who by face.

## On the map

Every ship near enough to somebody to be loaded shows on [Map++](https://github.com/fatlard1993/map-plus-plus)'s minimap where she is, as a small wood-coloured square. A ship far from everyone is not loaded and not shown.

With [Web Map](https://github.com/fatlard1993/web-map) on the server, its page has a Ships layer too: each ship where she is while somebody is near her, and where she was last seen while nobody is, so a ship left at anchor far away is still on the map.
