# Physics specification

This document specifies the 2D climbing physics for a body seated in an iron pot and a hammer that swings and extends from a shoulder pivot within the active movement plane. Distances are in blocks, time is in seconds, and angles are in radians. Within the movement plane, `u` is the horizontal axis (positive right) and `v` is the vertical axis (positive up).

The authoritative acceptance oracle is `src/test/java/dev/marulabs/potsledge/physics/AcceptanceTest.java`. Whenever this document and `AcceptanceTest` disagree, `AcceptanceTest` takes precedence.

Target behaviors and measurements in this document are verified against `AcceptanceTest.MEASURED` (and `RECORDED` at sensitivity `1.926`), which reproduce measurements taken from the reference game. The gameplay defaults (`PhysicsParams.DEFAULT`) adjust mouse sensitivity, base friction, pot grip, slow head grip, grip speed, gravity, and swing speed, response, and force for comfortable play in Minecraft terrain.

## Contract with the outer mod

### `HammerPhysics`

- `STEPS = 16` and `STEP_DT = 0.05 / STEPS` (`1/320` s) are fixed. The client runs `substep` across elapsed wall time every render frame, and synchronizes with the server every `16` substeps (`50` ms). A whole tick produces exactly one sync whether it arrives as one frame or several.
- `MAX_POT_SPEED` (`120` blocks/s) caps both velocity and the distance the pot can move in a substep (`0.375` blocks). Overlap recovery and corrections at the ends of the hammer's stroke share that distance with the sweep. If terrain leaves no room to fit the shaft within this limit, the solver restores the starting pose and stops both masses. A full tick covers at most `6` blocks, within the allowance in `PacketValidation`.
- `substep(state, terrain, mouseCountsU, mouseCountsV, params)` advances the simulation by one substep.
  - `mouseCountsU` and `mouseCountsV` are raw mouse counts assigned to this substep (positive right and screen-up; fractional values are allowed). The client divides each frame's accumulated mouse counts evenly across the substeps executed in that frame. Counts wait through frames shorter than a substep. An inactive frame discards all pending counts even if no substep runs. If either scaled rate or their squared magnitude is non-finite, the substep processes zero input on both axes. Existing smoothing continues to decay.
  - Mouse sensitivity multiplies the raw counts by `params.mouseSensitivity()`. Doubling sensitivity produces the exact same result as doubling raw counts.
  - The returned `Impact` reports contact speeds for that substep, driving sound effects, water splashes, and hammer-triggered block interactions:
    - `speed` is the normal closing speed at which the hammer head struck terrain, and `scrape` is the peak tangential sliding speed of the head along terrain.
    - `strikeBlock` is the `block` ID of the box that produced `speed`, and `scrapeBlock` is the `block` ID of the box that produced `scrape`. Each is `0` when no strike or scrape occurred. On a shared face, report the block with the strongest effective grip. For equal grip or simultaneous sweep stops, prefer the box nearest the head center along the face at contact, then the lower block ID. Every face interval containing the head center has distance zero, even where diagonal slices overlap. Adjacent boxes with the same ID form one continuous contact. If the head clears it by the end of the substep but still touches the face, report the nearest box at the final head position so the server can confirm the contact. Apply the same tie rule. An exact touch at the end of a box counts for both the original and the replacement.
    - `potSpeed` is the peak normal closing speed at which the pot or torso struck terrain. A pot resting on the ground stays near `0`.
    - Every speed in `Impact` is clamped to `[0, 160]`.
  - `terrain` is a list of 2D trapezoids (`CollisionWorld.Box`) sliced along the movement plane. `bottom` and `top` are vertical extrema. `lowerRise` and `upperRise` give the signed changes in height from left to right. Zero rises preserve the box solver's bitwise trajectories. Each box carries `friction`, `gripSpeed` (same meaning as `params.gripSpeed()`), and an opaque integer `block`. The physics package uses `block` only to select the IDs reported in `Impact`. The ID has no effect on motion. The mod passes `Block.getId(state)`.
  - The client reuses a terrain slice within a single frame while the shoulder stays within one block of its starting position on each axis. A turn starts a new slice, as does a lean or movement that carries the shoulder beyond that range.
  - `LevelCollisionAdapter` resolves each box's `friction` and `gripSpeed` from the per-block override table (`Surface`). Unlisted blocks take their material default (`BlockMaterials`) scaled by the ratio of `params.stoneFriction()` and `params.gripSpeed()` to their defaults; unrecognized materials use the slider values directly. As an exception, any unlisted block whose vanilla slipperiness (`Block.getFriction()`) is `0.95` or higher inherits the `minecraft:ice` table entry (or friction `0` if `minecraft:ice` was removed). The built-in table (`Surface.DEFAULTS`) makes ice, packed ice, and blue ice progressively slicker.
- `fitToPlane` is the outer mod helper that nudges the hammer head to a nearby clear pose if rotating the movement plane embeds the head in terrain. It tests the actual inclined face, including the head's extent. Any velocity state on the hammer in `PotPhysicsState` is zeroed when `fitToPlane` relocates the head, while the pot's lean angle and lean rate are preserved.
- For an overlap at the start of a substep, the solver moves the pot or head out by up to `0.02` blocks per face. Outward travel during the sweep counts toward this distance. Once the sweep covers it, the solver adds no further displacement for that overlap.

### `PotPhysicsState`

- `u` and `v` are the bottom-center coordinates of the pot; `vu` and `vv` are its velocity components.
- The shoulder sits `SHOULDER` (`1.06`) blocks above the pot base and acts as the hammer pivot. When the pot leans by `tilt`, the shoulder shifts horizontally by `shoulderU()` (`SHOULDER * sin(tilt)`) while keeping the same height.
- `tilt` is the pot's lean angle in radians (positive leans toward `+u`), and `tiltSpeed` is its angular rate. `|tilt|` never exceeds `MAX_TILT` (`0.9`). `overhang` and `load` record how the pot base was supported on the previous substep and are not synchronized over the network.
- `angle` is the hammer shaft direction measured from the shifted shoulder (`0` along `+u`, counter-clockwise positive, normalized to `(-pi, pi]`).
- `length` is the distance from the shoulder to the center of the hammer head, bounded to `[MIN, MAX]` (`0.89` to `2.37`). At either limit, the solver allows for rounding at both endpoints before it treats an increase in length error as a blocked move. This keeps free motion independent of the distance travelled along the plane.
- `omega` is the hammer's angular velocity and `extensionSpeed` is its radial extension rate.
- `angle`, `length`, `targetU`, and `targetV` are all measured relative to the lean-shifted shoulder.
- `targetU` and `targetV` are the cursor coordinates relative to the shoulder. `aim` clamps the cursor inside a circle of radius `CONTROL` (`2.8`) centered `CONTROL_CENTER_V` (`0.28`) below the shoulder.
- Additional internal state (such as smoothed mouse speed history) may live on `PotPhysicsState`. Before changing any geometric constant, audit every consumer across rendering, collision slicing, and server validation.

### `PhysicsParams`

- `PhysicsParams` is a flat record of `double` components. `get`, `with`, and `sanitized` inspect record components reflectively, so adding a parameter only requires adding the component and a matching `Def(name, standard, min, max)` entry at the same index in `DEFS`.
- Keep `mouseSensitivity` (default `1.95`, range `0.1` to `5`) and `stoneFriction` (base terrain friction for unlisted blocks). Every `Surface` entry is sanitized to the bounds of `stoneFriction` and `gripSpeed`.
- When adding or modifying a parameter, update `PhysicsTuningCatalog.SPECS`, its label (`param.<name>`) and tooltip (`param.<name>.tooltip`) in both `en_us.json` and `ja_jp.json`, and `PhysicsRules.SCHEMA_VERSION`. Personal client-only parameters (`mouseSensitivity` and non-physics `soundVolume`) belong in `PhysicsRules.OWN`; because they are excluded from world rules, changing them does not bump `SCHEMA_VERSION`.
- `PhysicsRules` carries forward unchanged parameters from older config files. Whenever an existing shared parameter's physical meaning changes, record its name and the new `SCHEMA_VERSION` in `MEANING_SINCE` so files older than that version reset only that parameter to its default.

## Collision geometry and friction

- Only three shapes collide with terrain: the pot, the rider's torso above the pot, and the hammer head. The hammer shaft passes freely through terrain.
- The pot is an axis-aligned box of width `WIDTH` (`0.75`) and height `HEIGHT` (`0.85`). The torso is an axis-aligned box of width `TORSO_WIDTH` (`0.51`) extending from the top of the pot up to `TORSO_TOP` (`1.61`). The hammer head is a square of half-extent `HEAD` (`0.14`) around the head center.
- The server checks a narrower body along the movement path to allow for differences between a tick and its substeps. The torso starts at the top of the inset pot so that thin blocks cannot pass through a gap at the rim.
- None of the three shapes penetrate terrain or tunnel through thin blocks at high speed between substeps.
- A ramp rises by `1/4`, `1/2`, `1` or `2` blocks per horizontal block. The sliced grade is `tan(incline) * cos(heading - uphill)`. A sideways crossing has zero grade and uses the flat solver. A sloping cut can end in a short flat cap. The sweep resolves its shared corner so the pot does not brake against the join. `sideLeft` and `sideRight` bound horizontal overlap separately from the inclined edges so the uphill corner of the pot can still gain height while the square footprint exits through the side. Vanilla collision uses 16 steps per block, each inside the true profile.
- Each mass has four axis contacts and one extra contact per quadrant of the incline normal. For inclined terrain, sweep the displacement against the axis and edge normals of the expanded trapezoid. Slide the unspent displacement along the struck face. This also covers plates whose upper and lower edges coincide. Coplanar sections share contact across a seam. End caps internal to a subdivision do not push out a mass that overlaps the join. A turn samples the new supporting slope before the next lean update. Initial overlap recovery and shaft-length corrections respect the same normals.
- Only the bottom face of the pot experiences terrain friction; the pot's side walls and the torso are frictionless.
- The casing of a conveyor is stationary. Its marked face carries a signed surface speed (`speed` from `1` to `4` blocks/s, default `2`, negated by `reversed`). The default material has `friction = 0.6` and `gripSpeed = 12`. The horizontal component along the plane is the belt speed times the cosine of the crossing angle. A vertical belt moves only the head pressed against its front face. Its back and end caps stay still.
- Subtract the surface velocity along `(-ny, nx)` from the tangential velocity when computing friction, selecting head grip and measuring scrape speed. The normal impulse and strike threshold are unchanged. Within a quadrant, round the absolute horizontal component of the unit normal to the nearest `1e-7` when comparing steepness. At equal grip and steepness, prefer a moving belt over a stationary face, then the face interval closest to the contact mass center, breaking ties by block state ID. Belt properties travel in vanilla block states.
- A conveyor ramp moves along its incline. For speed `s`, signed heading cosine `c` relative to uphill, and rise per block `g`, the signed speed along the cut toward increasing `u` is `s * c * sqrt(1 + g²) / sqrt(1 + (g*c)²)`. This is the dot product of the belt velocity and the unit tangent of the cut. A perpendicular crossing has no drive. The underside is active on a ceiling ramp. Flat caps outside the sloping section are stationary, including a horizontal contact on the tip of the incline itself. A sweep hits a cap only if all separating axes overlap by more than `1e-7` blocks at the same time. Use the original entry time to stop the motion so a grazing corner cannot brake a diagonal ride.
- Translating boxes carry a velocity in the active plane. Each substep starts at the frame end minus all remaining substeps and the unused fraction of the next step. Use projected material velocity for friction. For collision and release use the speed of each boundary of the slice. An X edge moving at `s` can advance at `s / ux` along the plane even though the tread carries the rider at `s * ux`. Split sweeps where the edge supplying a chord endpoint changes. A part entering or leaving the plane acts only during its overlap interval. An edge that outruns the pot may pass through it once the speed or travel cap is reached. After a hit, advance the box to the time of impact before sweeping the remaining interval. Evaluate shaft corrections and support at the end position. If the pot or head is trapped between opposing faces, limit the closing face to the speed the other face permits. When the gap closes during a sweep, discard the remaining push and keep the tangential motion. A moving part may pass through the rider, but must never force the rider through a fixed wall.
- Gold cleats are `0.125` blocks wide along the belt and project `0.25` blocks vertically from a floor or ceiling or horizontally from a wall. For signed speed `s`, server time `t` in ticks and unit belt direction `d`, their centers satisfy `dot(worldPosition, d) = s * t / 20` modulo the spacing (`0.20`–`16` blocks in hundredths, default `0.70`). Clip each cleat to the active face of its own cell. Split a substep when the leading or trailing edge crosses a cell boundary. The newly exposed section pushes from the crossing time, the disappearing section stops then, and the clipped face stays at the end of the belt. No neighboring block or placement order affects the phase. The renderer and the collision adapter sample the same sheared boxes. On an oblique cut the two sloping edges can reach their endpoints at different positions. Split the cut there, retaining the projected grade on each slope and zero grade on each flat cap.
- The moving deck spans one block along X and Z, from `0.5` to `0.6875` above its origin. Its displacement along the placement axis is `A * sin(2π * (t - startTick) / period)`. Amplitude `A` is `0.01`–`4` blocks in hundredths (default `1`). The period is `20`–`1200` ticks (default `100`). Use the displacement difference across the substep for the sweep velocity. Search loaded chunks for origins whose range of motion reaches the current slice. The stationary hub is an editing target only. While riding, draw the deck and cleats one substep behind frame time to match the interpolation of the pot's last two completed poses.
- Vanilla levers contribute both their mounting base and their `45°` tilted handle to pot and hammer collision. The handle from pivot to tip is approximated by fine stair-stepped boxes: wall levers point up when `OFF` and down when `ON`, while floor and ceiling levers tilt according to facing and power state. Empty pots also come to rest on lever bases and handles while falling. Normal player collision is unchanged.
- Wall, floor, and ceiling buttons contribute their vanilla selection box to pot and hammer collision (`2/16` block thick unpressed, `1/16` block while pressed). An empty or ridden pot resting on a floor button moves vertically with the button as it depresses and pops back up. Normal players walk through buttons as in vanilla.
- Hammer head friction is strong enough that pressing the head against a wall or floor holds without slipping, enabling dead-hangs and ledge hooks. Both pot-bottom friction and head friction scale proportionally with the contacted box's `friction`. Pot-bottom friction equals `friction * potGrip`, tuned independently from the head multipliers (`headGrip` and `headSlip`). On ice, both the head and the pot slide.
- Striking a face while moving tangentially along it reduces head friction. Tangential speeds up to the box's `gripSpeed` use `headGrip`; speeds at or above `2 * gripSpeed` use `headSlip`; speeds in between interpolate linearly. For each contact direction, a face contributes to grip and contact length when its gap is at most the nearest gap plus `1e-7` blocks. Use the same inclusive limit in either box order. Evaluate each box's effective friction before taking the maximum.
- A sliding head can move farther than its width in one substep. A chain of flush tiles extending the contact face keeps it loaded even when the head clears every tile it touched at the start. A gap or a step ends the chain.
- Hammer head impacts have zero restitution (no bounce).
- Slime blocks mark the contact box as `springy`, independent of its friction overrides. Only a descending pot bottom landing on the top face rebounds. The target vertical speed is `slimeBounce` (default `0.80`, range `0` to `1`) times the incoming downward speed. The rebound respects the pot speed cap and can restore only the mechanical energy lost in that substep. Resolving an initial overlap gives no rebound. A head already touching the floor reacts during the same substep so the bounce cannot cause a second strike. A fall at or below the speed gained from one tick of gravity settles, as does any landing when the setting is zero. A slime and a regular block supporting the same landing give one rebound regardless of box order. Honey retains friction `0.4` and grip speed `12` without rebound. World rules and patches must declare `schemaVersion` `10` or later to set `slimeBounce`. A full rules message with an earlier schema uses the default.

## Body and hammer motion

- Gravity is roughly `24` blocks/s² (`22` in gameplay defaults, `24` in `MEASURED`). Air drag is light (losing roughly `20%` of speed per second).
- The body (pot and torso) is heavy relative to the hammer (mass ratio roughly `7:1`), and the hammer's mass is biased toward the head (`hammerBalance`). Body lean is decoupled from translational position and velocity integration (see [Pot lean](#pot-lean)).
- Two force-limited motors drive the hammer:
  - **Swing motor.** Rotates the hammer toward the cursor direction. Target angular speed grows with angle error up to roughly `880°/s` (in `MEASURED`), tapering quadratically below `swingSoft` (about `0.5` rad) so the shaft settles without oscillation. When the cursor sits close to the shoulder, swing stops.
  - **Extension motor.** Drives head distance toward cursor distance. Target radial speed grows with the square of the length error (roughly `13` blocks/s at a `1`-block error) up to `extendSpeed` (`40` blocks/s). Outward extension is gated by angular alignment (dropping to roughly `30%` at `30°` misalignment and under `10%` at `45°`), whereas retraction runs even when misaligned.
- When the hammer head braces against terrain, motor forces react back onto the body, producing every climbing maneuver (jumps, hoists, and ledge pulls).
- A hammer braced against a ramp uses the wall response when the contact normal is at least as horizontal as it is vertical (effective incline at least `45°`). Shallower cuts allow the same downward push as a floor. The server checks strikes against the same cut, including points between vanilla steps.
- Whenever the pot rests on a floor without rising or carries positive bottom `load` while the head pushes a wall, each motor's reaction force is governed by `bodyMass * (targetSpeed - actualSpeed) / 0.075 s`, capped by the normal motor force limits (using tangential head speed for swing). As long as floor friction can resist the horizontal reaction, the pot stays put. `AcceptanceTest.aGentleWallPushSlidesThePotOnlyOnSlipperyGround` verifies the difference between stone and ice across wall-contact heights (including the floor-wall corner), and `AcceptanceTest.aStrongWallPushOvercomesFloorFriction` verifies that a hard push overcomes stone friction.
- Pushing horizontally into a wall while grounded computes horizontal target speed from the horizontal cursor-to-head offset using the extension curve. Both motors cooperate to support the hammer's weight so an angled shaft keeps head height steady while directing remaining force into the wall. From the same pose and push strength, slide distance depends on floor friction regardless of whether the wall is stone, ice, packed ice, or blue ice: `AcceptanceTest.aHorizontalPushSlidesThePotAccordingToTheFloorAcrossWallMaterials` checks distance during the push, and `AcceptanceTest.aFastSidewaysPushCoastsTheSameDistanceAfterLeavingTheWall` checks total distance until coming to rest after leaving the wall. `AcceptanceTest.weakHammerGripOnAnIcyWallCannotBypassGroundFriction` checks this with low head grip on stone and ice floors.
- Directing the stroke vertically along a wall blends smoothly back to normal swing and extension, where the wall's own friction decides whether the head bites or slips (`AcceptanceTest.theHeadSlidesUpAnIcyWallButGripsAStoneWall`).
- Floor friction also engages when a diagonal push bites into a wall first and loads the pot base afterward (`AcceptanceTest.theFloorStillGripsWhenTheHeadBracesDiagonallyAgainstAWall`).
- Each contact limits the tangential impulse to its effective friction coefficient times the final normal impulse. When a brace unloads a contact, the solver retries with narrower grip up to `12` times. It stops refining the bracket after the accumulated inner pass count exceeds `1,200`. Changing the motor response or sliding past an edge can restart this search. The whole substep shares a budget of `25` solves and `10,000` inner passes. On the last solve grip can only decrease, so a contact may slip briefly.
- In free flight below the speed cap, swinging or extending the hammer leaves the combined center of mass on its parabolic trajectory. Pumping the hammer midair cannot propel the player.
- With motor forces set to zero (`swingForce = 0`, `extendForce = 0`) or braking toward zero target speed, total mechanical energy does not increase.
- Reaching `MIN` or `MAX` extension stops cleanly without overshoot or bounce.
- At minimum length (`MIN`) aimed straight down, the hammer head does not reach the floor beneath a standing pot; sweeping beneath the pot on flat ground does not lift it.

## Pot lean

The pot, torso, and shoulder pivot tilt together as a single visual rigid body around the bottom center of the pot within the movement plane. Terrain collision boxes remain upright and unrotated.

- Lean tracks its target angle through an analytical critically damped spring update per substep, giving zero overshoot, zero oscillation, and exact frame-rate independence.
- Total spring stiffness is the sum of two terms: a load-driven term `(load * tiltRock) / bodyInertia` (where `bodyInertia = bodyMass * 0.29²`) and a constant righting term `tiltRighting²` that acts even when airborne.
- Target lean angle equals `(load * (overhang - tiltRock * slopeAngle) / bodyInertia) / stiffness`:
  - `load` sums the upward forces on the base during the previous substep, including the vertical component of friction on an incline. A face with a net downward reaction during uphill sliding carries no weight. The spring caps the sum at standing weight `(bodyMass + 1) * gravity` so landing spikes do not over-tilt the pot.
  - `overhang` is the signed horizontal distance from the supporting surface edge to the pot's bottom center (positive when overhanging toward `+u`), or `0` when supported directly under center or on both sides of center.
  - `slopeAngle` is the angle at which the supporting surface rises toward `+u`. `HammerPhysics.lean` receives the angle weighted by the vertical force on each supporting face. Level ground contributes zero angle.
- At default tuning (`tiltRock = 0.5`, `tiltRighting = 7.5`), overhanging a block edge by a quarter of the pot's width (`0.19` blocks) settles near `16°`, and standing on a `23°` slope leans roughly `17°` downhill.
- While airborne or hoisted off the floor by the hammer (`load == 0`), `tiltRighting` brings the pot back upright on its own.
- Hammer motor forces and hammer weight do not torque the pot; swinging midair does not tilt it.
- While `tilt` changes, the hammer head keeps its world position and velocity while the shoulder shifts underneath the shaft. Only when that shift would push shaft length outside `[MIN, MAX]` does the head move horizontally with the shoulder (keeping its height); if terrain blocks that horizontal head shift, lean halts for that substep. Touching a wall without requiring head shift does not block lean. Because leaning never lifts the hammer's mass, it adds no mechanical energy.
- Because cursor coordinates are shoulder-relative, any relative head shift caused by leaning leaves the cursor anchored in world space in proportion to the active cursor pinning factor (see [Mouse and cursor](#mouse-and-cursor)).
- Lean clamps at `MAX_TILT`, zeroing outward angular rate.
- Rotating the movement plane projects `tilt` and `tiltSpeed` onto the new plane direction just like translational velocity (dropping to `0` on a `90°` turn). Continuous `A`/`D` rotation applies per substep so the remaining lean is frame-rate independent.
- A sync interval can turn in one direction only. Reversing mid-tick with no net yaw change can cause lateral movement the server cannot validate. The client samples held keys again on the next tick. One cardinal snap may occur per tick. A second snap or a snap opposing the current turn waits for the next interval, with the latest request winning. A pause, inactive frame or server correction clears the pending snap.

### Lean target measurements

Measured from video recordings of the reference game:

| Scenario | Observed motion |
| --- | --- |
| Perched on a rock edge | Leans `13°` to `19°` within `0.1` to `0.3` s and stops without rocking back |
| Standing on a ~`23°` slope | Holds `16°` to `18°` downhill for over `3` s without sliding |
| Swinging the hammer midair | Lean changes by at most `2°` |
| Becoming airborne while leaning | Holds lean for ~`0.25` s, returning nearly upright by `0.5` to `0.6` s |
| Hoisted and supported solely by the hammer | Upright |

`AcceptanceTest.potLeansOverTheEndOfABlockAndStaysThere` and `AcceptanceTest.landingOnTheEndOfABlockDoesNotRockThePot` verify the edge row, `AcceptanceTest.swingingTheHammerInTheAirDoesNotTiltThePot` verifies midair swings, `AcceptanceTest.leaningPotStraightensOnceItIsInTheAir` verifies airborne recovery, and `AcceptanceTest.potStandsUprightOnFlatGroundWhateverTheHammerDoes` verifies zero lean on flat ground. `AcceptanceTest.potStandsOnASlopeAndLeansDownhillWithoutSliding` verifies the slope row through the complete contact solver. `HammerPhysicsTest.aSlopeUnderThePotLeansItDownhill` checks the spring in isolation. The hammer-supported upright row is not separately asserted.

### Lean synchronization, block strikes, and rendering

- State sync packets use four progressive payload IDs: `state`, `state_effects`, `state_tilt`, and `state_strike`. The client sends the newest layout registered by the server. Layouts from `state_tilt` onward carry `tilt`, which `PacketValidation` checks to be finite and within `MAX_TILT`.
- The independent `motion_edit` payload opens the editor and submits settings. The server checks the block type, reach, build permission, Creative mode and bounds, then persists and synchronizes the settings through block entity data. Placing or saving a deck sets its start tick to server game time. The two halves of a steep belt share spacing. Neither the motion settings nor per-frame positions enter the pot state layouts.
- A rider can see the deck at a different time than the server. The server excludes moving parts from its path test while keeping the belt casing, other static terrain and world border. Both sides ignore the moving deck when selecting a strike target and tracing the ray to the head, so a different deck phase cannot veto entry into a predicted gap. If a reported step exceeds the usual `6.2` blocks and its swept bounds intersect a motion envelope, allow up to that surface's maximum travel in one tick (`2 * A * sin(π / period)` or `abs(s) / 20`, at most `1.26` extra blocks). Keep all other pose checks.
- In `state_strike`, if the strongest hammer hit across the `16` substeps meets or exceeds `PotEntity.STRIKE`, the packet includes the head center position, plane yaw, and substep index (`1..16`) of that blow. The server interpolates the shoulder and rider eye positions at that substep and verifies interaction range, plane contact with the target block, and an unobstructed collider ray from shoulder to head center. When multiple coplanar blocks share the struck face, the server activates the block closest to the head.
- A Crumbling Platform disappears when the strike power reaches its `threshold` (`1`–`15`). The rider predicts the missing collision box as soon as the blow becomes the strongest in the current tick. A stronger blow in the same tick cancels that prediction immediately. An unconfirmed prediction expires after `20` ticks. The server can omit only the validated breaking block from the path check for that pose, and commits the break only on acceptance. It restores the block after `60` ticks once no non-spectator entity overlaps the cell.
- Buttons activate only on a direct strike against their front outward face; side hits, hits on the supporting block, and pot landings do nothing, and hitting an already powered button does not extend its pulse.
- Levers flip vertically on walls and along the configured cardinal axis on floors and ceilings. A strike toggles a lever only when the head hits a handle box on the face matching the handle's current lean direction (for example, an east-leaning handle struck from the east flips west). Hits to the base or other handle faces neither toggle the lever nor start a cooldown. Any flip, whether by strike or by takeoff, schedules a `5`-tick lockout at that position.
- Pushing off briskly from an upward-pointing wall lever handle also flips it down. A pre-planted hammer head pushes off with near-zero impact speed, so the server detects takeoff from accepted pot motion. The pot base must start on the raised handle and rise by at least `0.25` blocks in a single tick within the first `4` consecutive rising ticks (`0.2` s). A rise of at most `1e-6` blocks breaks this sequence. Horizontal travel in each tick may reach `0.01 + 0.5 * rise`. The limit applies to the full horizontal distance, including diagonals.
- The server stores accepted `tilt` in the pot entity's vanilla pitch (`xRot`, in degrees) so remote clients render it without breaking wire compatibility. Dismounting or loading from disk resets pitch to `0`.
- Vanilla quantizes entity pitch to `1/256` of a turn (~`1.4°`). The server rounds `tilt` to the nearest step (`PacketValidation.pitchOf`), so leans smaller than ~`0.7°` arrive as `0`; readers clamp decoded lean to `MAX_TILT` (`PacketValidation.tiltOf`).
- `PotCorrection` payloads omit `tilt`; a corrected client restarts lean from `0`. A correction with a nonfinite state field is ignored before it can advance the generation. An accepted correction clears mouse motion and snap requests, including input queued between render frames.
- Server body-collision checks (`PotEntity.bodyBlocked`) use the upright unrotated box.
- Rendering tilts the pot model, seated player (head, torso, legs), and hammer pivot by the same angle around the pot's bottom center, shifting the pivot sideways by `shoulderU()`. The rider's arms move their shoulder sockets with the tilted torso while keeping their aim aligned with the hammer shaft.
- While mounted, the rider's head turns to look at the hammer head from the tilted eye position, passing smoothly through straight-ahead when the hammer crosses directly overhead or underfoot.
- Both the trailing camera target and HUD crosshair projection reference the lean-shifted shoulder.

## Mouse and cursor

- As the body moves, the fraction of body displacement that the cursor ignores (staying behind in world space) is `cursorPin` while the mouse is idle and `cursorPinMoving` while moving (both default to `1`, range `0` to `1`). At `1`, the cursor stays pinned to the world; at `0`, it rides along with the shoulder.
- Smoothed sensitivity-scaled mouse speed blends linearly between `cursorPin` at `0` counts/s and `cursorPinMoving` at `1,000` counts/s or above.
- Moving the mouse advances the cursor along the input vector. At low mouse speed, cursor travel is linear in counts (about `1.2` blocks per `1,000` sensitivity-scaled counts). Faster flicks amplify travel per count with `speed^2.5`, reaching about `10` blocks per `1,000` scaled counts at `15,500` counts/s and above, isotropically in all directions.
- Mouse speed smoothing uses a short enough time window that a `0.03` s flick registers as fast.
- While the cursor is close to the hammer head, it drifts back toward the head (halving the gap in roughly `0.1` s). Slow mouse motion therefore leads the head only slightly and stops the hammer as soon as the mouse stops, whereas a cursor flung more than `1` block past the head experiences almost no return pull until the head catches up.
- For the same total mouse counts, a faster downward push jumps higher than a slow push.

### Feel target measurements

Measured from the reference game by injecting raw mouse counts at sensitivity `1.926` and recording video. All strokes in this section and the next two feed counts at constant speed over the stated duration. Timings in this first table are measured from stroke start and include roughly `50` to `80` ms of display latency:

| Input | Starting pose | Observed motion |
| --- | --- | --- |
| `700` counts up over `0.35` s | Head resting on floor to bottom-right (~`-45°`, ~`60%` of max length) | Begins moving around `0.1` s; stops upper-right (~`+30°`) at ~`80%` max length by `0.4` s |
| `900` counts left over `0.12` s | Upper-right (~`+35°`, ~`80%` max length) | Swings overhead: straight up at `0.15` s, horizontal left at `0.3` s, fully extended by `0.35` s |
| `900` counts right over `0.12` s | Horizontal left, fully extended | Retracts to sweep under the pot: horizontal right at `0.3` s, fully extended by `0.45` s |
| `900` counts left over `0.6` s | Horizontal right, fully extended | Does not swing across; stays on the right, retracting to ~`80%` max length and rising a few degrees |
| `900` counts right over `0.6` s | Horizontal right, slightly retracted | Stays on the right and reaches full extension in ~`0.7` s |

`AcceptanceTest.quickSidewaysFlickExtendsTheHammerOnTheFarSide`, `AcceptanceTest.slowSidewaysStrokeDoesNotSwingAcross`, and `AcceptanceTest.raisingTheMouseLiftsARestingHammer` verify key behaviors from this table.

### Air-stroke target measurements

Starting with the pot resting on a flat floor and the hammer held stationary upper-right (`45°`, length `1.62`), swing inputs run perpendicular to the shaft (counter-clockwise) and extension inputs run outward along the shaft. Head travel is measured `1` s after input ends; half-travel time is the elapsed time from input start to half of total travel minus `0.05` s of display latency. Values below are medians across `1` to `7` trials with tracking tolerances of `±0.08` blocks and `±0.03` s:

| Direction | Input | Head travel (blocks) | Half-travel time (s) |
| --- | --- | --- | --- |
| Swing | `160` counts over `0.08` s | `0.21` | `0.068` |
| Swing | `200` counts over `0.1` s | `0.28` | `0.088` |
| Swing | `240` counts over `0.12` s | `0.36` | `0.096` |
| Swing | `400` counts over `0.2` s | `0.66` | `0.132` |
| Swing | `400` counts over `0.8` s | `0.38` | `0.472` |
| Swing | `800` counts over `0.4` s | `1.38` | `0.244` |
| Extend | `200` counts over `0.2` s | `0.10` | `0.180` |
| Extend | `400` counts over `0.4` s | `0.27` | `0.312` |

Fast flicks show wider run-to-run variance in the reference game (parentheses show observed range across trials):

| Direction | Input | Head travel (blocks) |
| --- | --- | --- |
| Swing | `200` counts over `0.05` s | `0.44` (`0.40` to `0.49`, `6` trials) |
| Swing | `400` counts over `0.1` s | `1.27` (`1.13` to `1.42`, `7` trials) |
| Swing | `160` counts over `0.02` s | `0.9` (`0.65` to `1.65`, `7` trials) |
| Swing | `240` counts over `0.03` s | `1.86` (`1.32` to `2.05`, `8` trials); cursor reaches control boundary |
| Swing | `400` counts over `0.05` s | `2.32` (`1` trial); cursor reaches control boundary |

- Sending the same input left, down, or diagonally moves the cursor by the same distance.
- From nearly horizontal left (`178°`, fully extended), sending `900` counts right over `0.12` s retracts the hammer overhead: after subtracting display latency, it reaches ~`13°` on the right at `0.25` s while still retracted to `1.05`, extends to `2.1` to `2.3` over the next `0.1` s, and finishes at `2.21` to `2.37` by `0.45` s (`2` trials). During the swing, the pot shifts by only `0.14` blocks horizontally and `0.04` blocks vertically.
- Peak angular velocity on an `800`-count, `0.05` s flick is roughly `15.5` rad/s (`±1.5` from inter-frame angle measurement error).
- Cursor reach forms a circle of radius `2.66` to `2.79` centered `0.28` blocks below the shoulder (endpoints of `3,000`-count strokes across directions); hitting the boundary slides the cursor along the circle.
- Hammer length ranges from `0.87` to `0.89` fully retracted to `2.28` (upward) to `2.55` (rightward) fully extended.

`AcceptanceTest.headFollowsAStrokeInTheAirAsMeasured` verifies the first table, `AcceptanceTest.shortFlickFlingsTheHeadFar` verifies the `400`-count/`0.1` s and `240`-count/`0.03` s rows of the second table against their trial ranges, and `AcceptanceTest.fullFlickSwingsAtTheMeasuredTopSpeed` verifies peak swing speed. Remaining rows of the second table are not asserted in tests.

### Ground-push and rowing target measurements

Measured on flat stone at sensitivity `1.926` unless noted otherwise.

Starting with the head planted beneath the pot (`-78°`, length `0.94`), pushing straight down lifts or launches the pot as follows (medians across `3` trials, with `3`-trial span in parentheses; "holds" means the hammer keeps supporting the pot near its peak height after the stroke ends):

| Input | `0.0625` s | `0.125` s | `0.25` s | `0.375` s | `0.75` s |
| --- | --- | --- | --- | --- | --- |
| `208` counts | Rises `0.51` (`0.07`), holds | Rises `0.16` (`0.04`), holds | Rises `0.10` (`0.01`), holds | Rises `0.06` (`0.02`), holds | `0.01` (`0.01`), barely moves |
| `415` counts | Jumps to `4.01` (`0.09`) | Jumps to `2.39` (`0.16`) | Rises `0.76` (`0.03`), holds | Rises `0.49` (`0.07`), holds | Rises `0.23` (`0.01`), holds |
| `830` counts | Jumps to `4.14` (`0.26`) | Jumps to `3.99` (`0.13`) | Jumps to `3.87` (`0.12`) | Jumps to `3.38` (`0.19`) | Rises `1.50` (`0.04`), settles at `1.27` |

Additional downward strokes from the same pose (`2` trials each):

| Input | Pot vertical response |
| --- | --- |
| `300` counts over `0.15` s | Rises `0.48` (`0.05`), holds |
| `300` counts over `0.3` s | Rises `0.24` (`0.02`), holds |
| `600` counts over `0.1` s | Jumps to `3.97` (`0.07`) |
| `600` counts over `0.3` s | Jumps to `2.72` (`0.12`) |
| `600` counts over `0.5` s | Rises `1.06` (`0.03`), holds |

- High jumps (~`4` blocks) reach peak upward speeds of `13.4` to `14.7` blocks/s.
- In holding cases, settled height sits within `0.01` to `0.02` blocks of peak height, except `830` counts over `0.75` s, which peaks at `1.50` and settles at `1.27`.
- `AcceptanceTest.slowDownwardPushHoistsThePotAndHoldsItUp` checks `10` holding cases within `±0.1` blocks for both peak and settled height. `AcceptanceTest.strongSlowPushHoistsHighAndSettlesLower` checks that `830` counts over `0.75` s settles at `1.27 ± 0.1` with peak below `1.6`. `AcceptanceTest.fastDownwardPushJumpsToTheMeasuredHeight` checks `5` jumping cases within `±0.26` blocks. `600` counts over `0.5` s and the three jump-or-hold borderline cases (`415` counts/`0.125` s, `830` counts/`0.375` s, and `600` counts/`0.3` s) are omitted from assertions.

Additional maneuver targets:

| Maneuver | Target |
| --- | --- |
| From horizontal left extension on flat ground, `900` counts right over `0.12` s | Hammer retracts under the pot and extends nearly horizontal right by `0.45` s (length `>= 2.15`, matching the `2.21` to `2.37` overhead measurement). Pot moves `< 0.5` blocks horizontally and lifts `< 0.3` blocks. |
| Single hook-and-pull onto a `2`-block-high step | Lands atop the step within `3.5` blocks of the lip (`u < 5`) with peak pot speed `< 12` blocks/s. |
| From head planted underfoot, `533` counts down over `0.0625` s (sensitivity `1.5`) | Jumps higher than `3.5` blocks. |

Rowing rightward along flat stone by planting the head ahead (`-35°`, length `1.55`) and pulling left (`2` to `3` trials per cell, trial range in parentheses):

| Input | `0.1` s | `0.2` s | `0.4` s |
| --- | --- | --- | --- |
| `200` counts | `0.11` (`0.11` to `0.11`) | `0.05` (`0.04` to `0.05`) | `0.01` (`0.01` to `0.02`) |
| `300` counts | `3.08` (`2.75` to `3.26`) | | |
| `400` counts | `2.50` (`2.32` to `2.68`), peak `6.1` to `6.8` blocks/s | `3.38` (`3.31` to `3.45`), peak `8.3` to `9.2` blocks/s | `0.85` (`0.84` to `0.86`) |
| `500` counts | `1.82` (`1.79` to `2.01`) | | |
| `600` counts | `0.92` (`0.21` to `1.60`) | `3.78` (`3.78` to `3.79`) | |
| `700` counts | `0.64` (`-0.03` to `0.66`) | | |
| `720` counts | `0.07` (`0.06` to `0.13`) | | |
| `800` counts | `0.01` (`0.01` to `0.01`) | `2.42` (`2.41` to `2.44`) | `3.79` (`3.79` to `3.79`) |

- Long rightward travel vaults the pot up and over a gripping hammer head.
- Increasing counts over `0.1` s breaks traction sooner and carries the pot less far; at `800` counts the head slips clean across to the left while leaving the pot behind. Between `600` and `700` counts, small timing differences cause wide variance.
- `AcceptanceTest.quickRowingStrokeVaultsThePotOverTheHead` checks `400` counts/`0.1` s at `2.5 ± 0.36` blocks. `AcceptanceTest.fasterRowingStrokeCarriesThePotLessFar` checks monotonic distance decrease across `400`, `500`, `600`, `720`, and `800` counts over `0.1` s. `AcceptanceTest.rowingFlickTooFastToGripLeavesThePotBehind` checks that `800` counts/`0.1` s sweeps left while moving the pot `< 1` block. `AcceptanceTest.frameRateDoesNotChangeARowAlongTheFloor` checks that rowing `400`, `600`, `720`, and `800` counts over `0.1` s produces consistent travel across `30` to `240` FPS (within `max(0.1, 8%)` of `60` FPS).
- Other individual `0.1` s distances and the `0.2` s and `0.4` s columns are not asserted in tests.

`AcceptanceTest.swingingUnderThePotOnFlatGroundBarelyMovesIt`, `AcceptanceTest.pullingUpOntoAStepLandsNearItsEdge`, `AcceptanceTest.quickDownwardPushLaunchesHigh`, and `AcceptanceTest.shortestHammerSweepsUnderThePotWithoutTouchingTheFloor` verify the maneuver table and minimum-length floor clearance.

### Airborne target measurements

Measured in flight after launching straight up with `415` counts down over `0.0625` s:

| Property | Target |
| --- | --- |
| Downward acceleration | `22` to `25` blocks/s² |
| Body recoil during midair swings | Body shifts opposite to relative head displacement by `6%` to `8%` |
| Apex with no further input | `4.05` to `4.08` blocks |
| Apex while swinging `600` counts left/right `3` round-trips at `0.15` s each | `4.00` to `4.04` blocks |
| Apex while swinging `600` counts left/right `3` round-trips at `0.075` s each | `3.73` to `3.78` blocks |

`AcceptanceTest.potFallsAtTheMeasuredGravity`, `AcceptanceTest.swingingInTheAirShiftsThePotByTheHammersSmallShare`, and `AcceptanceTest.swingingInTheAirDoesNotPropelThePot` verify gravity and recoil conservation. The midair-swing apex rows are not asserted in tests.

## Implementation freedom and constraints

- Integration schemes, contact solver internals, and exact cursor-gain formulas are unconstrained as long as they satisfy the contract and acceptance suite.
- Simulation is deterministic and consistent across frame rates (`30` to `240` FPS yield matching results for the same input).
- Because the client runs `320` substeps per simulated second on the render thread, keep each substep lightweight (under `0.2` ms on typical terrain).
