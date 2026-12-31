# CC:Tweaked support

Place a computer or wired modem against any face of a sonar. Leave its emitter clear. All four sonar models expose the read-only `echo_sonar` peripheral. A Data Link is optional for local readings. The computer uses completed sonar scans and cannot start scans, modify settings, or read entity identities or world coordinates.

Try [the example program](examples/sonar.lua) or run this in the Lua shell.

```lua
local sonar = assert(peripheral.find("echo_sonar"))
print(textutils.serialize(sonar.getStatus()))
print(textutils.serialize(sonar.getLastPing(4)))
```

| Method | Result |
|---|---|
| `getStatus()` | A table with `type`, `state` and `linked`. The state is `waiting`, `dry`, `no_rotation` or `ready`. |
| `getSettings()` | A table with `range`, `configuredRange`, `horizontalSector`, `verticalSector`, `tilt`, `autoHeight` and `mirrored`. |
| `getDepth()` | Vertical depth in metres from the echo sounder's last complete ping. If unavailable, returns `nil` and `waiting`, `dry`, `no_echo` or `not_echo_sounder`. |
| `getLastPing([limit])` | A table with `epoch`, `completedTick`, `ageTicks`, `range`, `total` and `samples`. If unavailable, returns `nil` and the current state. |

The sample limit defaults to 16. An integer from 0 to 64 is accepted. Use 0 for metadata only. Each sample contains a slant `distance` in metres, relative `bearing` and `elevation` in degrees, and `intensity` between 0 and 1. Samples span the beam-sorted frame. The mechanical sonar reports the latest completed sweep segment. A successful ping can have zero echoes. Polling once every half second is sufficient for most displays.

CC:Tweaked 1.116.0 runs on the project's default NeoForge 21.1.235. CC:Tweaked 1.123.1 requires NeoForge 21.1.265 or newer in the 21.1 series.
