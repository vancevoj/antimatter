package ee.vance.antimatter.terrain;

/**
 * An unpublished replacement vertex buffer. Fill the tail first so an upload only needs mirroring
 * during the copy of the old prefix. All addresses are byte offsets. Render thread only.
 */
final class GrowthCopy {
    @FunctionalInterface
    interface Copy {
        void copy(int source, long start, int target, long destination, long bytes);
    }

    final int target;
    final int zeros;
    final long bytes;
    private final long oldBytes;
    private final int source;
    private final long slice;
    private final Copy transfer;
    private long cleared;
    private long copied;

    GrowthCopy(int source, int target, int zeros, long oldBytes, long bytes, long slice, Copy transfer) {
        if (oldBytes <= 0 || oldBytes >= bytes || slice <= 0 || source == target || zeros == target) {
            throw new IllegalArgumentException("Invalid growing buffer");
        }
        this.source = source;
        this.target = target;
        this.zeros = zeros;
        this.oldBytes = oldBytes;
        this.bytes = bytes;
        this.slice = slice;
        this.transfer = transfer;
    }

    /** At most one slice, including the frame that crosses from the clear to the old data. */
    boolean step() {
        long n = Math.min(slice, bytes - oldBytes - cleared);
        if (n > 0) {
            transfer.copy(zeros, 0, target, oldBytes + cleared, n);
            cleared += n;
        }
        long take = Math.min(slice - n, oldBytes - copied);
        if (take > 0) {
            transfer.copy(source, copied, target, copied, take);
            copied += take;
        }
        return copied == oldBytes;
    }

    /** Uploads to the old buffer are ordered before this copy. Later slices read the rest normally. */
    void written(long offset, long length) {
        if (offset < 0 || length < 0 || offset > oldBytes - length) {
            throw new IllegalArgumentException("Terrain upload exceeds source buffer");
        }
        long take = Math.min(length, copied - offset);
        if (take > 0) {
            transfer.copy(source, offset, target, offset, take);
        }
    }
}
