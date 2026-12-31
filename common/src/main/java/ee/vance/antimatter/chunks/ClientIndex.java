package ee.vance.antimatter.chunks;

/** Exact floorMod for a client chunk grid whose width stays fixed for the life of its storage. */
public final class ClientIndex {
    private ClientIndex() {
    }

    /** floor(2^63 / d) fits in a positive signed long for d >= 2. */
    public static long reciprocal(int d) {
        return Long.divideUnsigned(Long.MIN_VALUE, d);
    }

    /**
     * For any signed int x, (2x + 1) / (2d) has the same floor as x / d. Its distance to an
     * integer is at least 1 / (2d), greater than 2^-32. Rounding the multiplier down changes
     * this ratio by less than abs(2x + 1) / 2^64, below 2^-32. The signed high half therefore
     * gives the exact floor, including at negative multiples. The final remainder fits in an
     * int even if the intermediate product wraps.
     */
    public static int mod(int x, int d, long reciprocal) {
        int quotient = (int) Math.multiplyHigh(2L * x + 1, reciprocal);
        return x - quotient * d;
    }
}
