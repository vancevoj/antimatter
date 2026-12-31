package ee.vance.antimatter.chunks;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClientIndexTest {
    private static void check(int x, int d, long m) {
        assertEquals(Math.floorMod(x, d), ClientIndex.mod(x, d, m));
    }

    @Test
    void allSmallCoordinatesAgainstClientDiameters() {
        for (int d = 2; d <= 257; d++) {
            long m = ClientIndex.reciprocal(d);
            for (int x = -8192; x <= 8192; x++) {
                check(x, d, m);
            }
        }
    }

    @Test
    void wrapsAndSignedExtremes() {
        Random random = new Random(610);
        for (int i = 0; i < 100_000; i++) {
            int d = switch (i % 4) {
                case 0 -> i % 46339 + 2;
                case 1 -> Integer.MAX_VALUE - i;
                case 2 -> 1 << (1 + i % 30);
                default -> random.nextInt(2, Integer.MAX_VALUE);
            };
            long m = ClientIndex.reciprocal(d);
            check(Integer.MIN_VALUE, d, m);
            check(Integer.MAX_VALUE, d, m);
            int x = random.nextInt();
            int z = random.nextInt();
            check(x, d, m);
            check(z, d, m);
            for (int at : new int[]{Integer.MIN_VALUE / d * d, Integer.MAX_VALUE / d * d, x / d * d, d, -d}) {
                check(at - 1, d, m);
                check(at, d, m);
                check(at + 1, d, m);
            }
            int expected = Math.floorMod(z, d) * d + Math.floorMod(x, d);
            assertEquals(expected, ClientIndex.mod(z, d, m) * d + ClientIndex.mod(x, d, m));
        }
    }
}
