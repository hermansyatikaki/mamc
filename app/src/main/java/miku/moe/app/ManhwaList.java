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
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

public final class ManhwaList extends KomikcastClient {
    private static final String SOURCE = MangaSettingsManager.MANGA_SOURCE_MANHWALIST;
    private static final OkHttpClient CLIENT = MangaHttpClient.newBuilder().cache(null).build();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Pattern CHAPTER = Pattern.compile("(?i)(?:chapter|ch\\.?)\\s*[-:]?\\s*(\\d+(?:[.,]\\d+)?)");
    protected static String base() { return MangaSettingsManager.getSourceDomain(SOURCE); }
    @Override protected String sourceLabel() { return "Manhwa List"; }
    public static void clearSessionCaches() {}
    private static String val(String s) { return s == null ? "" : s.trim(); }
    private static String text(Element e) { return e == null ? "" : e.text().trim(); }
    private static String path(String s) {
        HttpUrl u = HttpUrl.parse(val(s));
        return u == null ? val(s) : u.encodedPath();
    }
    private static String absolute(String s) {
        String p = path(s);
        return base() + (p.startsWith("/") ? p : "/" + p);
    }
    private static String image(Element e) {
        if (e == null) return "";
        for (String attr : new String[]{"data-src", "data-lazy-src", "data-original", "src"}) {
            String url = e.absUrl(attr);
            if (url.startsWith("https://") || url.startsWith("http://")) return url;
        }
        return "";
    }
    private interface Parsed<T> { void parse(Document d) throws Exception; }
    private <T> void fetch(String url, Result<T> cb, Parsed<T> parser) {
        Request req = new Request.Builder().url(url).header("Referer", base() + "/").header("Accept-Language", "id,en-US;q=0.9").build();
        MangaRequestScope scope = MangaRequestScope.current();
        MangaRequestScope.newCall(CLIENT, req).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) { MangaRequestScope.runWith(scope, () -> MangaRequestScope.post(MAIN, () -> cb.onError(CloudflareHelper.errorMessage(e)))); }
            @Override public void onResponse(Call call, Response response) {
                try (Response res = response) {
                    if (!res.isSuccessful() || res.body() == null) throw new IOException("HTTP " + res.code());
                    Document d = Jsoup.parse(res.body().string(), res.request().url().toString());
                    if (d.title().equalsIgnoreCase("Just a moment...")) throw new IOException("Cloudflare");
                    if (scope == null) parser.parse(d);
                    else scope.runResponse(() -> {
                        try { parser.parse(d); }
                        catch (Exception e) { throw new IOException(e.getMessage(), e); }
                    });
                } catch (Exception e) {
                    MangaRequestScope.runWith(scope, () -> MangaRequestScope.post(MAIN, () -> cb.onError(CloudflareHelper.errorMessage(e))));
                }
            }
        });
    }
    private <T> void success(Result<T> cb, T data, boolean next) { MangaRequestScope.post(MAIN, () -> cb.onSuccess(data, next)); }
    private static String genreLabel(Element input, Document d) {
        String id = input.id();
        if (id.isEmpty()) return "";
        return text(d.selectFirst("label[for=" + id + "]"));
    }
    private static String genreSlug(String s) {
        return val(s).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "-").replaceAll("^-|-$", "");
    }
    @Override public void genres(Result<ArrayList<GenreItem>> cb) {
        fetch(base() + "/manga/", cb, d -> {
            ArrayList<GenreItem> out = new ArrayList<>();
            for (Element e : d.select("form.filters input[name='genre[]']")) {
                String id = e.attr("value"), label = genreLabel(e, d);
                if (id.matches("\\d+") && !label.isEmpty()) out.add(new GenreItem(label, id));
            }
            if (out.isEmpty()) throw new IOException("Genre Manhwa List tidak ditemukan");
            success(cb, out, false);
        });
    }
    private static String order(String sort) {
        switch (val(sort)) {
            case "popular": case "popularity": case "catalog_popular": return "popular";
            case "added": case "new": return "latest";
            case "az": case "title": return "title";
            case "za": case "titlereverse": return "titlereverse";
            case "default": return "";
            default: return "update";
        }
    }
    private static boolean homeOnly(String sort) {
        return "recommendation".equals(sort) || "weekly".equals(sort) || "monthly".equals(sort) || "alltime".equals(sort) || "featured".equals(sort);
    }
    private static boolean projectSort(String sort) {
        return "project".equals(sort) || "project_home".equals(sort);
    }
    @Override public void list(int page, String sort, String query, String filter, Result<ArrayList<MangaPost>> cb) {
        int p = Math.max(page, 1);
        String s = val(sort), q = val(query);
        LinkedHashSet<String> genres = new LinkedHashSet<>();
        String type = "", status = "", genreRoute = "";
        for (String part : val(filter).split("[|,]")) {
            String token = part.trim();
            if (token.startsWith("genre_route:")) genreRoute = token.substring(12);
            else if (token.startsWith("type:")) type = token.substring(5).toLowerCase(Locale.ROOT);
            else if (token.startsWith("status:")) status = token.substring(7).toLowerCase(Locale.ROOT);
            else if (!token.isEmpty() && !token.contains(":")) genres.add(token);
        }
        if (type.isEmpty() && s.matches("manga|manhwa|manhua|comic|novel")) type = s;
        if (status.isEmpty() && s.matches("ongoing|completed|hiatus")) status = s;
        final String t = type, st = status;
        if (!genreRoute.isEmpty() && q.isEmpty() && t.isEmpty() && st.isEmpty()) {
            String target = genreSlug(genreRoute);
            fetch(base() + "/manga/", cb, d -> {
                String archive = "";
                for (Element a : d.select("a[href*='/genres/']")) {
                    String candidate = path(a.absUrl("href"));
                    if (candidate.matches("/genres/[^/]+/?") && (genreSlug(text(a)).equals(target) || candidate.replaceFirst("^/genres/", "").replaceFirst("/$", "").equals(target))) {
                        archive = candidate; break;
                    }
                }
                if (!archive.isEmpty()) {
                    String url = absolute(archive.endsWith("/") ? archive : archive + "/") + (p > 1 ? "page/" + p + "/" : "");
                    fetch(url, cb, pageDoc -> {
                        LinkedHashMap<String, MangaPost> result = new LinkedHashMap<>();
                        for (Element item : pageDoc.select(".listupd .bs")) {
                            Element kind = item.selectFirst(".type");
                            add(result, item.selectFirst(".bsx > a[href]"), image(item.selectFirst("img")), kind == null ? "" : kind.className().replaceFirst("^type\\s*", "").trim(), text(item.selectFirst(".epxs")), text(item.selectFirst(".epxdate, .date")), "");
                        }
                        success(cb, new ArrayList<>(result.values()), pageDoc.selectFirst(".hpage a.r, .pagination a.next") != null);
                    });
                } else {
                    LinkedHashSet<String> ids = new LinkedHashSet<>();
                    for (Element e : d.select("form.filters input[name='genre[]']")) {
                        if (genres.contains(e.attr("value")) || genreSlug(genreLabel(e, d)).equals(target)) ids.add(e.attr("value"));
                    }
                    if (ids.isEmpty()) throw new IOException("Genre Manhwa List tidak dikenali");
                    requestList(p, s, q, ids, t, st, new LinkedHashSet<>(), cb);
                }
            });
            return;
        }
        if (((!q.isEmpty() || projectSort(s)) && !genres.isEmpty()) || genres.stream().anyMatch(g -> !g.matches("\\d+"))) {
            fetch(base() + "/manga/", cb, d -> {
                LinkedHashSet<String> ids = new LinkedHashSet<>();
                LinkedHashSet<String> searchGenres = new LinkedHashSet<>();
                for (String g : genres) {
                    for (Element e : d.select("form.filters input[name='genre[]']")) {
                        String label = genreLabel(e, d);
                        if (e.attr("value").equals(g) || label.equalsIgnoreCase(g) || genreSlug(label).equals(genreSlug(g))) {
                            ids.add(e.attr("value")); searchGenres.add(genreSlug(label)); break;
                        }
                    }
                }
                if (ids.size() != genres.size()) throw new IOException("Genre Manhwa List tidak dikenali");
                requestList(p, s, q, ids, t, st, searchGenres, cb);
            });
        } else requestList(p, s, q, genres, t, st, new LinkedHashSet<>(), cb);
    }
    private void requestList(int page, String sort, String query, LinkedHashSet<String> genres, String type, String status, LinkedHashSet<String> searchGenres, Result<ArrayList<MangaPost>> cb) {
        boolean filtered = !genres.isEmpty() || !type.isEmpty() || !status.isEmpty();
        boolean unfiltered = query.isEmpty() && !filtered;
        boolean home = unfiltered && homeOnly(sort);
        boolean project = query.isEmpty() && projectSort(sort);
        if (home && page > 1) { success(cb, new ArrayList<>(), false); return; }
        String url;
        if (home) url = base() + "/";
        else if (project) {
            url = base() + "/project/" + (page > 1 ? "page/" + page + "/" : "");
        }
        else if (!query.isEmpty()) {
            HttpUrl.Builder b = HttpUrl.parse(base() + "/" + (page > 1 ? "page/" + page + "/" : "")).newBuilder().addQueryParameter("s", query);
            for (String g : genres) b.addQueryParameter("genre[]", g);
            if (!type.isEmpty()) b.addQueryParameter("type", type);
            if (!status.isEmpty()) b.addQueryParameter("status", status);
            if (!sort.isEmpty() && !"latest".equals(sort)) b.addQueryParameter("order", order(sort));
            url = b.build().toString();
        } else {
            HttpUrl.Builder b = HttpUrl.parse(base() + "/manga/").newBuilder();
            if (page > 1) b.addQueryParameter("page", String.valueOf(page));
            for (String g : genres) b.addQueryParameter("genre[]", g);
            b.addQueryParameter("type", type);
            if (!status.isEmpty()) b.addQueryParameter("status", status);
            b.addQueryParameter("order", order(sort));
            url = b.build().toString();
        }
        fetch(url, cb, d -> {
            LinkedHashMap<String, MangaPost> out = new LinkedHashMap<>();
            if (home && sort.matches("weekly|monthly|alltime")) {
                for (Element item : d.select(".wpop-" + sort + " li")) {
                    Element a = item.selectFirst(".leftseries h2 a[href]");
                    ArrayList<String> gs = new ArrayList<>();
                    for (Element g : item.select("a[href*='/genres/']")) gs.add(text(g));
                    add(out, a, image(item.selectFirst("img")), "", "", "", String.join(", ", gs));
                }
            } else if (home && "featured".equals(sort)) {
                for (Element item : d.select(".swiper-slide")) {
                    Element a = item.selectFirst("a[href*='/manga/']");
                    Element img = item.selectFirst("img");
                    if (a != null && img != null && !img.attr("alt").isEmpty()) a.attr("title", img.attr("alt"));
                    add(out, a, image(img), "", "", "", "");
                }
            } else {
                String selector = home ? ".series-gen .tab-pane .bs" : ".listupd .bs";
                for (Element item : d.select(selector)) {
                    Element a = item.selectFirst(".bsx > a[href]");
                    Element kind = item.selectFirst(".type");
                    String typeLabel = kind == null ? "" : kind.className().replaceFirst("^type\\s*", "").trim();
                    add(out, a, image(item.selectFirst("img")), typeLabel, text(item.selectFirst(".epxs")), text(item.selectFirst(".epxdate, .date")), "");
                }
            }
            if (out.isEmpty() && (home || d.selectFirst(".listupd, .releases") == null)) throw new IOException("Listing Manhwa List tidak ditemukan");
            boolean next = !home && d.selectFirst(".hpage a.r[href], .pagination a.next[href]") != null;
            ArrayList<MangaPost> results = new ArrayList<>(out.values());
            if ((!query.isEmpty() || project) && filtered) {
                ArrayList<MangaPost> matches = new ArrayList<>();
                for (MangaPost post : results) {
                    if (!type.isEmpty() && !post.typeLabel.isEmpty() && !type.equalsIgnoreCase(post.typeLabel)) continue;
                    if (!status.isEmpty() || !searchGenres.isEmpty() || (!type.isEmpty() && post.typeLabel.isEmpty())) {
                        Request request = new Request.Builder().url(absolute(post.slug)).header("Referer", base() + "/").build();
                        try (Response res = MangaRequestScope.newCall(CLIENT, request).execute()) {
                            if (!res.isSuccessful() || res.body() == null) throw new IOException("HTTP " + res.code());
                            Document detail = Jsoup.parse(res.body().string(), res.request().url().toString());
                            if (detail.selectFirst("h1.entry-title") == null) throw new IOException("Detail filter Manhwa List tidak ditemukan");
                            if (!type.isEmpty() && !type.equalsIgnoreCase(meta(detail, "Type"))) continue;
                            if (!status.isEmpty() && !status.equalsIgnoreCase(meta(detail, "Status"))) continue;
                            LinkedHashSet<String> actualGenres = new LinkedHashSet<>();
                            ArrayList<String> labels = new ArrayList<>();
                            for (Element genre : detail.select(".mgen a")) {
                                actualGenres.add(genreSlug(text(genre)));
                                labels.add(text(genre));
                            }
                            if (!actualGenres.containsAll(searchGenres)) continue;
                            post.genre = String.join(", ", labels);
                            post.status = meta(detail, "Status");
                            post.typeLabel = meta(detail, "Type").toUpperCase(Locale.ROOT);
                        }
                    }
                    matches.add(post);
                }
                results = matches;
            }
            success(cb, results, next);
        });
    }
    private void add(LinkedHashMap<String, MangaPost> out, Element a, String cover, String kind, String chapter, String date, String genres) {
        if (a == null) return;
        String slug = path(a.absUrl("href"));
        if (!slug.matches("/manga/[^/]+/?")) return;
        String title = val(a.attr("title"));
        if (title.isEmpty()) title = text(a);
        if (title.isEmpty()) return;
        MangaPost post = new MangaPost(slug, title, cover, "", "", "", genres, kind, chapter.replaceFirst("(?i)^ch\\.\\s*", "Chapter "), date).withSource(SOURCE, sourceLabel());
        post.typeLabel = kind.toUpperCase(Locale.ROOT);
        out.putIfAbsent(slug, post);
    }
    private static String meta(Document d, String label) {
        for (Element e : d.select(".imptdt")) {
            String s = text(e);
            if (s.regionMatches(true, 0, label + " ", 0, label.length() + 1)) return s.substring(label.length()).trim();
        }
        return "";
    }
    @Override public void detail(String slug, Result<MangaPost> cb) {
        fetch(absolute(slug), cb, d -> {
            String title = text(d.selectFirst("h1.entry-title"));
            if (title.isEmpty()) throw new IOException("Detail Manhwa List tidak ditemukan");
            String cover = image(d.selectFirst(".thumb img"));
            Element og = d.selectFirst("meta[property=og:image]");
            if (cover.isEmpty() && og != null) cover = og.attr("content");
            ArrayList<String> genres = new ArrayList<>();
            for (Element e : d.select(".mgen a")) if (!text(e).isEmpty()) genres.add(text(e));
            String kind = meta(d, "Type");
            MangaPost post = new MangaPost(path(slug), title, cover, meta(d, "Author"), meta(d, "Status"), text(d.selectFirst(".entry-content[itemprop=description]")), String.join(", ", genres), kind).withSource(SOURCE, sourceLabel());
            post.typeLabel = kind.toUpperCase(Locale.ROOT);
            ArrayList<MangaChapter> chapters = parseChapters(d);
            post.totalChapters = chapters.size();
            if (!chapters.isEmpty()) {
                post.latestChapter = chapters.get(0).title;
                post.latestChapterDate = chapters.get(0).date;
            }
            post.info = meta(d, "Released");
            success(cb, post, false);
        });
    }
    private static ArrayList<MangaChapter> parseChapters(Document d) {
        LinkedHashMap<String, MangaChapter> out = new LinkedHashMap<>();
        for (Element a : d.select("#chapterlist li a[href]")) {
            String name = text(a.selectFirst(".chapternum"));
            Matcher m = CHAPTER.matcher(name);
            if (!m.find()) continue;
            float index = Float.parseFloat(m.group(1).replace(',', '.'));
            if (!Float.isFinite(index)) continue;
            String slug = path(a.absUrl("href"));
            out.putIfAbsent(slug, new MangaChapter(slug, index, name.substring(m.end()).trim(), text(a.selectFirst(".chapterdate"))));
        }
        ArrayList<MangaChapter> result = new ArrayList<>(out.values());
        result.sort((a,b) -> Float.compare(b.index, a.index));
        return result;
    }
    @Override public void chapters(String slug, Result<ArrayList<MangaChapter>> cb) {
        fetch(absolute(slug), cb, d -> {
            ArrayList<MangaChapter> out = parseChapters(d);
            if (out.isEmpty()) throw new IOException("Daftar chapter Manhwa List tidak ditemukan");
            success(cb, out, false);
        });
    }
    private static ArrayList<String> readerImages(Document d) {
        for (Element script : d.select("script")) {
            String js = script.data();
            int start = js.indexOf("ts_reader.run(");
            if (start < 0) continue;
            int begin = js.indexOf('{', start);
            if (begin < 0) continue;
            int depth = 0, end = -1;
            boolean quoted = false, escaped = false;
            for (int i = begin; i < js.length(); i++) {
                char c = js.charAt(i);
                if (quoted) {
                    if (escaped) escaped = false;
                    else if (c == '\\') escaped = true;
                    else if (c == '"') quoted = false;
                } else if (c == '"') quoted = true;
                else if (c == '{') depth++;
                else if (c == '}' && --depth == 0) { end = i + 1; break; }
            }
            if (end < 0) continue;
            try {
                JsonObject data = JsonParser.parseString(js.substring(begin, end)).getAsJsonObject();
                JsonArray sources = data.getAsJsonArray("sources");
                String preferred = data.has("defaultSource") && !data.get("defaultSource").isJsonNull() ? data.get("defaultSource").getAsString() : "";
                ArrayList<String> fallback = new ArrayList<>();
                if (sources == null) continue;
                for (JsonElement element : sources) {
                    JsonObject source = element.getAsJsonObject();
                    JsonArray images = source.getAsJsonArray("images");
                    if (images == null) continue;
                    ArrayList<String> result = new ArrayList<>();
                    for (JsonElement img : images) {
                        if (!img.isJsonPrimitive()) continue;
                        String url = img.getAsString();
                        if (url.startsWith("https://") || url.startsWith("http://")) result.add(url);
                    }
                    if (result.isEmpty()) continue;
                    if (fallback.isEmpty()) fallback = result;
                    if (source.has("source") && preferred.equals(source.get("source").getAsString())) return result;
                }
                if (!fallback.isEmpty()) return fallback;
            } catch (RuntimeException ignored) {}
        }
        ArrayList<String> out = new ArrayList<>();
        for (Element e : d.select("#readerarea img")) {
            String url = image(e);
            if (!url.isEmpty()) out.add(url);
        }
        return out;
    }
    @Override public void pages(String slug, float index, Result<ArrayList<String>> cb) {
        chapters(slug, new Result<ArrayList<MangaChapter>>() {
            @Override public void onSuccess(ArrayList<MangaChapter> data, boolean next) {
                for (MangaChapter ch : data) {
                    if (Math.abs(ch.index - index) > 0.0001f) continue;
                    fetch(absolute(ch.slug), cb, d -> {
                        ArrayList<String> images = readerImages(d);
                        if (images.isEmpty()) throw new IOException("Gambar chapter Manhwa List tidak ditemukan");
                        success(cb, images, false);
                    });
                    return;
                }
                cb.onError("Chapter Manhwa List tidak ditemukan");
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }
}
