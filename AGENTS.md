# AGENTS.md

Pot & Sledge is a Fabric mod for Minecraft `1.21.1` built on official Mojang mappings (`ResourceLocation`, `Level`).

- Write source code, comments, commit messages, `AGENTS.md`, and developer documentation (`docs/`) in English. Start commit messages with a prefix such as `feat:`, `fix:`, `docs:`, `refactor:`, or `test:`.
- Maintain user-facing documentation in both English (`README.md`, `CHANGELOG.md`) and Japanese (`README.ja.md`, `CHANGELOG.ja.md`). When producing or updating Japanese prose, draft translations from the English text via PLaMo (`plamo-3-translate`) when available and edit the output into natural Japanese.
- Never hardcode in-game UI text in Java; add every translation key to both `en_us.json` and `ja_jp.json`.

## Commands

Run Gradle with JDK `25`; compilation, tests, and Minecraft use JDK `21`. On Windows PowerShell, replace `./gradlew` with `.\gradlew.bat`.

```sh
./gradlew check                      # Static analysis, formatting, unit tests, knotTest, runGameTest
./gradlew spotlessApply              # Format Java sources
./gradlew :buildSrc:test             # JavaBraces formatter tests (also runs on jar build)
./gradlew :errorprone-checks:test    # Custom Error Prone BugChecker tests
./gradlew knotTest                   # Audit all 16 Mixins under Fabric Loader Knot
./gradlew runGameTest                # Server-side GameTests (world integration and compatibility)
./gradlew verifyProductionServer     # Run GameTests on the production launcher with the remapped JAR
./gradlew runClientSmoke             # Automated client smoke test (demo world, UI, rendering, integrated server)
./gradlew physicsMetrics             # Write physics-spec.md measurement tables and p50/p95/p99 latency to build/metrics.txt
./gradlew pitestPhysics              # PITest mutation coverage for the physics package (build/reports/pitest)
./gradlew jmhPhysics -PjmhQuick=true # JMH benchmarks for physics and terrain slicing
./gradlew build --no-daemon          # Full build required by jigu gate
./gradlew runClient                  # Launch development client
./gradlew buildStage                 # Export demo course datapack to build/stage
./gradlew climbStage                 # Search for a valid climb route (up to 900s, excluded from check)
./gradlew demoMedia                  # Record the climb and pot decorations locally (requires FFmpeg and a display)
./gradlew updateReadmeMedia          # Refresh the pot decorations PNG used by both READMEs
```

## Change guidelines

- Read `docs/physics-spec.md` before changing physics. If `docs/physics-spec.md` and `AcceptanceTest` disagree, `AcceptanceTest` wins. When changing physics behavior or default parameters, update `docs/physics-spec.md`, `README.md`, and `README.ja.md` in the same change.
- Preserve cross-version network compatibility by adding a new enum constant to `PotStateSyncC2SPayload.Layout` whenever synchronized state grows. Never alter existing layouts or `PotEntity` `SynchedEntityData` fields.
- Keep `PhysicsRules` serializable as plain JSON over plugin messages (`rules_patch` and `rules`) so non-Fabric servers and proxies can distribute world rules.
- Record each user-visible change under `## [Unreleased]` in `CHANGELOG.md` and on the same lines of `CHANGELOG.ja.md`, in the change that makes it.
- A failed `climbStage` run may only mean the search budget expired before finding a route.
- After changing the course or pot decorations, follow [Record the demo course](docs/development.md#record-the-demo-course) to refresh the README images and verify any new route. The gameplay clip in the READMEs is a screen capture; ask the maintainer for a new one instead of generating it.
- `/function stage:build` overwrites hand-placed blocks inside the course bounds; copy in-world edits back into `demo/stage.txt` before rebuilding. `/function stage:check` inspects only the middle column of each `3`-block-deep lane; verify outer lane columns and background rock separately.

## Rules and mechanical checks

| Rule | Mechanical check |
| --- | --- |
| Keep game and mod adapters outside `dev.marulabs.potsledge.physics` | `compileIsolatedPhysics` compiles the main physics sources with only the JDK, Gson and JetBrains annotations. Error Prone `PhysicsBoundary` also checks imports and inferred types in tests. |
| Enum `switch` statements list every constant without `default` | Error Prone `DefaultInEnumSwitch` and `MissingCasesInEnumSwitch`, `javac` |
| Treat compiler warnings as errors; enforce control-flow braces and uniform Java formatting | `-Werror`, Error Prone `MissingBraces`, Spotless `JavaBraces` and Eclipse formatter |
| Annotate nullable types in `main` and `client` with `@Nullable` (`org.jetbrains.annotations`) | NullAway |
| Centralize parameter defaults and bounds in `PhysicsParams.DEFS` with a matching slider in `PhysicsTuningCatalog.SPECS` | `PhysicsParams` static initializer, `PhysicsParamsTest`, `PhysicsTuningCatalogTest` |
| Save all parameters except `PhysicsRules.OWN` in world rules; `MEANING_SINCE` references only shared parameters and versions `1..SCHEMA_VERSION` | `PhysicsRulesTest` |
| Preserve wire IDs and byte layouts across all 4 `PotStateSyncC2SPayload` layouts, `PotCorrection`, `PotDismountC2SPayload`, `PhysicsRulesPatchC2SPayload`, `PhysicsRulesS2CPayload`, and `PotEntity` synced field names and serializer order | `WireCompatibilityTest` (expected byte sequences defined independently of codecs) |
| Keep the `PlatformEdit` wire ID, block position and six signed shorts in order, and validate all six dimensions on receipt | `PlatformBoxTest`, `CourseBlockGameTest` |
| Register each `@Mixin` once on the matching side in `potsledge.mixins.json`, and register the config once in `fabric.mod.json` | `MixinRegistrationTest`, `MixinAuditTest` (`knotTest` live application audit) |
| Preserve physics symmetry, tile-split invariance, box-order invariance, translation, 90° rotation, extreme-parameter finiteness, `Solver` pass caps, and parser/codec fuzz safety | `PhysicsMetamorphicTest`, `SolverTest`, `FuzzInvariantsTest`, `AdversarialPhysicsTest`, `RobustnessTest` |
| Splitting or reordering overlapping materials must preserve both strike and scrape block IDs as the head slides across a seam | `PhysicsMetamorphicTest.strikeAndScrapeFollowTheSameMaterialAcrossSubdividedOverlaps` |
| Preserve sync session and queue safety (server rejects stale generations, client rejects older-generation corrections, no duplicate correction after high-RTT reject, queue capped at 8) and liveness (recover in finite ticks) | `PacketValidationTest`, `SyncProtocolStateMachineTest` |
| `demo/climb.txt` parses cleanly via `StageClimber.loadRoute` and reaches the summit both in `StageClimber.replay` and through `PotDrive` + `PacketValidation` | `StageReplayTest`, `DemoReplayTest` |
| Every `PotDecoration.Material` has a display slot and full level/crafting/NBT coverage | `DemoMedia.displaySlot` (exhaustive `switch` in `compileClientSmokeJava`), `PotDecorationTest` |
| Lever collisions separate base and handle shapes explicitly, and only handle strikes from the lean side flip any of the 24 lever states | `LeverCollision.Shape`, `HammerStrikeTest` (24-state × 6-face × part matrix) |
| Recipe replacement, pot placement/mounting/breaking/NBT, hammer strike gimmicks, thin-wall tunneling rejection, `PotDrive` integration, and legacy layout compatibility pass on a live server | `runGameTest`, `verifyProductionServer` |
| `PotPhysicsState.copy()` copies every field; `fitToPlane` zeroes hammer angular and extension speeds when relocating the head while preserving pot tilt and tilt speed | `PotPhysicsStateTest` |
| `en_us.json` and `ja_jp.json` match keys and `%s` counts, cover every key referenced in `main` and `client`, and every `AcceptanceTest` / `HammerPhysicsTest` method named in `docs/physics-spec.md` exists | `LangTest` |
| `README.md`, `README.ja.md`, `docs/development.md`, `docs/physics-spec.md`, and `AGENTS.md` match `gradle.properties` versions, translated UI names, `Surface.DEFAULTS` / `PotDecoration.MAX_LEVEL` / `PhysicsParams.DEFAULT` values, and resolve all local links and heading anchors | `DocsConsistencyTest` |
| Declare files read by unit tests, including local link targets, in `testFiles` in `build.gradle` | `prepareTestWorkspace` stages only those Gradle inputs in the working directory of `:test` |
| `CHANGELOG.md` and `CHANGELOG.ja.md` match line for line, and each holds a dated section with entries for `version` in `gradle.properties` | `DocsConsistencyTest`, `releaseNotes` (in `check`), `ReleaseNotesTest` |
| The mod JAR carries `demo/stage.txt`; the world list offers the demo last until its save exists, building it once and offering it again after deletion | `DemoWorldTest`, `runClientSmoke` |
| `demo/stage.txt` keeps start, goal, and turn waypoints unobstructed with solid footing under goal and turns, and every view satisfies `view.y() >= 0` (required by `StageDatapack.functions()`) | `StageTest` |
