package io.github.bilienhancer.app;

import android.app.AppComponentFactory;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import dalvik.system.DexClassLoader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Java, because the Kotlin version adds 12 classes and 1.6 KB to {@code classes.dex}, which every Bilibili start loads. */
public final class UiComponentFactory extends AppComponentFactory {
    @Override
    public ClassLoader instantiateClassLoader(ClassLoader cl, ApplicationInfo ai) {
        try (ZipFile apk = new ZipFile(ai.sourceDir)) {
            ZipEntry entry = apk.getEntry("assets/ui.jar");
            if (entry == null) return cl;
            File jar = extract(apk, entry, new File(ai.dataDir, "code_cache"));
            ClassLoader withoutHostDex = cl.getParent();
            return new DexClassLoader(jar.getPath(), null, libraryPath(apk, ai), withoutHostDex);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Read-only, because API 34 refuses writable dex files. */
    private static File extract(ZipFile apk, ZipEntry entry, File dir) throws IOException {
        File jar = new File(dir, "ui-" + Long.toHexString(entry.getCrc()) + ".jar");
        if (jar.isFile()) return jar;
        dir.mkdirs();
        File tmp = File.createTempFile("ui-", ".tmp", dir);
        try (InputStream in = apk.getInputStream(entry); FileOutputStream out = new FileOutputStream(tmp)) {
            byte[] buffer = new byte[64 * 1024];
            for (int n; (n = in.read(buffer)) != -1; ) out.write(buffer, 0, n);
        }
        if (!tmp.setReadOnly() || !tmp.renameTo(jar)) throw new IOException("cannot install " + jar);
        return jar;
    }

    /**
     * The app loader's native library path: the extracted directory, then the APK's own {@code lib/<abi>} for the ABI the
     * package manager picks, the first supported one the APK ships. Compose loads a library from there below API 34.
     */
    private static String libraryPath(ZipFile apk, ApplicationInfo ai) {
        for (String abi : Build.SUPPORTED_ABIS) {
            String prefix = "lib/" + abi + "/";
            for (Enumeration<? extends ZipEntry> e = apk.entries(); e.hasMoreElements(); ) {
                if (e.nextElement().getName().startsWith(prefix)) {
                    return ai.nativeLibraryDir + File.pathSeparator + ai.sourceDir + "!/lib/" + abi;
                }
            }
        }
        return ai.nativeLibraryDir;
    }
}
