package com.lody.virtual.helper.compat;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.Properties;

/** The committed, verified APK generation in host storage. Never fall back to another
 * build if a private generation is missing. The package manager owns system installs. */
public final class PrivateGameSource {
    public static final String SOURCE = "independent";
    public static final String GAME = "com.ProjectMoon.LimbusCompany";
    public final long version;
    public final String versionName;
    public final String base;
    public final String[] names, paths;
    private final long updated;

    private PrivateGameSource(File workspace, Properties p, long updated) throws IOException {
        this.updated = updated;
        version = Long.parseLong(p.getProperty("versionCode"));
        versionName = p.getProperty("versionName", Long.toString(version));
        String id = p.getProperty("generation", "");
        int count = Integer.parseInt(p.getProperty("importedSplits"));
        if (!id.matches("[a-f0-9-]{36}") || count < 1 || count > 32 || version <= 0)
            throw new IOException("Invalid private game generation");
        File dir = new File(workspace, "imports/" + id + "/splits");
        if (!dir.getCanonicalFile().equals(new File(workspace.getCanonicalFile(), "imports/" + id + "/splits")))
            throw new IOException("Invalid private APK directory");
        names = new String[count - 1];
        paths = new String[count - 1];
        HashSet<String> used = new HashSet<>();
        String first = null;
        for (int i = 0; i < count; i++) {
            String file = p.getProperty("entry." + i, "");
            String name = p.getProperty("split." + i);
            File apk = new File(dir, file);
            if (name == null || name.isEmpty() != (i == 0) || !file.equals(apk.getName())
                    || !file.endsWith(".apk") || !used.add(file) || !apk.isFile() || apk.canWrite()
                    || !apk.getCanonicalFile().getParentFile().equals(dir.getCanonicalFile())
                    || java.nio.file.Files.isSymbolicLink(apk.toPath())
                    || apk.length() != Long.parseLong(p.getProperty("size." + i)))
                throw new IOException("Incomplete private game files");
            if (i == 0) first = apk.getAbsolutePath();
            else {
                if (i > 1 && names[i - 2].compareTo(name) >= 0) throw new IOException("Invalid split order");
                names[i - 1] = name;
                paths[i - 1] = apk.getAbsolutePath();
            }
        }
        base = first;
    }

    public static PrivateGameSource read(Context context) {
        File workspace = new File(context.getFilesDir(), "container-workspace");
        File marker = new File(workspace, "container-state.properties");
        if (!marker.exists()) return null;
        try (FileInputStream in = new FileInputStream(marker)) {
            Properties p = new Properties();
            p.load(in);
            if (!SOURCE.equals(p.getProperty("source"))) return null;
            return new PrivateGameSource(workspace, p, marker.lastModified());
        } catch (Exception e) {
            throw new IllegalStateException("独立游戏文件不完整，请从本机同步或重新导入完整游戏包", e);
        }
    }

    public void apply(ApplicationInfo info) {
        if (!GAME.equals(info.packageName)) throw new IllegalArgumentException("Unexpected package owner");
        info.sourceDir = info.publicSourceDir = base;
        info.splitNames = names.length == 0 ? null : names.clone();
        info.splitSourceDirs = paths.length == 0 ? null : paths.clone();
        info.splitPublicSourceDirs = paths.length == 0 ? null : paths.clone();
    }

    // One immutable generation per import. Do not parse the base and splits for
    // every package query. The caller clones fields into its own response.
    private static PackageInfo archive;
    private static String archiveKey;

    public PackageInfo packageMetadata(Context host, String nativeDir) {
        StringBuilder key = new StringBuilder(base).append(':').append(version).append(':').append(updated)
                .append(':').append(new File(base).lastModified());
        for (int i = 0; i < paths.length; i++)
            key.append('|').append(names[i]).append(':').append(paths[i]).append(':').append(new File(paths[i]).lastModified());
        String id = key.toString();
        synchronized (PrivateGameSource.class) {
            if (archive != null && id.equals(archiveKey)) return archive;
            PackageInfo source = inspect(host, nativeDir);
            int[] revisions = new int[paths.length];
            try {
                for (int i = 0; i < paths.length; i++)
                    revisions[i] = GameSplitManifest.revision(paths[i], GAME, version, names[i]);
            } catch (IOException e) {
                throw new IllegalStateException("独立游戏分包与当前安装记录不一致", e);
            }
            source.splitRevisionCodes = revisions.length == 0 ? null : revisions;
            archive = source;
            archiveKey = id;
            return source;
        }
    }

    public PackageInfo inspect(Context host, String nativeDir) {
        PackageInfo info = host.getPackageManager().getPackageArchiveInfo(base, LimbusNativeProfile.SIGNATURE_FLAGS);
        if (info == null || !GAME.equals(info.packageName) || info.applicationInfo == null
                || (Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode) != version)
            throw new IllegalStateException("独立游戏的安装信息与已校验版本不一致");
        info.lastUpdateTime = updated;
        info.splitNames = names.length == 0 ? null : names.clone();
        apply(info.applicationInfo);
        info.applicationInfo.nativeLibraryDir = nativeDir;
        return info;
    }
}
