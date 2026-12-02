<p align="center"><img src="docs/saveblock/saveblock-u.png" alt="SaveBlock U icon" width="128" height="128"></p>

# SaveBlock U

<p><img alt="Platform: Android" src="https://img.shields.io/badge/platform-Android-3DDC84?logo=android&amp;logoColor=white"> <b>An Android app</b>: a Wii U emulator for Android phones and handhelds. There is no Windows, macOS or Linux version.</p>

**SaveBlock U is an unofficial save states build of [Fractal](https://github.com/dfdx047/Fractal), the Wii U emulator
for Android.** It is maintained here and is not made or supported by the Fractal developers: please report problems
with SaveBlock U here, never to Fractal. Its Switch counterpart is
[SaveBlock NX](https://github.com/SaveBlockEmu/SaveBlock-NX), built on Eden.

## What it adds

- **Save states**: save the whole game at any moment and come back to it later, like in Dolphin or RetroArch. Ten slots
  per game, each with a picture and the time it was taken, and the last load can be undone. Open them from the game
  menu (**Save states**).
- **Quick save and quick load hotkeys**: bind them to a controller combo or put them on the screen as shortcut
  buttons (**Hotkeys** in the game menu, or the on-screen controls editor). They use the quick slot.
- **Flat on-screen controls**: solid buttons with a thin rim, on by default. **Flat or raised** in the on-screen
  controls settings switches back to the raised look.
- **Controls layout files**: export the whole on-screen controls setup to a file and import it again, on the same
  phone or another one.

A state loads into the same game with the same graphic packs that patch the game, in the SaveBlock U build that made
it or a later one. When a build cannot load a state, it says why and leaves the running game alone. A state is the
game's whole memory plus the textures the game drew on the GPU, so it takes 100 to 400 MB depending on the game.
States are kept in the app's data folder, under `savestates/<title id>/`.

## Installing

Download the APK from [Releases](../../releases). SaveBlock U is a separate app (`io.github.saveblockemu.u`,
with its own data folder), so it installs next to the official Fractal and does not touch it. Point it at your games
folder and GPU driver in its settings, like a fresh Fractal.

Everything else, from supported devices and GPU drivers to game compatibility, is as in Fractal: see
[Fractal's README](https://github.com/dfdx047/Fractal#readme).

## Branches

| Branch | Contents |
|---|---|
| `main` | SaveBlock U: Fractal with the changes of every branch below, what the releases are built from |
| `save-states` | Fractal with only the save states, to see or reuse that change on its own |
| `flat-overlay` | Fractal with only the flat on-screen controls and the controls layout files |

## Credits

- [Fractal](https://github.com/dfdx047/Fractal) by dfdx047, and [Cemu](https://github.com/cemu-project/Cemu) by the
  Cemu team.
- The save state core started from [Matt-Wood-23/Cemu `savestates`](https://github.com/Matt-Wood-23/Cemu/tree/savestates),
  whose design and findings are in [docs/save-states-design.md](docs/save-states-design.md) and the other
  `docs/save-states-*` files.

SaveBlock U is licensed under the MPL-2.0, like Fractal ([LICENSE.txt](LICENSE.txt)).
