# Performance-test build

This opt-in build adds an automated client/server benchmark. It is intentionally not enabled in
the normal mod JAR.

## Build

```powershell
.\gradlew.bat performanceTestJar
```

Install `build/libs/create_echo_radars-<version>-performance-test.jar` on both the client and server in
place of the normal Create Echo Radars JAR. Keep the same Create: Radars and Create dependencies as
the normal mod.

## Run

Join as an operator and run:

```text
/echo_radars_perf start
```

The command moves the player to the bundled void dimension and runs:

1. a no-display baseline;
2. synthetic monitor rendering for every sonar mode at 16, 64, 144, and 256 displays;
3. real `SonarVoxelDda` ray traversal, doubling the rays from 256 until average traversal time is
   at least 50 ms per server tick, p95 is at least 75 ms, or client frame telemetry detects visible
   slowdown (with a safety limit of 262,144 rays).

Display snapshots are generated directly and contain no sonar block and no world tracing. This
keeps the display benchmark separate from the ray benchmark.

### Ray-only tests

`/echo_radars_perf rays` skips displays and runs the raw voxel DDA benchmark. This measures
traversal arithmetic only, with no block reads or Sable physics; it does not measure the benefit
of skipping known-water sections.

`/echo_radars_perf water` skips displays and compares the classic and optimized traversal on
identical immutable Minecraft block snapshots: a water volume surrounded by stone. CSV phases
are `water_reference` and `water_optimized`. Hit checksums must match. After the reference reaches
the lag threshold, only the optimized path continues at higher ray counts. Neither path runs
Sable physics or edits the world to create the water volume. This is a controlled snapshot
benchmark, not a measurement of total in-game sonar cost or densely mixed terrain.

Both commands use the same temporary dimension, chat/console/CSV reporting and player restoration.

### Correctness and standalone timing

```powershell
.\gradlew.bat test traceTest -PtraceBenchmark=true
```

The tests compare exact voxel hits, water/air/unknown boundaries, palette snapshot immutability,
and sparse Sable snapshots with translated, rotated and scaled poses. The optional timing output
is diagnostic; timing is not used as a pass/fail assertion. `build` runs correctness tests too.

Progress and results are written to player chat, the server console, and a CSV file under:

```text
<world>/create_echo_radars-performance/performance-YYYYMMDD-HHMMSS.csv
```

Use `/echo_radars_perf status` for the current stage or `/echo_radars_perf stop` to stop early. On
completion or manual stop, the test blocks are restored and the player is returned to the original
dimension, position, and game mode.

## Automated world tests

Use Java 21 and the Gradle wrapper. The normal mod JAR excludes the GameTest source set, structures and performance-test marker. GameTestServer runs in `build/gameTestServer` and exits on completion. It does not open the normal development world in `run`.

```powershell
.\gradlew.bat build runGameTestServer
.\gradlew.bat runGameTestServer -PsonarSableGameTest=true
.\gradlew.bat runGameTestServer -PsonarSoakSeconds=900 -PsonarSoakLabel=local
.\gradlew.bat runGameTestServer -PsonarKineticSoakSeconds=900
```

Look for the final **All … required tests passed** line in the GameTestServer log. Some NeoForge loader errors can terminate before any test runs and still return success to Gradle.

The Sable scenario creates two overlapping ships and checks rotation, position and exclusion of the emitting ship. Enable it only with Sable installed. A compatible Copycats+ JAR in the test server's mods directory enables the extra multi-material and interaction cases. Create's own Copycat tests run without the addon. Test both configurations. Running `clean` removes the disposable world and its local mods.

Run the two real-time soak scenarios in separate server sessions. The kinetic scenario drives a real Create motor through forward rotation, reverse, pause and restart. It changes water independently at the two side-scan transducers and verifies sweep angles, ping recovery and monitor data. The ordinary soak also checks repeated reads of the same encoded frames. Both produce CSV reports in `echo-soak` under the game directory. Check for a final `PASS` row and the GameTestServer summary.

The short tests cover real sonar pings, target loss, re-immersion, shaft power, saved settings, Data Links, a Network Filterer, sonar glass and the summator. To exercise Lua, add a compatible CC:Tweaked JAR to `build/gameTestServer/mods`. A test computer boots in the disposable world and reads a 2 m sounding. Use NeoForge 21.1.265 or newer for CC:Tweaked 1.123.1, for example `-Pneo_version=21.1.265`. Quote the whole argument in PowerShell.

The optional soak takes 5 to 86,400 real seconds and targets 20 TPS. Three forward sonars and three sounders repeatedly scan a 4 m water column, lose water, see a 2 m target and are replaced. Each completed frame is checked against the expected distance. CSV files under `build/gameTestServer/echo-soak` include elapsed time, tick cost, heap samples, verified scans, checks and replacements. Tick times include all work on the test server, including world updates, assertions and saving. The pacing delay is excluded. Keep these results separate from the standalone ray benchmark and client frame times.
