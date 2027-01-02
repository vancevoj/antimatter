package rip.antimatter.early;

import com.google.gson.stream.JsonReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import paulscode.sound.SoundBuffer;
import paulscode.sound.codecs.CodecJOrbis;

/** The launcher's local UI click. LWJGL 2 has a process-wide OpenAL context owned by Minecraft. */
public final class EarlyClick {
    private static final String ASSET = "minecraft/sounds/random/click.ogg";
    private static String assets, index;
    private static volatile EarlyClick session;
    private final NavOptions options;
    private final Path root;
    private final Semaphore requests = new Semaphore(0);
    private volatile boolean closed;
    private volatile float volume;

    private EarlyClick(NavOptions options) {
        this.options = options;
        this.root = assets == null ? Instant.gameDir().resolve("assets") : Paths.get(assets);
    }

    public static void configure(Map<?, ?> settings, List<?> args) {
        assets = option(settings, args, "--assetsDir");
        index = option(settings, args, "--assetIndex");
        if (index == null) index = "1.7.10";
    }

    private static String option(Map<?, ?> settings, List<?> args, String key) {
        Object value = settings.get(key);
        int i = args.indexOf(key);
        if (value == null && i >= 0 && i + 1 < args.size()) value = args.get(i + 1);
        return value == null ? null : value.toString();
    }

    static void start(NavOptions options) {
        EarlyClick sound;
        try { sound = new EarlyClick(options); }
        catch (java.nio.file.InvalidPathException badAssets) { return; }
        sound.volume = sound.level();
        if (sound.volume > 0 && EarlyClick.class.getClassLoader() != ClassLoader.getSystemClassLoader()) {
            // Link the stream and mixer types while this thread already owns
            // the launcher lock. File reads and all decoding stay on the worker.
            try {
                for (String name : new String[]{"java.nio.file.Files", "java.nio.file.LinkOption",
                        "com.google.gson.stream.JsonReader", "com.google.gson.stream.JsonToken", "java.io.Reader",
                        "java.io.BufferedReader", "java.nio.charset.StandardCharsets", "paulscode.sound.SoundBuffer",
                        "javax.sound.sampled.SourceDataLine", "javax.sound.sampled.AudioFormat", "javax.sound.sampled.AudioSystem"})
                    Class.forName(name, false, EarlyClick.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError | SecurityException ignored) {}
        }
        session = sound;
        Thread t = new Thread(sound::run, "Antimatter menu sound");
        // Mixer providers live on the launcher class path. Forge's transforming
        // loader may still be locked or hide their service descriptors.
        try { t.setContextClassLoader(ClassLoader.getSystemClassLoader()); }
        catch (SecurityException ignored) {}
        t.setDaemon(true);
        t.start();
    }

    static void play() {
        EarlyClick sound = session;
        if (sound == null) return;
        // Only the menu thread reads the settings map.
        sound.volume = sound.level();
        if (sound.volume > 0 && sound.requests.availablePermits() < 4) sound.requests.release();
    }

    static void stop() {
        EarlyClick sound = session;
        session = null;
        if (sound != null) {
            sound.closed = true;
            sound.requests.release();
        }
    }

    private float level() {
        try {
            float master = Float.parseFloat(options.get("soundCategory_master", "1.0"));
            return master > 0 ? Math.min(master, 1) * .25f : 0;
        } catch (NumberFormatException invalid) { return 0; }
    }

    // PulseAudio's Java 8 Clip can reject the decoded sound before it opens.
    // Stream short blocks on the worker so the next press can interrupt the tail.
    private void run() {
        SourceDataLine line = null;
        try {
            if (volume == 0) {
                requests.acquire();
                if (closed) return;
                requests.release();
            }
            SoundBuffer sound = load(root, index);
            if (sound == null || closed) return;
            javax.sound.sampled.AudioFormat format = sound.audioFormat;
            int first = startFrame(sound);
            int block = Math.max(1, (int) (format.getFrameRate() * .008f)) * format.getFrameSize();
            line = AudioSystem.getSourceDataLine(format);
            line.open(format, block * 3);
            line.start();
            float last = -1;
            byte[] data = null;
            while (!closed) {
                requests.acquire();
                float level = volume;
                if (closed || level == 0) continue;
                if (level != last) {
                    data = scaled(sound, level);
                    last = level;
                }
                for (int offset = first; offset < data.length && !closed && volume > 0;) {
                    if (offset - first >= 4 * block && requests.availablePermits() > 0) break;
                    int count = line.write(data, offset, Math.min(block, data.length - offset));
                    if (count <= 0) break;
                    offset += count;
                }
            }
        } catch (Exception | LinkageError unavailable) {
            Instant.log("Early click unavailable: " + unavailable.getClass().getSimpleName());
        } finally {
            if (line != null && line.isOpen()) {
                try { line.close(); }
                catch (RuntimeException ignored) {}
            }
        }
    }

    // The asset starts quietly. A repeat can arrive before the loud part.
    // Keep two milliseconds of lead-in and wait for an attack before retriggering.
    private static int startFrame(SoundBuffer sound) {
        byte[] pcm = sound.audioData;
        int hi = sound.audioFormat.isBigEndian() ? 0 : 1, lo = 1 - hi;
        int peak = 0;
        for (int i = 0; i + 1 < pcm.length; i += 2)
            peak = Math.max(peak, Math.abs(pcm[i + hi] << 8 | pcm[i + lo] & 255));
        int stride = sound.audioFormat.getFrameSize();
        int keep = (int) (sound.audioFormat.getFrameRate() * .002f);
        for (int i = 0; i + 1 < pcm.length; i += 2) {
            if (Math.abs(pcm[i + hi] << 8 | pcm[i + lo] & 255) >= peak / 8)
                return Math.max(0, i / stride - keep) * stride;
        }
        return 0;
    }

    // Some Java Sound mixers expose no gain control. Apply the UI volume to signed PCM once.
    static byte[] scaled(SoundBuffer sound, float level) {
        byte[] data = sound.audioData.clone();
        int hi = sound.audioFormat.isBigEndian() ? 0 : 1, lo = 1 - hi;
        for (int i = 0; i + 1 < data.length; i += 2) {
            int sample = data[i + hi] << 8 | data[i + lo] & 255;
            int value = Math.round(sample * level);
            data[i + hi] = (byte) (value >> 8);
            data[i + lo] = (byte) value;
        }
        return data;
    }

    static SoundBuffer load(Path root, String version) throws Exception {
        Path file = root.resolve(ASSET);
        if (!Files.isRegularFile(file)) {
            if (version == null || !version.matches("[A-Za-z0-9_.-]+")) return null;
            Path manifest = root.resolve("indexes").resolve(version + ".json");
            String hash = hash(manifest);
            if (hash == null || !hash.matches("[0-9a-f]{40}")) return null;
            file = root.resolve("objects").resolve(hash.substring(0, 2)).resolve(hash);
        }
        if (!Files.isRegularFile(file) || Files.size(file) > 1024 * 1024) return null;
        java.net.URL url = file.toUri().toURL();
        SoundBuffer sound = decode(url);
        return sound != null && sound.audioData != null && sound.audioData.length > 0
                && sound.audioFormat.getSampleSizeInBits() == 16 ? sound : null;
    }

    // Forge can hold its transforming loader until after the first few clicks.
    // Use the launcher's existing codec when available, copying only JDK types.
    private static SoundBuffer decode(java.net.URL url) throws Exception {
        ClassLoader app = ClassLoader.getSystemClassLoader();
        if (EarlyClick.class.getClassLoader() != app) {
            try {
                Class<?> type = Class.forName("paulscode.sound.codecs.CodecJOrbis", true, app);
                Object reader = type.getConstructor().newInstance();
                try {
                    if (Boolean.TRUE.equals(type.getMethod("initialize", java.net.URL.class).invoke(reader, url))) {
                        Object pcm = type.getMethod("readAll").invoke(reader);
                        if (pcm != null) {
                            Class<?> buffer = pcm.getClass();
                            return new SoundBuffer((byte[]) buffer.getField("audioData").get(pcm),
                                    (javax.sound.sampled.AudioFormat) buffer.getField("audioFormat").get(pcm));
                        }
                    }
                } finally {
                    type.getMethod("cleanup").invoke(reader);
                }
            } catch (ReflectiveOperationException | LinkageError | SecurityException unavailable) {
                // Some launchers put the libraries on the game loader alone.
            }
        }
        CodecJOrbis decoder = new CodecJOrbis();
        try {
            return decoder.initialize(url) ? decoder.readAll() : null;
        } finally {
            decoder.cleanup();
        }
    }

    private static String hash(Path manifest) throws Exception {
        try (JsonReader in = new JsonReader(Files.newBufferedReader(manifest, StandardCharsets.UTF_8))) {
            in.beginObject();
            while (in.hasNext()) {
                if (!"objects".equals(in.nextName())) { in.skipValue(); continue; }
                in.beginObject();
                while (in.hasNext()) {
                    if (!ASSET.equals(in.nextName())) { in.skipValue(); continue; }
                    in.beginObject();
                    while (in.hasNext()) {
                        if ("hash".equals(in.nextName())) return in.nextString();
                        in.skipValue();
                    }
                    return null;
                }
                return null;
            }
        }
        return null;
    }
}
