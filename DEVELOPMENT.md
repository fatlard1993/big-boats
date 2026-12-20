# Big Boats - Development Guide

For what the mod is and how it plays, see [README.md](README.md).

## Installation

Install server-side alongside its declared dependencies (see `fabric.mod.json`); connecting clients need only Pandorical. Version targets live in `gradle.properties` (Minecraft, loader, Fabric API) and `fabric.mod.json` (Java).

## Download

Get the latest release from [GitHub Releases](https://github.com/fatlard1993/big-boats/releases).

## Building from Source

Big Boats builds against Pandorical's live source, not a published artifact: `settings.gradle` includes `../pandorical`. Clone both side by side or the build fails before it starts.

```bash
git clone https://github.com/fatlard1993/pandorical.git
git clone https://github.com/fatlard1993/big-boats.git
cd big-boats
./gradlew build
```

The built JAR will be in `build/libs/`.

## Key files

| class | what it holds |
|---|---|
| `fleet/FleetBattle` | the fleet battle, a game of PvP Dimensions declared as its `pvp-dimensions-game` entrypoint and so loaded only beside it: both ships laid and christened, sailors set aboard, the strikes worked out each tick, the win |
| `fleet/Hulls` | the sloop and the two-masted ship, drawn block by block round the helm |
| `fleet/Strikes` | which of a ship's blocks a path or a blast reaches, wherever she is, in port or at sea |

`build.gradle` compiles against `../pvp-dimensions`' jar `compileOnly`, so it has to be built beside this one. The `FleetBattlePlays` gametest plays a battle through on a stand-in for the arena. With `-Ppictures` it also takes the fleet battle page's picture, `screenshots/fleet_battle`, from the pilot's view of her burning at sea, the stand-in's basins turned to open sea round her for it; cropped with `mc-shots --crop 380,140,1540,1080`.

## Issues & Support

Report bugs and request features on [GitHub Issues](https://github.com/fatlard1993/big-boats/issues).
