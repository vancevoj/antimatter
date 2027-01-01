package ee.vance.antimatter.core;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class Log {
    private static final Logger LOG = LogManager.getLogger("Antimatter");

    private Log() {
    }

    public static void info(String text) { LOG.info(text); }
    public static void warn(String text) { LOG.warn(text); }
    public static void error(String text, Throwable t) { LOG.error(text, t); }
}
