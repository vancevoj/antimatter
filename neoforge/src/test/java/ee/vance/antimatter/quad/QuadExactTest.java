package ee.vance.antimatter.quad;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;

/** The fast baked quad path against vanilla's default putBulkData (all three overloads), bit for bit. */
class QuadExactTest {
    @Test
    void fastQuadsMatchVanillaDefaults() {
        assertNull(QuadSelfTest.run());
    }
}
