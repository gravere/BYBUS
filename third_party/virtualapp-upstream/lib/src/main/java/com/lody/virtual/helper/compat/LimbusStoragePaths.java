package com.lody.virtual.helper.compat;

import java.io.File;
import java.util.function.BiConsumer;

/** Virtual user paths are independent of the Android user hosting the container. */
public final class LimbusStoragePaths {
    public static final String GAME = "com.ProjectMoon.LimbusCompany";
    private static final String[] AREAS = {"data", "obb", "media"};
    private static final String[] GAME_ROOTS = {
        "/data/user/0/" + GAME, "/data/data/" + GAME,
        "/storage/emulated/0/Android/data/" + GAME,
        "/storage/emulated/0/Android/obb/" + GAME,
        "/sdcard/Android/data/" + GAME, "/sdcard/Android/obb/" + GAME
    };

    private LimbusStoragePaths() {}

    /** A real directory reachable only through its mapped name indicates a Java/native routing gap. */
    public static boolean needsJavaPathFallback(boolean translatedRuntime, boolean internalVisible,
            boolean internalMapped, boolean externalVisible, boolean externalMapped) {
        return translatedRuntime || internalMapped && !internalVisible || externalMapped && !externalVisible;
    }

    /** The caller must create and verify the mapped directory before choosing its Java-facing alias. */
    public static File javaContextDirectory(boolean mappedContext, File visible, File mapped) {
        // A package root can pass the probe while a particular files/cache/obb child is unreadable.
        return mappedContext || !visible.isDirectory() ? mapped : visible;
    }

    public static boolean isGamePath(String path) {
        if (path == null) return false;
        for (String root : GAME_ROOTS) {
            if (path.equals(root) || (path.startsWith(root) && path.length() > root.length()
                    && path.charAt(root.length()) == '/')) return true;
        }
        return false;
    }

    public static String relativePackageDirectory(String area) {
        if (!"data".equals(area) && !"obb".equals(area) && !"media".equals(area))
            throw new IllegalArgumentException("Unsupported game storage area");
        return "Android/" + area + "/" + GAME + "/";
    }

    public static String visiblePackageDirectory(String area) {
        return "/storage/emulated/0/" + relativePackageDirectory(area);
    }

    public static void redirectPackageDirectories(String packageName, File virtualStorage,
                                                   BiConsumer<String, String> redirect) {
        if (!GAME.equals(packageName)) return;
        for (String area : AREAS) {
            redirect.accept(visiblePackageDirectory(area),
                    new File(virtualStorage, relativePackageDirectory(area)).getAbsolutePath());
        }
    }
}
