// Reconstructed from double-guidage.jar 1.0 (the original source file was not available).
package moi3.doubleguidage;

/** Module entry point. HMI+ calls tick() once per second. */
public final class DoubleGuidage {
    private static boolean arrete; // stopped after an unexpected error

    public static void tick() {
        if (arrete) return;
        try {
            Filtre.tick();
        } catch (Throwable e) {
            arrete = true;
            System.err.println("[DOUBLE GUIDAGE] " + e);
        }
    }
}
