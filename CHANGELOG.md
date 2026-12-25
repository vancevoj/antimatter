# Antimatter changelog

## 0.4.1

- New description in the mods list that says what Antimatter does, with links to the website and the issue page.
- The messages shown next to Iris and Oculus now point to Antimatter Shaders.

## Antimatter Shaders 0.3.1

- Removed the two built-in packs, Antimatter Lite and the Antimatter Vibrance Pack, and the engine that only they used. The jar is 16 percent smaller. If one of them was selected, the game starts with shaders off until you choose a pack.
- New logo and description in the mods list.

## Antimatter Benchmark 0.4.1

- Contains Antimatter 0.4.1 and Antimatter Shaders 0.3.1. The benchmark itself is unchanged.

## 0.4.0 | Minecraft 1.21.1 on NeoForge

Includes all performance work from the 0.3.2 line. Install it together with
Antimatter Shaders 0.3.0 if you use shader packs.

### Stability

- Fix a graphics driver crash on NVIDIA when switching shader packs in a
  world. The shadow pass now waits until the new terrain buffers are ready.
- Fix a crash, or a game that never closed, after quitting while a world
  loads.
- Fix a permanent freeze in very narrow or very short windows.
- Fix OpenGL errors on the early loading menu after the window changed size,
  and in menus when the window is only a few pixels wide.
- **Defaults for This Device** now applies a Graphics change in a world at
  once, the same way the Graphics button does.
- Save the boot timeline and the load report once per start instead of up to
  three times.

### Modpack compatibility

Tested in the most downloaded NeoForge 1.21.1 modpacks on Modrinth, with
their other renderers and performance mods removed. Every pack that starts
without Antimatter now reaches the world with it, with and without shaders.

- Fix a startup crash next to Accelerated Rendering.
- Keep the fast multi-draw terrain shaders when Polytone is installed.
- Keep the upgraded structure cache on in modpacks where another mod patches
  the data fixer.
- Mods that patch only constructors no longer switch off unrelated Antimatter
  features.

### Automatic settings for more graphics adapters

- Ryzen 7000 and 9000 desktop graphics, older Ryzen APUs and Radeon R-series
  APUs are now treated as low-end integrated graphics instead of mid-range or
  discrete cards.
- Add an entry class for discrete cards such as the GT 1030, the MX series,
  the RX 550 and 560 and cards with about 2 GB of memory. They start with
  Fast graphics, render distance 10 and the integrated graphics settings for
  shadows and distant terrain.
- Add a high integrated class for Strix Halo graphics, which now receive the
  discrete graphics defaults.
- AMD cards on Windows report their full video memory, so 8 GB Radeon cards
  can reach the high class.
- Integrated AMD graphics on Linux no longer limit the terrain memory budget
  to the small reserved video memory.
- Machines with less than 12 GB of RAM or 5 to 6 CPU threads start with lower
  render and simulation distances. Simulation distance never starts above
  render distance.
- Virtual graphics adapters (virgl) and the nouveau driver keep the game's own
  settings.

## Antimatter Shaders 0.3.0 | Add-on for Antimatter 0.4.0

- Requires Antimatter 0.4.0. Includes every change from Shaders 0.2.1.
- Keep the Distant Horizons link on Distant Horizons releases whose API has
  no renderer queries, such as the 2.4.3 build used in popular modpacks.
  Distant terrain is shaded by the pack again, so there is no visible seam at
  the edge of the detailed terrain.
- Together with Antimatter 0.4.0, switching shader packs in a world no longer
  crashes the graphics driver on NVIDIA.

## Antimatter Benchmark 0.4.0 | Optional testing edition

- Includes Antimatter 0.4.0 and Antimatter Shaders 0.3.0.

## Antimatter Benchmark 0.3.2 | Optional testing edition

- See both cape sizes, detailed 32 x 32 and classic 16 x 16, with the same
  renderer as the regular edition.
- After a complete flight, optionally submit the report to vancevoj.com. When
  the service returns a free cape claim, choose **Redeem free cape** and
  confirm in Minecraft to open the designer.
- The single connected jar includes Antimatter Shaders 0.2.1. Benchmark
  downloads and verifies Sildur's Vibrant Shaders v2.03 Medium on demand. Core
  phases use the regular terrain renderer.

### Update 2026-12-23

- Includes the updated Antimatter 0.3.2 with Render Scale and Shadow Quality.
- Run every flight with VSync off and the framerate unlimited. Your own values
  are restored when the flight ends, is cancelled or fails.
- Fly one unmeasured warmup pass before the shader passes, so shader
  compilation stays out of the results. With more than one shader pass, repeat
  the default shader settings at the end as a control lap.
- Measure Render Scale on your device and store the result, so Auto uses the
  best scale for this machine.

## Antimatter Benchmark 0.3.1 | Optional testing edition

- Run an opt-in flight in a temporary world or record a gameplay session.
  Save a local JSON report. See the
  [tester guide](docs/ANTIMATTER-BENCHMARK.md).
- Measure core and Sildur's Medium rendering in one flight. The build includes
  Antimatter Shaders. Reports list loaded mod IDs and keep shader
  measurements separate.
- Run the full benchmark with one jar. Run benchmark downloads Sildur's
  Vibrant Shaders v2.03 Medium from Modrinth when it is missing, verifies
  it and keeps it for later runs. If that fails, retry or run the core
  laps only.
- Give each core setting two seconds to settle before measuring. Check
  inconsistent automatic results with one extra lap and keep every
  measurement.
- Offer one-click private submission after a completed flight. The result
  screen says what a report contains and where it goes, and the Submit
  button shows progress and receipt. Reports stay local unless you click
  Submit report.
- Queue a flight during startup. Reopen Benchmark under Options and Quit Game.
- Switching windows pauses the flight. Choose Continue to resume.
  Confirm cancellation with F8 or Esc. Start with music off when
  there is no saved music volume.
- Redeem a free Antimatter cape after submitting a report. The claim stays in
  memory, works once and verifies your Minecraft account separately. Reports
  are never linked to accounts.
- Include Antimatter Capes and the hardware-aware terrain changes from the
  regular release.
- Run the unshaded laps with the normal terrain renderer. Shader laps restore
  the bundled shader add-on, which is also restored on exit.
- Questions or issues: @vancevoj on Discord.

## Antimatter Shaders 0.2.1 | Add-on for Antimatter 0.3.2 | 2026-12-23

- Render shader packs at the core's Render Scale and upscale with its Upscale
  Sharpening. The viewport stays correct after buffer rebinds and resizes.
- Apply the core's Shadow Quality to shader packs. Spread shadow map redraws at
  low frame rates and redraw only the tiles with moving entities.
- Read compact terrain vertices from the core, with only the attributes each
  pack program declares.
- Fix a crash at world join when the graphics driver fails during a pack build.
  The next start names the pack and starts with shaders off.
- Fix white or black regions after resizing and a driver crash during pack
  setup that some Windows drivers showed.
- Render down to 40% when the core's Render Scale Auto lowers the scale for a
  slow shader pack on integrated graphics.
- With the updated Antimatter 0.3.2 and Sildur's Vibrant Shaders Medium on a
  Meteor Lake laptop: about 105% higher average frame rate and about 150%
  higher 1% low than the first 0.3.2 build with Shaders 0.2.0.

## 0.3.2 | Minecraft 1.21.1 on NeoForge | 2026-12-22

### Update 2026-12-23

- **Render Scale** in **Video Settings > Graphics** renders the world at a
  lower resolution and scales it up. The hand, HUD and menus stay sharp. Auto
  uses 75% on integrated graphics, 50% there with a shader pack, and full
  resolution on discrete graphics.
- **Render Scale** Auto now lowers the scale for plain rendering only while
  the graphics device limits the frame rate and returns to full resolution
  when frames are cheap, and the scaled path no longer queries the driver
  every frame.
- **Render Scale** Auto for shader packs on integrated graphics starts at 50%
  and drops to 40% only while the graphics device keeps a pack below a smooth
  frame rate, then returns to 50%.
- **Upscale Sharpening** restores edge detail below 100% render scale.
- **Shadow Quality** lowers shader pack shadow resolution and distance on
  integrated graphics. Discrete graphics keep the pack's own settings.
- Faster shader pack terrain and shadows: compact vertices, fixed memory pages
  and a reused shadow section list. Install Antimatter Shaders 0.2.1.
- On first start, set render distance, simulation distance, graphics, clouds,
  particles, entity distance, mipmaps and biome blend for your device, with an
  unlimited framerate and VSync off. View bobbing, field of view, menu blur,
  overlays and fullscreen resolution keep their values.
- **Defaults for This Device** at the bottom of Video Settings resets every
  performance setting for this device.
- **Distant Terrain** Auto uses Simplified on integrated graphics, which
  leaves out small plants and unlit cave surfaces beyond two thirds of the
  render distance, and Full on discrete graphics. Full and Simplified are
  always available in Video Settings.
- The render thread spends less time waiting on the graphics driver.
- About a quarter fewer section rebuilds while new terrain loads.
- With Sildur's Vibrant Shaders Medium on a Meteor Lake laptop: about 105%
  higher average frame rate and about 150% higher 1% low than the first 0.3.2
  build with Shaders 0.2.0. Without shaders about 12% higher average frame
  rate.
- Frame Generation moved to **Advanced** and is marked experimental. Video
  Settings > Graphics has a cleaner layout.
- Every setting above can be changed in Video Settings.

### First build

- View detailed 32 x 32 Antimatter capes alongside classic 16 x 16 designs.
- Open **Options > Skin Customization > Antimatter Capes** to manage capes.
  Viewing starts off. Turning it off clears loaded Antimatter capes and stops
  new lookups.
- Adjust terrain reuse to the graphics adapter, memory budget and display
  resolution. Manual settings are preserved.

## 0.3.1 | Minecraft 1.21.1 on NeoForge | 2026-12-21

### Update 2026-12-22

- Add Antimatter Capes: a full-width button in Skin Customization, including
  the instant menu. Cape viewing is optional and off by default. The online
  designer at vancevoj.com opens only after your Minecraft profile is verified.
- Reuse distant groups of cows, sheep and pigs with water during tiny camera
  movements. Skip the extra capture automatically when frame times or
  movement leave too little room to benefit.
- Scale the distant terrain reuse limit to the current view depth and
  resolution. Keep the near-view limit and the five millisecond expiry during
  movement.
- Wait until water is ready before reusing the combined terrain image, which
  avoids a redundant copy when an entity needs drawing.
- Reuse distant terrain at rest within the same game tick. Refresh on changes
  to the camera, fog, terrain or visibility.
- Use the travel renderer during smooth glides when small movements leave
  enough time to reuse distant scenery.
- Fit extra terrain, water and animal buffers to the active graphics adapter
  and the current resolution. Manual settings are kept when switching devices.

### First release

- Select four Antimatter performance defaults on startup using the active
  graphics adapter, graphics capabilities, CPU threads, RAM and heap limit.
  Manual choices persist across launches and hardware changes.
- Use Video Settings > Advanced > Restore Recommended Settings to clear
  these overrides. Restart to apply. Minecraft settings and other
  Antimatter preferences are preserved.
- Scale the in-world background pool with processor count. Restore the
  previous limit on logout. On compatible hybrid Linux CPUs, keep
  workers and compiler threads on suitable cores.
- Give G1 more headroom when RAM allows, within the existing heap
  limit. This can increase committed memory. Keep explicit JVM ratios.
- On supported integrated graphics, use brief full-resolution terrain
  reuse across more frame intervals. Combine fast transfers and send
  checked solid terrain directly when CPU capacity permits.
- The full desktop flight gained 0.8% in average FPS and 17.6% in
  1% lows over 0.3.0. The two laptop flights averaged gains of
  32.6% and 58.0% against the saved 0.3.0 flight. These short tests
  describe two machines. Results on other hardware can differ.

## 0.3.0 | Development build, not published separately

In the selected vanilla desktop flight, average FPS improved 58.36%
and 1% lows improved 67.69% over the packaged v0.2.0 reference.
No frame exceeded 16.7 ms. The first run of the same build improved
57.38% and 64.29%. These are results for one desktop on a fixed
route. The release uses the same compiled code as those two runs.

- Store water and other compatible translucent terrain in 20
  bytes per vertex instead of 24. Keep the full texture coordinates
  and original draw order. Use the wider format for variable tint
  opacity.

- On Linux with multiple L3 cache groups and enough CPU cores,
  leave two physical cores free of the main background pool during
  play. Keep existing thread limits and fall back to normal priority
  handling on other CPU layouts.

- During fast travel, leave hidden solid sections out of submitted
  command batches. Keep their meshes and original commands ready
  for the next view.

- Skip the sun or moon draw when its entire quad is outside the
  camera view. Keep the sky, lighting and any visible part of either
  disc. Recheck the default shader after resource reloads.

- Append small draws into unused space in the persistent vertex
  buffer across frames. Check GPU completion before recycling the
  space. Each frame still draws and presents independently.

- Use idle terrain builders after the camera settles to prepare for a
  sudden turn. Stop on movement, queued work or the terrain memory
  limit. This trades some extra mesh storage for fewer missing chunks.

- Stop keeping every block animation active when leaf textures
  measure atlas space. Follow animated textures through both terrain
  compilers and upload deferred frames before they become visible.

- Keep an untouched, empty outline target ready for the next frame
  instead of clearing it again. Any bind invalidates the saved state.

- Skip blending an empty entity outline over the screen after a
  transparent clear. Keep the original blend on any new use of the
  outline target or when a custom renderer might have drawn to it.

- Write the complete pixel when copying the final image to an
  opaque game window. Preserve the alpha mask on transparent windows.

- Avoid binding the two foliage programs on frames that already
  restored their pixels. Keep the usual render events and cleanup.

- Check original world callbacks before reusing translucent terrain.
  A new registration or a renderer that could bypass tracked draws
  returns to ordinary translucent drawing.

- Avoid an unused window depth clear when only the standard
  full-screen copy touches the window. The two flights improved
  average FPS by 1.32% and 2.29% over the previous candidate.

- Defer a distant terrain depth copy until it is read. Drop it if a
  full depth clear comes first. Keep it for rain and other late draws.

- Reuse distant water and solid terrain together on uninterrupted
  views. Restore opaque depth before drawing a new entity. Both
  standard desktop flights gained over 5% average FPS over the
  previous candidate. Long frames remain variable.

- Store terrain positions relative to a nearby whole block and send
  the camera fraction once per stock program. Moving the camera within
  that block usually needs no new section offset table.

- Use elapsed time and cumulative camera movement to decide when to
  redraw distant terrain at high frame rates. The five millisecond
  lifetime and subpixel limit stay in place.

- Copy cached terrain color and depth directly between matching
  textures on OpenGL 4.3 or newer. Keep the framebuffer copy on
  other devices and formats. The first desktop flight gained
  3.38% average FPS and 9.01% on 1% lows over v0.2.0.

## 0.2.0 | Development build, not published separately

In the desktop flight without the shader add-on, average FPS rose
66.83% and 1% lows rose 54.46% against v0.1.0. The packaged repeat
gave 66.95% and 46.82%. The largest gains apply to high frame rates
with a distant view. Registering a shader host disables the surface
cache and fixed terrain layout.

- Skip a distant terrain redraw when the only fog change is below
  one eighth of a color step per channel. Compare with the original
  draw to prevent drift. Fog shape and distances must still match.

- Allow up to 0.72 pixels of projected movement on the short-lived
  distant terrain surface. This raised average FPS by 1.81% and 1% lows
  by 4.04% in one flight compared to the previous development build.

- Estimate the closest visible surface inside a section more precisely
  so distant views can reuse terrain within the same motion limit.

- Briefly reuse full-resolution opaque terrain during very small camera
  movements when all visible terrain is distant. Redraw on camera turns,
  shader changes, new geometry and slower frames. Entities and water
  stay live. On the standard high-refresh desktop flight, average FPS
  improved 16.08% and 1% lows improved 11.47% vs the prior development build.

- Allocate fixed-size blocks for packed opaque terrain when size
  history is unavailable or small. Buffer growth copied 84% less data
  on the desktop flight.

- Pack compatible opaque meshes into 16 bytes per vertex when every
  texture coordinate fits exactly. Other meshes retain their existing
  precision. Terrain upload volume fell a further 27% in the desktop flight.

- Use 24-byte terrain vertices with compatible standard shaders. Section
  positions use steps of 1/1,024 of a block. Texture coordinates, tint
  and light keep their previous precision. Shader hosts retain their
  existing layout.

- Spread queued terrain uploads over shorter batches at high frame rates.
  Urgent edits and the existing catch-up deadline stay in place.

- On Fast graphics with leaf culling enabled and no shader host, skip
  shared faces of eligible opaque leaf cubes before uploading the mesh.
  Terrain upload volume fell 39% in the desktop flight vs the previous
  development build.

- **Leaf culling with simulated depth** hides shared faces between connected
  leaves, even across tree species and chunk boundaries. On Fancy and
  Fabulous, shaded textures make dense canopies look fuller without adding
  interior faces. Isolated leaves keep their original texture. Waterlogged leaves
  and non-cube models keep their previous appearance.

## 0.1.1 | Minecraft 1.21.1 on NeoForge | 2026-12-20

- Fixed a world generation crash in modpacks that make
  `SurfaceRules.Context.updateY` public. Antimatter now accepts both
  the original and widened method. Biome selection remains unchanged.

## 0.1.0 | Minecraft 1.21.1 on NeoForge | 2026-12-19

Progress through December 19, 2026. This covers the core mod from
`perf-stable-20261218` (`90d8915f`) through `9e71e2e3` on `perf/stable`.
Antimatter Shaders is a separate project.

### Rendering and frame pacing

- Skip more offscreen terrain and hidden plant faces during fast movement.
  Keep complete nearby terrain and filter enclosed solid faces beyond a
  24-block buffer. Skip solid faces that point away from the camera even
  when part of their section remains visible.
- Send terrain uploads in short batches, share completion signals and
  skip redundant graphics state changes when uploading sections.
- Keep the render thread running after a frame during focused, uncapped
  gameplay. Preserve normal scheduling in menus, with VSync or at a frame cap.
- Skip a duplicate input check before presenting a frame when the last
  check finished less than 1 ms ago and the render queue is empty. Keep
  the check after every swap. Fall back to normal polling when another
  mod changes the relevant rendering hooks.

### Loading

- Reuse block support checks for identical, compatible shapes. Keep mod
  callbacks and recalculate when custom rules or shapes require it.
- Skip repeated font scans for providers that already have their results.
  Defer allocation of terrain buffers until needed.

### Desktop flight

The final three changes started from `5bd9f6e9`, which already included
the loading and upload work. Each row is one 60-second flight after a
30-second warmup on the same route, compared with that starting build.

| Build | Average FPS | 1% low FPS | Frames over 8 ms |
| --- | ---: | ---: | ---: |
| Frame scheduling (`608cc05a`) | +0.5% | +9.5% | 17% fewer |
| Solid face visibility (`6f970ebc`) | +1.3% | +10.5% | 10% fewer |
| Input polling (`9e71e2e3`) | +1.9% | +14.1% | 17% fewer |

Against a saved Sodium 0.8.15 run on the same route, average FPS was
7.3% higher and the 1% low was 1.4% lower. Sodium had 46% fewer frames
over 8 ms.

Test setup: RTX 4060, 1600 x 900, 14 logical CPUs, a 4 GiB heap, 12
chunks of render distance and 8 of simulation distance, no shader pack
or modpack. Small differences can vary between runs.

### Before release

- Check mouse response during quick turns in uncapped play. An input
  event can wait for the buffer swap. Compare with `6f970ebc` if needed.
- Check terrain edges in motion. The new face test matched color and
  depth in 110 controlled comparisons. An earlier test of the separate
  interior filter found small edge differences in 29 of 104 views.
- Verify this exact build on a laptop, with a modpack and with shaders
  before making performance claims for those setups.
