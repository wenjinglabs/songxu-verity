package com.tungsten.fcl;

import android.app.Activity;
import android.app.Application;
import android.content.res.loader.ResourcesLoader;
import android.content.res.loader.ResourcesProvider;
import android.os.ParcelFileDescriptor;

import androidx.annotation.RequiresApi;
import java.io.File;
import java.io.IOException;

/** Resources of the same release as the signed starter. Android 10 uses the standalone build. */
@RequiresApi(30)
public final class EngineResources {
    private static ResourcesLoader loader;

    static void attach(Application app) {
        File core = new File(app.getNoBackupFilesDir(), "engine/" + BuildConfig.VERSION_NAME + "/engine.apk");
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(core, ParcelFileDescriptor.MODE_READ_ONLY)) {
            loader = new ResourcesLoader();
            loader.addProvider(ResourcesProvider.loadFromApk(fd));
            app.getResources().addLoaders(loader);
            app.setTheme(R.style.Theme_FoldCraftLauncher);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read verified resources",e);
        }
    }

    public static void attachActivity(Activity activity) {
        if (loader == null) return;
        activity.getResources().addLoaders(loader);
        activity.setTheme(activity instanceof com.tungsten.fcl.activity.SplashActivity
            ? R.style.Theme_Splash : R.style.Theme_FoldCraftLauncher);
    }
}
