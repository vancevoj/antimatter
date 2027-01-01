package ee.vance.antimatter.early;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALCCapabilities;
import org.lwjgl.openal.EXTThreadLocalContext;
import org.lwjgl.stb.STBVorbis;
import org.lwjgl.stb.STBVorbisInfo;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

/**
 * The button click on the early screens, before the game's sound engine is up: the sound the game would play for
 * {@code ui.button.click}, found like the game finds it (every sounds.json from the game's files up through the
 * resource packs, a later one adding to the event or replacing it; each sound file from the top pack that has it),
 * decoded ahead with stb_vorbis and played through OpenAL on its own thread, with UI click volume (0.25 times the
 * sound's own volume), its pitch, and the player's Master volume from options.txt.
 *
 * <p>It never touches the game's audio: a device and context of its own, current only on its own thread
 * (ALC_EXT_thread_local_context; without that extension it stays silent), closed when the game starts its sound engine
 * ({@link #stop()}), after which the game itself plays every click. Any failure: silent. Clicks before it is ready are
 * dropped rather than played late.
 */
public final class EarlyClick {
    /** A decoded sound of the event, with its volume, pitch and weight from sounds.json. */
    private record Sound(String name, String layer, String sha1, int channels, int rate, ShortBuffer pcm, float volume, float pitch, int weight) {
    }

    private static final Semaphore REQUESTS = new Semaphore(0);
    private static final CountDownLatch CLOSED = new CountDownLatch(1);
    private static volatile boolean ready, stopping;
    private static volatile String state = "not started";
    private static volatile List<Sound> sounds = List.of();
    private static volatile float master = 1f;
    private static volatile boolean loggedFirst;
    private static int played;
    private static Thread thread;

    private EarlyClick() {
    }

    /** Starts the click's thread (once): reads, decodes, opens audio. Never blocks the caller. */
    static synchronized void start(VanillaTitle v, Map<String, String> options) {
        if (thread != null || v == null) {
            return;
        }
        thread = new Thread(() -> run(v, options), "antimatter-early-click");
        thread.setDaemon(true);
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        thread.start();
    }

    /** One click (any thread): played at once when ready, else dropped. */
    static void play() {
        if (ready && !stopping) {
            REQUESTS.release();
        }
    }

    /** The game starts its own sound engine: the early audio closes first (waits at most half a second). */
    public static void stop() {
        if (stopping) {
            return;
        }
        stopping = true;
        REQUESTS.release();
        if (thread != null) {
            try {
                CLOSED.await(500, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public static String state() {
        return state;
    }

    /**
     * What the early click plays, for the lab's comparison with the game's choice: one line per sound of the event,
     * "name|layer|sha1|volume|pitch|weight", then "master|value". Empty when nothing was resolved.
     */
    public static List<String> choice() {
        List<String> out = new ArrayList<>();
        for (Sound s : sounds) {
            out.add(String.format(Locale.ROOT, "%s|%s|%s|%.4f|%.4f|%d", s.name, s.layer, s.sha1, s.volume, s.pitch, s.weight));
        }
        if (!out.isEmpty()) {
            out.add(String.format(Locale.ROOT, "master|%.4f", master));
        }
        return out;
    }

    // ---------------------------------------------------------------- the thread

    private static void run(VanillaTitle v, Map<String, String> options) {
        session(v, options);
        if (!state.startsWith("ready")) {
            Instant.log("early click sound " + state);
        }
        // Never exits: a thread that used LWJGL's allocator and then ends runs jemalloc's thread cleanup, which crashed
        // the JVM once (see Instant.preloadScene). Parked for good, a daemon.
        while (true) {
            LockSupport.park();
        }
    }

    private static void session(VanillaTitle v, Map<String, String> options) {
        long t0 = System.nanoTime();
        long device = 0, context = 0;
        int buffers[] = new int[0], sources[] = new int[0];
        try {
            master = clamp(parse(options.get("soundCategory_master"), 1f), 0f, 1f);
            List<Sound> list = resolve(v);
            sounds = list;
            if (list.isEmpty()) {
                state = "silent: no sound for ui.button.click";
                return;
            }
            String dev = options.getOrDefault("soundDevice", "").replace("\"", "").trim();
            device = dev.isEmpty() ? 0 : ALC10.alcOpenDevice(dev);
            if (device == 0) {
                device = ALC10.alcOpenDevice((ByteBuffer) null);
            }
            if (device == 0) {
                state = "silent: no audio device";
                return;
            }
            ALCCapabilities caps = ALC.createCapabilities(device);
            if (!caps.ALC_EXT_thread_local_context) {
                // A process-wide context could take the game's place when it starts its own; not worth the risk.
                state = "silent: no ALC_EXT_thread_local_context";
                return;
            }
            context = ALC10.alcCreateContext(device, (IntBuffer) null);
            if (context == 0 || !EXTThreadLocalContext.alcSetThreadContext(context)) {
                state = "silent: no audio context";
                return;
            }
            AL.createCapabilities(caps); // this thread only: its context is thread local
            buffers = new int[list.size()];
            for (int i = 0; i < list.size(); i++) {
                Sound s = list.get(i);
                buffers[i] = AL10.alGenBuffers();
                AL10.alBufferData(buffers[i], s.channels == 1 ? AL10.AL_FORMAT_MONO16 : AL10.AL_FORMAT_STEREO16, s.pcm, s.rate);
            }
            sources = new int[4];
            for (int i = 0; i < sources.length; i++) {
                sources[i] = AL10.alGenSources();
                AL10.alSourcei(sources[i], AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
                AL10.alSource3f(sources[i], AL10.AL_POSITION, 0f, 0f, 0f);
                AL10.alSourcei(sources[i], 0xD000 /* AL_DISTANCE_MODEL */, AL10.AL_NONE);
            }
            AL10.alListenerf(AL10.AL_GAIN, master);
            if (AL10.alGetError() != AL10.AL_NO_ERROR) {
                state = "silent: audio setup failed";
                return;
            }
            ready = true;
            Sound first = list.get(0);
            state = String.format(Locale.ROOT, "ready: %s from %s, volume %.2f, pitch %.2f, Master %.2f%s (%.0f ms)", first.name, first.layer,
                    first.volume, first.pitch, master, list.size() > 1 ? ", " + list.size() + " sounds" : "", (System.nanoTime() - t0) / 1e6);
            Instant.log("early click sound " + state);
            while (true) {
                REQUESTS.acquire();
                if (stopping) {
                    break;
                }
                if (master <= 0f) {
                    continue; // silent at Master 0, as the game is
                }
                AL10.alListenerf(AL10.AL_GAIN, master);
                int k = pick(list);
                Sound s = list.get(k);
                int src = sources[0];
                for (int candidate : sources) {
                    if (AL10.alGetSourcei(candidate, AL10.AL_SOURCE_STATE) != AL10.AL_PLAYING) {
                        src = candidate;
                        break;
                    }
                }
                AL10.alSourceStop(src);
                AL10.alSourcei(src, AL10.AL_BUFFER, buffers[k]);
                AL10.alSourcef(src, AL10.AL_GAIN, s.volume);
                AL10.alSourcef(src, AL10.AL_PITCH, s.pitch);
                AL10.alSourcePlay(src);
                played++;
                if (!loggedFirst) {
                    loggedFirst = true;
                    Instant.log(String.format(Locale.ROOT, "early click played at %.2f s", Instant.now()));
                }
            }
            Instant.log("early click audio closed for the game's sound engine (" + played + " clicks played early)");
        } catch (Throwable t) {
            state = "silent: " + t;
        } finally {
            ready = false;
            try {
                if (sources.length > 0) {
                    for (int src : sources) {
                        AL10.alSourceStop(src);
                    }
                    AL10.alDeleteSources(sources);
                }
                if (buffers.length > 0) {
                    AL10.alDeleteBuffers(buffers);
                }
                if (context != 0) {
                    EXTThreadLocalContext.alcSetThreadContext(0L);
                    AL.setCurrentThread(null);
                    ALC10.alcDestroyContext(context);
                }
                if (device != 0) {
                    ALC10.alcCloseDevice(device);
                }
            } catch (Throwable ignored) {
                // closing anyway
            }
            for (Sound s : sounds) {
                MemoryUtil.memFree(s.pcm);
            }
            CLOSED.countDown();
        }
    }

    /** Master volume changed in the early Options: the next click uses it. */
    static void master(String value) {
        master = clamp(parse(value, master), 0f, 1f);
    }

    private static int pick(List<Sound> list) {
        if (list.size() == 1) {
            return 0;
        }
        int total = 0;
        for (Sound s : list) {
            total += Math.max(1, s.weight);
        }
        int r = ThreadLocalRandom.current().nextInt(total);
        for (int i = 0; i < list.size(); i++) {
            r -= Math.max(1, list.get(i).weight);
            if (r < 0) {
                return i;
            }
        }
        return 0;
    }

    // ---------------------------------------------------------------- what the game would play

    /**
     * ui.button.click as SoundManager builds it: each layer's assets/minecraft/sounds.json, bottom first; an entry with
     * "replace" starts the event over, otherwise its sounds are added. Each sound file (assets/NS/sounds/NAME.ogg) comes
     * from the top layer that has it; one that no layer has is left out, as the game does.
     */
    private static List<Sound> resolve(VanillaTitle v) throws Exception {
        List<JsonObject> entries = null;
        for (Object[] layer : v.layers("assets/minecraft/sounds.json")) {
            JsonObject root;
            try {
                root = JsonParser.parseString(new String((byte[]) layer[1], StandardCharsets.UTF_8)).getAsJsonObject();
            } catch (Throwable t) {
                continue; // the game skips a broken sounds.json too
            }
            if (!root.has("ui.button.click") || !root.get("ui.button.click").isJsonObject()) {
                continue;
            }
            JsonObject ev = root.getAsJsonObject("ui.button.click");
            boolean replace = ev.has("replace") && ev.get("replace").getAsBoolean();
            if (entries == null || replace) {
                entries = new ArrayList<>();
            }
            if (ev.has("sounds")) {
                for (JsonElement e : ev.getAsJsonArray("sounds")) {
                    JsonObject o;
                    if (e.isJsonPrimitive()) {
                        o = new JsonObject();
                        o.addProperty("name", e.getAsString());
                    } else {
                        o = e.getAsJsonObject();
                    }
                    entries.add(o);
                }
            }
        }
        List<Sound> out = new ArrayList<>();
        if (entries == null) {
            return out;
        }
        for (JsonObject o : entries) {
            if (o.has("type") && !"file".equals(o.get("type").getAsString())) {
                continue; // a reference to another event: not followed early
            }
            String name = o.get("name").getAsString();
            String ns = "minecraft", path = name;
            int c = name.indexOf(':');
            if (c >= 0) {
                ns = name.substring(0, c);
                path = name.substring(c + 1);
            }
            String file = "assets/" + ns + "/sounds/" + path + ".ogg";
            byte[] ogg = v.raw(file);
            if (ogg == null) {
                continue;
            }
            float vol = o.has("volume") ? o.get("volume").getAsFloat() : 1f;
            float pitch = o.has("pitch") ? o.get("pitch").getAsFloat() : 1f;
            int weight = o.has("weight") ? o.get("weight").getAsInt() : 1;
            Sound s = decode(ns + ":" + path, v.layerOf(file), ogg, clamp(0.25f * vol, 0f, 1f), clamp(pitch, 0.5f, 2f), weight);
            if (s != null) {
                out.add(s);
            }
        }
        return out;
    }

    /** The whole file as 16-bit samples, in a buffer of our own (stb_vorbis's pull API; nothing it allocates escapes). */
    private static Sound decode(String name, String layer, byte[] ogg, float volume, float pitch, int weight) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        StringBuilder sha = new StringBuilder();
        for (byte b : md.digest(ogg)) {
            sha.append(String.format("%02x", b));
        }
        ByteBuffer in = MemoryUtil.memAlloc(ogg.length);
        long h = 0;
        try (MemoryStack st = MemoryStack.stackPush()) {
            in.put(ogg).flip();
            IntBuffer err = st.mallocInt(1);
            h = STBVorbis.stb_vorbis_open_memory(in, err, null);
            if (h == 0) {
                return null;
            }
            STBVorbisInfo info = STBVorbisInfo.malloc(st);
            STBVorbis.stb_vorbis_get_info(h, info);
            int channels = info.channels(), rate = info.sample_rate();
            int frames = STBVorbis.stb_vorbis_stream_length_in_samples(h);
            if (channels < 1 || channels > 2 || frames <= 0) {
                return null;
            }
            ShortBuffer pcm = MemoryUtil.memAllocShort(frames * channels);
            int done = 0;
            while (done < frames) {
                pcm.position(done * channels);
                int n = STBVorbis.stb_vorbis_get_samples_short_interleaved(h, channels, pcm);
                if (n <= 0) {
                    break;
                }
                done += n;
            }
            pcm.position(0);
            pcm.limit(done * channels);
            return new Sound(name, layer == null ? "?" : layer, sha.toString(), channels, rate, pcm, volume, pitch, weight);
        } finally {
            if (h != 0) {
                STBVorbis.stb_vorbis_close(h);
            }
            MemoryUtil.memFree(in);
        }
    }

    private static float parse(String s, float def) {
        try {
            return s == null ? def : Float.parseFloat(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
