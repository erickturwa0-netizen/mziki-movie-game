package com.mziki.moviegame;

/**
 * JNI entry point for the native Rust download engine.
 * Call download() from a background executor, never from the Android UI thread.
 */
public final class RustEngine {
    static {
        System.loadLibrary("etuza_engine");
    }

    private RustEngine() {}

    public static native String nativeVersion();
    public static native String nativeDownload(String url, String destinationPath);

    public static String version() {
        return nativeVersion();
    }

    public static String download(String url, String destinationPath) {
        return nativeDownload(url, destinationPath);
    }
}
