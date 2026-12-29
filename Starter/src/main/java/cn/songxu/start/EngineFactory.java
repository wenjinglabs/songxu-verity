package cn.songxu.start;

import android.app.AppComponentFactory;
import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import dalvik.system.PathClassLoader;
import java.io.File;
import java.io.IOException;

/**
 * The starter and the game have independent Android processes and independent UI dependencies.
 * A signed, verified compatible revision may run in place of the pinned recovery engine.
 */
public final class EngineFactory extends AppComponentFactory {
    private static boolean starter() {
        return Application.getProcessName().endsWith(":starter");
    }

    @Override public ClassLoader instantiateClassLoader(ClassLoader installed, ApplicationInfo info) {
        if (starter() || Build.VERSION.SDK_INT < 30) return installed;
        File root = new File(info.dataDir, "no_backup");
        File dir = cn.songxu.download.EngineChannel.select(root, EngineInfo.VERSION, EngineInfo.DIGEST,
                info.packageName.equals(Application.getProcessName()));
        if (dir==null) {
            dir=Engine.directory(root);
            try {
                Engine.verify(dir);
            } catch (IOException e) {
                throw new IllegalStateException("Verity module failed integrity verification",e);
            }
        }
        return new PathClassLoader(new File(dir,"engine.apk").getPath() + File.pathSeparator + info.sourceDir,
                new File(dir,"lib").getPath() + File.pathSeparator + info.nativeLibraryDir,
                installed.getParent());
    }

    @Override public Application instantiateApplication(ClassLoader loader, String name)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        return super.instantiateApplication(loader,
                starter() || Build.VERSION.SDK_INT < 30 ? name : "com.tungsten.fcl.FCLApp");
    }
}
