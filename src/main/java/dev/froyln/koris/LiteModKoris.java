package dev.froyln.koris;

import com.mumfrey.liteloader.ShutdownListener;
import dev.froyln.koris.render.ShadowDepthPass;
import dev.froyln.koris.render.WorldPostProcess;
import org.apache.logging.log4j.LogManager;

import java.io.File;

public final class LiteModKoris implements ShutdownListener {
    private static final String VERSION = "@MOD_VERSION@";

    @Override
    public String getName() {
        return "Koris";
    }

    @Override
    public String getVersion() {
        return VERSION;
    }

    @Override
    public void init(File configPath) {
        LogManager.getLogger("Koris").info("Koris {} loaded", VERSION);
    }

    @Override
    public void onShutDown() {
        ShadowDepthPass.shutdown();
        WorldPostProcess.shutdown();
    }

    @Override
    public void upgradeSettings(String version, File configPath, File oldConfigPath) {
    }
}
