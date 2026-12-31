
# Create: Echo Radars
<p align="center">
  <img src="docs/images/inventory_banner_borderless.gif" alt="Echo Radars animated sonar banner" width="960">
</p>

**Explore what lies beneath the surface.** Create: Echo Radars brings underwater sonar to Minecraft 1.21.1, connecting acoustic scans to Create: Radars networks, monitors, and sonar glass.

<p align="center">
  <img src="docs/images/front_sonar_render.png" alt="Forward-looking Sonar" width="400">
  <img src="docs/images/mechanical_scanning_sonar_render.png" alt="Mechanical Imaging Sonar" width="400">
</p>

## About Create: Echo Radars

The mod brings together three parts:

- **Underwater scanning.** The Forward-looking Sonar looks ahead, the Echo Sounder looks below, and the Side-scan Sonar records echoes on both sides. The Mechanical Imaging Sonar rotates to scan its surroundings and runs on Create rotational power supplied to the shaft on its base. The other sonars need no rotational power.
- **Create: Radars integration.** Connect a submerged sonar to a Network Filterer and monitor with Data Links. Configure range, field of view, and tilt; watch echoes, detected targets, and acoustic shadows appear on the display. Wider fields of view can reduce the available range.
- **Sonar glass.** Copper and Iron Sonar Glass form connected display windows. Feed a window one signal directly, or use a Sonar Signal Summator to combine up to four signals. Place the summator within 16 blocks of the selected window.

Client settings control the monitor palette, gain, speckle, and sonar glass display. Server settings control scanning and performance limits.

Sonar glass frames use Create's built-in connected textures; Fusion is not required.

## Monitor and sonar controls

Leave water directly in front of the emitter. The echo sounder normally points down. Either transducer can operate a side-scan sonar. Filling the housing with water does not clear a solid obstacle in front of it.

| Action | Control |
|---|---|
| Adjust a slider | Click its end arrows, scroll over it or use the arrow keys. Hold Shift for steps of 10. Home and End select the limits. |
| Inspect the beam | Drag the 3D preview with the left mouse button. Right-click it to reset the view. |
| Undo changes before closing | Click **Revert**. Closing the menu applies changes. |
| Read the plot | Move the cursor over the display. The footer shows distance and bearing, depth, or distance and row age. |
| Select a contact | Click its marker on the monitor or in the full-screen view. |
| Choose a sonar | Scroll or use the left and right arrows in the monitor screen. The header shows the selected input and total number of running sonars. |
| Change palette | Press **P** to cycle through Hot, Green, Blue, Amber and Monochrome. Shift+P cycles backwards. |

Source selection belongs to the local viewer and lasts while the monitor controller is loaded. Each source keeps its own history. If the selected sonar drops out, the monitor switches to an available input and returns to the preferred sonar when it recovers. The cursor on a sector or circular plot measures the indicated position even when no object is present. The echo sounder instead samples the depth map.

## Sonar glass and Copycats+

Apply Copper or Iron Sonar Glass to a Create Copycat Panel or Step, or to a Copycats+ shape. A window made entirely of Copycats can receive a signal. A multi-material block shows the projection through its glass parts. Shafts, cogwheels, sliding doors and folding doors carry the projection as they move.

Connect up to 4,096 face-adjacent blocks. Select a Network Filterer with a Data Link, then attach it to a free face of the window. To combine several controllers, select the glass with a Sonar Signal Summator, place it within 16 blocks and use the paired Data Links on its four sockets. Keep the connection point within chunk tracking distance when viewing an unusually long window.

Use the **Monitor** tab in the mod settings to change the glass independently of the monitor palette. Choose red, aqua, amber, green or white and set brightness from 10% to 100%. The one-block grid highlights every fourth line. Range rings use the distance from the emitter to the visible surface, with a line every two blocks and a major line every ten. Wavy lines, triangles and isometric cubes are also available. The default is red wavy lines.

The projection shows visible surfaces in the scan volume. Read measured echoes and contacts on the monitor. The side-scan projection follows each submerged transducer and its tilt. By default the projection activates within 10 blocks of the window and omits surfaces within 8 blocks of the camera.

## Dependencies

- Minecraft **1.21.1** with [NeoForge](https://neoforged.net/)
- [Create](https://www.curseforge.com/minecraft/mc-mods/create) 6.0.10 or newer, below 6.1.0
- [Create: Radars](https://www.curseforge.com/minecraft/mc-mods/create-radars) 5.0.1 or newer, below 6.0.0
- [Create Big Cannons](https://modrinth.com/mod/create-big-cannons) and its dependencies as required by Create: Radars
- [YetAnotherConfigLib (YACL)](https://www.curseforge.com/minecraft/mc-mods/yacl) 3.8.2 or newer on the client, for the configuration screen

## Mod support

- **Create Display Link** sends status and effective range from all four sonars. The echo sounder also reports depth in metres. Right-click a display with the link, then place it on a free side of the sonar. Choose the reading in the link settings. A wide display shows tenths of a metre. A two-character Nixie shows rounded metres, `--` when no reading is available, or `++` if the number will not fit. Compact status codes are `OK` (active), `DR` (dry), `0R` (no rotation) and `..` (waiting for a sounding). Readings refresh every ten ticks without starting another ping.
- [CC:Tweaked](https://modrinth.com/mod/cc-tweaked) exposes the read-only `echo_sonar` peripheral. See the [API and example program](docs/COMPUTERCRAFT.md).
- [Jade](https://modrinth.com/mod/jade) shows emitter status, range, antenna slots and glass inputs. Hold the details key to expand the readout. Create goggles show the sonar readout without a second copy from Jade.
- [Sable](https://www.curseforge.com/minecraft/mc-mods/sable) 1.2.1+ — scan moving contraptions and keep links connected when they move.
- [CBC Military Supplement](https://www.curseforge.com/minecraft/mc-mods/cbcms) 2.1.4–2.1.x and 3.0.x support guided torpedoes. Echo Radars also accepts the legacy output format used by the torpedo mold recipes in older releases.
- **Create: Torpedo Troubles** supports the small HE torpedo.
- **Create Warnautics** supports the sea bomb and, where available, the large sea bomb and hardpoint.
- [Veil](https://www.curseforge.com/minecraft/mc-mods/veil-lib) 4.0.0+ — use the alternative sonar glass renderer. A compatible renderer is available without Veil.
- [Copycats+](https://www.curseforge.com/minecraft/mc-mods/copycats) supports glass in the individual material slots of its building blocks. The client model checks cover 44 shapes on versions 3.0.4, 3.0.9 and 3.0.11, plus the two built-in Create shapes.

## Guided torpedoes

Use the Create: Radars **Guided Fuze** on a Network Filterer, then select a target on its network. Keep the controller loaded. A lost signal leaves the projectile on its native course and never forces a remote chunk to load. Enable the projectile filter to see torpedoes on sonar.

- **CBC Military Supplement**. Combine the bound fuze with a fresh torpedo on the crafting grid. Existing fuzes stay in place. Six torpedo blocks missing from the CBCMS block entity registration are registered when needed. Eight missing or outdated loot tables now use 1.21.1 components to preserve the bound fuze. The 3.x releases tested require Create Big Cannons 5.11.7, Shaolib 0.1.1 and Shaolib Munitions 0.1.0.
- **Torpedo Troubles**. Craft a Small HE Torpedo with the bound fuze, then use a Small Munitions Holder with its connector. Only the small torpedo with a bound Guided Fuze gets the override. Bombs and rockets keep their normal behaviour.
- **Warnautics**. Point the outlet of a vanilla hopper into the sea bomb block or its hardpoint, then supply bound Guided Fuzes. One fuze is consumed per successfully spawned sea bomb. A hopper facing away, an empty hopper or an unbound fuze leaves the original impact fuze in place. Steering runs during the swimming phase.

The existing server settings under `compat.cbcMilitarySupplement.torpedoGuidance` apply to all supported torpedoes. A data pack can add more CBC-compatible entity IDs to `data/create_echo_radars/tags/entity_type/guided_torpedoes.json` with `replace` set to `false`. A tagged projectile must accept a Guided Fuze and run its CBC tick callback. Projectiles that implement their own movement may need a dedicated adapter.

## Credits

- **Drakon7009** — mod author.
- **chakchak777** and **ken_flish** — textures.
