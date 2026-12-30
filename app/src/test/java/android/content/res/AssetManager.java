package android.content.res;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Minimal JVM unit-test shadow for AssetManager (used only in app/src/test). */
public class AssetManager {
    private final Map<String, byte[]> files = new HashMap<>();
    private final Map<String, String[]> dirs = new HashMap<>();

    public AssetManager() {}

    public void putAsset(String path, String content) {
        files.put(path, content.getBytes(StandardCharsets.UTF_8));
    }

    public void putDir(String dir, String... entries) {
        dirs.put(dir, entries);
    }

    public InputStream open(String fileName) throws IOException {
        byte[] data = files.get(fileName);
        if (data == null) throw new IOException("No asset: " + fileName);
        return new ByteArrayInputStream(data);
    }

    public String[] list(String path) throws IOException {
        String[] arr = dirs.get(path);
        return arr != null ? arr : new String[0];
    }
}
