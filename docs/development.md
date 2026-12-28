# Development guide

## Toolchain requirements

- **JDK 25** to run Gradle `9.8.2` and Fabric Loom `1.19.7`
- **JDK 21** to compile, run tests, and launch Minecraft `1.21.1`

Place both JDKs where Gradle toolchain discovery can detect them (or set `JAVA_HOME_21_X64` and `JAVA_HOME_25_X64`). On Windows PowerShell, replace `./gradlew` with `.\gradlew.bat`.

## Gradle tasks

```sh
./gradlew spotlessApply              # Format Java sources (including single-statement braces)
./gradlew spotlessCheck              # Check formatting without modifying files
./gradlew check                      # Formatting, static analysis, unit tests, knotTest, runGameTest
./gradlew build --no-daemon          # Full build and verification (used by jigu gate)
./gradlew verifyProductionServer --no-daemon # Run GameTests on the production launcher with the remapped JAR
./gradlew runClientSmoke --no-daemon # Launch headless/windowed client smoke test (demo world, prediction, UI, rendering, dismount)
./gradlew physicsMetrics             # Write spec measurement tables and substep latency (p50/p95/p99) to build/metrics.txt
./gradlew pitestPhysics              # Run PITest mutation coverage on dev.marulabs.potsledge.physics
./gradlew jmhPhysics -PjmhQuick=true # Run JMH benchmarks for physics substeps and terrain slicing
./gradlew runClient                  # Launch the development Minecraft client
./gradlew demoMedia                  # Record the full demo, a short loop, and the pot decorations
./gradlew updateReadmeMedia          # Record and replace the pot decorations image in the READMEs
./gradlew releaseNotes              # Write build/release-notes.md from both changelogs for the current version
./gradlew publishCurseforge -PdryRun # Validate CurseForge release metadata without uploading
```

The distributable mod JAR is written to `build/libs/potsledge-1.0.0.jar`.

## Releasing

`CHANGELOG.md` follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and `CHANGELOG.ja.md` is its Japanese translation, line for line. Add entries under `## [Unreleased]` in both files as changes land. To release, set `version` in `gradle.properties`, rename `## [Unreleased]` to the new version and date in both files, add an empty `## [Unreleased]` above it, and update the links at the bottom:

```markdown
## [Unreleased]

## [1.1.0] - 2027-01-15

### Added
...

[Unreleased]: https://github.com/Maru32768/potsledge/compare/v1.1.0...HEAD
[1.1.0]: https://github.com/Maru32768/potsledge/releases/tag/v1.1.0
```

`check` runs `releaseNotes`, which fails unless both files hold a dated section with entries for `version`. The task writes `build/release-notes.md`: the English section, then the Japanese one under a `## 日本語` heading.

Pushing a version tag matching `version` in `gradle.properties` (for example `v1.0.0` when `version=1.0.0`) triggers [`.github/workflows/release.yml`](../.github/workflows/release.yml):

1. `build` checks out the exact tag commit with read-only permissions, verifies that the remote tag matches `version` in `gradle.properties`, runs `build`, `:buildSrc:test`, and `verifyProductionServer`, and uploads `potsledge-<version>.jar` and `build/release-notes.md` as workflow artifacts.
2. `github-release` creates the GitHub Release with `release-notes.md` as its notes. If the release already exists, it only attaches `potsledge-<version>.jar` when missing, and leaves the existing asset and notes as they are.
3. `curseforge` checks out the verified commit, downloads the artifact from `build`, and publishes it to CurseForge with the GitHub Release notes as its changelog (`CURSEFORGE_PROJECT_ID` variable or `curseforge_project_id`, authenticated via the `CURSEFORGE_TOKEN` secret), skipping duplicate uploads if `curseforge` already succeeded for that commit unless `force_curseforge` is enabled via `workflow_dispatch`. If only `curseforge` fails (for example while an initial CurseForge project awaits moderation), use **Re-run failed jobs** or `workflow_dispatch` with the existing `v*` tag.

## Formatting, static analysis, and tests

Java formatting uses Spotless with [config/eclipse-formatter.xml](../config/eclipse-formatter.xml) and a custom brace pass (`JavaBraces`) that adds braces to single-statement `if`, `else`, `for`, `while`, and `do` blocks while keeping `else if` chains intact.

Error Prone runs on both mod and test compilation with `-Werror`. A custom BugChecker (`DefaultInEnumSwitch`) forbids `default` branches in enum switches so adding an enum constant fails compilation wherever a case is missing. `PhysicsBoundary` flags game and mod dependencies in `dev.marulabs.potsledge.physics`. As part of `check`, `compileIsolatedPhysics` also compiles the main physics package with only the JDK, Gson and JetBrains annotations. Keep game-specific code in the adapters. NullAway enforces null safety across `main` and `client` source sets.

`check` and `build` run:

- Formatting and Error Prone / NullAway static checks
- Unit tests with randomized JUnit 5 class and method order, jqwik metamorphic, fuzz, and sync protocol state-machine properties, and golden climb replay against `demo/climb.txt`
- `knotTest`, which boots Fabric Loader Knot to audit that all 16 `@Mixin` classes apply cleanly
- `runGameTest`, which verifies recipe replacement, entity lifecycle and NBT persistence, hammer strike gimmicks, thin-wall tunneling rejection, `PotDrive` integration, and legacy packet layout compatibility on a real server

`verifyProductionServer` runs the GameTest suite against the remapped production JAR on the production server launcher. `runClientSmoke` plays, reopens, and deletes the demo world from the world list, then creates a temporary flat world and verifies client prediction, the settings and block friction screens, pot decoration rendering, and hold-to-dismount.

## Record the demo course

Run `./gradlew demoMedia` with a graphical display and FFmpeg (with `libx264` and `libwebp_anim`) on `PATH`. On Windows with mise, use `mise exec ffmpeg@8.1.2 -- .\gradlew.bat demoMedia`. Leave the 1280×720 client window at its original size. The client creates a fresh Superflat world and closes after recording. It captures the world before drawing menus and the HUD.

The task rebuilds `build/run/demoMedia/` on every run. Copy any recordings you want to keep elsewhere before running it again.

| File | Contents |
| --- | --- |
| `climb.mp4` | The full climb, rendered at 40 fps without audio |
| `climb.webp` | An eight-second loop starting three seconds before the first turn, or the final eight seconds on a course without turns |
| `decorations.png` | All 23 pots, including the undecorated pot, shot from the same angle |

Run `./gradlew updateReadmeMedia` to record and replace `docs/media/decorations.png` for both READMEs. Only the WebP and PNG in `docs/media/` belong in Git. Neither recording task runs during `check` or `build`.

The gameplay clip in the READMEs, `docs/media/climb.webp`, is a screen capture of a player and not one of these recordings. To replace it, capture about 20 seconds of play and convert it:

```sh
ffmpeg -i capture.mp4 -an -vf "fps=20,scale=800:-2:flags=lanczos" -c:v libwebp_anim -q:v 45 -compression_level 5 -loop 0 -map_metadata -1 docs/media/climb.webp
```

After editing [the course](../demo/stage.txt), run the same command. It checks `demo/climb.txt`, `build/climb.txt`, then `build/demo-replay/climb.txt` against the new terrain. It skips malformed routes, including invalid UTF-8. A route may use up to `4` MiB and `72,000` ticks (one hour at `20` ticks per second). Turn targets must be multiples of `90°`. Each quarter-turn takes one tick, so a half-turn takes two and checks the terrain on the intermediate heading. A waypoint that repeats the current heading waits one tick. Each stroke must take at least one tick. An idle-only stroke must have zero mouse counts. If none reaches every turn and the summit at rest, it runs the [course search](#demo-course-demostagetxt) with its usual trial and time limits. Before placing any blocks, the recorder checks that the player's eight-chunk view covers all course blocks, the display platform and every replay position, including stretches over flat ground. It waits for the client to receive those chunks. If the search or recording fails, the README images stay unchanged.

The recording uses the solver's poses on the static course, rendered by Minecraft with a follow camera. It does not simulate live changes to interactive blocks. The verified input sequence is in `build/demo-replay/climb.txt`. If the old route no longer works, copy this file to `demo/climb.txt` and run `./gradlew :test --tests '*StageReplayTest'` to check the new route through the client driver and server validation before committing it with the course.

## Architecture overview

Client physics steps every render frame at a fixed `320` Hz (`16` substeps per `50` ms game tick), decoupled from Minecraft's `20` Hz tick loop. The solver models the body (pot plus torso) and the hammer (a point mass biased toward the head along the shaft) as two coupled point masses, resolving force-limited swing and extension motors jointly with terrain contacts in an iterative impulse loop.

By default, the cursor stays pinned in world space (`cursorPin` and `cursorPinMoving` control how much body motion the cursor ignores when the mouse is idle or moving). Fast flicks cover more distance per mouse count than slow strokes, and when the cursor sits near the hammer head it drifts gently back toward the head. The side-view camera tracks the shoulder through a critically damped second-order spring (default natural frequency `8.5`/s via **Camera Follow**, where `30` locks to the shoulder), keeping the crosshair steady during jumps and falls. Standing past a block edge leans the pot and rider over the drop (tuned via **Pot Base Flatness** and **Pot Righting**).

The client sends state synchronization packets at `20` Hz (every `16` substeps), and the server validates the rider, displacement bounds, hammer reach, and terrain collision. Full equations, invariants, and target measurements are specified in [docs/physics-spec.md](physics-spec.md).

## Demo course (`demo/stage.txt`)

`demo/stage.txt` defines a vanilla-block climbing course built on a Superflat world. The route climbs the south face of a rock peak across grass, quarry ledges, ice, and an amethyst-and-copper geode, then leaves the cliff face and rotates the movement plane three times (south, east, and north) across suspended platforms before returning to the summit beacon. Glass floors catch falls between the pads on the southward and eastward legs, and trapdoors on the walls give the hammer a hold to climb back up. A fall on the last leg, or off the outer side of a pad where no glass stands, drops to the ground. Plane-rotation pads are `3x3` chiseled copper platforms. Each character in `demo/stage.txt` represents one block in a side-view cross-section, and the file header documents the syntax. Only vanilla blocks are used.

The mod JAR carries this file. `DemoWorld` adds a row for the course to the bottom of the world list, creates a `potsledge-demo` save when a player opens the row, and builds the course before the world's first tick. A marker file named `potsledge-demo` inside the save identifies it, and the row is hidden while such a save exists. The mod never creates the demo in an existing folder. An edited course therefore reaches only demo worlds created afterwards. The datapack below is for editing the course.

```sh
./gradlew buildStage --args="demo/stage.txt <world-folder>/datapacks/stage"
./gradlew climbStage
```

- `buildStage` validates every block state through Minecraft's own block parser and writes a datapack (`build/stage` when no output path is given). Create a Superflat world with cheats enabled, run `/reload`, and then run `/function stage:build` to build the course and spawn a **Pot** facing east at the start. Right-click the pot to begin climbing, and press `Z` or `C` on the copper pads to snap the movement plane by `90°`. Re-running `stage:build` clears any hand-placed blocks, pots, and dropped items inside the course bounds. `/function stage:check` compares the middle column of each `3`-block-deep lane (the only column the pot touches, including expected air cells) against `demo/stage.txt` and prints mismatches in chat. It does not inspect the outer lane columns or background rock.
- `climbStage` searches for a sequence of mouse strokes and pauses that climbs from `start` to `goal` using the exact game physics and world coordinates. Strokes send `200` to `800` mouse counts over `0.1` to `0.2` seconds interleaved with idle holds. Each time the pot comes to rest on a `turn` target, the search rotates the movement plane to that waypoint's yaw and starts the next leg. It logs trial counts per stretch, writes a verified solution to `build/climb.txt`, and replays it end-to-end. The search aborts if any leg hits its trial budget or total elapsed time reaches `900` seconds, so a failure can mean the search budget ran out on slower hardware. Optional positional arguments are `<stage-path> <seed> <max-trials-per-leg> <starting-turn-index>` (`1` starts at rest after completing the first `turn`, while `0` or omitted starts from the bottom).
