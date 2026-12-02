package miku.moe.app;
import okhttp3.OkHttpClient;
import eu.kanade.tachiyomi.network.NetworkHelper;
public final class MangaHttpClient {
    private static volatile NetworkHelper network;
    public static void configure(NetworkHelper value) { network = value; }
    public static NetworkHelper network() {
        NetworkHelper current = network;
        if (current == null) throw new IllegalStateException("Source network not initialized");
        return current;
    }
    public static OkHttpClient.Builder newBuilder() { return network().getClient().newBuilder(); }
}
