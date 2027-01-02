# Antimatter changelog

## Next version | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- 26.4.1 with Fabric: Essential has its buttons, icons and everything else again. Antimatter's start window opened before Essential had added its patches, and then none of them went in. It waits for mods like that now. ([#11](https://github.com/vancevoj/antimatter/issues/11))
- 26.4.1: the main menu is there from the first moment next to other mods too, Essential included, and it works while the game still loads. Antimatter shows it as it was at the last start, with the buttons of the other mods. The first start after you change your mods has the loading screen. Next to Essential the window also opens about a second sooner.
- New setting Zoom, off by default, under Effects & GUI. Normal brings everything four times as close while you hold the key, as you know it from OptiFine. With Scroll you hold the key and zoom with the mouse wheel. Your hands are hidden meanwhile. Cinematic Zoom beside it makes the camera follow the mouse slowly while you zoom, and can be turned off. The key is C, and you can change it in Controls.
- New setting Land Fog beside Land Distance: how thick the fog over Distant Land is, from OFF to 200%. 100% is as before.
- Distant Land, looked at closely: with the zoom, a spyglass or any other narrow field of view, the land you look at is made of single blocks, as far as a block can be seen at all, whatever Land Detail is set to. It gets sharp within a few seconds. Everything around it stays as it is, so without a zoom nothing costs more than before.
- Zoom in on a place you have been to and its real chunks are drawn, from any distance Distant Land reaches: everything you built, every plant and fence, with the light it has there and with flowing water, lava and fire. Nothing in them runs, they are only looked at, and a moment after the zoom they are gone again. In worlds of your own, because only there the chunks are on your computer.
- Distant Land from the seed is much closer to what the game makes there: every block on top of the ground comes from Minecraft's own rules, so windy hills have their gravel, old woods their podzol, badlands their bands and pillars, and snow ends where it does in the game. Frozen seas have icebergs, swamps their shallow water. Borders between biomes lie exactly where they will be. Making the land takes no longer than before, and land computed by older versions is painted again once.
- Distant Land, looked at closely: bamboo is stems with leaves and no longer a green pillar, and a slope of grass over stone has its earth between the two.
- New setting Discord Status, off by default, under Effects & GUI: your friends on Discord see that you play with Antimatter, whether you are in the menus, in singleplayer or in multiplayer, the version and for how long. It never shows which server or world.
- Antimatter speaks Spanish when Minecraft does, for Spain and for every country in Latin America: all settings with their explanations, the benchmark, the capes, the notices and the menus before the game has loaded.
- The Benchmark asks how it went before it sends a result. Write what was great and what was horrible: every comment is read and helps to improve Antimatter faster. The report also says which garbage collector Java used, and where an error was when a feature has switched itself off.
- 1.21.1: Distant Land checks at the start whether the graphics card can draw it the quick way, and takes a plainer one where it cannot. On a GeForce 210 nothing of it was to be seen without a shader pack. ([#18](https://github.com/vancevoj/antimatter/issues/18))
- The view turns in whole steps of the mouse again, as in Minecraft. With a mouse that reports less often than your screen shows pictures, Antimatter spread its movement over the frames, and a server saw turns that no mouse can make.
- Next to Singleplayer Jitter Fix, a server no longer sets you back every few seconds. Both mods set the clock of the game, and together it ran a little too fast. Antimatter leaves the clock to Minecraft when that mod is installed, and next to every other mod that sets it. ([#23](https://github.com/vancevoj/antimatter/issues/23))
- NeoForge 1.21.1: no more crash next to No Man's Land and other mods that look at one model while they change another. ([#25](https://github.com/vancevoj/antimatter/issues/25))
- 1.21.1 on Android and wherever else the graphics driver has less than OpenGL 3.2: the game starts. Everything of Antimatter that talks to the driver itself stays off there, and what works on the processor goes on. ([#33](https://github.com/vancevoj/antimatter/issues/33))
- 26.4.1 with a launcher that starts the game on the G1 garbage collector, as most of them do: the memory is cleaned up half as often, and the slowest frames on a flight over new land are a third shorter. This was on 1.21.1 only.
- NeoForge 1.21.1 on Linux and macOS, on processors with up to four threads: Antimatter changes the garbage collector only where the computer has enough memory for it. The other one takes about half as much memory again, and with a limit of 6 GB on a computer with 8 GB hardly anything was left for the system.
- New land no longer ends the world with "Exception chunk generation/loading" in rare cases. Antimatter makes several chunks at the same time, and a table of Minecraft that is filled at its first use could be read half full when two of them had a village.
- Distant Land: where the chunks around you end in clear water, the edge of the distant sea below it is soft along its whole length. Every block there had the brightness of its own depth, which made light and dark bars. ([#31](https://github.com/vancevoj/antimatter/issues/31))
- 26.4.1: a torch or lantern in the hand lights the land again with LambDynamicLights and other mods like it, and the faster chunk building stays on beside them. ([#31](https://github.com/vancevoj/antimatter/issues/31))

## Next version | Minecraft 26.3, for NeoForge, Fabric and without a mod loader

- The first version for 26.3. It has everything that 26.4.1 has, except Improved Fog and DXGI Present, which Minecraft 26.3 does not have. Antimatter's own way to build chunks and a part of the faster world generation are not in it yet.

## Next version | Minecraft 1.20.1, for Forge, Fabric and without a mod loader

The first files for 1.20.1. This is what is new since its source code came out.

- The mouse turns the camera again. On some computers it did nothing in the world while its buttons and the menus worked. ([#26](https://github.com/vancevoj/antimatter/issues/26))
- Distant Land checks at the start whether the graphics card can draw it the quick way, and takes a plainer one where it cannot. On a GeForce 210 nothing of it was to be seen without a shader pack. ([#18](https://github.com/vancevoj/antimatter/issues/18))
- New setting Land Fog beside Land Distance: how thick the fog over Distant Land is, from OFF to 200%. 100% is as before.
- Distant Land, looked at closely: with the zoom, a spyglass or any other narrow field of view, the land you look at is made of single blocks, as far as a block can be seen at all, whatever Land Detail is set to. It gets sharp within a few seconds. Everything around it stays as it is, so without a zoom nothing costs more than before.
- Zoom in on a place you have been to and its real chunks are drawn, from any distance Distant Land reaches: everything you built, every plant and fence, with the light it has there and with flowing water, lava and fire. Nothing in them runs, they are only looked at, and a moment after the zoom they are gone again. In worlds of your own, because only there the chunks are on your computer.
- Distant Land from the seed is much closer to what the game makes there: every block on top of the ground comes from Minecraft's own rules, so windy hills have their gravel, old woods their podzol, badlands their bands and pillars, and snow ends where it does in the game. Frozen seas have icebergs, swamps their shallow water. Borders between biomes lie exactly where they will be. Making the land takes no longer than before, and land computed by older versions is painted again once.
- Distant Land, looked at closely: bamboo is stems with leaves and no longer a green pillar, and a slope of grass over stone has its earth between the two.
- New land no longer ends the world with "Exception chunk generation/loading" in rare cases. Antimatter makes several chunks at the same time, and a table of Minecraft that is filled at its first use could be read half full when two of them had a village.
- New setting Zoom, off by default, under Effects & GUI. Normal brings everything four times as close while you hold the key, as you know it from OptiFine. With Scroll you hold the key and zoom with the mouse wheel. Your hands are hidden meanwhile. Cinematic Zoom beside it makes the camera follow the mouse slowly while you zoom, and can be turned off. The key is C, and you can change it in Controls.
- New setting Discord Status, off by default, under Effects & GUI: your friends on Discord see that you play with Antimatter, whether you are in the menus, in singleplayer or in multiplayer, the version and for how long. It never shows which server or world.
- Antimatter speaks Spanish when Minecraft does, for Spain and for every country in Latin America: all settings with their explanations, the benchmark, the capes, the notices and the menus before the game has loaded.
- New setting Anti-Aliasing, under Display: land in the distance, most of all snow, no longer flickers or looks coarse while you move. Every picture is joined with the ones before it. Default and Best Graphics turn it on with a graphics card of its own, Performance leaves it off because it costs a little. It works with Antimatter Cinema and Antimatter Vivid too, other shader packs bring their own.
- New setting Color, under Effects & GUI: Antimatter's menus, its loading screen and Stats in any color instead of white. Click one of ten, or type a hex code. It is seen at once, and also in all of Minecraft's menus if Theme in All Menus is on.
- Best Graphics reaches the refresh rate of your monitor in a few seconds, also with shaders and Distant Land. When frames are late the picture gets a little smaller for a moment and is enlarged and sharpened, and it has every pixel again as soon as there is time. Shader packs keep their shadows, which they lost before.
- Best Graphics: every setting it adjusts has a lock. Change a setting and it stays as you set it, while everything else keeps adjusting around it. Click a lock to keep a value or to give it back, or use Unlock All. If you lock Max Framerate, Best Graphics aims at that instead of your monitor.
- Show FPS on the first page now switches between Off, FPS and Stats. Stats is the overlay that was called Performance.
- Video Settings are easier to read: more room below the presets and a line that says what the chosen one does. Clouds are on the Graphics page, Particles on Effects & GUI, and every page has clear sections. The menu before the game has loaded shows the same settings and the same names as the game.
- Distant Land: ice has the same color as the ice of the chunks around you, with and without shader packs.
- Distant Land: the outer islands of the End no longer disappear when you stand low on the main island.
- Distant Land: trees on floating islands high above water no longer have a thin green line below them.
- Distant Land: where the chunks around you end in clear water, the edge of the distant sea below it is soft. ([#31](https://github.com/vancevoj/antimatter/issues/31))
- Distant Land takes itself back in one step when it costs too much, and its edge glides to the new distance, so mountains no longer vanish from one moment to the next.
- The Benchmark measures which mods take the time in each test and says what helps most. It asks how it went before it sends a result: every comment is read and helps to improve Antimatter faster.
- The view turns in whole steps of the mouse, as in Minecraft.
- Next to Singleplayer Jitter Fix, a server no longer sets you back every few seconds. Both mods set the clock of the game, and together it ran a little too fast. Antimatter leaves the clock to Minecraft when that mod is installed, and next to every other mod that sets it. ([#23](https://github.com/vancevoj/antimatter/issues/23))
- No more crash next to mods that look at one model while they change another, and next to mods that change the color of grass, leaves and water in the same place.
- On Android and wherever else the graphics driver has less than OpenGL 3.2 Antimatter leaves the drawing to Minecraft, and what works on the processor goes on.
- An active sculk sensor no longer makes the walls around it shine while everything else is dark.
- The FPS overlay counts uneven frames right.
- When only Antimatter was updated and Antimatter Shaders is too old for it, Forge and Fabric say so at the start. Update both together.

## Next version | Minecraft 1.12.2, 1.8.9 and 1.7.10, for Forge and without a mod loader

What is new since their source code came out.

- New setting Zoom, off by default, under Effects & GUI. Normal brings everything four times as close while you hold the key, as you know it from OptiFine. With Scroll you hold the key and zoom with the mouse wheel. Your hands are hidden meanwhile. Cinematic Zoom beside it makes the camera follow the mouse slowly while you zoom, and can be turned off. The key is C, and you can change it in Controls.
- Distant Land, looked at closely: with the zoom or any other narrow field of view, the land you look at is made of single blocks, as far as a block can be seen at all, whatever Land Detail is set to. It gets sharp within a few seconds. Everything around it stays as it is, so without a zoom nothing costs more than before.
- Zoom in on a place you have been to and its real chunks are drawn, from any distance Distant Land reaches: everything you built, every plant and fence, with the light it has there and with flowing water, lava and fire. Nothing in them runs, they are only looked at, and a moment after the zoom they are gone again. In worlds of your own, because only there the chunks are on your computer.
- Distant Land from the seed has Minecraft's own blocks on top: stone and gravel on windy hills, podzol, the layers of a mesa, sand and gravel below water, snow and ice where it is cold. Every block has the color of its picture and no longer that of a map, and high walls are stone below their earth. Making the land takes no longer than before.
- New setting Land Fog beside Land Distance: how thick the fog over Distant Land is, from OFF to 200%. 100% is as before.
- Distant Land finds out what it costs on your graphics card and takes itself back where it is too much. Its edge glides to the new distance, so mountains no longer vanish from one moment to the next.
- Distant Land: where the chunks around you end in clear water, the edge of the distant sea below it is soft. Trees on floating islands no longer have a green line below them, and ice has its real color.
- The view turns in whole steps of the mouse, as in Minecraft. Antimatter spread its movement over the frames, and a server saw turns that no mouse can make.
- With Distant Land on, a lake at the edge of the loaded chunks no longer turns off the faster chunk building until the next start (1.8.9 and 1.7.10).
- New setting Color, under Effects & GUI: Antimatter's menus, its loading screen and Stats in any color instead of white. Click one of ten, or type a hex code. It is seen at once, and also in all of Minecraft's menus if Theme in All Menus is on.
- Best Graphics: every setting it adjusts has a lock. Change a setting and it stays as you set it, while everything else keeps adjusting around it. Click a lock to keep a value or to give it back, or use Unlock All. If you lock Max Framerate, Best Graphics aims at that instead of your monitor.
- Best Graphics holds the refresh rate of your monitor, or your Max Framerate, about 15 seconds after you join a world, also with shaders and Distant Land on a small graphics chip. It lowers what costs most first.
- Show FPS on the first page switches between Off, FPS and Stats, the overlay that was called Performance.
- Video Settings have clear sections on every page and a line below the presets that says what the chosen one does.
- New setting Discord Status, off by default, under Effects & GUI: your friends on Discord see that you play with Antimatter, whether you are in the menus, in singleplayer or in multiplayer, the version and for how long. It never shows which server or world. On 1.7.10 it works on Windows.
- The Benchmark asks how it went before it sends a result. Write what was great and what was horrible: every comment is read and helps to improve Antimatter faster.
- Antimatter speaks Spanish when Minecraft does, for Spain and for every country in Latin America: all settings with their explanations, the benchmark, the capes, the notices and the menus before the game has loaded.

## 0.6.4 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- Distant Land: floating islands, sky builds and bridges hang in the air in the distance, with the land below them. Until now everything thicker than four blocks was drawn as a pillar down to the ground, and thinner things were missing. Pillars that are already stored disappear when you come near them once. ([#10](https://github.com/vancevoj/antimatter/issues/10))
- Distant Land: overhangs, arches, cliff shelves and islands above each other hang in the air too, and the ground goes on below them. They were walls and towers, most of all in amplified worlds. It is dark under them, as in the game.
- Distant Land: land you have not been to is shaped the way the game will make it. In an amplified world 96 percent of it is within one block of the height you find there (75 percent before), and the floating islands of such a world can be seen from afar.
- Distant Land: cliffs keep their edge in the distance, light woods no longer turn into meadows, trees over a cliff are no green towers, and high walls no longer have snow or grass mixed into all of their height.
- Distant Land: these shapes are there on every detail level, on Low for about the first thousand blocks. Ultra shows single blocks 38 percent farther than before, and costs more for it.
- Frame Generation: the picture no longer freezes when the graphics card is the limit. Every real frame that was not finished in time was replaced by the next one, so none of them reached the screen. If nothing should ever be shown for a second again, Frame Generation turns itself off. ([#12](https://github.com/vancevoj/antimatter/issues/12))
- Fabric: Essential works next to Antimatter, and so do other mods that add their patches late. Antimatter loaded a class of the game before they had their turn. ([#11](https://github.com/vancevoj/antimatter/issues/11))
- Video Settings: in a small window, such as the one the game starts with, the presets keep their full size. They were squeezed into one row.
- Max Framerate goes up to 1000: in tens to 500, then in steps of 25. Unlimited stays at the end.
- The Benchmark says in its result and its report which preset was on.
- Fabric 1.21.1: no more crash next to mods that carry Porting Lib. Both gave the game methods of the same names, and Java calls neither then.
- World generation: when another mod has kinds of features or structures of its own, they are placed one after the other again, as in the game. Antimatter places those of several chunks at once, which gives exactly the same land with the game's own kinds, but code of other mods may not be made for it.
- Immersive Portals and BrokenPortals work next to Antimatter. With Immersive Portals the game crashed at the start, with BrokenPortals ice, colored glass and tinted glass disappeared while a portal was in view ([#14](https://github.com/vancevoj/antimatter/issues/14)). These mods draw the world once more for every portal in view, so the parts of Antimatter that count on one view in a frame leave the drawing to the game while one of them is installed. Loading, lighting, ticks and memory stay as fast.
- The files for Minecraft 26.4.1 also run on Minecraft 26.4, on Fabric and on NeoForge (26.4.0.34-beta or newer).
- Best Graphics reaches the refresh rate of your monitor in a few seconds, also with shaders and Distant Land. When frames are late the picture gets a little smaller for a moment and is enlarged and sharpened, and it has every pixel again as soon as there is time. Shader packs keep their shadows, which they lost before.
- Best Graphics: every setting it adjusts has a lock. Change a setting and it stays as you set it, while everything else keeps adjusting around it. Click a lock to keep a value or to give it back, or use Unlock All. Before, any change turned the preset into Custom. If you lock Max Framerate, Best Graphics aims at that instead of your monitor.
- New setting Anti-Aliasing, under Display: land in the distance, most of all snow, no longer flickers or looks coarse while you move. Every picture is joined with the ones before it. Default and Best Graphics turn it on with a graphics card of its own, Performance leaves it off because it costs a little. It works with Antimatter Cinema and Antimatter Vivid too, other shader packs bring their own.
- New setting Color, under Effects & GUI: Antimatter's menus, its loading screen and Stats in any color instead of white. Click one of ten, or type a hex code. It is seen at once, and also in all of Minecraft's menus if Theme in All Menus is on.
- Show FPS on the first page now switches between Off, FPS and Stats. Stats is the overlay that was called Performance.
- Video Settings are easier to read: more room below the presets and a line that says what the chosen one does. Clouds are on the Graphics page, Particles on Effects & GUI, and every page has clear sections.
- Distant Land: ice has the same color as the ice of the chunks around you, with and without shader packs. A straight line showed where one ended and the other began.
- Distant Land: the outer islands of the End no longer disappear when you stand low on the main island. ([#17](https://github.com/vancevoj/antimatter/issues/17))
- Distant Land: trees on floating islands high above water no longer have a thin green line below them. It went down to the water and was gone when you came closer. Land that is already stored is right at once too.
- Distant Land takes itself back in one step when it costs too much, and not in many over 20 seconds. Its edge glides to the new distance, so mountains no longer vanish from one moment to the next. What it costs is measured with fewer frames.
- Video Settings show the name and the installed version of Antimatter in small text at the bottom left.
- 26.4.1 with Fabric API and any other mod: new chunks are unpacked beside the picture again. One of Fabric API's own patches had switched that off, although it has nothing to do with it.
- The Benchmark writes down the right render distance on 26.4.1.
- NeoForge 1.21.1: no more "Unknown dependency override target with id klf" at the start when KotlinLangForge is installed. Antimatter asked NeoForge to sort it behind itself, but it is a library and NeoForge does not sort those.
- New setting Loading Screen Fade, off by default, under Effects & GUI: the loading screen of a resource pack, also of one from a server, fades in and out as in Minecraft. Off closes it the moment loading is done, as before. The start of the game stays as quick as it is.
- The Benchmark measures which mods take the time in each test, and for a game that is slow or stutters its result says what helps most: more memory, a mod that is in the way, other programs, the graphics driver or a lower Render Distance. The report also has the free memory of the computer and how often a long frame waited for the screen.
- 26.4.1: the game no longer crashes now and then while it loads shaders, at the start or when a server sends a resource pack. Antimatter read past the end of a text there. ([#20](https://github.com/vancevoj/antimatter/issues/20), [Shaders #10](https://github.com/vancevoj/antimatter-shaders/issues/10))
- 1.21.1: the game starts again next to Petrol Parks, and next to every other mod that changes the color of grass, leaves and water in the same place. ([#21](https://github.com/vancevoj/antimatter/issues/21))
- 26.4.1: the keys of Antimatter Shaders stay as you set them after a restart. Set them once more after this update, the old file no longer has them. ([#22](https://github.com/vancevoj/antimatter/issues/22))
- When only Antimatter was updated and Antimatter Shaders is too old for it, the game says so at the start. Update both together.
- Accelerated Rendering is named at the start among the mods that do the same job as Antimatter.
- 1.21.1: GGTU's frame generation no longer turns itself off next to Antimatter. It uses more textures at once than Minecraft keeps track of and counted on Iris to make room for them. Antimatter does that now. Leave it off together with a shader pack for now: your hand and the animals are not drawn in the right place then. ([#16](https://github.com/vancevoj/antimatter/issues/16))
- An active sculk sensor no longer makes the walls around it shine while everything else is dark. Minecraft gives the blocks beside a block that glows by itself its full brightness, now they get the light it really gives. This helps without shaders too.
- The FPS overlay counts uneven frames right. With VSync on 1.21.1 it could show 22 percent less than there really were, although the screen got a new picture every time.

## 0.6.3 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- New presets: Performance, Default and Best Graphics, with a small button for Custom. Default is what a new player starts with. It looks like normal Minecraft and draws every picture in full size. In a test, less than 3 in 100 pixels could be told apart from Minecraft without Antimatter, nearly all of them inside trees.
- Upscaling is off in Default and in Best Graphics. Only Performance, which was High FPS before, still uses it where it helps. If you had High FPS, you are on Performance now and nothing changes.
- Best Graphics draws every picture in full size and all leaves of a tree. If your computer is too slow for that, it leaves out the hidden leaves.
- The first start leaves your graphics and distances alone if you have played there before or a modpack brought its own. Before, it could raise the render distance of a modpack.
- New setting Player List Star, off by default. It shows a star in the player list in front of everybody who plays with Antimatter and has it on too. For this the game sends a scrambled form of your account ID to vancevoj.com when you join a server, and of the IDs of the players in the list when you look at it: no names, no token, no server address. While it is off nothing is sent, and when you turn it off your entry is deleted.
- Large modpacks: FerriteCore and ModernFix can stay. Antimatter told you to remove them, but packs with hundreds of mods need the memory they save. Without them All the Mods 10 did not fit into 6 GB, and frames came seconds apart. With both and Antimatter it needs slightly less memory than before.
- If the memory of the game is full, Antimatter says so and how much to allow in your launcher.
- Ships from Sable and Create Aeronautics no longer crash the game on 1.21.1. ([#3](https://github.com/vancevoj/antimatter/issues/3))
- With the mod Kerria, new letters in menus came out blank or as noise on 1.21.1. Fixed. ([#3](https://github.com/vancevoj/antimatter/issues/3))
- Distant Land is finer on every computer. It gets finer first and only then reaches farther, and it starts finer than before.
- Distant Land from a server no longer has holes when you fly very fast. ([#7](https://github.com/vancevoj/antimatter/issues/7))
- On NeoForge 26.4.1, a parrot no longer crashes the game on servers without NeoForge, such as Paper. This happened without Antimatter too. ([#6](https://github.com/vancevoj/antimatter/issues/6))
- If the file of Antimatter Shaders is for another mod loader, Antimatter says so and which one you need. Until now a button for shader packs was there for a moment and disappeared. ([Antimatter Shaders #3](https://github.com/vancevoj/antimatter-shaders/issues/3))
- Copying the picture of a benchmark no longer starts PowerShell on Windows or a script on macOS. Antimatter uses the clipboard of the system directly.
- From your Benchmark reports: in Performance, the weakest integrated graphics may draw a smaller picture on small screens too, but only while they are the limit.
- From your Benchmark reports: Best Graphics starts much lower on integrated graphics and goes up from what it measures. On a Mac from 2012 it began with 18 chunks. ([#2](https://github.com/vancevoj/antimatter/issues/2))
- On 26.4.1 with OpenGL, moving textures such as water and fire are drawn in one step on Intel graphics too. Until now this was switched off there.
- What has changed for shader packs is in the [changelog of Antimatter Shaders](https://github.com/vancevoj/antimatter-shaders/blob/main/CHANGELOG.md).

## 0.6.2 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- Distant Land has real trees. Near the real chunks a crown hangs over its trunk with ground and shade below, farther away a tree is dark below its crown. Leaves and bark show the game's own textures.
- Distant Land: with detail on High and Ultra, the ground behind the real chunks shows its textures, and hillsides have layers: grass or snow hangs over earth, with stone below. Auto shows them on graphics cards that have room for it.
- Distant Land: far snow does not flicker any more, and cliffs have no white dots.
- Other performance mods no longer stop the game. On 1.21.1 with NeoForge, Antimatter refused to start next to Sodium, Lithium, FerriteCore and others. Now every version and mod loader starts with them, and at every start a message names each of these mods and what it does to Antimatter. They slow Antimatter down and the game may break, so it is still best to remove them.
- Steadier frames on processors with four threads or fewer, found through your Benchmark reports. Minecraft leaves its own thread without priority there, and too much background work ran beside it, so the picture had to wait. On a test computer limited to two cores with four threads, the 1% low in the Benchmark is about twice as high in flight, and more than half as high again in new land and next to many mobs.
- 26.4.1 on old Macs: the game could end at the start without an error, while Minecraft opened Vulkan. Macs from before 2013 now begin with OpenGL, and any Mac on which a start ended that way does so from the next start on. If you choose Vulkan in Video Settings yourself, an old Mac tries it.
- For mod developers: the Fabric files work in a development environment with Fabric Loom, also with Mojang's names.

## 0.6.1 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- F3 looks like Minecraft's own again, also its graphs. Antimatter has one short section there: frame rate, frame time, chunks and mobs, your preset, and Render Scale and Distant Land when they are in use.
- Antimatter is for the player's game only. In the mods folder of a server it does nothing now. Servers have their own plugin: Antimatter Server for Calcite.

## 0.6.0 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- Video Settings open on a new page, Basic. It has the presets and the settings everybody knows, each explained in one plain sentence. Effects and GUI share one page now, and Advanced is the small button at the right end. The search says on which page a setting is.
- "Defaults for This Device" is gone, because the preset High FPS does the same with one click.
- New: three presets, High FPS, Best Graphics and Custom. High FPS is what you had so far. Best Graphics matches the refresh rate of your monitor and keeps your settings as high as possible while you play. Distant Land is your own choice: no preset switches it on or off or changes its settings. If it is on, Best Graphics counts what it costs. With Antimatter Cinema and Antimatter Vivid it chooses the quality of the pack as well. As soon as you change a setting of a preset yourself, Custom lights up and everything stays as you have it. A click on Custom brings back your own settings from before a preset.
- New loading screen in place of the red one with Mojang's logo: small signs fall like rain and write the Antimatter star square by square, over a thin bar that shows how far loading is. You see it with F3+T, when you change resource packs, and at a start that cannot show the title screen right away. Loading Screen on the page Effects & GUI brings Minecraft's back. If another mod changes the loading screen, that one stays.
- 26.4.1: a shader pack appears up to five seconds sooner when you join a world with shaders on, or switch them on before you have turned around.
- Chunks that arrive together are put in place over the next few frames instead of all in one, on 26.4.1 and 1.21.1.
- 26.4.1: the hitch when you open the creative inventory for the first time is about three times shorter, now also beside Fabric API.
- 26.4.1 on NeoForge: the game could stand still for good when several kinds of animals you had not seen before came into the picture at the same moment. All versions since 0.5.0 had this fault, it is repaired.
- 26.4.1: a little less work for the graphics card in every frame.
- Distant Land: no more holes in the ground after you lower the render distance.
- Distant Land: trees in the snow are white on top and dark at the sides, like the real ones. Before, snow and leaves were one pale green colour.
- Distant Land: steep cliffs far away show stone and earth like the real ones, ice spikes are blue, and snowy slopes have the shadow of their steps.
- 1.21.1: with VSync on, every frame begins at an even pace, right after the picture before it is on the screen. Before, as in Minecraft itself, two frames often began close together and the next one came late.
- 1.21.1 on NeoForge: when Antimatter asks you to remove mods it already replaces, it names all of them at once, also the add-ons that cannot run without Sodium. Before, some came up one after the other at the next starts.
- 1.21.1: water and lava at rest no longer make the game work out where they could flow. That made a lot of garbage in new land with water, and Java has to stop the game to clear it: on a test flight over such land it did so 40 percent less often.
- 1.21.1: leaving the game from a world no longer writes a line into the log that says the server is days behind.
- 1.21.1 on Fabric and without a mod loader: fixed a rare crash while new land with structures was made.
- 1.21.1 on Fabric and without a mod loader: structure files from older versions that the game has to upgrade are kept on disk, so it does not upgrade them again at every start. Until now this only worked on NeoForge.

## 0.5.20 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- 1.21.1, with Antimatter Shaders 0.4.7 or newer: switching a shader pack on no longer freezes the game. The first time it stood still for more than ten seconds; now the old picture goes on until the pack is ready. A pack that was never used before can stutter for a few seconds.
- Distant Land stays when a shader pack is switched on or off. Before, every switch threw all of it away: it was read or computed again, and the search for the distance and detail this computer can have began anew. On graphics cards with room for it, switching back shows the land at once.
- F11 works from the first picture on while the game starts, also while mods load, and so does the fullscreen switch in the early Video Settings. Your own key for it counts. The game keeps what you chose, and the window comes back in its old size and place.
- 1.21.1 on NeoForge: a click on Quit Game right after the start is no longer lost.

## 0.5.19 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- Distant Land is off until you turn it on, on every computer. Before, the first start turned it on by itself on most computers with a graphics card. Turned on, its distance, detail and speed start on Auto. If you have it on already it stays on; Defaults for This Device turns it off.

## 0.5.18 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- Distant Land: hills keep their green. Before, a grassy hill turned brown where the real chunks end, because its sides were drawn as bare earth. Steep sides show more earth now, gentle ones less, as in the real land.
- Distant Land: snow shows what it lies on, earth in the plains and stone on mountains. Before, snowy mountains had brown sides.
- 1.21.1 on Fabric with Fabric API: Distant Land in the End shows islands nobody has been to again.

## 0.5.17 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- 1.21.1 on Fabric with Fabric API: with a shader pack, grass and leaves around you were drawn nearly black. That is repaired. The same mistake could switch Antimatter's chunk builder off with a pack, which cost speed; it stays on now.
- 1.21.1: after a teleport no piece of the ground is missing any more until you move. Minecraft itself has this fault.

## 0.5.16 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- 26.4.1 on Fabric: 0.5.15 crashed the game when a creative player opened the inventory next to Fabric API or other mods ("Creative mode tab has no page"). That is repaired. The tabs are only prepared ahead now where neither Fabric API nor another mod works on them.
- 26.4.1 on NeoForge: quitting while a shader pack is built, or in its first frames, no longer counts as a crash at the next start.

## 0.5.15 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- 26.4.1: the first inventory, the creative tabs and the first menus in a world open without a hitch. What they need is prepared beside the game once the land around you stands; a mistake had switched that off since 0.5.0. On a laptop with Intel graphics the longest frame at the first inventory is more than three times shorter, and the 1% low there is 90 percent higher.
- Screenshots and the picture of a new world in the world list are read from the graphics card beside the frames. On Intel graphics that was one long frame a moment after joining a new world.
- Leaving a world gives its memory back at once. Before, the last world stayed in memory in the menu.
- Distant Land: woods have their trees from the first moment, also where you have never been. Before, a biome you had not seen yet was drawn bare and stayed bare in that world. Worlds you already have are painted again in the background; what you have seen yourself stays as it is. Biomes of mods get their trees as soon as you have seen the biome once.
- Distant Land: woods in the snow have their trees. Before, the snow on a tree was taken for the ground, and those woods had hardly any.
- Distant Land: no more small holes to the sky under trees where the real chunks end.
- Distant Land: on slow computers the coarse land makes room for finished chunks after about two seconds at the latest, before it could take over ten.

## 0.5.14 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- 26.4.1, defaults for more frames: Texture Filtering and Improved Fog are off at the first start and after Defaults for This Device. On an RTX 4060 at 2560x1440 that gives 21 and 6 percent more frames, each measured by itself; they look the same in play. What you have set yourself stays.
- Benchmark: the report also says how often the graphics card was the limit, how long the game's own thread worked, what the long frames waited for, and which defaults you have changed. As before it is only sent when you click Send Result.
- Distant Land in superflat worlds: there is land beyond the render distance now, at the height of the world's layers and with its water. Before, these worlds had none.
- 1.21.1, Distant Land: no more band of sky between the last chunks and the far land. It came and went while you stood still, mostly where no water was in view.
- Your settings are safe when the disk is full, when the game is ended while it saves them, and when two games run in one folder. Before, each of these could empty the settings file.

## 0.5.13 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- Fast Rendering, with Antimatter Shaders 0.4.4 or newer: three smaller sizes, 40, 33 and 25 percent.
- Defaults for more frames: the first start and Defaults for This Device never choose more than render distance 12 and simulation distance 10, and shorter distances than before on every class of computer. Distant Land keeps its own reach. What you have set yourself stays.
- 1.21.1: Fancy clouds leave out two thirds of their faces, the ones that other cloud faces always hide.

## 0.5.12 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- Distant Land with shader packs that have clear water: no more light strip and brown band where the real sea floor ends. The far sea floor has the depth and the color of the real one.
- Distant Land: no more small holes of a few blocks beside single trees at the edge of a piece of land.
- Cape Physics: capes hang and move like cloth now. They follow every turn from the shoulders down, open in a jump and settle softly, and they stay clear of the body, the arms, the legs and armor.

## 0.5.11 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- Menus: a button keeps its dark ground and its white words under the mouse. The corners outside are there at once, and inside a soft light opens from the middle and dissolves into small squares towards the edges.
- 26.4.1 with NeoForge on Linux: the menus answer to a click at once while the game loads. Before, a click could wait for two seconds.
- The picture that Copy Screenshot makes after a benchmark shows the new logo in its full brightness.

## 0.5.10 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- 26.4.1: clicking about in the menus while the game still loads no longer brings up the Mojang loading screen. A click that came just as a menu opened stopped the early menus.
- 26.4.1: buttons make their click sound from the start, also before the game has loaded its own sounds, with the volume you have set.
- 26.4.1: what you have typed into a search box and how far a list is scrolled stay as they are while the game takes over.
- New logo: the same star, white and glowing on black.

## 0.5.9 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- Calmer menus in the same style. What the mouse is over turns white at once, with a few small dots along its edge. The glow is about half as strong, and nothing moves by itself any more.
- New hardware is recognized. The recommended settings follow a new graphics card, processor or memory, but nothing you have set changes: they are applied on the very first start, and when you click Defaults for This Device.
- The free cape is worn once an email address is connected to it. The game says so before it opens the page.
- 26.4.1, on a server with Antimatter Server: other players stay visible as far as the server shows them, also where the land between is drawn by Distant Land.
- Prepared for the next Antimatter Shaders: on computers with a graphics card of their own, the setting Fast Rendering appears in Video Settings, Advanced.

## 0.5.8 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- Benchmark: once your account has its free cape, the button says Send Result. What a report contains is shown before the first one only, then a result is sent with one click. If something goes wrong, it now says whether the site could not be reached or did not take the result.

## 0.5.7 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- New: Cape Physics. Capes swing and bend a little with your movement, with the weight of a thick cape, instead of turning as one stiff board. On by default (off on the weakest computers), with a switch in Options, Skin Customization, Antimatter Capes.
- 26.4.1, on a server with Antimatter Server: the land comes back by itself when the plugin is started again, and a slow computer asks for fewer real chunks by itself while the land fills the view.

## 0.5.6 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- Capes can have an inside of their own, made in the cape designer.
- 26.4.1: prepared for Antimatter Server, the coming plugin for Calcite servers. On a server with it, Distant Land comes from the server, also where you have never been.

## 0.5.5 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- New: a benchmark inside the game. Options, Video Settings, Advanced, Run Benchmark: it flies through a world of its own, with or without shaders, shows the frame rate of every test with a graph, and makes a picture of the result to share. The world is deleted afterwards and your settings stay as they are. Who sends the result to vancevoj.com gets a free Antimatter cape. This replaces the separate Antimatter Benchmark.

## 0.5.4 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- New: Distant Land. The world goes on far beyond the render distance, computed from the seed and from what you have already seen. It is finest right behind the real chunks and gets coarser towards the horizon, and it adjusts itself to your computer. With shader packs it shows from Antimatter Shaders 0.4.2 on. On servers it shows what you have seen there. You find it under Render Distance, with its own distance, detail and building speed. It is on by default where the computer is fast enough.
- Most settings work at once now, without a restart. Where one does not, its description says when it takes effect.
- The Overlay tab is called GUI. New there: Antimatter's look for all of Minecraft's menus (off by default), and a switch that gives the settings pages Minecraft's own look.
- The F3 screen has the look of Antimatter's settings.
- 26.4.1: the menus work while the game still loads. Options with all their pages, the world list and the server list open right away from the early title screen. What you change is kept, and a world or server you choose opens as soon as the game is ready.

## 0.5.3 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- The Performance overlay has the look of Antimatter's settings. The frame graph is always part of it, and slow frames light up.

## 0.5.2 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- Windows, 26.4.1: the title screen is there within a few seconds of starting the game, as on Linux. Until now this was switched off on Windows.
- 1.21.1: fixed mods that ask for textures while the game still loads in the background (Cobblemon could not open a world, Better Block Entities lost its models).
- 1.21.1: more parts step aside next to VulkanMod.

## 0.5.1 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- Leaves are always see-through now, on every device and with Fast graphics too. Leaf Culling does that, and it is on by default on 26.4.1 as well. If you switch it off, Minecraft's own setting decides again.
- Leaf Culling stays off next to Sodium and other mods that draw the world: they have their own setting for leaves.
- The Chunk Fade slider shows its whole name and a short value.
- Fixed a crash on 1.21.1 with VMP on Fabric when joining a world.

## 0.5.0 | Minecraft 1.21.1 and 26.4.1, for NeoForge, Fabric and without a mod loader

- New: Minecraft 26.4.1.
- New: Antimatter for Fabric, and a version that needs no mod loader. Double-click it and choose Antimatter in the Minecraft Launcher.
- When Antimatter is the only mod it uses more CPU cores for mobs and new chunks. Next to other mods these parts stay off to be safe.
- Mobs, chests, signs and other block entities cost far less when there are many of them, with shader packs too.
- New land appears sooner, and flying through it stutters less.
- A new look for Video Settings. Hovering over a setting says when it is one of Minecraft's own.
- World generation: two buildings placed at the same moment no longer share a stone, and fortresses and strongholds are planned one at a time.

## 0.4.1

- New description in the mods list that says what Antimatter does, with links to the website and the issue page.
- The messages shown next to Iris and Oculus now point to Antimatter Shaders.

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
