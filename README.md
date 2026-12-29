# Pot & Sledge

<img src="src/main/resources/assets/potsledge/icon.png" width="128" alt="Pot &amp; Sledge icon: a sledgehammer sticking out of a pot">

English | [日本語](README.ja.md)

Pot & Sledge is a Fabric mod that brings the mouse-driven sledgehammer climbing physics of [Getting Over It with Bennett Foddy](https://store.steampowered.com/app/240720/) into Minecraft. Climb into a pot, swing your hammer from a side view, and rotate the camera and travel direction freely to scale three-dimensional block terrain.

**Pot & Sledge is an unofficial Minecraft mod developed and distributed by Maru32768. It is not an official port of Getting Over It with Bennett Foddy, and it is neither approved by nor affiliated with Mojang or Microsoft.**

![A player in a pot climbing the demo course with a sledgehammer and turning at the corners.](docs/media/climb.webp)

## Installation

- Minecraft `1.21.1`
- Java `21`
- Fabric Loader `0.20.1` or newer
- Fabric API `0.116.19+1.21.1`

Download the Pot & Sledge mod JAR from [CurseForge](https://www.curseforge.com/minecraft/mc-mods/potsledge) or [GitHub Releases](https://github.com/Maru32768/potsledge/releases), and install it together with Fabric Loader and Fabric API on both the client and the server.

## Try the demo course

You can climb the course in the clip above as soon as the mod is installed.

1. Choose **Singleplayer** and double-click **Pot & Sledge Demo Course** at the bottom of the world list. The mod creates the world, which has cheats enabled and uses Creative mode, and puts you in front of a pot.
2. Follow the instructions in chat and climb to the beacon at the summit.

Your progress is saved like in any other world. To start over, delete the demo world and choose **Pot & Sledge Demo Course** again.

## How to play

Craft a **Pot** from one Cauldron, one Stick, and one Iron Ingot in any arrangement. In Creative mode, you can find the **Pot** in the **Tools & Utilities** tab.

1. Hold the pot and right-click a block to place the pot. The cardinal direction closest to the way you are facing when you place it becomes the right side of your screen when you climb in.
2. Right-click the pot to climb in. Your **Sledgehammer** appears automatically while your held items stay untouched.
3. Move the mouse to control the hammer's angle and length. Only the pot, your torso, and the hammer head collide with blocks; the shaft passes through blocks, so you can hook the head over a thin railing.
4. Hold **Sneak** for 0.75 seconds to dismount. Attack an empty pot repeatedly to break and pick it up (in Creative mode, one hit removes it without dropping an item).

### Controls

| Input | Action |
| --- | --- |
| Mouse movement | Control hammer angle and length (`0.89` to `2.37` blocks from your shoulder to the head center) |
| `W` / `S` or Mouse Wheel | Zoom the camera (`2` to `20` blocks) |
| `A` / `D` | Smoothly rotate your travel direction and camera |
| `Z` / `C` | Snap your travel direction to `0°`, `90°`, `180°`, or `270°` |
| `G` | Open **Pot & Sledge Settings** (also in **Options...**, then **Pot & Sledge Settings...**) |

While riding a pot, standard walking, jumping, attacking, using items, dropping items, swapping hands, and changing hotbar slots are disabled. Opening an inventory or menu restores normal mouse cursor control and discards any mouse movement the hammer has yet to use.

## Pot decoration

![All 16 dye colors above a row of undecorated, iron, copper, gold, diamond, emerald, and amethyst pots.](docs/media/decorations.png)

Craft a **Pot** together with one of the materials below in any arrangement to add color and sheen. Each item adds `+1`, up to `+50`, deepening the color as the level rises. Decorations are purely cosmetic and do not affect mass or friction.

| Material | Look |
| --- | --- |
| Dyes (all 16 colors) | Matte dyed color with subdued sheen |
| Iron, Copper, or Gold Ingots | Metallic gloss that reflects along the pot's curve |
| Diamonds, Emeralds, or Amethyst Shards | Gem color with the same smooth gloss as metal |

<details>
<summary>Decoration rules</summary>

The top two rows above show all 16 dye colors. The bottom row shows the undecorated pot followed by iron, copper, gold, diamond, emerald, and amethyst (all at `+50` except the undecorated pot).

- Placing the same material across multiple crafting slots consumes one item from each slot in a single craft (for example, surrounding a pot with eight Gold Ingots adds `+8` at once).
- Recipes that exceed `+50` or mix different materials cannot be crafted.
- **Crafting with a different material replaces the existing decoration, setting the new level to the number of items used.**
- Hover over a pot item to see its material and level (`+1` to `+50`). Placing and recovering a pot preserves its decoration.

</details>

## Course blocks

Find these in the Building Blocks tab in Creative mode. To edit an Adjustable Platform or Steep Stairs, stand within reach where you have permission to build and empty your main hand.

- **Adjustable Platform.** Right-click to set the offset from the lower northwest corner of the cell and the size along X, Y and Z. Enter values in blocks. A pixel is `0.0625` and the minimum size is `0.01`. For a ledge `3.7` blocks up, place the platform three blocks up, then set its Y offset to `0.6` and its Y size to `0.1`. Keep the whole box inside the cell and clear of players.
- **Steep Stairs.** The three thin treads leave room for the hammer head. The stairs rise in the direction you face when placing them. Right-click to cycle through three inclines (about `49°`, `60°` and `74°`).
- **Crumbling Platform.** A hammer strike at or above the power threshold opens a gap for everyone. The rider who hit it sees it disappear immediately. In Creative mode with permission level 2 or higher, use a debug stick (`/give @s minecraft:debug_stick`) to set `threshold` from `1` to `15` (default `8`). The platform returns after `3` seconds (60 server ticks). If a player, mob or item is still in the gap, the platform waits until the space is clear.
- **Stone and ice ramps.** The four grades rise by `1/4`, `1/2`, `1` or `2` blocks per horizontal block (about `14°`, `27°`, `45°` or `63°`). While a ramp supports the pot, the pot leans downhill as you turn. On ice, both the pot and the hammer slide more easily.
  - The grade is gentler when you cross a ramp diagonally. Moving at right angles to the uphill direction feels like level ground. You can push off shallow slopes with the hammer. At an effective angle of `45°` or steeper you can brace the head against the slope like a wall.
  - Face uphill when placing a ramp. Click the underside or the upper half of a side to hang it from the ceiling.
  - Place matching `1/4` or `1/2` ramps end to end facing the same way to continue the slope. In Creative mode, right-click one with an empty main hand to cycle through the height offsets.
  - The steepest ramp needs an extra empty cell above it (below it for ceilings). Breaking either half removes both.
- **Conveyor belts.** Place a Conveyor Belt facing the direction of travel and ride it in the pot. Place a Vertical Conveyor Belt against a wall and press the hammer head against the arrows to move it up or down.
  - The arrows show which way the belt runs. Each yellow bar means one block per second. In Creative mode, right-click with empty hands to cycle through `1` to `4` blocks per second (default `2`). Sneak and right-click to reverse the belt.
  - Conveyor Ramps fit floors and ceilings at the same four grades as stone ramps. Only the sloping face carries you. If the pot touches a moving belt and a stationary surface with the same grip at a crest, the moving belt takes over. Speed is measured along the slope. Matching ramps carry you across the joins even on a diagonal. Cross at right angles to avoid being carried. Where parallel belts meet, the closer surface takes you. Both halves of the steepest belt share a speed and direction when you right-click either half. Use the debug stick to set `section` on a shallow belt.
- **Cleated conveyors.** Hook the hammer over the gold cleats or let them push the pot. All six belt shapes have cleated versions. In Creative mode, right-click with a regular stick to set the spacing along the belt from `0.20` to `16` blocks in steps of `0.01` (default `0.70`). The two halves of a steep ramp share this setting, including when copied with block entity data. Match direction, grade, speed and spacing to keep the cleats lined up across a run. You can land on a cleat across a join even when you approach at an angle. The cleat stops pushing at the end of the belt.
- **Moving Platform.** Click a top or bottom face to place a lift. Click a side face for horizontal travel along that axis. The small black and gold hub marks the center of the route. Right-click it with an empty hand in Creative mode to set the amplitude (distance from center to either end, `0.01` to `4` blocks) and period (one round trip, `20` to `1200` ticks). The defaults are `1` block and `100` ticks (5 seconds). Saving restarts the deck at the center.
  - Leave the whole path clear. If the deck traps you against a wall or ceiling, you can slide sideways to escape. The deck can catch a falling pot even when it crosses your path at a right angle. The fixed hub lets you edit the route even when the deck is far away.
  - Ride in the pot. Players on foot and empty pots can touch the deck near the hub, but it does not carry them. The deck and cleats follow the game clock. The speeds above assume `20` ticks per second.

The mod registers course blocks on both sides. Older clients without these blocks cannot join a server running this version.

## Interactive blocks

Strike a block briskly with the hammer head while riding to trigger it. No mouse click is required. Holding the head against a surface, scraping along a face, or landing on a block with the pot does not trigger the block.

| Block | Effect |
| --- | --- |
| Buttons | A direct hit to the front face presses the button |
| Levers | Striking the handle from the side it leans toward flips the lever |
| Target blocks | The block emits a redstone signal whose strength scales with strike speed |
| Bells | A strike rings the bell |
| Note blocks | A strike plays the current note without changing its pitch |
| Sculk sensors | Vibrations from striking nearby blocks trigger the sensor (wool occlusion applies) |

<details>
<summary>Detailed trigger rules and behavior</summary>

You cannot trigger blocks on the far side of a wall even if the hammer shaft passes through it.

- **Buttons**: Wooden buttons emit redstone for `30` ticks; stone and polished blackstone buttons emit for `20` ticks. Side hits do not press them. Both the head and the pot collide with buttons so you can hook or perch on them, though resting the pot on a floor button does not press it. Pressing a button shrinks its thickness from `2` pixels to `1` pixel.
- **Levers**: Wall levers flip up or down; floor and ceiling levers flip east-west or north-south. Hitting the base or striking the handle from other angles does nothing, and a `5`-tick (`0.25` s) cooldown prevents rebound double-flips. Both the head and the pot collide with the base and handle, and the handle's collision shape moves with its angle. To flip an upward-pointing wall lever down to `ON`, launch straight up from its handle: the pot must rise by at least `0.25` blocks in a single tick during the first `4` ticks of the launch (resting on the handle or lifting yourself slowly leaves it in place).
- **Target blocks**: Target blocks emit an `8`-tick redstone signal from `1` to `15` based on strike speed. Further hits are ignored until the signal turns off.

</details>

## Block friction and customization

Land the bottom of the pot on a slime block to bounce. **Slime Bounce** defaults to `0.80`. The pot bounces at up to 80% of its fall speed. If some of the energy goes into the hammer, the bounce can be lower. Set it to `0` to disable bouncing. Gentle landings settle. The hammer head never bounces, and a head resting on a block won’t strike it again when the pot rebounds. Honey blocks still grip both the pot and the head.

Ground material determines how easily the pot slides: on stone, the pot holds firm when you push the hammer gently sideways against a wall and slides away from the wall when you push hard; on ice, even a light push slides the pot. Moving the hammer up or down along a wall uses the wall's own friction: the head bites into stone and slips on ice, packed ice, and blue ice.

To customize individual blocks, open **Block Friction** from **Pot & Sledge Settings** (or press the key bound to **Open Block Friction** in **Key Binds**). You can search and filter every vanilla and modded block with icons, and changes take effect immediately.

<details>
<summary>Default friction table and physics details</summary>

When grounded, how far the pot slides from a sideways wall push depends on push force and the friction under the pot.

Custom `friction` and `gripSpeed` overrides save under `blockSurfaces` in the world's configuration file. Three ice blocks are registered in `blockSurfaces` by default:

| Block | `friction` | `gripSpeed` |
| --- | --- | --- |
| `minecraft:ice` | `0.005` | `2.0` |
| `minecraft:packed_ice` | `0.003` | `1.0` |
| `minecraft:blue_ice` | `0.00` | `0.5` |

Any unlisted block whose vanilla slipperiness is `0.95` or higher (such as modded ice) automatically uses the `minecraft:ice` values (if `minecraft:ice` has been removed from the table, the block uses `0` for `friction` and the current **Grip Speed** slider value). All other unlisted blocks use defaults based on their material:

| Material | `friction` | `gripSpeed` |
| --- | --- | --- |
| Snow blocks | `0.07` | `3` |
| Glass, amethyst, obsidian, glazed terracotta | `0.1` | `4` |
| Metal, copper | `0.12` | `5` |
| Polished stone, smooth stone, quartz, concrete | `0.125` | `5` |
| Bone, eggs, shulker boxes, pumpkins, candles | `0.14` | `5.5` |
| Stone, deepslate, andesite, tuff, ores | `0.15` | `6` |
| Bricks, deepslate tiles, copper grates | `0.16` | `6.5` |
| Slime blocks | `0.17` | `6.5` |
| Cobblestone, granite, sandstone, terracotta, netherrack | `0.18` | `7` |
| Planks, stripped logs, wooden blocks | `0.19` | `7` |
| Leaves, mushrooms, sculk | `0.2` | `7.5` |
| Unstripped logs | `0.205` | `7.5` |
| Gravel | `0.21` | `7.5` |
| Grass blocks, moss, mycelium, nylium | `0.22` | `8` |
| Dirt, coarse dirt, podzol, farmland, soul soil | `0.23` | `8` |
| Hay bales, composters, target blocks | `0.24` | `8.5` |
| Sand, concrete powder | `0.25` | `8.5` |
| Wool, carpets, beds, sponges, mud, clay | `0.27` | `9` |
| Soul sand, cactus | `0.3` | `10` |
| Honey blocks | `0.4` | `12` |
| Conveyor belts, conveyor ramps and moving platforms | `0.6` | `12` |

These values apply when **Base Friction** is `0.175` and **Grip Speed** is `6.5` (both defaults), and scale proportionally within each setting's bounds when you move those sliders. Modded blocks match the same table whenever their block ID or sound type matches a known material; unrecognized blocks use the slider values directly.

Friction under the pot equals the block's `friction` multiplied by **Pot Grip** (default `4.57`). Hammer head friction is tuned separately through **Head Grip (Slow)** and **Head Grip (Fast)**.

**Seams and corners**

- A moving surface can lift the pot or catch the head even when you hold still. Strikes and sliding depend on the speed of the head relative to that surface.
- The head stays in contact while sliding quickly across flush block seams, though it can slip off at a gap or step. If the head slides from one material onto another during a strike, it can trigger a hit on the second block even by barely catching the far edge.
- When the pot or hammer spans a seam, the strongest grip among flush or nearly flush faces applies; blocks set farther back add no grip. When two blocks grip equally, the strike sounds like the block closest to the center of the head at impact.
- Pushing at an angle that reduces pressure on the floor or wall makes the pot or head more likely to slip. If the hammer and pot get wedged in a tight corner, you may slip briefly.

</details>

## Settings and multiplayer

**Mouse Sensitivity** and **Sound Volume** are personal settings that affect only yourself. All other physics settings and **Block Friction** overrides are world settings synchronized by the server to all connected players. World settings can be edited by the world owner in singleplayer or LAN, and by players with permission level `2` or higher (server operators, or everyone when LAN cheats are enabled); other players can still view them in read-only mode.

<details>
<summary>Configuration files and synchronization</summary>

| Setting group | Who can edit | Where it is saved |
| --- | --- | --- |
| **Mouse Sensitivity**, **Sound Volume** | Every player (affects only yourself) | Client `config/potsledge.json` |
| All other physics settings and **Block Friction** overrides | World owner and players with permission level `2` or higher | World folder `potsledge.json` |

- Changes to world settings broadcast to all players when you release a slider, apply an edit, or close the settings screen.
- Because world settings are saved in the world folder's `potsledge.json`, copying or distributing a world carries its settings along automatically.
- Opening a world that has no `potsledge.json` creates that file from the server's `config/potsledge.json`, or from built-in defaults if `config/potsledge.json` does not exist.

</details>

## Support and bug reports

Do not include personal information in any of the channels below.

- Contact Maru32768 via Google Forms ([English](https://docs.google.com/forms/d/e/1FAIpQLSeUrPUiFC22YfD1WM-jhuP8qKXAvvHuHuJCGFc76T_AFvKn0g/viewform?hl=en&usp=pp_url&entry.466085249=Pot%20%26%20Sledge) / [日本語](https://docs.google.com/forms/d/e/1FAIpQLSdgfRss7sVtDRWDtao-zDIfPV3f_jzb_b5umTL6CDnu2GB4Qw/viewform?hl=ja&usp=pp_url&entry.1319282868=Pot%20%26%20Sledge)). The forms are anonymous and do not record your email address, so Maru32768 cannot reply to them.
- If you need a reply, send a direct message to [@Maru32768](https://x.com/Maru32768) on X.
- Report bugs on [GitHub Issues](https://github.com/Maru32768/potsledge/issues) with the mod version and reproduction steps.

## Development and physics specification

- [Generate the full climb video or refresh the preview](docs/development.md#record-the-demo-course)
- Building from source, running tests, architecture notes, and generating the demo climbing course: [docs/development.md](docs/development.md)
- 2D rigid-body and motor physics specification, target measurements, and sync rules: [docs/physics-spec.md](docs/physics-spec.md)
