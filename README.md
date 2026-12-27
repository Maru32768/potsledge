# Pot & Sledge

<img src="src/main/resources/assets/potsledge/icon.png" width="128" alt="Pot &amp; Sledge icon: a sledgehammer sticking out of an iron pot">

English | [日本語](README.ja.md)

Pot & Sledge is a Fabric mod that brings the mouse-driven sledgehammer climbing physics of [Getting Over It with Bennett Foddy](https://store.steampowered.com/app/240720/) into Minecraft. Climb into an iron pot, swing your hammer across a 2D plane, and rotate that plane at any angle to scale three-dimensional block terrain.

**Pot & Sledge is an unofficial Minecraft mod developed and distributed by Maru32768. It is not an official port of Getting Over It with Bennett Foddy, and it is not approved by or affiliated with Mojang or Microsoft.**

![An automated replay of a rider climbing the demo course with a sledgehammer.](docs/media/climb.webp)

## Requirements and installation

- Minecraft `1.21.1`
- Java `21`
- Fabric Loader `0.20.1` or newer
- Fabric API `0.116.19+1.21.1`

Install Fabric Loader, Fabric API, and the Pot & Sledge mod JAR on both the client and the server.

## How to play

Craft a **Pot** from one Cauldron, one Stick, and one Iron Ingot in any crafting grid arrangement. In Creative mode, you can find the **Pot** in the **Tools & Utilities** tab.

1. Face the direction you want to travel and right-click a block face to place the pot. That direction becomes the right side of your screen.
2. Right-click the pot to climb in. Your **Sledgehammer** appears automatically while your held items stay untouched.
3. Move the mouse to swing and extend the hammer around your shoulder. The pot and your torso meet at the rim with no gap for thin blocks to slip through. The hammer head can catch even a thin bar as the pot leans mid-swing. The shaft passes through blocks. Pull the head straight beneath the pot and push down fast to jump. To climb a ledge, raise the hammer high, hook the head over the lip, and pull down and inward.
4. Hold **Sneak** for 15 ticks (0.75 seconds) to dismount. Attack an empty pot repeatedly to break and pick it up.

### Controls

| Input | Action |
| --- | --- |
| Mouse movement | Control hammer angle and extension. The head reaches `0.89` to `2.37` blocks from your shoulder, even after long stretches without turning. Even when you swing the hammer to full extension, the pot travels at most `6` blocks per tick. |
| `W` / `S` or Mouse Wheel | Zoom the side-view camera between `2` and `20` blocks |
| `A` / `D` | Smoothly rotate the movement plane and camera around your position |
| `Z` / `C` | Snap the movement plane to `0°`, `90°`, `180°`, or `270°` |
| `G` | Open **Pot & Sledge Settings** (also in **Options...**, then **Pot & Sledge Settings...**) |

When you reverse a smooth turn, hold the new direction through the next game tick. You can snap once per tick. If you press again early, the most recent press waits for the next tick. Opening a menu or receiving a position correction from the server cancels the pending snap. If a turn leaves the pot or hammer partly inside a block, moving clear of it adds no extra push.

You can also bind a key for **Open Block Friction** in Minecraft's **Key Binds** menu.

While you ride a pot, standard walking, jumping, attacking, using items, dropping items, swapping hands, and changing hotbar slots are disabled. Opening an inventory or menu restores normal mouse cursor control and discards any mouse movement the hammer has yet to use. The pot and hammer move in fixed time steps even when the frame rate changes. The game ignores mouse reports too large to process safely.

## Terrain friction and surfaces

When you push sideways against a wall while grounded, how far the pot slides depends on your push force and the friction under the pot, regardless of what the wall is made of. On stone ground, a gentle push holds firm while a strong push slides you away from the wall. On ice, even a light push slides the pot. When you move the hammer up or down along a wall, the wall's own friction determines grip: the head bites into stone, while ice, packed ice, and blue ice let it slip. The head stays in contact as it slides quickly across flush block seams. It can slip off at a gap or a step. When a strike carries the head across a seam, the block under the head receives the hit, even if the two blocks are made of different materials.

To customize individual blocks, click **Block Friction** in **Pot & Sledge Settings** (or press its bound key). You can search and filter every vanilla and modded block with icons, then adjust its `friction` coefficient and `gripSpeed` threshold. Changes take effect immediately and save under `blockSurfaces` in the world's configuration file.

### Built-in ice table and material defaults

Three ice blocks have built-in entries in `blockSurfaces` by default:

| Block | `friction` | `gripSpeed` |
| --- | --- | --- |
| `minecraft:ice` | `0.005` | `2.0` |
| `minecraft:packed_ice` | `0.003` | `1.0` |
| `minecraft:blue_ice` | `0.00` | `0.5` |

Any unlisted block whose vanilla slipperiness is `0.95` or higher (such as modded ice) automatically uses the `minecraft:ice` entry. All other unlisted blocks use defaults based on their material:

| Material | `friction` | `gripSpeed` |
| --- | --- | --- |
| Snow blocks | `0.07` | `3` |
| Glass, amethyst, obsidian, glazed terracotta | `0.1` | `4` |
| Metal, copper | `0.12` | `5` |
| Polished stone, smooth stone, quartz, concrete | `0.125` | `5` |
| Bone, eggs, shulker boxes, pumpkins, candles | `0.14` | `5.5` |
| Stone, deepslate, andesite, tuff, ores | `0.15` | `6` |
| Bricks, deepslate tiles, copper grates | `0.16` | `6.5` |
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
| Slime blocks, honey blocks | `0.4` | `12` |

These values apply when **Base Friction** is `0.175` and **Grip Speed** is `6.5` (both defaults), and scale proportionally when you move those sliders. Modded blocks match the same table whenever their block ID or sound type matches a known material. Unrecognized blocks fall back directly to the slider values.

Friction under the pot equals the block's `friction` multiplied by **Pot Grip** (default `4.57`). Friction on the hammer head is tuned separately through **Head Grip (Slow)** and **Head Grip (Fast)**.

When the pot or hammer spans a seam, the strongest grip among flush or nearly flush faces applies. Blocks set farther back add no grip. When a push takes weight off the floor or pressure off a wall, the pot or hammer loses grip. In tight corners the game limits how long it spends resolving those forces, so you may slip briefly.

## Interactive blocks

Strike a block briskly with the hammer head while riding to trigger it. No mouse click is required. Pressing the head statically against a surface, scraping along a face, or landing on a block with the pot does not trigger an interaction.

| Block | Hammer strike effect |
| --- | --- |
| Buttons | A direct hit to the front face presses the button, emitting redstone for `30` ticks on wooden buttons or `20` ticks on stone and polished blackstone buttons. Side hits have no effect. |
| Levers | Striking the handle from the side it leans toward flips it to the opposite side (up or down on walls, and east-west or north-south on floors and ceilings). Hitting the base or striking the handle from other angles does nothing. A `5`-tick (`0.25` s) cooldown prevents rebound double-flips. |
| Target blocks | Emits an `8`-tick redstone signal from `1` to `15` proportional to strike speed. Further hits are ignored until the signal turns off. |
| Bells | Rings the bell. |
| Note blocks | Plays the current note without changing its pitch. |
| Sculk sensors | Striking nearby blocks emits vibrations that sculk sensors detect, respecting wool occlusion. |

Both the hammer head and the pot collide with buttons and with lever bases and handles, so you can hook them or perch the pot on top of them. Pressing a button shrinks its thickness from `2` pixels to `1` pixel. Resting the pot on a floor button does not press it.

A lever's collision shape moves with its handle angle. To flip an upward-pointing wall lever down to `ON`, launch straight up from its handle. The pot must rise by at least `0.25` blocks in a single tick during the first `4` ticks of the launch. With a rise of exactly `0.25` blocks, the pot can also move up to `0.135` blocks horizontally, including diagonally. Resting on the handle or lifting yourself slowly leaves it in place.

You cannot activate blocks on the far side of a wall even if the hammer shaft passes through it. In multiplayer, hammer block interactions require support on both the server and the rider's client.

## Pot finishes

![All 16 dye colors above a row of bare, iron, copper, gold, diamond, emerald, and amethyst pots.](docs/media/finishes.png)

The top two rows show all 16 dye colors. The bottom row shows the bare pot followed by iron, copper, gold, diamond, emerald, and amethyst. Each finished pot has `50` coats.

Craft a **Pot** together with one of the materials below in any arrangement to apply a finish. Each item adds `1` coat, up to `50` coats, deepening the color with every coat.

| Material | Finish |
| --- | --- |
| Dyes (all 16 colors) | Matte dyed color with subdued sheen |
| Iron, Copper, or Gold Ingots | Metallic finish with directional specular highlights along the pot's curve |
| Diamonds, Emeralds, or Amethyst Shards | Gem-colored finish with smooth gold-like specular gloss |

Placing the same material across multiple crafting slots consumes one item from each slot in a single craft. For example, surrounding a pot with eight Gold Ingots applies `8` coats at once. The recipe rejects totals above `50` coats and mixed materials.

**Crafting with a different material replaces the existing finish.** The new coat count equals the number of new items used. Hover over a pot item to inspect its material and coat count. Placing and recovering a pot preserves its finish, and finishes are purely cosmetic with no effect on mass or friction.

## Settings and multiplayer

| Setting group | Who can edit | Where it is saved |
| --- | --- | --- |
| **Mouse Sensitivity**, **Sound Volume** | Every player (affects only yourself) | Client `config/potsledge.json` |
| All other physics settings and **Block Friction** overrides | The world owner in singleplayer or LAN, and players with permission level `2` or higher (server operators, or everyone when LAN cheats are enabled) | World folder `potsledge.json` |

The server owns the world settings and synchronizes them to every connected player. Edits broadcast to all players when you release a slider, apply a change, or close the settings screen. Players without edit permission can inspect world settings in read-only mode.

Because `potsledge.json` lives inside the world folder, copying or distributing a world carries its settings along automatically. Opening a world that does not yet have `potsledge.json` initializes it from the server's `config/potsledge.json`, or from built-in defaults if neither file exists.

When connected to an older server that does not synchronize settings, the client runs with its local `config/potsledge.json` values and allows editing only **Mouse Sensitivity** and **Sound Volume**.

## Support and bug reports

- Contact Maru32768 via Google Forms ([English](https://docs.google.com/forms/d/e/1FAIpQLSeUrPUiFC22YfD1WM-jhuP8qKXAvvHuHuJCGFc76T_AFvKn0g/viewform?hl=en&usp=pp_url&entry.466085249=Pot%20%26%20Sledge) / [日本語](https://docs.google.com/forms/d/e/1FAIpQLSdgfRss7sVtDRWDtao-zDIfPV3f_jzb_b5umTL6CDnu2GB4Qw/viewform?hl=ja&usp=pp_url&entry.1319282868=Pot%20%26%20Sledge)). Submitting requires Google sign-in and records your verified Google Account email address for replies.
- Report bugs on [GitHub Issues](https://github.com/Maru32768/potsledge/issues) with the mod version and reproduction steps. Do not include personal information in issue reports.

## Development and physics specification

- [Generate the full climb video or refresh the preview](docs/development.md#record-the-demo-course)
- Building from source, running tests, architecture notes, and generating the demo climbing course: [docs/development.md](docs/development.md)
- 2D rigid-body and motor physics specification, target measurements, and sync rules: [docs/physics-spec.md](docs/physics-spec.md)
