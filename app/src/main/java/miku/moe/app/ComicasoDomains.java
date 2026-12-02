package miku.moe.app;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import okhttp3.HttpUrl;

final class ComicasoDomains {
    static final String PRIMARY = "https://comicaso.co";
    static final String FALLBACK_ONE = "https://comicaso.cc";
    static final String FALLBACK_TWO = "https://comicaso.one";

    private ComicasoDomains() {}

    static boolean isKnownHost(String host) {
        if (host == null) return false;
        return matches(host, "comicaso.co") || matches(host, "comicaso.cc") || matches(host, "comicaso.one") || matches(host, "comicaso.site") || matches(host, "comicaso.pro");
    }

    private static boolean matches(String host, String domain) {
        return host.equalsIgnoreCase(domain) || host.toLowerCase(java.util.Locale.ROOT).endsWith("." + domain);
    }

    static ArrayList<HttpUrl> ordered(String configured) {
        LinkedHashSet<HttpUrl> domains = new LinkedHashSet<>();
        HttpUrl first = configured == null ? null : HttpUrl.parse(configured);
        if (first == null || isKnownHost(first.host())) first = HttpUrl.parse(PRIMARY);
        domains.add(first);
        domains.add(HttpUrl.parse(FALLBACK_ONE));
        domains.add(HttpUrl.parse(FALLBACK_TWO));
        return new ArrayList<>(domains);
    }

    static HttpUrl onDomain(HttpUrl original, HttpUrl domain) {
        return original.newBuilder().scheme(domain.scheme()).host(domain.host()).port(domain.port()).build();
    }

    static String origin(HttpUrl url) {
        String root = url.newBuilder().username("").password("").encodedPath("/").query(null).fragment(null).build().toString();
        return root.substring(0, root.length() - 1);
    }

    static boolean retryableStatus(int code) {
        return code == 403 || code == 404 || code == 408 || code == 410 || code >= 500;
    }
}
