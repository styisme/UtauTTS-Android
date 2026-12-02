package org.utautts.mobile;

import java.nio.charset.StandardCharsets;

/**
 * Go 引擎（libutautts.so）の薄いラッパ。
 * nativeCreate でハンドルを作り、nativeCall にメソッド名と JSON を渡す。
 */
public final class Engine {
    static {
        System.loadLibrary("utautts");
    }

    private long handle;

    public Engine(String configJson) {
        handle = nativeCreate(configJson == null ? "{}" : configJson);
        if (handle == 0) {
            throw new IllegalStateException("engine initialization failed");
        }
    }

    /** メソッドを呼び、レスポンス JSON を返す。 */
    public String call(String method, String requestJson) {
        if (handle == 0) {
            throw new IllegalStateException("engine is closed");
        }
        byte[] raw = nativeCall(handle, method, requestJson == null ? "" : requestJson);
        return raw == null ? null : new String(raw, StandardCharsets.UTF_8);
    }

    public void close() {
        if (handle != 0) {
            long value = handle;
            handle = 0;
            nativeDestroy(value);
        }
    }

    private static native long nativeCreate(String config);

    private static native byte[] nativeCall(long handle, String method, String json);

    private static native void nativeDestroy(long handle);
}
