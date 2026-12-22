package android.util;
public final class Base64 {
    public static final int DEFAULT = 0;
    public static final int URL_SAFE = 8;
    public static byte[] decode(String s, int flags) {
        String t = s.trim().replaceAll("\\s", "");
        int pad = (4 - t.length() % 4) % 4;
        for (int i = 0; i < pad; i++) t += "=";
        if ((flags & URL_SAFE) != 0) return java.util.Base64.getUrlDecoder().decode(t);
        return java.util.Base64.getMimeDecoder().decode(t);
    }
}
