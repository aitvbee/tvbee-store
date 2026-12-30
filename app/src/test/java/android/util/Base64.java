package android.util;

/** Minimal JVM unit-test shadow for android.util.Base64 (used only in app/src/test). */
public final class Base64 {
    public static final int DEFAULT = 0;

    public static byte[] decode(String str, int flags) {
        return java.util.Base64.getMimeDecoder().decode(str);
    }

    public static byte[] decode(byte[] input, int flags) {
        return java.util.Base64.getMimeDecoder().decode(input);
    }
}
