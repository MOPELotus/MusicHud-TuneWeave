package indi.mopelotus.musichud.client.ui;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.compat.ModernUiHost;

/** Capability probe ported from Ephern/MusicHud 7cd9e2fb (LGPL-3.0), retaining the Lumen ABI gate. */
public final class ModernUiSupport {
    public static final String DOWNLOAD_URL = ModernUiHost.DOWNLOAD;
    public static final String FORCE_MISSING_PROPERTY = "musichud_tuneweave.debug.forceModernUiMissing";
    private static final boolean AVAILABLE = probe();

    private ModernUiSupport() {}

    public static boolean available() { return AVAILABLE; }
    public static void ensureProbed() { /* Class initialization performs the probe. */ }

    private static boolean probe() {
        if (Boolean.getBoolean(FORCE_MISSING_PROPERTY)) return false;
        try {
            Class.forName("icyllis.arc3d.engine.ImageProxy", false, ModernUiSupport.class.getClassLoader());
            ModernUiHost.isLumen();
            return true;
        } catch (LinkageError | ClassNotFoundException | IllegalStateException unsupported) {
            MusicHud.LOGGER.warn("MusicHud TuneWeave UI is disabled this session: incompatible or missing ModernUI. Download: {}",
                    DOWNLOAD_URL);
            return false;
        }
    }
}
