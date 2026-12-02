package miku.moe.app;

import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.FormBody;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

public final class KlikManga extends KomikcastClient {
    private static final String SOURCE = MangaSettingsManager.MANGA_SOURCE_KLIKMANGA;
    private static final OkHttpClient CLIENT = MangaHttpClient.newBuilder().cache(null).build();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Pattern CHAPTER = Pattern.compile("(?i)(?:chapter|ch(?:apter)?\\.?)\\s*[-:]?\\s*(\\d+(?:[.,]\\d+)?)");
    protected static String base() { return MangaSettingsManager.getSourceDomain(SOURCE); }
    @Override protected String sourceLabel() { return "Klik Manga"; }
    public static void clearSessionCaches() {}

    private static String text(Element e) { return e == null ? "" : e.text().trim(); }
    private static String val(String s) { return s == null ? "" : s.trim(); }
    private static String path(String url) {
        HttpUrl u = HttpUrl.parse(val(url));
        return u == null ? val(url) : u.encodedPath();
    }
    private static String absolute(String slug) {
        String p = path(slug);
        return base() + (p.startsWith("/") ? p : "/" + p);
    }
    private static String image(Element e) {
        if (e == null) return "";
        for (String attr : new String[]{"data-src", "data-lazy-src", "data-original", "src"}) {
            String s = e.absUrl(attr).trim();
            if ((s.startsWith("https://") || s.startsWith("http://")) && !s.contains("dflazy.jpg")) return s;
        }
        return "";
    }
    private static String join(Document d, String selector) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (Element e : d.select(selector)) if (!text(e).isEmpty()) out.add(text(e));
        return String.join(", ", out);
    }
    private static String status(String s) {
        String lower = val(s).toLowerCase(Locale.ROOT);
        if (lower.contains("berjalan") || lower.contains("ongoing")) return "Ongoing";
        if (lower.contains("tamat") || lower.contains("selesai") || lower.contains("completed")) return "Completed";
        return s;
    }
    private static String metadata(Element d, String... labels) {
        for (Element item : d.select(".post-content_item")) {
            String label = text(item.selectFirst(".summary-heading"));
            for (String expected : labels) if (expected.equalsIgnoreCase(label)) return text(item.selectFirst(".summary-content"));
        }
        return "";
    }
    private static String date(Element e) {
        String value = text(e);
        if (!value.isEmpty() || e == null) return value;
        Element tag = e.selectFirst("[title]");
        return tag == null ? "" : tag.attr("title").trim();
    }
    private static String statusParameter(String value) {
        switch (val(value).toLowerCase(Locale.ROOT)) {
            case "ongoing": case "on-going": return "on-going";
            case "completed": case "end": return "end";
            case "hiatus": case "on-hold": return "on-hold";
            case "cancelled": case "canceled": return "canceled";
            case "upcoming": return "upcoming";
            default: return "";
        }
    }
    private interface Parsed<T> { void parse(Document d) throws Exception; }
    private <T> void fetch(String url, String referer, boolean post, Result<T> cb, Parsed<T> parse) {
        Request.Builder b = new Request.Builder().url(url).header("Referer", referer).header("Accept-Language", "id,en-US;q=0.9").header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8");
        if (post) b.header("X-Requested-With", "XMLHttpRequest").header("Origin", base()).post(new FormBody.Builder().build());
        CloudflareHelper.enqueue(CLIENT, b.build(), sourceLabel(), new Callback() {
            @Override public void onFailure(Call call, IOException e) { MangaRequestScope.post(MAIN, () -> cb.onError(CloudflareHelper.errorMessage(e))); }
            @Override public void onResponse(Call call, Response response) {
                try (Response res = response) {
                    if (!res.isSuccessful()) {
                        if (res.code() == 403 && ("cloudflare".equalsIgnoreCase(res.header("Server")) || res.header("cf-ray") != null)) throw new IOException("Diblokir Cloudflare (HTTP 403) di Klik Manga");
                        throw new IOException("HTTP " + res.code());
                    }
                    if (res.body() == null) throw new IOException("Respons Klik Manga kosong");
                    Document d = Jsoup.parse(res.body().string(), res.request().url().toString());
                    if (d.title().equalsIgnoreCase("Just a moment...")) throw new IOException("Cloudflare");
                    parse.parse(d);
                } catch (Exception e) {
                    
                    MangaRequestScope.post(MAIN, () -> cb.onError(CloudflareHelper.errorMessage(e)));
                }
            }
        });
    }
    private <T> void success(Result<T> cb, T data, boolean next) { MangaRequestScope.post(MAIN, () -> cb.onSuccess(data, next)); }
    private static String order(String sort) {
        switch (val(sort).toLowerCase(Locale.ROOT)) {
            case "popular": case "popularity": case "views": return "views";
            case "added": case "new": case "newseries": return "new-manga";
            case "az": case "alphabet": return "alphabet";
            case "rating": return "rating";
            case "trending": return "trending";
            case "catalog_latest": return "latest";
            default: return "latest";
        }
    }
    private static HttpUrl listUrl(int page, String sort, String query, String filter) {
        ArrayList<String> genres = new ArrayList<>();
        String state = "", author = "", artist = "", release = "", op = "1", adult = "";
        for (String token : val(filter).split("[|,]")) {
            token = token.trim();
            if (token.startsWith("status:")) state = token.substring(7);
            else if (token.startsWith("author:")) author = token.substring(7);
            else if (token.startsWith("artist:")) artist = token.substring(7);
            else if (token.startsWith("release:")) release = token.substring(8);
            else if (token.startsWith("op:")) op = token.substring(3);
            else if (token.startsWith("adult:")) adult = token.substring(6);
            else if (!token.isEmpty() && !token.contains(":") && !genres.contains(token)) genres.add(token);
        }
        if ("completed".equals(sort) && state.isEmpty()) state = "end";
        state = statusParameter(state);
        if ("year2026".equals(sort) && release.isEmpty() && (!val(query).isEmpty() || !genres.isEmpty() || !state.isEmpty() || !author.isEmpty() || !artist.isEmpty() || !adult.isEmpty())) release = "2026";
        boolean advanced = !val(query).isEmpty() || genres.size() > 1 || !state.isEmpty() || !author.isEmpty() || !artist.isEmpty() || !release.isEmpty() || !adult.isEmpty();
        boolean latestHome = !advanced && genres.isEmpty() && "latest".equals(sort);
        String route = advanced || latestHome ? "/" : "year2026".equals(sort) ? "/rilisan/2026/" : genres.size() == 1 ? "/genre/" + genres.get(0) + "/" : "/daftar-komik/";
        HttpUrl.Builder b = HttpUrl.parse(base() + route + (page > 1 ? "page/" + page + "/" : "")).newBuilder();
        if (advanced) {
            b.addQueryParameter("s", val(query)).addQueryParameter("post_type", "wp-manga");
            for (String g : genres) b.addQueryParameter("genre[]", g);
            if (genres.size() > 1 && "1".equals(op)) b.addQueryParameter("op", "1");
            if (!state.isEmpty()) b.addQueryParameter("status[]", state);
            if ("0".equals(adult) || "1".equals(adult)) b.addQueryParameter("adult", adult);
            if (!author.isEmpty()) b.addQueryParameter("author", author);
            if (!artist.isEmpty()) b.addQueryParameter("artist", artist);
            if (!release.isEmpty()) b.addQueryParameter("release", release);
        }
        if (advanced || !"latest".equals(order(sort)) || (genres.size() == 1 && "latest".equals(sort))) b.addQueryParameter("m_orderby", "relevance".equals(sort) ? "" : order(sort));
        return b.build();
    }
    @Override public void list(int page, String sort, String query, String filter, Result<ArrayList<MangaPost>> cb) {
        try {
            String url = listUrl(Math.max(1, page), sort, query, filter).toString();
            fetch(url, base() + "/", false, cb, d -> {
                LinkedHashMap<String, MangaPost> out = new LinkedHashMap<>();
                String type = "";
                for (String token : val(filter).split("[|,]")) if (token.startsWith("type:")) type = token.substring(5);
                for (Element item : d.select(".page-item-detail, .c-tabs-item__content")) {
                    Element a = item.selectFirst(".post-title a[href]");
                    if (a == null) continue;
                    String slug = path(a.absUrl("href"));
                    if (!slug.matches("/manga/[^/]+/?") || text(a).isEmpty()) continue;
                    String kind = text(item.selectFirst(".manga-type"));
                    if (kind.isEmpty()) kind = metadata(item, "Tipe", "Type");
                    if (!type.isEmpty() && !kind.isEmpty() && !type.equalsIgnoreCase(kind)) continue;
                    Element chapter = item.selectFirst(".chapter a[href], .chapter-item a[href], .latest-chap a[href]");
                    String cover = image(item.selectFirst(".item-thumb img, .tab-thumb img"));
                    String author = text(item.selectFirst(".manga-author, .author-content"));
                    if (author.isEmpty()) author = metadata(item, "Pengarang", "Author");
                    String genres = metadata(item, "Genre");
                    String state = status(metadata(item, "Status"));
                    MangaPost p = new MangaPost(slug, text(a), cover, author, state, "", genres, kind, text(chapter), date(item.selectFirst(".chapter-item .post-on, .tab-meta .post-on"))).withSource(SOURCE, sourceLabel());
                    p.typeLabel = kind.toUpperCase(Locale.ROOT);
                    p.info = metadata(item, "Terbitan", "Release");
                    out.putIfAbsent(slug, p);
                }
                boolean next = d.selectFirst("#navigation-ajax, a.next.page-numbers, .nav-links a.next") != null;
                if (out.isEmpty() && page == 1 && d.selectFirst(".page-item-detail, .c-tabs-item__content, .search-no-results, .no-results.not-found") == null) throw new IOException("Listing Klik Manga tidak ditemukan");
                success(cb, new ArrayList<>(out.values()), next);
            });
        } catch (Exception e) { cb.onError(CloudflareHelper.errorMessage(e)); }
    }
    @Override public void genres(Result<ArrayList<GenreItem>> cb) {
        fetch(base() + "/daftar-komik/", base() + "/", false, cb, d -> {
            LinkedHashMap<String, GenreItem> out = new LinkedHashMap<>();
            for (Element a : d.select("a[href*='/genre/']")) {
                String p = path(a.absUrl("href"));
                if (!p.matches("/genre/[^/]+/?")) continue;
                String slug = p.replaceFirst("^/genre/", "").replaceFirst("/$", "");
                Element copy = a.clone(); copy.select(".count").remove();
                String label = text(copy).replaceFirst("\\s*\\([\\d,]+\\)$", "").trim();
                if (!label.isEmpty()) out.putIfAbsent(slug, new GenreItem(label, slug));
            }
            if (out.isEmpty()) throw new IOException("Genre Klik Manga tidak ditemukan");
            success(cb, new ArrayList<>(out.values()), false);
        });
    }
    @Override public void detail(String slug, Result<MangaPost> cb) {
        fetch(absolute(slug), base() + "/", false, cb, d -> {
            String title = text(d.selectFirst(".post-title h1"));
            if (title.isEmpty()) throw new IOException("Detail Klik Manga tidak ditemukan");
            String cover = image(d.selectFirst(".summary_image img"));
            Element og = d.selectFirst("meta[property=og:image]");
            if (og != null && !og.attr("content").isEmpty()) cover = og.attr("content");
            String genres = join(d, ".genres-content a");
            String synopsis = text(d.selectFirst(".description-summary .summary__content"));
            MangaPost p = new MangaPost(path(slug), title, cover, metadata(d, "Pengarang", "Author"), status(metadata(d, "Status")), synopsis, genres, metadata(d, "Tipe", "Type")).withSource(SOURCE, sourceLabel());
            Element last = d.selectFirst("#btn-read-first[href]");
            if (last != null) {
                Matcher m = Pattern.compile("(?i)chapter-(\\d+(?:-\\d+)?)").matcher(last.attr("href"));
                if (m.find()) p.latestChapter = "Chapter " + m.group(1).replace('-', '.');
            }
            p.typeLabel = metadata(d, "Tipe", "Type").toUpperCase(Locale.ROOT);
            p.info = metadata(d, "Terbitan", "Release");
            success(cb, p, false);
        });
    }
    private static ArrayList<MangaChapter> parseChapters(Document d) {
        LinkedHashMap<String, MangaChapter> out = new LinkedHashMap<>();
        for (Element item : d.select(".wp-manga-chapter")) {
            Element a = item.selectFirst("a[href*='/chapter-']");
            if (a == null) continue;
            Matcher m = CHAPTER.matcher(text(a));
            String slug = path(a.absUrl("href"));
            if (!m.find()) continue;
            float index = Float.parseFloat(m.group(1).replace(',', '.'));
            if (!Float.isFinite(index)) continue;
            String suffix = text(a).substring(m.end()).trim();
            String date = date(item.selectFirst(".chapter-release-date, .post-on"));
            out.putIfAbsent(slug, new MangaChapter(slug, index, suffix, date));
        }
        ArrayList<MangaChapter> result = new ArrayList<>(out.values());
        result.sort((a, b) -> Float.compare(b.index, a.index));
        return result;
    }
    @Override public void chapters(String slug, Result<ArrayList<MangaChapter>> cb) {
        String url = absolute(slug);
        if (!url.endsWith("/")) url += "/";
        final String detailUrl = url;
        fetch(detailUrl, base() + "/", false, cb, d -> {
            ArrayList<MangaChapter> chapters = parseChapters(d);
            if (!chapters.isEmpty()) { success(cb, chapters, false); return; }
            fetch(detailUrl + "ajax/chapters/?t=1", detailUrl, true, cb, ajax -> {
                ArrayList<MangaChapter> result = parseChapters(ajax);
                if (result.isEmpty()) throw new IOException("Daftar chapter Klik Manga tidak ditemukan");
                success(cb, result, false);
            });
        });
    }
    @Override public void pages(String slug, float index, Result<ArrayList<String>> cb) {
        chapters(slug, new Result<ArrayList<MangaChapter>>() {
            @Override public void onSuccess(ArrayList<MangaChapter> data, boolean next) {
                for (MangaChapter ch : data) {
                    if (Math.abs(ch.index - index) > 0.0001f) continue;
                    String url = HttpUrl.parse(absolute(ch.slug)).newBuilder().addQueryParameter("style", "list").build().toString();
                    fetch(url, absolute(slug), false, cb, d -> {
                        ArrayList<String> out = new ArrayList<>();
                        for (Element e : d.select(".reading-content img.wp-manga-chapter-img")) {
                            String image = image(e);
                            if (!image.isEmpty()) out.add(image);
                        }
                        if (out.isEmpty()) throw new IOException("Gambar chapter Klik Manga tidak ditemukan");
                        success(cb, out, false);
                    });
                    return;
                }
                cb.onError("Chapter Klik Manga tidak ditemukan");
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }
}
