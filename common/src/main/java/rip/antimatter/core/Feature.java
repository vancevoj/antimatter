package rip.antimatter.core;

/**
 * Every part of Antimatter that can be switched. {@code group} is the package under {@code rip.antimatter.mixin} with its patches:
 * when every feature of a group is off, those patches are not applied at all. {@link Guard} can also switch a feature off while playing.
 */
public enum Feature {
    GL("gl.state", "gl", true, "Keeps OpenGL state and matrices on the CPU and sends only what a draw really needs."),
    BATCH("render.batch", "gl", true, "Draws models, items, text and other small pieces together instead of one by one."),
    MODELS("entity.models", "models", true, "Builds the shapes of mobs, chests and other models on the CPU, so many of them fit in one draw."),
    TEXT("text.layout", "text", true, "Finds letters in the font at once and keeps the lines of signs instead of laying them out in every frame."),
    TERRAIN("terrain.regions", "terrain", true, "Keeps the land in a few large buffers to reduce memory use and buffer changes."),
    WALK("terrain.occlusion", "controls", true, "Finds the visible parts of the land with a faster search that leaves no garbage."),
    FACES("terrain.faceSkip", "terrain", true, "Skips the sides of the land that face away from you."),
    UPLOADS("chunks.uploadBudget", "terrain", true, "Spreads the upload of new land over several frames."),
    BUILDERS("terrain.builders", "builders", true, "Builds new land on background threads that leave the game thread its core."),
    NEARBY("terrain.nearby", "terrain", true, "Changes near you that you did not make yourself are built in the background instead of holding up the frame."),
    MESHER("terrain.mesher", "mesher", true, "Builds the land with a faster method that gives exactly the game's result."),
    SORT("terrain.sortSkip", "sort", true, "Sorts the faces of water and glass with less work."),
    ENTITY_CULL("render.entityCull", "controls", true, "Skips ordinary mobs and block entities hidden behind solid terrain. Names, leashes and special renderers stay visible."),
    PARTICLES("particles.fast", "particles", true, "Skips particles out of view and looks up their light once per block."),
    CLOUDS("render.clouds", "clouds", true, "Shares one cloud buffer between the two drawing passes."),
    ANIMATIONS("render.animTex", "animtex", true, "Sends moving textures such as water and fire to the graphics card only while they are in view."),
    DIRECT("frame.direct", "window", true, "Draws straight into the window instead of into a picture that is copied there afterwards."),
    PACING("pacing.metronome", "loop", true, "Keeps a frame limit evenly spaced and takes away needless waiting."),
    GARBAGE("frame.lessGarbage", "garbage", true, "The renderer shares short lists it only reads instead of copying them every time."),
    SETTINGS("ui.settings", "settings", true, "Video Settings with pages, a search and Antimatter's features."),
    INSTANT("boot.instantHome", "menu", true, "Show the main menu as soon as the window opens."),
    INSTANT_NAV("boot.instantNav", "menu", true, "Let the player move through menus while the game starts."),
    LOADING_FADE("ui.loadingFade", "menu", false, "Fade the loading screen in and out when changing resource packs."),
    THEME_SETTINGS("theme.settings", "menu", true, "Use Antimatter’s look in Video Settings."),
    THEME_GAME("theme.game", "menu", false, "Use Antimatter’s look in the other menus."),
    HEAP_ROOM("gc.g1Room", "menu", false, "On G1, keep room for objects between collections when the computer has enough memory."),
    PROBE("probe", "controls", true, "Track work on a frame and show the Antimatter lines in F3."),
    BLUR_CACHE("frame.blurCache", "controls", true, "Reuse the menu blur while a paused world stays exactly the same."),
    HUD("hud", "controls", true, "Enable FPS and performance displays."),
    BOOT_FADE("boot.fade", "controls", true, "Shorten the transition from loading to the title."),
    MEM_PROBE("mem.probe", "controls", true, "Track heap use and long collection pauses and warn when memory runs out."),
    FORENSICS("probe.forensics", "controls", true, "Identify the time spent inside client mods during a long frame."),
    CAPE_PHYSICS("cosmetics.capePhysics", "controls", true, "Capes swing and bend with the player's movement instead of turning as one stiff board."),
    DISCORD("ui.discord", "controls", false, "Show your friends on Discord that you play with Antimatter: in the menus, in singleplayer or in multiplayer, the version and for how long. Never which server or world."),
    TAB_STAR("cosmetics.tabStar", "controls", false, "Show the star beside other Antimatter players and let them see yours."),
    DISTANT_LAND("terrain.distantLand", "controls", false, "Shows the world beyond your render distance. On a server only explored terrain is kept."),
    QUIT_UNLOAD("quit.unload", "controls", true, "Let the player leave once the integrated world stops accepting work, even if a final logout was still queued."),
    RENDER_SCALE("render.scale", "controls", true, "Renders the world at a lower internal resolution and scales it to the window while the hand, HUD and menus stay at full resolution."),
    MOUSE_RESAMPLE("mouse.resample", "controls", true, "Mouse reports timestamped and resampled so slow mice stop juddering at high refresh rates."),
    MSF_CLOCK("msf.clock", "controls", true, "Exact motion timing: a nanosecond partial tick instead of vanilla's millisecond clock, sampled on the present timeline so each frame advances by exactly one display interval, and frames that run a game tick sampled for when they really reach the screen."),
    FRAMEGEN("frame.generation", "controls", false, "Frame generation: 2x or 4x shown frames per real frame on any GL 3.3 GPU, from the game's exact motion (depth, both cameras, entity velocity), HUD kept exact. Extrapolate (no added latency) or interpolate (smoothest, about one real frame later). Opt-in: generated frames are approximations."),
    DRC_LATCH("drc.latch", "controls", false, "Display-rate camera, late latch: just before each swap the world is turned by the mouse motion that arrived after the frame's camera was set; hand and HUD stay put. Lower look latency on any machine. Opt-in: pixels move while turning."),
    DRC_POINTS("drc.points", "controls", false, "Display-rate camera, present points: inside long CPU frames (entity, block entity and tick loops) the last finished frame is shown again, turned to the newest mouse position, at display rate. Only while the CPU is the limit. Opt-in: pixels move while turning."),
    FRAME_SYNC("frame.sync", "controls", true, "Terrain command buffers, staged uploads and the render core reuse their GPU memory after one fence per frame, armed and checked right after the swap, instead of fences in the middle of the frame that make the render thread wait for the graphics driver."),
    SYNC_TRIM("syncTrim", "controls", false, "Combine upload fences and delay timing reads until the GPU is ready."),
    GOVERNOR("frame.governor", "controls", true, "Measured per-frame slack budget and a GPU-bound or CPU-bound verdict that background work follows."),
    PRESENT_LOCK("pacing.presentLock", "controls", false, "Swaps capped frames at a fixed offset from their slot, so images land as evenly as the motion in them."),
    FRAME_FENCE("pacing.fence", "controls", false, "Caps frames queued on the GPU (lower input latency on every vendor, no spinning in the driver)."),
    ANTI_LAG("pacing.antiLag", "controls", false, "When the GPU is the bottleneck, starts each frame just in time so input waits less (Reflex idea, any GPU)."),
    PRESENT_DIRECT("present.direct", "controls", false, "Draws straight into the window when nothing reads the frame back, skipping a full-screen copy (on only where a pixel proof passes; copy-on-read keeps it exact)."),
    THREAD_HYGIENE("threads.hygiene", "controls", true, "Background workers run at a lower OS priority than the render thread (Linux nice, Windows priorities)."),
    LIMIT_WORKERS("threads.limitWorkers", "controls", false, "Limit background work in a world to leave more CPU time for rendering."),
    DH_LIGHTING("shaders.dhLighting", "controls", true, "Match distant terrain to the current shader sky and light direction."),
    DH_BLEND("shaders.dhBlend", "controls", true, "Blend distant terrain with nearby land and water using one layer of fog."),
    TERRAIN_FOG_CULL("terrain.fogCull", "controls", true, "On by default, a Video Settings switch; changes pixels: sections whose every point lies beyond the fog end are not drawn (Sodium does this). Their fragments would be pure fog colour; the sky behind them shows instead, which near the horizon is close to but not exactly the fog colour. Needs terrain.regions and the GL 4.3 occlusion path."),
    LEAF_CULL("terrain.leafCull", "controls", true, "Leaves are always see-through, with Fast graphics too, and only the outer sides of trees are drawn."),
    FAR_TERRAIN("terrain.farTerrain", "controls", true, "Allows Distant Terrain to draw terrain beyond two thirds of the render distance with fewer polygons by leaving out small plants and unlit cave surfaces; terrain.farTerrainMode chooses Auto (simplified on integrated graphics), Full or Simplified."),
    SHADER_CACHE("shaders.programCache", "controls", true, "Big shader programs (terrain variants, a shader pack's programs) are kept on disk as the driver's own binaries and loaded instead of compiled the next time (.antimatter/programs, at most 256 MB). Keyed by driver and exact source; a binary the driver refuses is compiled as before."),
    PACK_INPUTS("shaders.packInputs", "controls", true, "Skip depth copies and material maps the shader pack does not read."),
    PACK_MIPMAPS("shaders.packMipmaps", "controls", true, "Keep the smaller texture levels until the image changes."),
    BOOT_SPLIT("boot.split", "controls", true, "Two-phase first load: the title screen opens as soon as its own resources are in, models and every mod listener finish in the background under a slim bar. Falls back to the vanilla order by itself."),
    UI_SNAPPY("ui.snappy", "controls", true, "Menus appear instantly: no title screen fade, no loading screen hold or fade, no toast slide."),
    INSTANT_KEYS("ui.instantKeys", "controls", true, "Inventory, chat, command and advancements keys open their screen on the next frame instead of the next game tick (up to 50 ms sooner); only when no other key waits, vanilla's code for the key; steps aside when a mod hooks key handling."),
    PREWARM("ui.prewarm", "controls", true, "Work a screen does on its first open runs while the world loads: a creative player's inventory tabs and search are built during the loading terrain screen, not on the first press of E. Same code, same arguments."),
    BOOT_INSTANT_FANCY("boot.instantFancy", "controls", true, "Draw supported pack title layouts and their buttons in the early window."),
    SHOT_WORK("ui.shotWork", "controls", true, "Screenshots and the picture of a new world are read from the graphics card beside the frames, not in the middle of one."),
    QUIT_GUARD("quit.guard", "controls", true, "Guard against a stuck close or shutdown hook. Wait for disconnect and the server thread to finish first. Write a report to logs/antimatter-quit-stuck.txt before cutting a stuck hook."),
    JOIN_KEYPAIR("join.keyPair", "controls", true, "The server's key pair (a 1024 bit RSA pair vanilla makes on the server thread each time a world opens or a server starts: 0.1 to 0.2 s the first time in a session, 10 to 50 ms after) is made ahead on a low priority thread, a fresh one for every start."),
    BOOT_PROBE("boot.probe", "controls", true, "Startup and world load timeline: loader phases, every resource reload listener, world creation steps (/antimatter boot)."),
    LIGHT_PROBE("light.probe", "controls", false, "Light work timing and section remesh counts for /antimatter light (client and integrated server)."),
    JOIN_SECTION_BUFFERS("join.sectionBuffers", "controls", true, "Create graphics buffers as terrain needs them. Turn this off if a rendering mod stalls on world entry."),
    JOIN_FIRST_VIEW("join.firstView", "controls", true, "After joining, respawning or changing dimension: the player's own section is meshed on the spot through vanilla's synchronous path, nearby first meshes go to the distance-sorted queue, and the occlusion graph rebuild skips the background queue while the loading screen is up (vanilla renderer only)."),
    WHOLE_VIEW("terrain.wholeView", "controls", true, "Ground that Minecraft leaves out after a teleport until you have moved eight blocks: once the new sections are built, the game's own full walk over what can be seen is asked for."),
    SECTION_LISTS("render.sectionLists", "controls", true, "The two walks vanilla makes over every visible section each frame (for the few dirty ones to compile, and for the few whose mesh holds block entities) run over two short lists kept in the same order instead; the lists are rebuilt in one light pass only when the visible list or a section's flag changes. Same sections in the same order; checked against vanilla's walk every 512th use, any difference turns it off."),
    CHUNK_LAYER_BITS("chunks.layerBits", "controls", true, "Stores section layer membership in one word. Skips the section walk for custom layers that have never contained blocks, keeping layer setup and events. Unknown layer types or hooks keep the original walk."),
    SECTION_PICK("terrain.sectionPick", "controls", true, "Turning the camera: which sections are in view is worked out for many at a time from plain arrays of their positions instead of one linked node, box and six-plane test each. Sections at the edge of the view still get vanilla's own test, the first passes and one in 1024 are compared with vanilla's walk."),
    BUILD_ORDER("chunks.buildOrder", "controls", false, "Section builds go to what is in view and nearest to the camera now (vanilla: new terrain in the order it was scheduled, so flying or joining fills in behind the player first); out of view work waits for work in view, cancelled builds are dropped instead of run. Only the order changes, never a mesh."),
    SORT_RADIX("render.sortRadix", "controls", true, "Large translucent buffers (1024 quads or more: text walls, translucent entities, translucent terrain resorts such as water) are ordered by a linear-time stable radix sort on the same distances: exactly the order vanilla's merge sort gives. Steps aside when another mod changes vertex sorting."),
    SAME_BYTES("render.sameBytes", "controls", true, "A dynamic vertex buffer asked to store exactly the bytes it already holds, such as the quad of the window blit on every frame, keeps its store instead of receiving a new copy of the same data."),
    TERRAIN_RESORT_SKIP("terrain.resortSkip", "controls", true, "A translucency resort that yields the order already on the GPU skips its upload. Needs terrain.regions."),
    DIRTY_MESH("terrain.dirtyMesh", "controls", true, "Mark each affected section once per block or range change. Avoid rebuilding unrelated sections when a mark wraps around the view grid. Keep the original calls when other mods observe them."),
    TERRAIN_STAGED("terrain.stagedUploads", "controls", false, "Render thread writes into terrain region buffers (indices, meshes the worker ring could not take) never go into a buffer the GPU may still be reading: they take a range of the persistently mapped ring (GL 4.4) or, without GL 4.4, a fresh stream store (orphaning), and a GPU copy moves them. Same bytes in the same place. Needs terrain.regions."),
    TERRAIN_COMPACT("terrain.compact", "controls", true, "Smaller terrain vertices. Standard shaders can use 24 bytes with fine position rounding. Other compatible shaders keep 28 bytes."),
    TERRAIN_SHRINK("terrain.shrink", "controls", true, "The shared terrain buffers give memory back: one whose capacity is over twice what it holds, with nothing changed in it for 3 s and a slow camera, is copied packed into a buffer 1.5 times its content, 2 MB of GPU copy per frame, and takes over once all is copied (any change meanwhile drops the copy). Each section draws the same bytes from its new place. On integrated graphics this is system memory."),
    FIXED_SLOTS("terrain.flightSlabs", "controls", true, "Reduce copying while flying. May need more draw calls and memory."),
    DIRECT_SOLIDS("terrain.directSolids", "controls", false, "Send checked solid terrain directly to the GPU when supported. May increase CPU work."),
    MENU_ANIMATIONS("animTex.menu", "controls", false, "Wait to upload unused block animations until a world opens."),
    GL_FULL_CONTEXT("gl.fullContext", "controls", false, "Opt-in: the game window asks for the highest OpenGL core version first (4.6 down, as FML's own early window does) and only then for what the game and its mods asked for. Packs with FML's early window off and a mod that asks for 3.3 (Veil) otherwise get exactly 3.3 on NVIDIA, and renderers that look at the version take their old paths (Flywheel: no instancing). Never below the request; not on macOS."),
    GUI_VIGNETTE("gui.vignetteSkip", "controls", true, "Fancy graphics' full-screen vignette draw is left out while its brightness is exactly 0 (minutes in full light): it then changes no pixel's colour, only costs a screen of fill. The main target's alpha, which nothing on screen shows, keeps its value. Steps aside for mods that patch the vignette and packs that replace its shader."),
    WINDOW_CLEAR("frame.windowClear", "controls", true, "Avoid clearing the window before a full-screen copy. Keep world depth intact and use normal clears with custom presentation."),
    EMPTY_BATCH("render.emptyBatch", "controls", false, "During a full buffer flush, skip empty requests for standard render types once no builders remain. Keep the original calls when another mod hooks the flush."),
    RENDER_CORE("render.core", "controls", true, "Render core: every immediate draw (entities, block entities, particles, HUD, menus, text, hand, weather) keeps its vertices in one GPU arena for the session instead of a new buffer per draw, and vanilla's shader setup sends only what changed (no per-draw name lookups, no repeated uniform uploads). Same draws, same state, same order."),
    TERRAIN_INDIRECT("terrain.indirect", "controls", false, "On GL 4.3 every terrain layer draws with indirect multi-draws from one command buffer also when the occlusion test is not running (the test always uses them). Off: client-side multi-draws, measured faster on Mesa llvmpipe; to be decided on real GPUs. Needs terrain.regions."),
    DEVICE_TERRAIN("terrain.deviceTerrain", "controls", false, "Reset unchanged draw commands on the GPU when supported."),
    TERRAIN_PAGE_DRAWS("terrain.pageDraws", "controls", true, "On the GL 4.3 indirect path every terrain layer draws one multi-draw per shared page for all regions: each command's base instance picks its section's camera offset (the same floats as vanilla's ChunkOffset), so consecutive translucent sections of different regions share a call and opaque layers need one call per page instead of one per region. Off: one multi-draw per region and page. Needs terrain.regions."),
    FACE_BANDS("terrain.faceBands", "controls", false, "Skip angled faces pointing away from the camera."),
    TERRAIN_EARLY_DEPTH("terrain.earlyDepth", "controls", false, "Experimental. Draw nearer solids first when their depth ranges are separate. Needs indirect draws and the original solid terrain shaders."),
    TERRAIN_TILES("terrain.mergeFaces", "controls", false, "Combine matching solid block faces with the original terrain shader. Inactive with a shader pack selected."),
    BOOT_STITCH_FAST("boot.stitchFast", "controls", true, "The atlas stitcher skips regions that already refused a sprite of the same size (they refuse it again, nothing changes when they do): same layout, without the full tree walk per sprite."),
    MEM_IDS("mem.ids", "controls", true, "Identifiers share one copy of each namespace string, and of each path string made while loading (startup, world join, reloads)."),
    MEM_MODELS("mem.models", "controls", true, "Baked models made while loading share equal quad vertex arrays and trim their face lists to size (same lists, same quads, same order). Block state model locations share one copy of each variant string."),
    BOOT_RESOLVE_ONCE("boot.resolveOnce", "controls", true, "Model loading resolves each block state model object's parents once instead of once per block state that shares it (thousands of repeats for multipart blocks); resolution is idempotent, so the result is the same."),
    BOOT_MODEL_PREDICATES("boot.modelPredicates", "controls", true, "During model loading, parse simple multipart conditions once per block and skip empty tint property streams. Every state is still tested."),
    MEM_MULTIPART("mem.multipart", "controls", true, "Multipart block models (fences, walls, panes, pipes) are baked once per definition and shared by all states, the way vanilla shares variant models, instead of once per state (264 k models with 3.9 M predicates on a big pack)."),
    BOOT_MODEL_KEYS("boot.modelKeys", "controls", true, "During lazy model loading, index each shared vanilla variant once while preserving the first model that owns each bake key."),
    MEM_LAZY_MODELS("mem.lazyModels", "controls", true, "Block and item models are baked the first time something asks for them (same baker, same textures, same result) instead of all at load; anything that needs the whole model map gets it fully baked, and mods that hook the bake loop switch it off for the session."),
    MEM_STATES("mem.states", "controls", true, "Block and fluid states find their neighbours (one property changed) by index arithmetic over the definition instead of a table per state (400 k tables on a big pack); each definition's layout is checked state by state first, and vanilla's exact table is built on demand for any other use. Equal property map arrays and cache arrays made while loading are shared too."),
    BOOT_ATLAS_CACHE("boot.atlasCache", "controls", false, "Repeat launches take each texture atlas (sprites, mip levels, layout) from a file keyed by every input (mods, resource packs and their order, mip level) instead of reading, decoding and stitching every sprite; a background check after loading compares a fresh load byte for byte and drops the cache on any difference."),
    CLIENT_INDEX("chunks.clientIndex", "controls", true, "Calculate client chunk grid positions with a fixed multiplier for each view distance. Every lookup still reads the current chunk."),
    SIM_CHUNK_ACCESS("sim.chunkAccess", "controls", true, "A level reuses the last chunk it looked up for block and fluid reads while the chunk cache is unchanged (same chunk vanilla's cache would return, no side effects skipped)."),
    PALETTE_READS("chunks.paletteReads", "controls", true, "Read block, fluid and biome data directly from the current chunk palette with a fast path for common storage formats. No extra copy of the world is kept."),
    CHUNK_PACK("chunks.packFast", "controls", true, "Saving a chunk compacts each section's palette through a small per thread table instead of a new 4096 entry array and a new hash palette per section: same palette list, same packed data (every 256th section also packed by vanilla and compared, any difference turns it off). Steps aside when another mod changes palette packing."),
    REGION_COPIES("chunks.regionCopies", "controls", true, "Mesh builds reuse the block snapshot an earlier build took of the same section while it holds exactly the same blocks (palette and storage compared on every use); vanilla copies all nearby sections of the 3x3 columns again for every frame's builds."),
    SIM_ENTITY_FLUID("sim.entityFluid", "controls", true, "The per tick water and lava scan of every entity is skipped where no chunk section palette under it holds a fluid (vanilla would find none)."),
    SIM_STATS("sim.stats", "controls", true, "Server tick stats for /antimatter sim: MSPT mean and p99, server thread allocation, GC pauses."),
    SIM_ENTITY_QUERY("sim.entityQuery", "controls", true, "Entity box queries walk entity sections by index: no iterator or lambda objects, same order and same errors as vanilla."),
    SIM_SECTION_INDEX("sim.sectionIndex", "controls", true, "With sim.entityQuery, reuse section IDs and skip searches when no entity of the requested class has entered the area."),
    SIM_HOPPER("sim.hopper", "controls", true, "A hopper's vanilla container-entity query reuses the empty answer NeoForge's item handler lookup just got for the same box (nothing moved in between)."),
    PARTICLE_FAST("render.particleFast", "controls", true, "Billboard particles: the same corner math, written as one 4-vertex block straight into vanilla's particle buffer (no per-vertex vector, no per-element calls). Proven byte for byte against vanilla on the first particle. Steps aside for Sodium and Embeddium."),
    PARTICLE_LIGHT("particles.light", "controls", true, "Particles in the same block share one light lookup per particle pass (the world cannot change while particles draw). Same values as vanilla. Steps aside when another mod changes particle light."),
    SIM_BE_DISPATCH("sim.beDispatch", "controls", true, "Block entity ticking asks once per chunk (not once per block entity) whether the chunk ticks, and remembers each block entity's last valid state; answers are dropped the moment ticket levels or entity loading change."),
    SIM_FLUID_SPREAD("sim.fluidSpread", "controls", true, "Water and lava first look whether they can flow somewhere and only then work out what would stand there; vanilla does it the other way round for every block of a lake or a sea. Same flow, far less garbage in new land with water. Steps aside when another mod changes how fluids spread."),
    SIM_CHUNK_TICK("sim.chunkTick", "controls", true, "The chunk tick loop walks only the chunks that tick (list kept until a chunk starts or stops ticking) and random ticks pick positions without objects; same chunks, same order, same draws."),
    SIM_COLLIDE("sim.collide", "controls", true, "Moving entities collide with full blocks by closed-form arithmetic instead of building a shape object per block; same blocks, same order, bit-identical results, other shapes go through vanilla."),
    PARTICLE_COLLIDE("particles.collide", "controls", true, "Particle collisions visit the same blocks with the same tests as vanilla, without the generic collision machinery (no iterator, cursor or shape allocations per particle per tick); air-only sections are skipped. Same result. Steps aside when another mod changes block collisions."),
    SIM_RECIPES("sim.recipes", "controls", true, "Recipe lookups (crafting grids, furnaces, crafters, stonecutters, smithing, and any mod that asks for a vanilla recipe type) test only the recipes whose ingredients the input can meet, in vanilla's order, instead of every recipe of the type; same answer by construction, the first lookups of every index and one in 4096 after are checked against vanilla's full scan, any difference hands back to vanilla for the session."),
    SIM_REGISTRY_LOOKUPS("sim.registryLookups", "controls", false, "Reuse registry references within one immutable registry set and skip the duplicate name lookup while a registry has no aliases."),
    LIGHT_ENGINE_BLOCK("light.engine.block", "controls", true, "New block light engine: vanilla's rules in vanilla's order on a per-run table of the sections it touches (no map lookups or set inserts in the inner loop), writing vanilla's own light data (byte-identical light). Steps aside when another mod changes the light engine."),
    LIGHT_ENGINE_SKY("light.engine.sky", "controls", true, "New sky light engine: vanilla's sky light rules ported one by one, in vanilla's order, on the same per-run section table (byte-identical light). Steps aside when another mod changes the light engine."),
    LIGHT_ENGINE_REMESH("light.engine.remesh", "controls", true, "A light run marks for remesh only the sections whose mesh reads a light value that changed in the run (compared with the light published before it), not every section one of its writes touched: same light, fewer remeshes and fewer light packets."),
    LIGHT_REMESH("light.remesh", "controls", false, "Light data from the server marks only the sections whose mesh reads a light value that changed (the rule vanilla uses for its own client light), and none when the data equals what the client already has. Light values are untouched."),
    LIGHT_ROW_DIFF("light.rowDiff", "controls", true, "Find the sections affected by changed light one packed row at a time. Used by light.engine.remesh and light.remesh."),
    CHUNK_PACE("chunks.pace", "controls", true, "Chunks that come from the server together are put in place over the next few frames, within 20 ms, not all in one."),
    MEM_TEMPLATES("mem.templates", "controls", true, "Blocks of loaded structure templates share one BlockPos per position (1.5 M positions, a few hundred thousand distinct, on a big pack); positions are immutable and compared by value."),
    TEMPLATE_CACHE("world.templateCache", "controls", true, "Structure templates saved by older game versions (most mods' structures) keep their upgraded form on disk instead of running the data fixer again each session; an entry is served only after a second upgrade proved it equal."),
    JOIN_RINGS("join.strongholdRings", "controls", true, "The stronghold ring search (128 biome searches queued when the overworld is created) runs on a small pool of its own, so the level creation tasks queued behind it on the shared worker pool run at once (the server thread waited 1.1 s for one in the lab while a world opened); whoever needs the positions first runs the searches still queued itself. Same positions, combined in the same order."),
    BOOT_MIXIN_FAST("boot.mixinFast", "controls", true, "Mixin's opcode name lookup (a reflection scan on every instruction of every mixin it applies) answers from a table filled by the original lookup; proven equal for every opcode at startup."),
    BOOT_MIXIN_FIXED("boot.mixinFixed", "controls", true, "Mixin's random per-launch session id and inner class ids become fixed ones, so a pack transforms to the same bytes every launch (what class data sharing and the class cache need). Mixin only needs them unique within one launch."),
    BOOT_PARALLEL("boot.parallel", "controls", true, "Classes no transformer changes (most of them) load on every core at once, without Mixin's global lock and without being parsed; each one is checked against exactly what Mixin, every launch plugin and every transformer would do, anything else takes the normal path."),
    BOOT_PREFETCH("boot.prefetch", "controls", true, "Classes the last launch loaded (a first launch: the ones every pack loads) are read, transformed and defined ahead of demand on spare cores, without running any of their code; classes Mixin may change keep the game's own order. Needs boot.parallel."),
    JOIN_PREFETCH("join.prefetch", "controls", false, "Classes earlier sessions first needed in a world (the join, first frames, screens, renderers, particles, packets) are loaded ahead on one low priority thread while the title screen is up; recorded per mod set, never a class Mixin may change. Nothing runs early: loading defines a class without initializing it."),
    BOOT_NEED_TIME("boot.needTime", "controls", true, "A background loading step that took longer than a frame last launch (a mod rebuilding shapes, the entity renderers) waits while you use the menus, and runs when you stop for a second, when a world needs it, or 15 s after the title. Same results, same order."),
    BOOT_JOIN("boot.joinOverlap", "controls", true, "A world or server opened while the game still loads in the background starts at once: server start, connection, login and registry sync run meanwhile; the client's world starts once everything is loaded, with every packet kept in order, so mods see the same order of events. Each step that would run earlier is proven by reading its code first, otherwise it waits as before."),
    BOOT_CLASSCACHE("boot.classcache", "controls", false, "Transformed class cache: classes come back from disk instead of being transformed again (launch 1 stores, launch 2 verifies byte for byte, launch 3 on serves). Off until the pack evidence is clean."),
    BOOT_MOD_ORDER("boot.modOrder", "controls", true, "Antimatter is sorted first and its construction and every setup step finish before any other mod's start (in-memory dependency overrides, the same entries fml.toml allows); menu mods (FancyMenu, Konkrete, Drippy, custom main menus and their libraries) are sorted right after it. A mod that declares it loads before Antimatter keeps that."),
    EVENTS_COMPILED("events.compiled", "controls", true, "Hot event listener lists get a generated dispatcher: the same listeners in the same order, each called from its own call site, the cancel check read once instead of through an annotation proxy per listener per post. Any registration change makes the bus rebuild its own list, which is wrapped again."),
    EVENTS_ROUTE("events.route", "controls", true, "On top of events.compiled: listeners whose bytecode provably returns at once unless the event's key matches (render stage, GUI layer, entity class) are called only for matching keys. Unproven listeners get every event."),
    MODEL_FAST("render.modelFast", "controls", true, "Entity and block entity models: each cube's 8 corners transformed once (vanilla: 24 vertices), poses kept in a private stack, vertices written straight into vanilla's buffer. Bit-exact, self-tested at startup. Steps aside for Sodium, Embeddium and any mod that patches ModelPart."),
    QUAD_FAST("render.quadFast", "controls", true, "Baked quads (items, block models drawn by entities and block entities, the vanilla terrain mesher) emitted straight from the quad's data: no stack buffer copy, no per-vertex allocation, bit-exact (self-tested at startup). Steps aside for Sodium and Embeddium."),
    ITEM_LISTS("render.itemLists", "controls", true, "Items in hands, on the ground and in frames are written as one piece: colour, light and room in the buffer once per item instead of once per quad or vertex. Byte for byte the same (self-tested at startup)."),
    CROWD("render.crowd", "controls", false, "Many mobs, items and other entities are posed and written by several CPU cores at once and then drawn together with far fewer draws. Needs every renderer to be known, so it is on by itself only while Antimatter is the only mod."),
    HUD_BATCH("gui.spriteBatch", "controls", true, "In-game HUD sprites (hotbar, hearts, armor, food, air, experience bar, effect icons) that follow each other with the same draw state go out as one draw: vanilla's vertices, drawn before anything changes that state. Exact."),
    TAG_BATCH("text.tagBatch", "controls", true, "Name tags whose screen rectangles do not overlap are drawn together: two draw calls for a whole run of tags instead of two per tag, the same pixels (proven per tag from its projected rectangle)."),
    WEATHER_CACHE("render.weatherCache", "controls", true, "Rain and snow columns keep which biome noise cell their position picks (a pure function of seed and position) and their precipitation per biome and position; the biome itself is still read every frame. Same values as vanilla. Steps aside when another mod changes biome lookups."),
    SKY_TABLE("render.skyTable", "controls", true, "The sky and fog colour blur converts its 216 biome colours to numbers once per camera cell instead of on every frame, with the same arithmetic in the same order."),
    SKY_COLOR("render.skyColor", "controls", true, "Blend sky and fog using the original arithmetic without hundreds of temporary vectors per sample. Reuse unchanged results. When a mod controls chunk access, read the biome colours again before reusing a result. Checks each effect against the original and falls back on any difference."),
    OLED_SKY("oled.sky", "controls", true, "Sky, clouds, rain and snow do no work while no sight line from the camera can reach them: a walk through the section meshes drawn this frame (straight lines only, through what each mesh leaves open) finds no way out of the world, to the cloud layer or to a rain column; rain columns outside the view are skipped too. Steps aside for mods that patch those draws."),
    OLED_ENTITIES("oled.entities", "controls", true, "On top of render.entityCull: while the camera is sealed in, entities and block entities no open block leads to are hidden in any section; hidden entities kept only for a name tag or leash (players, named mobs) draw only that, inside the same render events; renderers that play sounds or spawn particles while rendering (animation libraries) are never culled; client animation ticks of chests, shulker boxes and bells at rest (no-ops) are not run."),
    OLED_PARTICLES("oled.particles", "controls", true, "Particles no sight line can reach are not built, lit or drawn (the same proof as oled.sky while the camera is sealed in, otherwise vanilla's own terrain list on frames where it is current). Their simulation keeps running: turning takes one frame, so any of them may be seen later."),
    INDOOR_LOD("terrain.indoor", "controls", false, "Skip hidden Distant Land while the camera is fully enclosed. Needs Sky and weather visibility and no active shader pack."),
    MAP_ATLAS("render.mapAtlas", "controls", true, "Maps (item frames, in hand) drawn from shared atlas pages: each map's pixels are copied unchanged into a 128x128 cell when they change, so a wall of maps is one draw per page instead of one texture and one draw per map. The copy is read back and checked on first use; the map's own texture is filled only if something still uses it."),
    TERRAIN_OLED("terrain.oled", "controls", false, "OLED world: terrain is built ahead of where the view is going (turning, wider FOV, third person, movement; everything after a teleport, respawn or dimension change), so it is there before it shows, and while terrain meshes exceed a budget from the machine's video and system memory the least recently seen ones out of view give their memory back (out of the cave graph first) and are rebuilt before they show. terrain.oledIdleSeconds also lets sections the cave graph does not reach sleep on a timer (off by default: they can pop in when the graph changes). Exact: what is drawn never changes (0 px in the lab). Sleeping needs terrain.regions; without chunks.buildOrder it builds ahead only with idle builders."),
    PACK_DEPTH("terrain.packDepth", "controls", true, "With a shader pack, solid land settles its depth first and is then lit once per visible texel. Measured on the graphics card every few seconds; where it does not pay, land is drawn in one go."),
    GUI_ATLAS("gui.atlas", "controls", true, "Menu item icons drawn from a pixel-verified atlas: each icon rendered once, then one draw per atlas page instead of a model walk and flush per item."),
    REPLAY_BE("replay.be", "controls", true, "Block entities proven static are drawn from cached GPU buffers per chunk section instead of re-running their renderer every frame."),
    TERRAIN_SURFACE("terrain.surface", "controls", true, "Reuse distant terrain briefly for very small camera movements. Include water when no other draw intervenes."),
    LONGER_REUSE("terrain.longerReuse", "controls", false, "Allow slightly more camera movement when reusing distant terrain. Requires distant terrain reuse."),
    TERRAIN_UBO("terrain.uboOffsets", "controls", false, "Section camera offsets read from a uniform block (one 4 KB range per region) instead of a texture buffer: a plain load in the vertex shader. Needs terrain.regions."),
    TERRAIN_DRAWID("terrain.drawId", "controls", false, "Section camera offsets read by draw index (gl_DrawID, GL 4.6 or ARB_shader_draw_parameters) from a small uniform block written per layer: no per-vertex lookup at all, the same floats as vanilla's ChunkOffset (0 px in the lab). Neutral on llvmpipe in a direct in-session A/B (27.76 against 27.89 ms); real GPUs decide. Falls back to the slot lookup where the extension is missing, for calls over 1,024 entries and on the occlusion paths. Needs terrain.regions."),
    ERRORS("gl.errorChecks", "loop", true, "Leaves out checks that make the CPU wait for the graphics card.");

    public final String id, group, text;
    public final boolean normally;
    volatile boolean on;
    private boolean available = true;

    // The installer and the game must agree about the patch groups before any GUI class loads.
    static {
        try (java.io.InputStream in = Feature.class.getResourceAsStream("unavailable.txt")) {
            if (in != null) {
                java.io.BufferedReader rows = new java.io.BufferedReader(new java.io.InputStreamReader(in, "UTF-8"));
                for (String line; (line = rows.readLine()) != null; ) {
                    if (line.trim().isEmpty()) continue;
                    Feature f = byId(line.trim());
                    if (f == null) throw new IllegalArgumentException("Unknown feature " + line);
                    f.available = f.on = false;
                }
            }
        } catch (java.io.IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    public boolean available() { return available; }

    Feature(String id, String group, boolean normally, String text) {
        this.id = id;
        this.group = group;
        this.normally = normally;
        this.text = text;
        this.on = normally;
    }

    public boolean on() {
        return on;
    }

    /** Whether any feature of a patch package is on. A package nobody claims is always needed. */
    public static boolean group(String group) {
        boolean known = false;
        for (Feature f : values()) if (f.group.equals(group)) {
            known = true;
            if (f.on) return true;
        }
        return !known;
    }

    public static Feature byId(String id) {
        for (Feature f : values()) if (f.id.equals(id)) return f;
        return null;
    }
}
