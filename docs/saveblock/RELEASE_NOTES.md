# SaveBlock U v1

The first release of SaveBlock U, an unofficial build of [Fractal](https://github.com/dfdx047/Fractal) (the Wii U
emulator for Android) with save states. It installs next to the official Fractal as its own app
(`io.github.saveblockemu.u`) and keeps its own data. Report problems with it
[here](https://github.com/SaveBlockEmu/SaveBlock-U/issues), not to Fractal.

## Save states

- Save the whole game at any moment and load it later: ten slots per game plus a quick slot, each with a picture
  and the time it was taken. Open them from the game menu (**Save states**).
- Undo the last load.
- Quick save and quick load from a controller combo, or from Save and Load buttons on the screen (switch them on or
  off in the save states dialog).
- Games that draw into textures on the GPU (Nintendo Land, Super Mario Maker) come back with their whole picture:
  those textures are read back from the GPU and stored in the state.
- The game clock stops while the game is paused, so timers in the game do not jump after a pause or a load.
- A state made with one SaveBlock U build loads in later builds. When a build cannot load a state (a state format it
  does not read, or an emulator function the state needs is missing), it says why and leaves the running game alone.

## On-screen controls

- A flat look, on by default: solid buttons with a thin rim, without gradients, shadows or glow. **Flat or raised** in
  the on-screen controls settings switches back to the raised look.
- Export the whole on-screen controls setup (layout, sizes, colors, opacity) to a file and import it again, on the
  same phone or another one.

## Also in this build

- The SaveBlock U icon and name everywhere in the app; the About page says which Fractal it is built on.
- Simplified Chinese for the whole app.
