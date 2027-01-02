package rip.antimatter.core;

/**
 * Every switchable piece of Antimatter. One line each, so feature work in parallel branches merges cleanly.
 *
 * <p>{@code mixinGroup} is the package under {@code rip.antimatter.mixin} that holds the feature's mixins.
 * When every feature of a group is off in the config, the plugin skips those mixins entirely (zero cost, zero risk).
 * At runtime {@link Guard} can still switch a feature off for the session after a failure.
 */
public enum Feature {
    // id                      mixin group  default  tier  what
    UI_SNAPPY("ui.snappy", "snappy", true, Tier.T1, "Menus appear instantly: no title screen fade, no loading screen hold or fade, no toast slide."),
    INSTANT_KEYS("ui.instantKeys", "instantkeys", true, Tier.T1, "Inventory, chat, command and advancements keys open their screen on the next frame instead of the next game tick (up to 50 ms sooner); only when no other key waits, vanilla's code for the key; steps aside when a mod hooks key handling."),
    // Off: no measured gain on a weak computer (join 18.9 against 18.5 s and 31.2 against 29.1 s, first screen opens
    // within
    // noise): with the two-phase load the title screen is up before everything is loaded, so the list starts during the join.
    JOIN_PREFETCH("join.prefetch", null, true, Tier.T1, "Load the code of screens, mobs and effects at the title screen. Prevents short freezes later."),
    SHOT_WORK("ui.shotWork", "shotwork", true, Tier.T0, "Screenshots and the picture of a new world are read from the graphics card beside the frames, not in the middle of one."),
    PREWARM("ui.prewarm", "prewarm", true, Tier.T1, "Work a screen does on its first open runs while the world loads: a creative player's inventory tabs and search are built during the loading terrain screen, not on the first press of E. Same code, same arguments."),
    HUD("hud", "hud", true, Tier.T0, "Enables the FPS and performance displays. Choose the display in Antimatter settings."),
    PROBE("probe", "frame", true, Tier.T0, "Frame timeline, GPU timer, stats and the F3 lines. Most features read it."),
    FORENSICS("probe.forensics", null, true, Tier.T0, "Names the mod behind long frames (samples the render thread only during a stall). Stall watch: when no frame finishes for 3 s in a world, the render thread's stack goes to the log (again every 5 s), with every Antimatter thread and the locks they hold at 5 s and 30 s; GC pauses over 500 ms are logged too. One volatile write per frame."),
    QUIT_GUARD("quit.guard", null, true, Tier.T1, "Guard against a stuck close or shutdown hook. Wait for disconnect and the server thread to finish first. Write a report to logs/antimatter-quit-stuck.txt before cutting a stuck hook."),
    QUIT_UNLOAD("quit.unload", "unloadyield", true, Tier.T1, "While closing a world, let queued generation work finish if Minecraft keeps retrying an unload. The server still waits for all saves."),
    MSF_CLOCK("msf.clock", "msf", true, Tier.T0, "Exact motion timing: a nanosecond partial tick instead of vanilla's millisecond clock, sampled on the present timeline so each frame advances by exactly one display interval, and frames that run a game tick sampled for when they really reach the screen."),
    MOUSE_RESAMPLE("mouse.resample", "mouse", true, Tier.T0, "Mouse reports timestamped and resampled so slow mice stop juddering at high refresh rates."),
    FRAME_LANE("frame.lane", "lane", rip.antimatter.lane.LaneDefault.ON, Tier.T1, "Drawing a frame runs on a thread of its own while the game already ticks and reads the next one: more frames and shorter hitches when the processor is the limit. The mouse and keys arrive in the picture as early as before."),
    MOUSE_LATE("mouse.late", "mouse", true, Tier.T0, "With VSync: the mouse is read once more after the wait for the screen, just before the camera is set."),
    METRONOME("pacing.metronome", "pacing", true, Tier.T0, "Space frames evenly when FPS is capped, and let the processor rest while waiting."),
    PRESENT_LOCK("pacing.presentLock", null, false, Tier.T0, "Swaps capped frames at a fixed offset from their slot, so images land as evenly as the motion in them."),
    // Default off until measured on real GPUs: software GL is never GPU-bound in the fence sense.
    ANTI_LAG("pacing.antiLag", null, false, Tier.T0, "When the GPU is the bottleneck, starts each frame just in time so input waits less (Reflex idea, any GPU)."),
    LAZY_NAMES("entity.lazyNames", "entity", true, Tier.T0, "Builds entity name tag text only when something reads it (NeoForge built it for every entity every frame)."),
    FRAME_FENCE("pacing.fence", null, false, Tier.T0, "Caps frames queued on the GPU (lower input latency on every vendor, no spinning in the driver)."),
    REPLAY_BE("replay.be", "replay", false, Tier.T1, "Block entities proven static are drawn from cached GPU buffers per chunk section instead of re-running their renderer every frame."),
    // Default off after review: one pending run per type merges overlays first used at different times out of
    // vanilla order (armour trims under the leggings armour).
    BATCH("render.batch", "batch", false, Tier.T1, "Order-free runs (opaque, depth tested, unsorted) of different entities merge into one draw per render type and position inside the entity, so each entity keeps its own draw order; drawn before the next draw of anything else. Steps aside for ImmediatelyFast, Iris and Antimatter Shaders packs."),
    EMPTY_BATCH("render.emptyBatch", "emptybatch", false, Tier.T1, "During a full buffer flush, skip empty requests for standard render types once no builders remain. Keep the original calls when another mod hooks the flush."),
    GUI_ATLAS("gui.atlas", "gui", true, Tier.T1, "Draw moving items of the hotbar and of menus in one pass, and keep items that did not change."),
    GOVERNOR("frame.governor", null, true, Tier.T0, "Measured per-frame slack budget and a GPU-bound or CPU-bound verdict that background work follows."),
    PRESENT_DIRECT("present.direct", "present", false, Tier.T1, "Draws straight into the window when nothing reads the frame back, skipping a full-screen copy (on only where a pixel proof passes; copy-on-read keeps it exact)."),
    UPLOAD_BUDGET("chunks.uploadBudget", "uploads", true, Tier.T0, "Uploads new terrain in short batches. Your edits still take priority."),
    DISTANT_WORKERS("threads.distant", null, false, Tier.T1, "Limit Distant Horizons to two background workers for this session. Can reduce stutter while distant terrain generates, especially on laptops. Distant views may fill in more slowly. Keeps your saved Distant Horizons settings."),
    DISTANT_PACING("threads.distantPacing", null, false, Tier.T1, "Temporarily slow Distant Horizons background work when frames lag. Keep the change only when frame times and worker CPU improve. The fixed two-worker limit takes priority."),
    THREAD_HYGIENE("threads.hygiene", null, true, Tier.T0, "Background workers run at a lower OS priority than the render thread (Linux nice, Windows priorities)."),
    LIMIT_WORKERS("threads.limitWorkers", null, false, Tier.T0, "Limit background work in a world to leave more CPU time for rendering."),
    BOOT_PROBE("boot.probe", "bootprobe", true, Tier.T0, "Startup and world load timeline: loader phases, every resource reload listener, world creation steps (/antimatter boot)."),
    BOOT_SPLIT("boot.split", "bootsplit", false, Tier.T1, "Open the title screen first and load blocks, items and sounds behind it. Only without other mods."),
    JOIN_EXIT("join.fastExit", "joinexit", true, Tier.T1, "\"Loading terrain\" closes on the first frame after the player's section is meshed, not on the next client tick (vanilla's own check and close, run every frame)."),
    JOIN_FIRST_VIEW("join.firstView", "joinmesh", true, Tier.T1, "Terrain of the first view does not fade in, so the loading screen closes sooner."),
    JOIN_QUICK("join.quickLogin", "joinlogin", true, Tier.T1, "Entering a singleplayer world: the server answers each step of the login between two ticks instead of at the start of the next one, and the client takes the registries of the server instead of reading them all again."),
    JOIN_SECTION_BUFFERS("join.sectionBuffers", "sectionbuffers", true, Tier.T1, "Create graphics buffers as terrain needs them. Turn this off if a rendering mod stalls on world entry."),
    DATA_LOAD_CHECK("check.dataLoads", "dataload", true, Tier.T0, "Self-check, no change to the game: a data pack load may start only as vanilla starts one (the game thread with no world open, or a running server's own reload), and a world must start on the newest load. Anything else (a preload, a load next to a live world) replaces NeoForge's and mods' static state under the world: logged as an error, a failure in development."),
    JOIN_ADVANCEMENTS("join.advancements", "joinadv", true, Tier.T0, "The player's advancement file loads in linear time (vanilla's map decoder is quadratic: seconds on packs with thousands of advancements, on the server thread before the player enters the world). Same result, proven by test."),
    JOIN_RINGS("join.strongholdRings", "rings", true, Tier.T0, "The stronghold ring search (128 biome searches queued when the overworld is created) runs on a small pool of its own, so the level creation tasks queued behind it on the shared worker pool run at once (the server thread waited 1.1 s for one while a world opened); whoever needs the positions first runs the searches still queued itself. Same positions, combined in the same order."),
    JOIN_KEYPAIR("join.keyPair", "keypair", true, Tier.T0, "The server's key pair (a 1024 bit RSA pair vanilla makes on the server thread each time a world opens or a server starts: 0.1 to 0.2 s the first time in a session, 10 to 50 ms after) is made ahead on a low priority thread, a fresh one for every start."),
    JOIN_BIOME_TREE("join.biomeTree", "biometree", true, Tier.T0, "The biome search tree every world builds from its biome parameter points as the data packs load (about 7,600 points for the overworld) is built with each node's midpoints computed once instead of on every comparison, and with the buckets of the axes that lose priced on plain numbers instead of made as objects: the same stable sorts in the same sequence, the same tree node for node (a test compares whole trees)."),
    TEMPLATE_CACHE("world.templateCache", "templatecache", true, Tier.T1, "Structure templates saved by older game versions (most mods' structures) keep their upgraded form on disk instead of running the data fixer again each session; an entry is served only after a second upgrade proved it equal."),
    BOOT_PARALLEL("boot.parallel", null, true, Tier.T1, "Classes no transformer changes (most of them) load on every core at once, without Mixin's global lock and without being parsed; each one is checked against exactly what Mixin, every launch plugin and every transformer would do, anything else takes the normal path."),
    BOOT_MIXIN_FAST("boot.mixinFast", null, true, Tier.T0, "Mixin's opcode name lookup (a reflection scan on every instruction of every mixin it applies) answers from a table filled by the original lookup; proven equal for every opcode at startup."),
    BOOT_MIXIN_FIXED("boot.mixinFixed", null, true, Tier.T1, "Mixin's random per-launch session id and inner class ids become fixed ones, so a pack transforms to the same bytes every launch (what class data sharing and the class cache need). Mixin only needs them unique within one launch."),
    BOOT_GC("boot.gc", null, rip.antimatter.early.GcBoost.DEFAULT_ON, Tier.T1, "The game runs on generational ZGC, which collects while the game runs, instead of G1, which stops it (on a 4 core potato: 65 to 87 stops a minute of 12 to 15 ms, against none over 1 ms). The early part relaunches the same command in place with the flag (Linux and macOS, the production client, JDK 21+, a heap of 2 GB or more and at most two fifths of the computer's memory; a launcher's default -XX:+UseG1GC is replaced, any other collector the player chose is kept; the new flags are tried with java -version first). Default on with 4 hardware threads or fewer, off above. Off: boot.gc=false or -Dantimatter.gc=keep."),
    GC_G1_ROOM("gc.g1Room", null, rip.antimatter.early.G1Room.DEFAULT_ON, Tier.T0, "Let G1 keep more free heap within the launcher limit. Can reduce pauses at the cost of higher memory use."),
    BOOT_PREFETCH("boot.prefetch", null, true, Tier.T1, "Classes the last launch loaded (a first launch: the ones every pack loads) are read, transformed and defined ahead of demand on spare cores, without running any of their code; classes Mixin may change keep the game's own order. Needs boot.parallel."),
    BOOT_FONT("boot.fontPrep", "fontprep", true, Tier.T1, "List the characters of each font while its file is read, not while the game waits."),
    BOOT_STITCH_FAST("boot.stitchFast", "stitch", true, Tier.T1, "Put textures together on several processor cores and send them to the graphics card at once."),
    BOOT_SHAPE_MEMO("boot.shapeMemo", "shapememo", true, Tier.T1, "While building block states, keep recent answers to repeated face support tests in a bounded table. The table is released after loading."),
    BOOT_MOD_ORDER("boot.modOrder", null, true, Tier.T1, "Antimatter is sorted first and its construction and every setup step finish before any other mod's start (in-memory dependency overrides, the same entries fml.toml allows); menu mods (FancyMenu, Konkrete, Drippy, custom main menus and their libraries) are sorted right after it. A mod that declares it loads before Antimatter keeps that."),
    BOOT_SETUP_LOCK("boot.setupLock", "setuplock", true, Tier.T0, "Mods that write vanilla's shared registries (entity renderers, item properties, dispenser behaviours, flammable blocks, flower pots, game rules and the like) from NeoForge's parallel loading steps take turns: one write at a time, in whatever order they arrive, as a serial run would. Fixes crashes such as Index 1024 out of bounds in EntityRenderers.register."),
    BOOT_CLASSCACHE("boot.classcache", null, false, Tier.T1, "Transformed class cache: classes come back from disk instead of being transformed again (launch 1 stores, launch 2 verifies byte for byte, launch 3 on serves). Off until the pack evidence is clean."),
    MODEL_FAST("render.modelFast", "model", true, Tier.T0, "Entity and block entity models: each cube's 8 corners transformed once (vanilla: 24 vertices), poses kept in a private stack, vertices written straight into vanilla's buffer. Bit-exact, self-tested at startup. Steps aside for Sodium, Embeddium and any mod that patches ModelPart."),
    ENTITY_CULL("render.entityCull", "cull", true, Tier.T1, "Entities and block entities hidden behind terrain are skipped: those in sections the terrain graph did not reach (closed caves), and those behind a layer of full opaque blocks that every sight line to them crosses (walls, hills), proven per frame on current meshes. Glowing, named, leashed, beam and off-screen renderers always draw."),
    ANIM_TEX("render.animTex", "animtex", true, Tier.T1, "Draw all moving block textures together, one draw for each texture size."),
    AMBIENT_BIOMES("tick.ambientBiomes", "ambient", true, Tier.T0, "The client's random block ambience (1,334 blocks per tick) skips its biome lookup while no loaded chunk holds a biome with ambient particles (the lookup only feeds those particles). Exact."),
    // Also next to other mods: modern/Company keeps their code on the game thread.
    RELAY("render.relay", "relay", false, Tier.T1, "Models the game itself notes down (next to other mods that is most of them) are posed and written by several CPU cores before it sends them. Same bytes in the same order."),
    CROWD("render.crowd", "crowd,model,animtex", true, Tier.T1, "Draw mobs, items and chests on several processor cores. What other mods draw stays with the game."),
    ITEM_LISTS("render.itemLists", "quad,model", true, Tier.T0, "Items in hands, on the ground and in frames are written as one piece: colour, light and room in the buffer once per item instead of once per quad or vertex. Byte for byte the same (self-tested at startup)."),
    QUAD_FAST("render.quadFast", "quad", true, Tier.T0, "Baked quads (items, block models drawn by entities and block entities, the vanilla terrain mesher) emitted straight from the quad's data: no stack buffer copy, no per-vertex allocation, bit-exact (self-tested at startup). Steps aside for Sodium and Embeddium."),
    PARTICLE_FAST("render.particleFast", "particle,model", true, Tier.T1, "Billboard particles: the same corner math, written as one 4-vertex block straight into vanilla's particle buffer (no per-vertex vector, no per-element calls). Proven byte for byte against vanilla on the first particle. Steps aside for Sodium and Embeddium."),
    DRC_LATCH("drc.latch", "drc", false, Tier.T3, "Display-rate camera, late latch: just before each swap the world is turned by the mouse motion that arrived after the frame's camera was set; hand and HUD stay put. Lower look latency on any machine. Opt-in: pixels move while turning."),
    FRAMEGEN("frame.generation", "drc", false, Tier.T3, "Frame generation: 2x or 4x shown frames per real frame on any GL 3.3 GPU, from the game's exact motion (depth, both cameras, entity velocity), HUD kept exact. Extrapolate (no added latency) or interpolate (smoothest, about one real frame later). Opt-in: generated frames are approximations."),
    DRC_POINTS("drc.points", "drc", false, Tier.T3, "Display-rate camera, present points: inside long CPU frames (entity, block entity and tick loops) the last finished frame is shown again, turned to the newest mouse position, at display rate. Only while the CPU is the limit. Opt-in: pixels move while turning."),
    BOOT_NEED_TIME("boot.needTime", null, true, Tier.T0, "A background loading step that took longer than a frame last launch (a mod rebuilding shapes, the entity renderers) waits while you use the menus, and runs when you stop for a second, when a world needs it, or 15 s after the title. Same results, same order."),
    BOOT_JOIN("boot.joinOverlap", "bootjoin", true, Tier.T1, "A world or server opened while the game still loads in the background starts at once: server start, connection, login and registry sync run meanwhile; the client's world starts once everything is loaded, with every packet kept in order, so mods see the same order of events. Each step that would run earlier is proven by reading its code first, otherwise it waits as before."),
    SIM_REGISTRY_LOOKUPS("sim.registryLookups", "registrylookups", false, Tier.T1, "Reuse registry references within one immutable registry set and skip the duplicate name lookup while a registry has no aliases."),
    SIM_CHUNK_ACCESS("sim.chunkAccess", "simchunk", true, Tier.T0, "A level reuses the last chunk it looked up for block and fluid reads while the chunk cache is unchanged (same chunk vanilla's cache would return, no side effects skipped)."),
    SIM_ENTITY_FLUID("sim.entityFluid", "simfluid", true, Tier.T0, "The per tick water and lava scan of every entity is skipped where no chunk section palette under it holds a fluid (vanilla would find none)."),
    SIM_HOPPER("sim.hopper", "simhopper", true, Tier.T0, "A hopper's vanilla container-entity query reuses the empty answer NeoForge's item handler lookup just got for the same box (nothing moved in between)."),
    SIM_BRAIN("sim.brain", "simbrain", true, Tier.T0, "Mob brains walk their behaviour lists as flat arrays in the maps' own order (rebuilt whenever behaviours are added or cleared) instead of iterating three nested maps twice per tick."),
    BOOT_FADE("boot.fade", "bootfade", true, Tier.T1, "The loading screen hands over to the title screen in 0.5 s instead of 2 s (input is blocked while it fades)."),
    MEM_PROBE("mem.probe", null, true, Tier.T0, "Memory facts from the JVM's counters: heap after GC, GC pauses per minute, metaspace, RSS, exact server thread allocation (/antimatter memory)."),
    MEM_JIJ("mem.jij", null, true, Tier.T1, "Jars nested in mod jars are held in the heap three times by the loader; their bytes move to one verified file each (.antimatter/jij), read back byte for byte the same."),
    MEM_FIXERS("mem.fixers", "fixers", true, Tier.T1, "The converters for data of older Minecraft versions are made when old data is read, not at every start (about 45 MB, and a second of processor time)."),
    MEM_LOCKS("mem.containerLocks", "containerlocks", true, Tier.T1, "The check against two threads writing the same block container is one number instead of five objects in each container."),
    MEM_CUBES("mem.entityModels", "cubes", true, Tier.T1, "Finished cubes of entity models are shared by every renderer made from the same definition; they never change."),
    MEM_GLYPHS("mem.glyphs", "glyphs", true, Tier.T1, "The 136,000 glyphs of the large font are kept packed and become objects when a text needs them."),
    MEM_TICKS("mem.waitingTicks", "waitingticks", true, Tier.T1, "Water and lava that waits for its first tick in land that does not tick is held once, not twice."),
    MEM_LEFT_WORLD("mem.leftWorld", null, true, Tier.T0, "The land of a world that was left is cleared away at the title screen, not when the next world is drawn."),
    MEM_IDS("mem.ids", "memids", true, Tier.T1, "Identifiers share one copy of each namespace string, and of each path string made while loading (startup, world join, reloads)."),
    MEM_SHAPES("mem.shapes", "memshapes", true, Tier.T1, "Block shapes made while loading share equal coordinate lists and voxel grids (the shape objects keep their identity)."),
    MEM_DFU("mem.dfu", "memdfu", true, Tier.T1, "Structure files from older game versions are upgraded once: the result is stored on disk under the file's hash and a fingerprint of the game, the mod set and the data fixers, so DataFixerUpper builds no rewrite rules (190 MB on a big pack) for files it has seen."),
    MEM_TEMPLATES("mem.templates", "memtemplates", true, Tier.T1, "Blocks of loaded structure templates share one BlockPos per position (1.5 M positions, a few hundred thousand distinct, on a big pack); positions are immutable and compared by value."),
    MEM_STATES("mem.states", "memstates", true, Tier.T1, "Block and fluid states find their neighbours (one property changed) by index arithmetic over the definition instead of a table per state (400 k tables on a big pack); each definition's layout is checked state by state first, and vanilla's exact table is built on demand for any other use. Equal property map arrays and cache arrays made while loading are shared too."),
    MEM_MODELS("mem.models", "memmodels", true, Tier.T1, "Baked models made while loading share equal quad vertex arrays and trim their face lists to size (same lists, same quads, same order). Block state model locations share one copy of each variant string."),
    MEM_MULTIPART("mem.multipart", "memmodels", true, Tier.T1, "Multipart block models (fences, walls, panes, pipes) are baked once per definition and shared by all states, the way vanilla shares variant models, instead of once per state (264 k models with 3.9 M predicates on a big pack)."),
    // Terrain: Antimatter's own renderer. Next to Sodium, Embeddium and Iris it stays off (mixin/Compat), and the player is told (core/Rivals).
    GL_LEAN("gl.lean", "opengl", true, Tier.T0, "OpenGL: the driver is only told what changed since the last draw, and is not asked for errors after every copy."),
    GPU_STOPS("gpu.stops", "vulkan", true, Tier.T0, "Vulkan: the graphics card finishes everything only before a command that needs it, not after every single copy."),
    INTEL_LISTS("gpu.intelLists", "vulkandriver", true, Tier.T0, "Intel graphics under Linux: Mesa hands draw lists to the graphics card as they are instead of writing commands with a shader, which can hang the card."),
    PLAIN_TARGETS("gpu.plainTargets", null, false, Tier.T0, "AMD graphics with Mesa: the main picture is kept uncompressed in memory, because the card can stop while it copies a compressed one to the screen. Comes on by itself once the card has stopped."),
    WATER_SHEETS("terrain.waterSheets", null, false, Tier.T0, "The still surface of lakes and oceans is drawn as large faces instead of two for every block."),
    TERRAIN_UPLOADS("terrain.uploads", null, true, Tier.T1, "Finished land goes to the graphics card without being copied by the render thread: builders write it to its place themselves."),
    SKY_LAST("render.skyLast", null, false, Tier.T0, "Without Improved Fog the sky is painted after the land, only where nothing stands before it, instead of everywhere first."),
    QUICK_SAMPLING("terrain.quickSampling", null, true, Tier.T0, "Land shader: of the nine texture samples per pixel only those are read that count at this distance."),
    FEWER_CALLS("gpu.fewerCalls", "vulkan", false, Tier.T0, "Vulkan: pipelines, buffers and sets of bindings that are bound already are not bound again."),
    QUEUE_LANE("gpu.queueLane", "vulkan", System.getProperty("os.name", "").startsWith("Linux"), Tier.T1, "Vulkan without VSync: a finished frame is sent to the graphics card and the screen by a thread of its own while the next one is being made. Only while that measurably saves time."),
    TERRAIN("terrain.regions", "terrain,vulkan", true, Tier.T1, "Keep the list of visible terrain between frames. The three kinds of terrain skipping need it."),
    SHADER_CACHE("shaders.programCache", "progcache", true, Tier.T0, "Keep compiled shaders in the folder .antimatter and use them again at the next start."),
    TERRAIN_SURFACE("terrain.surface", null, true, Tier.T3, "Reuse distant terrain briefly for very small camera movements. Include water when no other draw intervenes."),
    LONGER_REUSE("terrain.longerReuse", null, false, Tier.T3, "Allow slightly more camera movement when reusing distant terrain. Requires distant terrain reuse."),
    DIRECT_SOLIDS("terrain.directSolids", null, false, Tier.T0, "The processor sends the list of terrain: more stable on Intel with Vulkan, but no Terrain Culling."),
    TERRAIN_COMPACT("terrain.compact", null, true, Tier.T1, "Smaller terrain vertices. Standard shaders can use 24 bytes with fine position rounding. Other compatible shaders keep 28 bytes."),
    TERRAIN_INDIRECT("terrain.indirect", null, false, Tier.T1, "On GL 4.3 every terrain layer draws with indirect multi-draws from one command buffer also when the occlusion test is not running (the test always uses them). Off: client-side multi-draws, measured faster on Mesa llvmpipe; to be decided on real GPUs. Needs terrain.regions."),
    TERRAIN_PAGE_DRAWS("terrain.pageDraws", null, true, Tier.T1, "On the GL 4.3 indirect path every terrain layer draws one multi-draw per shared page for all regions: each command's base instance picks its section's camera offset (the same floats as vanilla's ChunkOffset), so consecutive translucent sections of different regions share a call and opaque layers need one call per page instead of one per region. Off: one multi-draw per region and page. Needs terrain.regions."),
    TERRAIN_FACE_SKIP("terrain.faceSkip", null, true, Tier.T1, "Skip sides of blocks that face away from you, and undersides of water seen from above."),
    TERRAIN_TILES("terrain.mergeFaces", null, false, Tier.T3, "Combine matching solid block faces with the original terrain shader. Inactive with a shader pack selected."),
    FAR_TERRAIN("terrain.farTerrain", null, true, Tier.T3, "Allows Distant Terrain to draw terrain beyond two thirds of the render distance with fewer polygons by leaving out small plants and unlit cave surfaces; terrain.farTerrainMode chooses Auto (simplified on integrated graphics), Full or Simplified."),
    DISTANT_LAND("terrain.distantLand", null, false, Tier.T3, "Shows the land beyond your render distance, as far and as fine as this computer can."),
    // Its default depends on the computer (HardwareDefaults.capeFits). The switch is on the page Antimatter Capes.
    LOADING_FADE("ui.loadingFade", "loadingfade", false, Tier.T3, "The loading screen of a resource pack, also of one from a server, fades in and out as in Minecraft. OFF closes it the moment loading is done."),
    DISCORD("ui.discord", null, false, Tier.T3, "Discord shows your friends that you play with Antimatter: in the menus, in singleplayer or in multiplayer, the version and for how long. Never which server or world. Only the Discord program on this computer is told."),
    TAB_STAR("cosmetics.tabStar", "tabstar", false, Tier.T3, "Shows the Antimatter star in the player list in front of everybody who plays with Antimatter, and shows yours to them. For this the game sends scrambled forms of your player ID and of those in the list to vancevoj.com. OFF sends nothing and takes yours back."),
    CAPE_PHYSICS("cosmetics.capePhysics", "capemotion", true, Tier.T3, "Capes swing and bend with the player's movement instead of turning as one stiff board. Every cape up to 32 blocks away, Antimatter's own and Minecraft's; elytra keep the game's movement."),
    COMPACT_INDICES("terrain.compactGeo", null, true, Tier.T1, "Use smaller face indices where the entire section fits."),
    FIXED_SLOTS("terrain.flightSlabs", null, true, Tier.T1, "Reduce copying while flying. May need more draw calls and memory."),
    FACE_BANDS("terrain.faceBands", null, false, Tier.T1, "Skip angled faces pointing away from the camera."),
    DEVICE_TERRAIN("terrain.deviceTerrain", null, false, Tier.T1, "Reset unchanged draw commands on the GPU when supported."),
    SYNC_TRIM("syncTrim", null, false, Tier.T1, "Combine upload fences and delay timing reads until the GPU is ready."),
    FRAME_SYNC("frame.sync", null, true, Tier.T0, "Terrain command buffers, staged uploads and the render core reuse their GPU memory after one fence per frame, armed and checked right after the swap, instead of fences in the middle of the frame that make the render thread wait for the graphics driver."),
    POLL_WIDE("frame.pollWide", null, true, Tier.T0, "On uncapped frames without VSync, input events are read once per frame after the swap whenever the previous swap was short, instead of also before it, which saves one window system round trip per frame."),
    SAME_BYTES("render.sameBytes", "samebytes", true, Tier.T1, "A dynamic vertex buffer asked to store exactly the bytes it already holds, such as the quad of the window blit on every frame, keeps its store instead of receiving a new copy of the same data."),
    SKY_TABLE("render.skyTable", null, true, Tier.T1, "The sky and fog colour blur converts its 216 biome colours to numbers once per camera cell instead of on every frame, with the same arithmetic in the same order."),
    MENU_ANIMATIONS("animTex.menu", null, false, Tier.T1, "Wait to upload unused block animations until a world opens."),
    DH_LIGHTING("shaders.dhLighting", null, true, Tier.T3, "Match distant terrain to the current shader sky and light direction."),
    DH_BLEND("shaders.dhBlend", null, true, Tier.T3, "Blend distant terrain with nearby land and water using one layer of fog."),
    PACK_INPUTS("shaders.packInputs", null, true, Tier.T1, "Skip depth copies and material maps the shader pack does not read."),
    PACK_MIPMAPS("shaders.packMipmaps", null, true, Tier.T1, "Keep the smaller texture levels until the image changes."),
    TERRAIN_EARLY_DEPTH("terrain.earlyDepth", null, false, Tier.T1, "Experimental. Draw nearer solids first when their depth ranges are separate. Needs indirect draws and the original solid terrain shaders."),
    TERRAIN_FOG_CULL("terrain.fogCull", null, true, Tier.T1, "Skip chunks that fog hides completely, as in the Nether. The picture stays the same."),
    // On by default, per device through Auto: the Auto mode resolves to off on discrete, unknown and software
    // renderers, so only integrated graphics render below the window's resolution unless the player picks a scale.
    ANTI_ALIAS("render.antiAlias", "antialias,renderscale", false, Tier.T3, "Smooth edges and no flicker in the distance: every frame is drawn moved by a part of a pixel, and the last frames are put together."),
    RENDER_SCALE("render.scale", "renderscale", true, Tier.T3, "Draw the world at a lower resolution and scale it up. The hand, the HUD and menus stay sharp."),
    TERRAIN_MERGE_BLENDED("terrain.mergeBlended", null, false, Tier.T1, "Translucent and tripwire draws of one region share a multi-draw where screen rectangles prove no draw in between touches the same pixels. Needs terrain.regions."),
    TERRAIN_RESORT_SKIP("terrain.resortSkip", null, true, Tier.T0, "A translucency resort that yields the order already on the GPU skips its upload. Needs terrain.regions."),
    TERRAIN_BUILDERS("terrain.builders", null, false, Tier.T0, "On machines with up to 8 hardware threads at most threads minus 2 sections build at once, so the render thread and the server keep a thread while terrain loads. Needs terrain.regions."),
    TERRAIN_DRAWID("terrain.drawId", null, false, Tier.T1, "Section camera offsets read by draw index (gl_DrawID, GL 4.6 or ARB_shader_draw_parameters) from a small uniform block written per layer: no per-vertex lookup at all, the same floats as vanilla's ChunkOffset (no pixel differs). Neutral on llvmpipe in a direct in-session A/B (27.76 against 27.89 ms); real GPUs decide. Falls back to the slot lookup where the extension is missing, for calls over 1,024 entries and on the occlusion paths. Needs terrain.regions."),
    TERRAIN_UBO("terrain.uboOffsets", null, false, Tier.T1, "Section camera offsets read from a uniform block (one 4 KB range per region) instead of a texture buffer: a plain load in the vertex shader. Needs terrain.regions."),
    TERRAIN_SHRINK("terrain.shrink", null, true, Tier.T0, "The shared terrain buffers give memory back: one whose capacity is over twice what it holds, with nothing changed in it for 3 s and a slow camera, is copied packed into a buffer 1.5 times its content, 2 MB of GPU copy per frame, and takes over once all is copied (any change meanwhile drops the copy). Each section draws the same bytes from its new place. On integrated graphics this is system memory."),
    TERRAIN_OCCLUSION("terrain.occlusion", null, true, Tier.T1, "Skip land hidden behind other land, exactly, where that is faster on this graphics card."),
    DIRTY_MESH("terrain.dirtyMesh", "dirtymesh", true, Tier.T1, "Mark each affected section once per block or range change. Avoid rebuilding unrelated sections when a mark wraps around the view grid. Keep the original calls when other mods observe them."),
    LIGHT_PROBE("light.probe", "lightprobe", false, Tier.T0, "Light work timing and section remesh counts for /antimatter light (client and integrated server)."),
    LIGHT_REMESH("light.remesh", "lightremesh", false, Tier.T0, "Light data from the server marks only the sections whose mesh reads a light value that changed (the rule vanilla uses for its own client light), and none when the data equals what the client already has. Light values are untouched."),
    LIGHT_PACKET_MARKS("light.packetMarks", "lightcolumn", true, Tier.T1, "Skip repeated terrain marks within each light packet section list. Leaves every light update in place. Steps aside for light.remesh and mods that change the marking path."),
    LIGHT_ROW_DIFF("light.rowDiff", null, true, Tier.T0, "Find the sections affected by changed light one packed row at a time. Used by light.engine.remesh and light.remesh."),
    LIGHT_ENGINE_BLOCK("light.engine.block", "lightengine", true, Tier.T0, "New block light engine: vanilla's rules in vanilla's order on a per-run table of the sections it touches (no map lookups or set inserts in the inner loop), writing vanilla's own light data (byte-identical light). Steps aside when another mod changes the light engine."),
    LIGHT_ENGINE_SKY("light.engine.sky", "lightengine", true, Tier.T0, "New sky light engine: vanilla's sky light rules ported one by one, in vanilla's order, on the same per-run section table (byte-identical light). Steps aside when another mod changes the light engine."),
    LIGHT_ENGINE_REMESH("light.engine.remesh", "lightengine", true, Tier.T0, "A light run marks for remesh only the sections whose mesh reads a light value that changed in the run (compared with the light published before it), not every section one of its writes touched: same light, fewer remeshes and fewer light packets."),
    LIGHT_ENGINE_CLIENT("light.engine.client", "lightclient", true, Tier.T1, "Client light off the render thread: each frame's light work runs for at most 1 ms there, the rest continues on a light worker and lands in a later frame; changes to the client's blocks or light wait for it, so the values are vanilla's. Sections keep their old mesh until their light lands. Needs light.engine.block and light.engine.sky."),
    LIGHT_SNAPSHOTS("light.snapshots", "lightsnap", true, Tier.T0, "Published light maps without a whole-map clone: vanilla copies every lit section's entry (0.4 MB on a client, 1.5 MB on its server) at the end of each light run that changed something; here the published map is one shared full copy plus the few sections changed since. Every section answers the same light data."),
    // Still frames: exact by construction (copies), inputs tracked by counters and value compares.
    // Whole-frame skip on top of still frames: off until it is proven on more scenes.
    BLUR_CACHE("frame.blurCache", "blur", true, Tier.T1, "Menu blur, reused: while a singleplayer game is paused, the blurred world behind the menu is kept; every frame the GPU compares the unblurred image with the one it was made from and runs vanilla's six blur passes only when a pixel differs, otherwise it copies the kept blur. Exact by construction (bit equal input, the GPU decides without the CPU waiting); GL only."),
    SIM_STATS("sim.stats", "simstats", true, Tier.T0, "Server tick stats for /antimatter sim: MSPT mean and p99, server thread allocation, GC pauses."),
    SIM_ENTITY_QUERY("sim.entityQuery", "simquery", true, Tier.T0, "Entity box queries walk entity sections by index: no iterator or lambda objects, same order and same errors as vanilla."),
    SIM_SECTION_INDEX("sim.sectionIndex", "sectionindex", true, Tier.T1, "With sim.entityQuery, reuse section IDs and skip searches when no entity of the requested class has entered the area."),
    SIM_BE_DISPATCH("sim.beDispatch", "simbe", true, Tier.T0, "Block entity ticking asks once per chunk (not once per block entity) whether the chunk ticks, and remembers each block entity's last valid state; answers are dropped the moment ticket levels or entity loading change."),
    SIM_SECTION_MASK("sim.sectionMask", "siminside", true, Tier.T0, "Every section knows per layer whether a block there reaches out of its cell or reacts to entities, so collisions skip the ring around the box, and the walk through touched blocks is left out where nothing reacts; no stream in the wall test, no empty effect steps."),
    SIM_SPAWN_START("sim.spawnStart", "simspawn", true, Tier.T0, "A natural spawn that starts inside solid ground ends at the packed block number, before the block is read."),
    SIM_EAGER_SAVE("sim.eagerSave", "simsave", false, Tier.T0, "The walk over changed chunks that wait to be saved runs only when one of them may be saved, and the save every five minutes is spread over the next ticks."),
    SIM_TICK_REST("sim.tickRest", "simrest", false, Tier.T0, "Water and leaves that are due in chunks beyond the simulation distance are not asked for every tick; their chunk is due again the moment it may tick."),
    SIM_POI("sim.poi", "simpoi", true, Tier.T0, "Villagers and portals search for beds, job sites and portals only in the heights of a chunk that hold any; same finds, same order."),
    CLIENT_ANIMATE("tick.blockEffects", "clienttick", true, Tier.T0, "Client tick: of the 1334 places around the player that are asked for block effects 20 times a second only those are asked that can have one."),
    CLIENT_PACKETS("tick.packets", "clienttick", false, Tier.T0, "Client tick: everything sent to the server in one tick goes to the network thread in one piece instead of waking it for every packet."),
    CLIENT_BIOMES("tick.biomes", "clienttick", true, Tier.T0, "Client tick: the 216 biomes around the camera (sky, fog, music) are weighed again only when the camera moved or a chunk is new, and at once where there is only one."),
    CLIENT_IDLE_BLOCKS("tick.idleBlocks", "clienttick", true, Tier.T0, "Client tick: chests, signs, bells and shulker boxes at rest are passed over (their tick only moves a lid or a clapper)."),
    PARTICLE_TEAM("tick.particles", "clienttick", false, Tier.T1, "Client tick: many particles move on several cores at once; those that make sounds or other particles stay with the game thread."),
    SIM_COLLIDE("sim.collide", "simcollide", true, Tier.T0, "Moving entities collide with full blocks by closed-form arithmetic instead of building a shape object per block; same blocks, same order, bit-identical results, other shapes go through vanilla."),
    SIM_FLUID_SPREAD("sim.fluidSpread", "simspread", true, Tier.T0, "Water and lava first look whether they can flow somewhere and only then work out what would stand there; vanilla does it the other way round for every block of a lake or a sea. Same flow, far less garbage in new land with water. Steps aside when another mod changes how fluids spread."),
    BOOT_INSTANT_FANCY("boot.instantFancy", null, rip.antimatter.early.FancyTitle.DEFAULT_ON, Tier.T1, "Packs with FancyMenu: the early home screen is the pack's own FancyMenu title (layout, images, buttons, GUI scale) drawn from its layout files, shown only once a check against the real title passed for this pack (or when every element is one it draws exactly); otherwise the pack's own loading window, never the vanilla-style title."),
    BOOT_INSTANT("boot.instantHome", "instant", rip.antimatter.early.Instant.DEFAULT_ON, Tier.T1, "The home screen shows up within a second of the window, while mods still load (a white bar at the bottom shows what is left); clicks run once the game is ready. Replays a recording of this pack's real title screen, proven pixel for pixel at every hand-over, else FML's normal window."),
    BOOT_INSTANT_NAV("boot.instantNav", "instantnav", rip.antimatter.early.Instant.NAV_DEFAULT_ON, Tier.T1, "With the instant home screen: Options (video, sound, controls, mouse, language), Singleplayer (the world list) and Multiplayer (the server list, pinged) work before the mods have loaded, drawn from the game's own files; playing a world or joining a server waits with the loading bar and runs the moment the game is ready, through the real screens, which open where the player was. Options changed early are applied then, as if changed in game. Off: the picture with queued clicks."),
    BOOT_ATLAS_CACHE("boot.atlasCache", "atlascache", false, Tier.T1, "Repeat launches take each texture atlas (sprites, mip levels, layout) from a file keyed by every input (mods, resource packs and their order, mip level) instead of reading, decoding and stitching every sprite; a background check after loading compares a fresh load byte for byte and drops the cache on any difference."),
    MEM_LAZY_MODELS("mem.lazyModels", "memlazy", true, Tier.T1, "Block and item models are baked the first time something asks for them (same baker, same textures, same result) instead of all at load; anything that needs the whole model map gets it fully baked, and mods that hook the bake loop switch it off for the session."),
    SIM_CHUNK_TICK("sim.chunkTick", "simticks", true, Tier.T0, "The chunk tick loop walks only the chunks that tick (list kept until a chunk starts or stops ticking) and random ticks pick positions without objects; same chunks, same order, same draws."),
    // Worldgen parallel steps: default off until the comparison of the carver step has passed on a large modpack (other
    // mods' structure, surface and carver code on worker threads). The aquifer path passed without other mods.
    WORLDGEN_PARALLEL("worldgen.parallelSteps", "wgpar", false, Tier.T1, "New chunks build their surface and carve their caves on the worldgen worker pool, like vanilla already does for noise, instead of one at a time on the single worldgen queue. Each step still touches only its own chunk and starts after the same neighbours; steps aside when another mod changes these steps. Structure starts go to the same pool (each writes only its own chunk; the shared structure index is updated one chunk at a time)."),
    PALETTE_READS("chunks.paletteReads", "palettereads", true, Tier.T0, "Read block, fluid and biome data directly from the current chunk palette with a fast path for common storage formats. No extra copy of the world is kept."),
    CHUNK_READY("chunks.ready", "chunkready", true, Tier.T0, "Chunks from the server are unpacked on the network thread that received them; the render thread only puts them in place."),
    CLIENT_INDEX("chunks.clientIndex", "clientindex", true, Tier.T0, "Calculate client chunk grid positions with a fixed multiplier for each view distance. Every lookup still reads the current chunk."),
    CHUNK_PACK("chunks.packFast", "packfast", true, Tier.T1, "Saving a chunk compacts each section's palette through a small per thread table instead of a new 4096 entry array and a new hash palette per section: same palette list, same packed data (every 256th section also packed by vanilla and compared, any difference turns it off). Steps aside when another mod changes palette packing."),
    CHUNK_PACE("chunks.pace", "chunkpace", true, Tier.T0, "Chunks that come from the server together are put in place over the next few frames, within 20 ms, not all in one."),
    BUILD_QUEUE("chunks.buildQueue", "buildqueue", true, Tier.T0, "Threads that only build sections, nearest first, and a queue that does not look at every waiting section for each pick."),
    OWN_CHANGES("chunks.ownChanges", "buildqueue", true, Tier.T0, "Blocks you place or break are built before the land is drawn, so they are in the same frame."),
    SAME_MESH("chunks.sameMesh", "samemesh", true, Tier.T0, "A section built again that looks as before keeps its mesh: no upload, no new draw list."),
    REGION_COPIES("chunks.regionCopies", "regioncopy", true, Tier.T0, "Threads that build chunks read the blocks directly and copy them only when one changes meanwhile."),
    WORLDGEN_DENSITY("worldgen.density", "wgnoise", true, Tier.T0, "New land: where the ground is gets worked out only at the heights that need it, with the same noise and the same result."),
    WORLDGEN_DENSITY_REUSE("worldgen.densityReuse", "wgdensity", false, Tier.T1, "Reuse immutable terrain points and wrappers while one chunk is prepared. Leaves modified mapping methods alone."),
    WORLDGEN_SURFACE("worldgen.surface", "wgsurface", true, Tier.T0, "New land: the rules that choose the block (stone, deepslate, grass, sand, ore veins) are asked once per stretch of a column instead of once per block, and each stretch is written in one go. Same blocks."),
    WORLDGEN_REGION("worldgen.region", "wgregion", true, Tier.T0, "New land: the first height maps come from the packed blocks of a chunk, and the steps of a new chunk reach their neighbours without a check per block."),
    WORLDGEN_LEAN("worldgen.lean", "wglean", true, Tier.T0, "New terrain without per block objects in its rule walks: the material rules and surface rule sequences of every block are walked by index instead of a new iterator each, and each surface context keeps one lazy biome reset per block height instead of a new lambda and supplier. Same rules, same order, same lookups; a third of world generation's garbage on a potato. Steps aside when another mod changes these methods."),
    WORLDGEN_BIOMES("worldgen.biomes", "wgbiomes", true, Tier.T0, "Biomes of new chunks: one search per column above the ground instead of one for every fourth block, and the random border offsets only where two biomes meet. Same biomes. Steps aside when another mod changes the search."),
    WORLDGEN_AQUIFER("worldgen.aquifer", "wgaquifer", true, Tier.T1, "Aquifers of new chunks look up their twelve nearby aquifer centres once per aquifer grid cell instead of once per block; same centres, same comparisons in the same order, same result. Steps aside when another mod changes the aquifer."),
    // On: byte-identical to vanilla on every section of the test worlds, with a pack of 174 mods too.
    TERRAIN_MESHER("terrain.mesher", "mesher", true, Tier.T1, "Read each block and its light once and skip blocks deep in the ground. The result is the same."),
    PARTICLE_COLLIDE("particles.collide", "particlecollide", true, Tier.T0, "Particle collisions visit the same blocks with the same tests as vanilla, without the generic collision machinery (no iterator, cursor or shape allocations per particle per tick); air-only sections are skipped. Same result. Steps aside when another mod changes block collisions."),
    TICK_SPREAD("frame.tickSpread", "tickspread", true, Tier.T0, "The next pictures of moving textures are made in the frame after a game tick, not in the same one."),
    SOUND_LISTENER("sound.listener", "soundlistener", true, Tier.T0, "The sound thread hears of the camera's place 125 times a second, not in every frame."),
    SPARE_IMAGES("gpu.spareImages", "swapimages", true, Tier.T0, "Vulkan without VSync: two more pictures to draw into, so the game does not wait for the screen to let go of one."),
    MOVING_BLOCKS("render.movingBlocks", "movingblocks", true, Tier.T1, "Blocks a piston moves and falling sand keep their finished faces while the light around them stays the same."),
    NO_MARKERS("gpu.noMarkers", "vulkankeep", true, Tier.T0, "Vulkan: the graphics card no longer writes down at every pass how far it is, which only a report about a stopped driver reads."),
    CLEAN_MASK("gpu.cleanMask", "cleanmask", true, Tier.T0, "The picture that keeps water out of boats is emptied only after a boat was drawn into it, not in every frame."),
    WALK_BUDGET("terrain.walkBudget", "walkbudget", true, Tier.T0, "The walk to sections that new land opens up takes a tenth of a frame at most and goes on in the next one."),
    GRAPH_SETS("terrain.graphSets", "graphsets", true, Tier.T0, "The walk that finds visible sections gets its lists without a copy of a quarter to two megabytes each time the camera moved eight blocks."),
    PARTICLE_LIGHT("particles.light", "particlelight", true, Tier.T0, "Particles in the same block share one light lookup per particle pass (the world cannot change while particles draw). Same values as vanilla. Steps aside when another mod changes particle light."),
    TAG_BATCH("text.tagBatch", "tagbatch", true, Tier.T1, "Name tags whose screen rectangles do not overlap are drawn together: two draw calls for a whole run of tags instead of two per tag, the same pixels (proven per tag from its projected rectangle)."),
    SORT_RADIX("render.sortRadix", "sortradix", true, Tier.T0, "Large translucent buffers (1024 quads or more: text walls, translucent entities, translucent terrain resorts such as water) are ordered by a linear-time stable radix sort on the same distances: exactly the order vanilla's merge sort gives. Steps aside when another mod changes vertex sorting."),
    TEXT_LAYOUT("text.layout", "textlayout,textorder,model", true, Tier.T0, "Keep the order, layout and vertices of unchanged text, in the interface and in the world."),
    WEATHER_CACHE("render.weatherCache", "weather", true, Tier.T0, "Read the weather around you once per game tick, and leave out rain and snow outside the picture."),
    SKY_COLOR("render.skyColor", "skycolor", true, Tier.T1, "Blend sky and fog using the original arithmetic without hundreds of temporary vectors per sample. Reuse unchanged results. When a mod controls chunk access, read the biome colours again before reusing a result. Checks each effect against the original and falls back on any difference."),
    SECTION_PICK("terrain.sectionPick", "sectionpick", true, Tier.T1, "Turning the camera: which sections are in view is worked out for many at a time from plain arrays of their positions instead of one linked node, box and six-plane test each. Sections at the edge of the view still get vanilla's own test, the first passes and one in 1024 are compared with vanilla's walk."),
    WHOLE_VIEW("terrain.wholeView", "wholeview", true, Tier.T0, "Ground that Minecraft leaves out after a teleport until you have moved eight blocks: once the new sections are built, the game's own full walk over what can be seen is asked for."),
    SECTION_LISTS("render.sectionLists", "seclists", true, Tier.T1, "The two walks vanilla makes over every visible section each frame (for the few dirty ones to compile, and for the few whose mesh holds block entities) run over two short lists kept in the same order instead; the lists are rebuilt in one light pass only when the visible list or a section's flag changes. Same sections in the same order; checked against vanilla's walk every 512th use, any difference turns it off."),
    WINDOW_CLEAR("frame.windowClear", "windowclear", true, Tier.T1, "Avoid clearing the window before a full-screen copy. Keep world depth intact and use normal clears with custom presentation."),
    FRAME_GARBAGE("frame.lessGarbage", "lessgarbage", true, Tier.T1, "Per-frame work vanilla repeats for the same answer, done once: the fog type at the camera (asked 5 to 7 times a frame, each walking the near plane with new vectors and up to 11 block and fluid reads) is kept from one camera setup to the next while the camera, its world, the window and the field of view are the same (every 64th repeat compared with vanilla); render stage events make their empty pose stack only when a listener asks for one; the mob effect fog function is found by a plain loop instead of a stream per call; compileSections reuses one emptied region cache instead of a new one per frame; while nothing listens to NeoForge's per-layer HUD events, the HUD layers draw without building them (50 a frame); biome grass and foliage colours are read without a lambda and a boxed number per call; while nothing listens to NeoForge's fluid source event, a spreading fluid gets the event's default answer without the event; the occlusion graph's line of sight test toward the camera runs on plain numbers before vanilla's vector march; when the camera enters another section the view area re-places only the section columns the move gives a new place (none when only the height changed) while no section moved otherwise since; a refill of the visible section list that leaves exactly the sections the last refill left, with nothing added in between, keeps that refill's stamp, so the walks keyed on it keep their results."),
    GUI_VIGNETTE("gui.vignetteSkip", "vignette", true, Tier.T1, "Fancy graphics' full-screen vignette draw is left out while its brightness is exactly 0 (minutes in full light): it then changes no pixel's colour, only costs a screen of fill. The main target's alpha, which nothing on screen shows, keeps its value. Steps aside for mods that patch the vignette and packs that replace its shader."),
    CHUNK_LAYER_BITS("chunks.layerBits", "layerbits", true, Tier.T1, "Stores section layer membership in one word. Skips the section walk for custom layers that have never contained blocks, keeping layer setup and events. Unknown layer types or hooks keep the original walk."),
    // Opt-in: changes which path other renderers take (Flywheel instancing on in Veil packs).
    GL_FULL_CONTEXT("gl.fullContext", "fullcontext", false, Tier.T3, "Opt-in: the game window asks for the highest OpenGL core version first (4.6 down, as FML's own early window does) and only then for what the game and its mods asked for. Packs with FML's early window off and a mod that asks for 3.3 (Veil) otherwise get exactly 3.3 on NVIDIA, and renderers that look at the version take their old paths (Flywheel: no instancing). Never below the request; not on macOS."),
    CLOUDS("render.clouds", "clouds", true, Tier.T1, "Prepare the next cloud list on another processor core before it is needed."),
    // On: 0 of 4,096 chunks differ from vanilla without other mods, and with a pack of 174 mods only Lootr's own
    // container conversions differ, as they do between two serial runs.
    WORLDGEN_FEATURES("worldgen.parallelFeatures", "wgfeat", true, Tier.T1, "New chunks place their trees, ores and structure pieces on the worldgen worker pool, many chunks at once, instead of one at a time on the single worldgen queue. Chunks whose features could touch the same blocks or the same structure still go one after the other, in the queue's order, so every block comes out as in vanilla; steps aside when another mod changes these steps."),
    WORLDGEN_MORE("worldgen.moreAtOnce", "wgmore", true, Tier.T1, "New land comes in sooner: up to 16 chunks are loaded at once instead of 4, nearest first."),
    PACK_DEPTH("terrain.packDepth", null, true, Tier.T1, "With a shader pack, solid land settles its depth first and is then lit once per visible texel. Measured on the graphics card every few seconds; where it does not pay, land is drawn in one go."),
    TERRAIN_SORT_SKIP("terrain.sortSkip", null, true, Tier.T1, "Translucency resorts run only when the order can change: inside a radius proven from the quad geometry (no neighbour pair's halfway plane reachable, float rounding bounded) the resort is not scheduled at all, and a worker keeps the previous order when an O(n) check proves it is still vanilla's. Same permutation as vanilla's sort for that camera. Needs terrain.regions."),
    BUILD_ORDER("chunks.buildOrder", "buildorder", false, Tier.T0, "Section builds go to what is in view and nearest to the camera now (vanilla: new terrain in the order it was scheduled, so flying or joining fills in behind the player first); out of view work waits for work in view, cancelled builds are dropped instead of run. Only the order changes, never a mesh."),
    TERRAIN_STAGED("terrain.stagedUploads", null, false, Tier.T0, "Render thread writes into terrain region buffers (indices, meshes the worker ring could not take) never go into a buffer the GPU may still be reading: they take a range of the persistently mapped ring (GL 4.4) or, without GL 4.4, a fresh stream store (orphaning), and a GPU copy moves them. Same bytes in the same place. Needs terrain.regions."),
    TERRAIN_OLED("terrain.oled", "oled", false, Tier.T1, "OLED world: terrain is built ahead of where the view is going (turning, wider FOV, third person, movement; everything after a teleport, respawn or dimension change), so it is there before it shows, and while terrain meshes exceed a budget from the machine's video and system memory the least recently seen ones out of view give their memory back (out of the cave graph first) and are rebuilt before they show. terrain.oledIdleSeconds also lets sections the cave graph does not reach sleep on a timer (off by default: they can pop in when the graph changes). Exact: what is drawn never changes (no pixel differs). Sleeping needs terrain.regions; without chunks.buildOrder it builds ahead only with idle builders."),
    MAP_ATLAS("render.mapAtlas", "maps", true, Tier.T1, "Keep maps in shared textures, so a wall of maps is drawn together."),
    // Default off until the HUD pixel pairs on the still scene are in (the first HUD scene moved between frames).
    HUD_BATCH("gui.spriteBatch", "hudbatch", true, Tier.T1, "Reuse icons and backgrounds that did not move, and find the layer of each piece by plain numbers."),
    RENDER_CORE("render.core", "rendercore", true, Tier.T1, "Render core: every immediate draw (entities, block entities, particles, HUD, menus, text, hand, weather) keeps its vertices in one GPU arena for the session instead of a new buffer per draw, and vanilla's shader setup sends only what changed (no per-draw name lookups, no repeated uniform uploads). Same draws, same state, same order."),
    LEAF_CULL("terrain.leafCull", "leaves", true, Tier.T3, "Leaves are always see-through, with Fast graphics too, and only the outer sides of trees are drawn."),
    INDOOR_LOD("terrain.indoor", null, false, Tier.T3, "Skip hidden Distant Horizons terrain in completely enclosed spaces. Needs Antimatter Shaders installed, no active shader pack and Sky and weather visibility on. Distant details might take time to return when a wall opens."),
    OLED_SKY("oled.sky", "oledthings", true, Tier.T1, "Sky, clouds, rain and snow do no work while no sight line from the camera can reach them: a walk through the section meshes drawn this frame (straight lines only, through what each mesh leaves open) finds no way out of the world, to the cloud layer or to a rain column; rain columns outside the view are skipped too. Steps aside for mods that patch those draws."),
    OLED_PARTICLES("oled.particles", "oledthings", true, Tier.T1, "Particles no sight line can reach are not built, lit or drawn (the same proof as oled.sky while the camera is sealed in, otherwise vanilla's own terrain list on frames where it is current). Their simulation keeps running: turning takes one frame, so any of them may be seen later."),
    OLED_ENTITIES("oled.entities", "oledthings", true, Tier.T1, "On top of render.entityCull: while the camera is sealed in, entities and block entities no open block leads to are hidden in any section; hidden entities kept only for a name tag or leash (players, named mobs) draw only that, inside the same render events; renderers that play sounds or spawn particles while rendering (animation libraries) are never culled; client animation ticks of chests, shulker boxes and bells at rest (no-ops) are not run."),
    BOOT_MODEL_KEYS("boot.modelKeys", null, true, Tier.T1, "During lazy model loading, index each shared vanilla variant once while preserving the first model that owns each bake key."),
    BOOT_MODEL_PREDICATES("boot.modelPredicates", "modelpredicates", true, Tier.T1, "During model loading, parse simple multipart conditions once per block and skip empty tint property streams. Every state is still tested."),
    BOOT_RESOLVE_ONCE("boot.resolveOnce", "resolveonce", true, Tier.T1, "Model loading resolves each block state model object's parents once instead of once per block state that shares it (thousands of repeats for multipart blocks); resolution is idempotent, so the result is the same."),
    EVENTS_COMPILED("events.compiled", null, true, Tier.T1, "Hot event listener lists get a generated dispatcher: the same listeners in the same order, each called from its own call site, the cancel check read once instead of through an annotation proxy per listener per post. Any registration change makes the bus rebuild its own list, which is wrapped again."),
    EVENTS_NAME_TAGS("events.nameTags", "nameevent", true, Tier.T0, "NeoForge asks its listeners about the name tag of every entity in every frame: the name is only written out when somebody listens."),
    EVENTS_ROUTE("events.route", null, true, Tier.T1, "On top of events.compiled: listeners whose bytecode provably returns at once unless the event's key matches (render stage, GUI layer, entity class) are called only for matching keys. Unproven listeners get every event."),
    BOOT_GRID_UNION("boot.gridUnion", "gridunion", true, Tier.T1, "Build block unions one row at a time during startup. Skips empty rows and temporary callbacks."),
    BOOT_SHAPE_ONCE("boot.shapeOnce", "supportonce", true, Tier.T1, "Reuse block support checks for matching shapes while the game loads or updates world tags."),
    SIM_RECIPES("sim.recipes", "recipes", true, Tier.T1, "Recipe lookups (crafting grids, furnaces, crafters, stonecutters, smithing, and any mod that asks for a vanilla recipe type) test only the recipes whose ingredients the input can meet, in vanilla's order, instead of every recipe of the type; same answer by construction, the first lookups of every index and one in 4096 after are checked against vanilla's full scan, any difference hands back to vanilla for the session.");

    public enum Tier {
        /** Exact and invisible: timing, pacing, allocation. Default on. */
        T0,
        /** Exact by runtime proof with automatic fallback. Default on. */
        T1,
        /** Changes simulation scheduling. Default off until the determinism checker passes. */
        T2,
        /** Changes pixels. Opt-in only. */
        T3
    }

    public final String id;
    /** Package under rip.antimatter.mixin, or several separated by commas. */
    public final String mixinGroup;
    private final String[] groups;
    public final boolean defaultOn;
    public final Tier tier;
    public final String description;

    /** Live switch, read on hot paths. Written by Config at startup and by Guard on failure. */
    volatile boolean on;
    /** The switch as it was when the mixin plugin started deciding groups (config, safe mode and compat applied). */
    private boolean atStart;
    private static volatile boolean snapshotTaken;

    Feature(String id, String mixinGroup, boolean defaultOn, Tier tier, String description) {
        this.id = id;
        this.mixinGroup = mixinGroup;
        this.groups = mixinGroup == null ? new String[0] : mixinGroup.split(",");
        this.defaultOn = defaultOn;
        this.tier = tier;
        this.description = description;
        this.on = defaultOn;
    }

    public boolean on() {
        return on;
    }

    /** The first of its groups is the feature's own; the others are patches of its neighbours it needs too. */
    public boolean mainGroup(String group) {
        return groups.length > 0 && groups[0].equals(group);
    }

    /** Whether the mixin package {@code group} belongs to this feature. */
    public boolean ownsGroup(String group) {
        for (String g : groups) {
            if (g.equals(group)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Switches a render feature whose hooks check the live switch on every call (the benchmark switches frame
     * generation off while it runs). Never turns on a feature that cannot be on now (failed, compat, mixins not in).
     */
    public void labSwitch(boolean value) {
        if (value && !canTurnOnNow()) {
            return;
        }
        on = value;
    }

    /**
     * Freezes the switches the mixin groups are decided on. Mixin asks lazily, whenever a target class loads, which
     * can be long after startup (world classes load on the first join); deciding from the live switch would apply
     * half a group when the player flipped a switch, or Guard failed a feature, in between. Called once by the mixin
     * plugin after the config and the compat rules; later calls do nothing.
     */
    public static synchronized void snapshotStart() {
        if (snapshotTaken) {
            return;
        }
        for (Feature f : values()) {
            f.atStart = f.on;
        }
        snapshotTaken = true;
    }

    /** Whether this feature's mixin group is (or will be) applied this session. */
    public boolean onAtStart() {
        return snapshotTaken ? atStart : on;
    }

    /**
     * Whether the live switch may be turned on now: its mixins are in (or it has none) and nothing switched it off
     * for the session (a failure, a compat rule, a failed self-test).
     */
    public boolean canTurnOnNow() {
        return (mixinGroup == null || onAtStart() || Live.ready(this)) && !Guard.blocked(this);
    }
}
