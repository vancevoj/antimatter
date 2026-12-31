package ee.vance.antimatter.memory;

import java.io.IOException;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.NonWritableChannelException;
import java.nio.channels.ReadableByteChannel;
import java.nio.channels.WritableByteChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Read-only stand-in for the in-heap {@code ByteArrayChannel} that the JDK's zip filesystem keeps for a jar nested in
 * another jar. Same bytes, read from a file instead of the Java heap.
 *
 * <p>It is a {@link FileChannel} on purpose: zipfs reads a {@code FileChannel} with stateless positional reads
 * ({@code read(dst, pos)}), so concurrent readers never share a position. The stateful API ({@code position(long)}
 * then {@code read(dst)}) keeps the position per thread: a reader that was already inside zipfs's old locked read
 * path when the channel was swapped still gets the bytes it asked for. Reads fill the buffer like the array channel
 * did (no short reads before the end), and the channel ignores thread interrupts like the array channel did.
 */
final class FileSliceChannel extends FileChannel {
    /** One open file shared by every channel over the same content. */
    static final class Backing {
        final FileChannel file;
        final long size;
        final AtomicInteger users = new AtomicInteger();

        Backing(Path p) throws IOException {
            file = FileChannel.open(p, StandardOpenOption.READ);
            size = file.size();
            uninterruptible(file);
        }

        int read(ByteBuffer dst, long pos) throws IOException {
            if (pos >= size) {
                return -1; // like ByteArrayChannel: end of data is -1 even for an empty buffer
            }
            int total = 0;
            while (dst.hasRemaining() && pos < size) {
                int n = file.read(dst, pos);
                if (n <= 0) {
                    break;
                }
                pos += n;
                total += n;
            }
            return total;
        }

        void release() {
            if (users.decrementAndGet() == 0) {
                try {
                    file.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    /** A FileChannelImpl is closed for everyone when a thread reading it gets interrupted; the array channel was not. */
    static void uninterruptible(FileChannel fc) {
        try {
            Class<?> impl = Class.forName("sun.nio.ch.FileChannelImpl");
            if (impl.isInstance(fc)) {
                Internals.TRUSTED.findVirtual(impl, "setUninterruptible", MethodType.methodType(void.class)).invoke(fc);
            }
        } catch (Throwable t) {
            throw new IllegalStateException("cannot make the backing channel uninterruptible", t);
        }
    }

    private final Backing backing;
    private final ThreadLocal<long[]> position = ThreadLocal.withInitial(() -> new long[1]);

    FileSliceChannel(Backing backing) {
        this.backing = backing;
        backing.users.incrementAndGet();
    }

    private void ensureOpen() throws ClosedChannelException {
        if (!isOpen()) {
            throw new ClosedChannelException();
        }
    }

    @Override
    public int read(ByteBuffer dst, long pos) throws IOException {
        ensureOpen();
        if (pos < 0) {
            throw new IllegalArgumentException("negative position");
        }
        return backing.read(dst, pos);
    }

    @Override
    public int read(ByteBuffer dst) throws IOException {
        ensureOpen();
        long[] p = position.get();
        int n = backing.read(dst, p[0]);
        if (n > 0) {
            p[0] += n;
        }
        return n;
    }

    @Override
    public long read(ByteBuffer[] dsts, int offset, int length) throws IOException {
        ensureOpen();
        long total = 0;
        for (int i = offset; i < offset + length; i++) {
            if (!dsts[i].hasRemaining()) {
                continue;
            }
            int n = read(dsts[i]);
            if (n < 0) {
                return total == 0 ? -1 : total;
            }
            total += n;
            if (dsts[i].hasRemaining()) {
                break;
            }
        }
        return total;
    }

    @Override
    public long position() throws IOException {
        ensureOpen();
        return position.get()[0];
    }

    @Override
    public FileChannel position(long newPosition) throws IOException {
        ensureOpen();
        if (newPosition < 0) {
            throw new IllegalArgumentException("negative position");
        }
        position.get()[0] = newPosition;
        return this;
    }

    @Override
    public long size() throws IOException {
        ensureOpen();
        return backing.size;
    }

    @Override
    public int write(ByteBuffer src) {
        throw new NonWritableChannelException();
    }

    @Override
    public long write(ByteBuffer[] srcs, int offset, int length) {
        throw new NonWritableChannelException();
    }

    @Override
    public int write(ByteBuffer src, long position) {
        throw new NonWritableChannelException();
    }

    @Override
    public FileChannel truncate(long size) {
        throw new NonWritableChannelException();
    }

    @Override
    public void force(boolean metaData) {
    }

    @Override
    public long transferTo(long pos, long count, WritableByteChannel target) throws IOException {
        ensureOpen();
        ByteBuffer b = ByteBuffer.allocate((int) Math.min(count, 1 << 16));
        long done = 0;
        while (done < count) {
            b.clear().limit((int) Math.min(b.capacity(), count - done));
            int n = backing.read(b, pos + done);
            if (n <= 0) {
                break;
            }
            b.flip();
            while (b.hasRemaining()) {
                target.write(b);
            }
            done += n;
        }
        return done;
    }

    @Override
    public long transferFrom(ReadableByteChannel src, long position, long count) {
        throw new NonWritableChannelException();
    }

    @Override
    public MappedByteBuffer map(MapMode mode, long pos, long size) throws IOException {
        ensureOpen();
        if (mode != MapMode.READ_ONLY) {
            throw new NonWritableChannelException();
        }
        return backing.file.map(mode, pos, size);
    }

    @Override
    public FileLock lock(long position, long size, boolean shared) {
        throw new NonWritableChannelException();
    }

    @Override
    public FileLock tryLock(long position, long size, boolean shared) {
        throw new NonWritableChannelException();
    }

    @Override
    protected void implCloseChannel() {
        backing.release();
    }
}
