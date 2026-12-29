# Changelog

All notable changes to Pot & Sledge are recorded here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and versions follow [Semantic Versioning](https://semver.org/). See [docs/development.md](docs/development.md#releasing) for how a release is cut.

## [Unreleased]

### Added

- **Course blocks.** Right-click an Adjustable Platform in Creative mode to set its position and size within one block. Steep Stairs have three inclines and gaps for the hammer head.
- **Crumbling Platform.** A hammer strike that reaches the configured power threshold breaks the platform for everyone. It returns after three seconds or as soon as the space clears after that.
- **Stone and ice ramps.** Four grades are available for both floors and ceilings. The pot and hammer follow the incline, and the pot leans downhill.
- **Conveyor belts.** Horizontal, vertical and sloping belts carry the pot or hammer by friction. Set each belt's speed and direction in Creative mode.
- **Moving course blocks.** Hook onto cleats with adjustable spacing on any belt, or ride a Moving Platform with a configurable axis, amplitude and period.

### Changed

- **Slime blocks.** The pot bounces when it lands on slime. Adjust the rebound with the Slime Bounce world setting. Slime now has `0.17` friction and `6.5` grip speed, so the hammer slides more easily on slime walls. The head never bounces, and honey blocks keep their grip.
- **Multiplayer compatibility.** The mod JAR now registers blocks. Fabric registry synchronization prevents older clients without these blocks from joining updated servers. Update both the client and the server.
- **Contact.** The contact forms are now anonymous: they no longer require Google sign-in or record your email address. If you need a reply, send a direct message to [@Maru32768](https://x.com/Maru32768) on X.

## [1.0.0] - 2026-12-28

The first public release. Everything below is new.

### Requirements

- Minecraft `1.21.1`, Java `21`, Fabric Loader `0.20.1` or newer, and Fabric API `0.116.19+1.21.1`.
- Install the mod on both the client and the server.

### Added

- **Pot and Sledgehammer.** Craft a **Pot** from a Cauldron, a Stick and an Iron Ingot, place it, and right-click it to climb in. From a side view, mouse movement sets the hammer's angle and length. Only the pot, your torso and the hammer head collide with blocks, so the head can hook over a thin railing.
- **Climbing in three dimensions.** `A` / `D` rotate your travel direction and the camera smoothly, and `Z` / `C` snap them to `0°`, `90°`, `180°` or `270°`. `W` / `S` or the mouse wheel zoom the camera.
- **Demo course.** **Pot & Sledge Demo Course** at the bottom of the world list creates a world with a course to climb and puts you in front of a pot.
- **Pot decoration.** Crafting a pot with dyes, Iron, Copper or Gold Ingots, Diamonds, Emeralds or Amethyst Shards adds color and sheen, up to `+50`. Decorations change only the look.
- **Interactive blocks.** A brisk strike with the hammer head presses buttons, flips levers, rings bells, plays note blocks, makes target blocks emit a redstone signal and sets off sculk sensors.
- **Block friction.** The block under the pot and the block the head touches decide how easily they slide: they hold on stone and slip on ice. **Block Friction** sets the friction of any block, including blocks from other mods.
- **Settings and multiplayer.** `G` opens **Pot & Sledge Settings**. **Mouse Sensitivity** and **Sound Volume** affect only yourself. The server saves all other settings with the world and synchronizes them to every player; the world owner and players with permission level `2` or higher can edit them.

[Unreleased]: https://github.com/Maru32768/potsledge/compare/v1.0.0...HEAD
[1.0.0]: https://github.com/Maru32768/potsledge/releases/tag/v1.0.0
