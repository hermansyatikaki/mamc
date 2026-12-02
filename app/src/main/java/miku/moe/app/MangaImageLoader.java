package miku.moe.app;
import java.util.LinkedHashMap;
public final class MangaImageLoader {
    private static final LinkedHashMap<String,String> refs = new LinkedHashMap<>(128,0.75f,true);
    public static synchronized void registerImageReferer(String image, String referer) {
        if (image == null || referer == null || image.isEmpty() || referer.isEmpty()) return;
        refs.put(image, referer);
        while (refs.size() > 2048) refs.remove(refs.keySet().iterator().next());
    }
    public static synchronized String referer(String image) { return refs.get(image); }
}
