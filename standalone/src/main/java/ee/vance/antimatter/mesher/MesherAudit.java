package ee.vance.antimatter.mesher;

/** Other mods' patches on chunk building: none without a mod loader, so every fast path is allowed. */
final class MesherAudit {
    private MesherAudit() { }
    static String check() { return null; }
    static boolean cullHooked() { return false; }
    static boolean lightColorHooked() { return false; }
    static boolean emitHooked() { return false; }
    static boolean fluidHooked() { return false; }
    static boolean modernFixOrder() { return false; }
    static boolean lightReadsPure() { return true; }
    static boolean multipartModelsPure() { return true; }
    static boolean weightedModelsPure() { return true; }
    static boolean simpleModelsPure() { return true; }
}
