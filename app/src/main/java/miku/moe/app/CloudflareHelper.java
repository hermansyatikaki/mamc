package miku.moe.app;
import java.io.IOException;
import okhttp3.*;
public final class CloudflareHelper {
    public static String browserUserAgent() { return MangaHttpClient.network().defaultUserAgentProvider(); }
    public static String userAgentForHost(String host) { return browserUserAgent(); }
    public static CookieJar cookieJar() { return MangaHttpClient.network().getCookieJar(); }
    public static String cachedSolvedBody(String url) { return null; }
    public static boolean isCloudflareRequiredMessage(String message) {
        return message != null && message.toLowerCase(java.util.Locale.ROOT).contains("cloudflare");
    }
    public static String errorMessage(Throwable error) {
        String value = error.getMessage();
        if (value == null || value.isEmpty()) return error.getClass().getSimpleName();
        return value;
    }
    public static void enqueue(OkHttpClient client, Request request, String sourceLabel, Callback callback) {
        MangaRequestScope scope = MangaRequestScope.current();
        MangaRequestScope.newCall(client, request).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                MangaRequestScope.runWith(scope, () -> callback.onFailure(call,e));
            }
            @Override public void onResponse(Call call, Response response) throws IOException {
                if (scope == null) { callback.onResponse(call,response); return; }
                if (!scope.runResponse(() -> callback.onResponse(call,response))) response.close();
            }
        });
    }
}
