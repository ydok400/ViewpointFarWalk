# Viewpoint Far Walk + Furniture Build Fix

A Project Zomboid (Build 42) add-on for [Viewpoint](https://steamcommunity.com/sharedfiles/filedetails/?id=3809306528)'s
first-person view. It does two things:

- **Long-distance Walk To.** The Walk To spot sits straight ahead in the direction you face, and only the mouse
  wheel moves it: 3 tiles per notch, from 1.5 up to 80 tiles (Viewpoint alone stops at about 12). A gold beam
  shows the spot while you aim, and a blinking green square with a green beam marks the destination until you
  arrive or the walk is cancelled.
- **Furniture build fix (Build 42.23).** 42.23 removed the `OnDoTileBuilding2` event that Viewpoint 0.1.7.2
  uses to place build cursors, so in its view every build cursor (Walk To, furniture, walls, ...) stayed red
  and couldn't be placed. This add-on brings the event back and, while the view is on, skips the game's own
  mouse-based cursor call, which is what Viewpoint did before 42.23. On a game that still has the event, it
  does nothing.

Controls: **Y** opens Walk To (default key), **Esc** closes it, **mouse wheel** sets the distance,
**F4** fast-forwards (default key).

Steam Workshop: [Viewpoint Far Walk + Furniture Build Fix](https://steamcommunity.com/sharedfiles/filedetails/?id=3850741577)

## Requirements

- Project Zomboid Build 42 (42.22 or newer)
- [Viewpoint](https://steamcommunity.com/sharedfiles/filedetails/?id=3809306528)
- [ZombieBuddy](https://steamcommunity.com/sharedfiles/filedetails/?id=3619862853) 2.3.0 or newer, which loads the Java part

Load it after Viewpoint. Only player 1 is supported; splitscreen and multiplayer are untested.

## How it works

| File | What it does |
| --- | --- |
| `src/vpfarwalk/FarWalk.java` | Replaces the result of Viewpoint's `BuildSight.target()` while the Walk To cursor is open, and handles the wheel |
| `src/vpfarwalk/Beam.java` | Draws the gold and green beams in Viewpoint's render pass (same Panini projection as Viewpoint) |
| `src/vpfarwalk/Patch_*.java` | ZombieBuddy patches on Viewpoint and `zombie.input.Mouse` |
| `mod/.../lua/client/ViewpointFarWalk.lua` | Remembers the Walk To destination, and holds the 42.23 build-event fix |

## Building

Needs WSL (or Linux) with JDK 21, `unzip`, and the game installed. `./build.sh` compiles the jar,
signs it if a key is present, and installs the mod into `Zomboid/Workshop/ViewpointFarWalk`
(close the game first: Windows keeps the jar locked while it runs).

The game jar and `Viewpoint.jar` are Java 25 class files, which javac 21 can't read, so the code compiles
against hand-written signature stubs in `stubs/`. Re-check them with `javap` after a game or Viewpoint update
(see `stubs/README.md`).

Paths are set with environment variables; see the top of `build.sh`:

```sh
PZ_DIR=/mnt/d/Steam/steamapps/common/ProjectZomboid ./build.sh
```

The jar is signed with [ZombieBuddy's mod signing](https://steamcommunity.com/sharedfiles/filedetails/?id=3619862853)
(`SIGN_KEY`, `STEAMID`). Without a key the jar is built unsigned, and ZombieBuddy will ask before loading it.

## License

[MIT](LICENSE). Viewpoint, ZombieBuddy and Project Zomboid belong to their authors; this repo contains none of
their code, only the signatures it compiles against.
