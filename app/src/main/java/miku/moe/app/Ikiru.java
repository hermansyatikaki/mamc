package miku.moe.app;

import android.os.Handler;
import android.os.Looper;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonNull;
import com.google.gson.JsonParser;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import okhttp3.CacheControl;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class Ikiru extends KomikcastClient {
    protected static String base() { return MangaSettingsManager.getSourceDomain(MangaSettingsManager.MANGA_SOURCE_IKIRU); }
    private static final long CACHE_TTL = 12L * 60L * 1000L;
    private static final OkHttpClient CLIENT = MangaHttpClient.newBuilder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).retryOnConnectionFailure(true).build();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final MangaMemoryCache<String, JsonObject> DETAIL_DATA_CACHE = new MangaMemoryCache<>(32, CACHE_TTL);
    private static final MangaMemoryCache<String, MangaPost> DETAIL_CACHE = new MangaMemoryCache<>(64, CACHE_TTL);
    private static final MangaMemoryCache<String, ArrayList<MangaChapter>> CHAPTER_CACHE = new MangaMemoryCache<>(64, CACHE_TTL);
    private static final MangaMemoryCache<String, ArrayList<String>> PAGE_CACHE = new MangaMemoryCache<>(24, CACHE_TTL);
    private static final MangaMemoryCache<String, ArrayList<MangaPost>> LIST_CACHE = new MangaMemoryCache<>(48, CACHE_TTL);
    private static final MangaMemoryCache<String, Boolean> LIST_NEXT_CACHE = new MangaMemoryCache<>(48, CACHE_TTL);
    private static final MangaMemoryCache<String, ArrayList<GenreItem>> GENRE_CACHE = new MangaMemoryCache<>(2, 24L * 60L * 60L * 1000L);
    public static void clearSessionCaches() {
        DETAIL_DATA_CACHE.clear();
        DETAIL_CACHE.clear();
        CHAPTER_CACHE.clear();
        PAGE_CACHE.clear();
        LIST_CACHE.clear();
        LIST_NEXT_CACHE.clear();
        GENRE_CACHE.clear();
    }

    private final OkHttpClient client = CLIENT;

    @Override protected String sourceLabel() { return "Ikiru"; }

    @Override public void list(int page, String sort, String query, Result<ArrayList<MangaPost>> cb) { list(page, sort, query, "", cb); }

    @Override public void list(int page, String sort, String query, String genre, Result<ArrayList<MangaPost>> cb) {
        MangaCoroutines.io(() -> {
            try {
                int safePage = Math.max(1, page);
                String key = base() + "|" + safePage + "|" + (sort == null ? "" : sort) + "|" + (query == null ? "" : query) + "|" + (genre == null ? "" : genre);
                ArrayList<MangaPost> cached = LIST_CACHE.get(key);
                if (cached != null) {
                    Boolean cachedHasNext = LIST_NEXT_CACHE.get(key);
                    MangaCoroutines.main(() -> cb.onSuccess(new ArrayList<>(cached), cachedHasNext != null && cachedHasNext));
                    return;
                }
                String url = buildSearchUrl(safePage, sort, query, genre);
                Document document = Jsoup.parse(execute(url, base() + "/"), url);
                if (document.selectFirst("main h1") == null || document.selectFirst("#cq") == null) throw new IOException("Pustaka Ikiru tidak ditemukan");
                ArrayList<MangaPost> out = parseListing(document);
                Element active = document.selectFirst(".pagination-active");
                if (active != null && !String.valueOf(safePage).equals(active.text().trim())) throw new IOException("Pagination Ikiru tidak sesuai");
                Element next = document.selectFirst("button[aria-label=\"Halaman berikutnya\"]");
                boolean hasNext = !out.isEmpty() && next != null && !next.hasAttr("disabled") && !"true".equalsIgnoreCase(next.attr("aria-disabled"));
                LIST_CACHE.put(key, new ArrayList<>(out));
                LIST_NEXT_CACHE.put(key, hasNext);
                MangaCoroutines.main(() -> cb.onSuccess(out, hasNext));
            } catch(Exception e) {  MangaCoroutines.main(() -> cb.onError(CloudflareHelper.errorMessage(e))); }
        });
    }

    @Override public void genres(Result<ArrayList<GenreItem>> cb) {
        ArrayList<GenreItem> cached = GENRE_CACHE.get(base());
        if (cached != null) { cb.onSuccess(new ArrayList<>(cached), false); return; }
        MangaCoroutines.io(() -> {
            try {
                ArrayList<GenreItem> out = fetchGenres();
                GENRE_CACHE.put(base(), new ArrayList<>(out));
                MangaCoroutines.main(() -> cb.onSuccess(out, false));
            } catch(Exception e) {
                ArrayList<GenreItem> fallback = fallbackGenres();
                MangaCoroutines.main(() -> cb.onSuccess(fallback, false));
            }
        });
    }

    @Override public void enrichLatest(ArrayList<MangaPost> list, Runnable done) {
        if (list == null || list.isEmpty()) { if (done != null) MangaCoroutines.main(done); return; }
        if (!MangaSettingsManager.shouldLoadLatestChapterLabel()) { if (done != null) MangaCoroutines.main(done); return; }
        final java.util.concurrent.atomic.AtomicInteger remaining = new java.util.concurrent.atomic.AtomicInteger(0);
        for (MangaPost p : list) if (p != null && (p.latestChapter == null || p.latestChapter.trim().isEmpty()) && p.slug != null && !p.slug.isEmpty()) remaining.incrementAndGet();
        if (remaining.get() == 0) { if (done != null) MangaCoroutines.main(done); return; }
        for (MangaPost p : list) {
            if (p == null || (p.latestChapter != null && !p.latestChapter.trim().isEmpty()) || p.slug == null || p.slug.isEmpty()) continue;
            chapters(p.slug, new Result<ArrayList<MangaChapter>>() {
                @Override public void onSuccess(ArrayList<MangaChapter> chapters, boolean hasNext) {
                    if (chapters != null && !chapters.isEmpty()) {
                        MangaChapter newest = chapters.get(0);
                        for (MangaChapter ch : chapters) if (ch.index > newest.index) newest = ch;
                        p.latestChapter = newest.title == null || newest.title.isEmpty() ? "Chapter " + MangaChapter.formatIndex(newest.index) : newest.title;
                        p.latestChapterDate = newest.date == null ? "" : newest.date;
                    }
                    if (remaining.decrementAndGet() <= 0 && done != null) done.run();
                }
                @Override public void onError(String message) { if (remaining.decrementAndGet() <= 0 && done != null) done.run(); }
            });
        }
    }

    @Override public void detail(String slug, Result<MangaPost> cb) {
        String cleanSlug = normalizeMangaSlug(slug);
        MangaPost cached = DETAIL_CACHE.get(base() + "|" + cleanSlug);
        if (cached != null) { cb.onSuccess(cached, false); return; }
        MangaCoroutines.io(() -> {
            try {
                MangaPost post = parseDetail(fetchDetailData(cleanSlug), cleanSlug);
                if (post == null) { MangaCoroutines.main(() -> cb.onError("Detail Ikiru kosong")); return; }
                DETAIL_CACHE.put(base() + "|" + cleanSlug, post);
                MangaCoroutines.main(() -> cb.onSuccess(post, false));
            } catch(Exception e) {  MangaCoroutines.main(() -> cb.onError("Detail Ikiru gagal dibaca")); }
        });
    }

    @Override public void chapters(String slug, Result<ArrayList<MangaChapter>> cb) {
        String cleanSlug = normalizeMangaSlug(slug);
        ArrayList<MangaChapter> cached = CHAPTER_CACHE.get(base() + "|" + cleanSlug);
        if (cached != null) { cb.onSuccess(new ArrayList<>(cached), false); return; }
        MangaCoroutines.io(() -> {
            try {
                ArrayList<MangaChapter> out = parseChapters(fetchDetailData(cleanSlug), cleanSlug);
                if (out.isEmpty()) throw new IOException("Parser chapter Ikiru menghasilkan 0 item");
                CHAPTER_CACHE.put(base() + "|" + cleanSlug, new ArrayList<>(out));
                MangaCoroutines.main(() -> cb.onSuccess(out, false));
            } catch(Exception e) {  MangaCoroutines.main(() -> cb.onError("Chapter Ikiru gagal dibaca")); }
        });
    }

    @Override public void pages(String slug, float index, Result<ArrayList<String>> cb) {
        String pageKey = base() + "|" + normalizeMangaSlug(slug) + "#" + MangaChapter.formatIndex(index);
        ArrayList<String> cached = PAGE_CACHE.get(pageKey);
        if (cached != null) {
            for (String pageUrl : cached) MangaImageLoader.registerImageReferer(pageUrl, base() + "/");
            cb.onSuccess(new ArrayList<>(cached), false);
            return;
        }
        chapters(slug, new Result<ArrayList<MangaChapter>>() {
            @Override public void onSuccess(ArrayList<MangaChapter> chapters, boolean hasNext) {
                MangaChapter chapter = null;
                if (chapters != null) for (MangaChapter ch : chapters) if (Math.abs(ch.index - index) < 0.0001f) { chapter = ch; break; }
                if (chapter == null || chapter.slug == null || chapter.slug.isEmpty()) { cb.onError("Chapter Ikiru tidak ditemukan"); return; }
                getDocument(toAbsolute(chapter.slug), new Result<Document>() {
                    @Override public void onSuccess(Document document, boolean ignored) {
                        MangaCoroutines.io(() -> {
                            try {
                                ArrayList<String> out = parsePages(document);
                                if (out.isEmpty()) throw new IOException("Parser reader Ikiru menghasilkan 0 gambar");
                                for (String pageUrl : out) MangaImageLoader.registerImageReferer(pageUrl, base() + "/");
                                PAGE_CACHE.put(pageKey, new ArrayList<>(out));
                                MangaCoroutines.main(() -> cb.onSuccess(out, false));
                            } catch(Exception e) {  MangaCoroutines.main(() -> cb.onError("Halaman Ikiru gagal dibaca")); }
                        });
                    }
                    @Override public void onError(String message) { cb.onError(message); }
                });
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    private String buildSearchUrl(int page, String sort, String query, String genre) throws Exception {
        String cleanSort = sort == null ? "" : sort.trim().toLowerCase(Locale.ROOT);
        String type = typeParam(cleanSort);
        String order = "popular";
        String source = "";
        String status = "";
        String author = "";
        String artist = "";
        String minChap = "";
        if ("latest".equals(cleanSort) || "update".equals(cleanSort) || "updated".equals(cleanSort) || "project".equals(cleanSort) || "projects".equals(cleanSort) || "mirror".equals(cleanSort)) order = "update";
        else if ("added".equals(cleanSort) || "created".equals(cleanSort) || "new".equals(cleanSort) || "newest".equals(cleanSort)) order = "added";
        else if ("rating".equals(cleanSort) || "rate".equals(cleanSort)) order = "rating";
        else if ("az".equals(cleanSort) || "title".equals(cleanSort)) order = "title";
        if ("project".equals(cleanSort) || "projects".equals(cleanSort)) source = "project";
        else if ("mirror".equals(cleanSort)) source = "mirror";
        if ("ongoing".equals(cleanSort)) status = "Ongoing";
        else if ("completed".equals(cleanSort) || "complete".equals(cleanSort)) status = "Completed";
        LinkedHashSet<String> genres = new LinkedHashSet<>();
        LinkedHashSet<String> excluded = new LinkedHashSet<>();
        if (genre != null) for (String part : genre.split("\\|")) {
            String item = part.trim();
            if (item.isEmpty()) continue;
            int split = item.indexOf(':');
            String key = split > 0 ? item.substring(0, split).toLowerCase(Locale.ROOT) : "genre";
            String value = split > 0 ? item.substring(split + 1).trim() : item;
            if (value.isEmpty()) continue;
            if ("type".equals(key)) {
                String filteredType = typeParam(value);
                if (!filteredType.isEmpty()) type = filteredType;
            } else if ("status".equals(key)) {
                if ("ongoing".equalsIgnoreCase(value)) status = "Ongoing";
                else if ("completed".equalsIgnoreCase(value)) status = "Completed";
                else throw new IOException("Status filter tidak tersedia di Ikiru baru");
            } else if ("source".equals(key)) {
                if ("project".equalsIgnoreCase(value) || "mirror".equalsIgnoreCase(value)) source = value.toLowerCase(Locale.ROOT);
            } else if ("minchap".equals(key)) {
                try {
                    int minimum = Integer.parseInt(value);
                    if (minimum > 0) minChap = String.valueOf(Math.min(minimum, 10000));
                } catch (NumberFormatException ignored) { }
            } else if ("author".equals(key)) {
                author = value.substring(0, Math.min(value.length(), 100));
            } else if ("artist".equals(key)) {
                artist = value.substring(0, Math.min(value.length(), 100));
            } else if ("genre_exclude".equals(key)) {
                if (value.startsWith("genre:")) value = value.substring(6);
                excluded.add(genreName(value));
            } else if ("genre".equals(key)) {
                genres.add(genreName(value));
            }
        }
        genres.removeAll(excluded);
        HttpUrl.Builder builder = HttpUrl.parse(base() + "/advanced-search").newBuilder()
                .addQueryParameter("page", String.valueOf(page)).addQueryParameter("sort", order);
        if (query != null && !query.trim().isEmpty()) builder.addQueryParameter("q", query.trim());
        if (!source.isEmpty()) builder.addQueryParameter("source", source);
        if (!type.isEmpty()) builder.addQueryParameter("type", type);
        if (!status.isEmpty()) builder.addQueryParameter("status", status);
        if (!minChap.isEmpty()) builder.addQueryParameter("minChap", minChap);
        if (!author.isEmpty()) builder.addQueryParameter("author", author);
        if (!artist.isEmpty()) builder.addQueryParameter("artist", artist);
        for (String name : genres) if (!name.isEmpty()) builder.addQueryParameter("genre", name);
        for (String name : excluded) if (!name.isEmpty()) builder.addQueryParameter("exclude", name);
        return builder.build().toString();
    }

    private String genreName(String value) throws Exception {
        ArrayList<GenreItem> known = GENRE_CACHE.get(base());
        if (known != null) for (GenreItem item : known) {
            if (item.value.startsWith("genre:") && (item.title.equalsIgnoreCase(value) || item.title.replace(' ', '-').equalsIgnoreCase(value))) return item.title;
        }
        if (value.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) throw new IOException("Pilih ulang genre Ikiru dari daftar baru");
        for (GenreItem item : fallbackGenres()) if (item.value.startsWith("genre:") && (item.title.equalsIgnoreCase(value) || item.title.replace(' ', '-').equalsIgnoreCase(value))) return item.title;
        return value;
    }

    private static String typeParam(String value) {
        if ("manhwa".equalsIgnoreCase(value)) return "Manhwa";
        if ("manhua".equalsIgnoreCase(value)) return "Manhua";
        if ("manga".equalsIgnoreCase(value)) return "Manga";
        return "";
    }

    private ArrayList<MangaPost> parseListing(Document document) {
        ArrayList<MangaPost> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        NuxtData payload = NuxtData.read(document);
        Map<String, JsonObject> metadata = payload == null ? new HashMap<>() : payload.series();
        for (Element card : document.select("main article.card")) {
            Element link = card.selectFirst("a.cover[href*=/series/]");
            Element titleNode = card.selectFirst("h3 a");
            if (link == null || titleNode == null) continue;
            String slug = normalizeMangaSlug(link.absUrl("href"));
            String title = cleanTitle(titleNode.text());
            if (slug.isEmpty() || title.isEmpty() || !seen.add(slug)) continue;
            JsonObject data = metadata.get(slug);
            String type = getString(data, "type");
            if ("novel".equalsIgnoreCase(type)) continue;
            if (type.isEmpty()) {
                String origin = link.select(".origin-badge-v24").text();
                if (origin.contains("Korea")) type = "Manhwa";
                else if (origin.contains("Tiongkok") || origin.contains("China")) type = "Manhua";
                else if (origin.contains("Jepang")) type = "Manga";
            }
            Element image = link.selectFirst("img[src]");
            String cover = normalizeImageUrl(firstNonEmpty(image == null ? "" : image.absUrl("src"), getString(data, "coverUrl"), getString(data, "img")));
            if (!cover.isEmpty()) MangaImageLoader.registerImageReferer(cover, base() + "/");
            String latest = "";
            String date = "";
            Element chapter = card.selectFirst("a.chapter-link[href*=/chapter/]");
            if (chapter != null) {
                String number = chapterNumberFromUrl(chapter.absUrl("href"));
                if (!number.isEmpty()) latest = "Chapter " + number;
                Element time = chapter.selectFirst("time, .small");
                if (time != null) date = firstNonEmpty(time.attr("datetime"), time.text());
            }
            if (latest.isEmpty()) {
                String number = firstNonEmpty(getString(data, "latestChapter"), getString(data, "chap"));
                if (!number.isEmpty()) latest = "Chapter " + number;
            }
            date = firstNonEmpty(getString(data, "latestChapterTime"), date);
            MangaPost post = new MangaPost(stableSlug(slug), title, cover, names(data, "author"), normalizeStatus(getString(data, "status")), plain(getString(data, "synopsis")), firstNonEmpty(names(data, "genreNames"), names(data, "genreObjects"), names(data, "genres")), typeLabel(type), latest, datePart(date))
                    .withSource(MangaSettingsManager.MANGA_SOURCE_IKIRU, "Ikiru");
            out.add(post);
        }
        return out;
    }

    private ArrayList<GenreItem> fetchGenres() throws Exception {
        String url = base() + "/advanced-search";
        Document document = Jsoup.parse(execute(url), url);
        ArrayList<GenreItem> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (Element input : document.select("main input[type=checkbox][value]")) {
            if (input.hasAttr("id")) continue;
            String name = input.val().trim();
            if (!name.isEmpty() && !"on".equalsIgnoreCase(name) && !"true".equalsIgnoreCase(name) && seen.add(name.toLowerCase(Locale.ROOT))) out.add(new GenreItem(name, "genre:" + name));
        }
        NuxtData payload = NuxtData.read(document);
        if (payload != null) {
            JsonObject result = payload.named("genres-list");
            for (JsonElement item : getArray(result, "data")) {
                if (!item.isJsonObject()) continue;
                String name = getString(item.getAsJsonObject(), "name");
                if (!name.isEmpty() && seen.add(name.toLowerCase(Locale.ROOT))) out.add(new GenreItem(name, "genre:" + name));
            }
        }
        if (out.isEmpty()) throw new IOException("Genre Ikiru kosong");
        appendStaticFilters(out);
        return out;
    }

    private static void appendStaticFilters(ArrayList<GenreItem> out) {
        out.add(new GenreItem("Manga", "type:manga"));
        out.add(new GenreItem("Manhwa", "type:manhwa"));
        out.add(new GenreItem("Manhua", "type:manhua"));
        out.add(new GenreItem("Ongoing", "status:ongoing"));
        out.add(new GenreItem("Completed", "status:completed"));
    }

    private JsonObject fetchDetailData(String slug) throws Exception {
        if (slug.isEmpty()) throw new IOException("Slug Ikiru kosong");
        String key = base() + "|" + slug;
        JsonObject cached = DETAIL_DATA_CACHE.get(key);
        if (cached != null) return cached;
        String url = seriesUrl(slug);
        Document document = Jsoup.parse(execute(url), url);
        NuxtData payload = NuxtData.read(document);
        if (payload == null) throw new IOException("Payload detail Ikiru tidak ditemukan");
        JsonObject result = payload.named("series-detail-");
        JsonObject data = getObject(result, "data");
        if (getString(data, "title").isEmpty()) throw new IOException("Detail Ikiru kosong");
        if (parseChapters(data, slug).isEmpty()) {
            JsonArray chapters = new JsonArray();
            LinkedHashSet<String> seen = new LinkedHashSet<>();
            for (Element link : document.select("main a[href*=/chapter/]:has(strong)")) {
                String chapterUrl = link.absUrl("href");
                if (!slug.equals(normalizeMangaSlug(chapterUrl))) continue;
                String number = chapterNumberFromUrl(chapterUrl);
                if (number.isEmpty() || !seen.add(number)) continue;
                JsonObject chapter = new JsonObject();
                chapter.addProperty("chapterNumber", number);
                Element title = link.selectFirst("strong");
                Element date = link.selectFirst("time, .small");
                chapter.addProperty("title", title == null ? "" : title.text());
                chapter.addProperty("publishedAt", date == null ? "" : firstNonEmpty(date.attr("datetime"), date.text()));
                chapters.add(chapter);
            }
            data.add("chapters", chapters);
        }
        DETAIL_DATA_CACHE.put(key, data);
        return data;
    }

    private MangaPost parseDetail(JsonObject data, String slug) {
        String title = cleanTitle(getString(data, "title"));
        if (title.isEmpty()) return null;
        String cover = normalizeImageUrl(firstNonEmpty(getString(data, "coverUrl"), getString(data, "img"), getString(data, "thumb")));
        if (!cover.isEmpty()) MangaImageLoader.registerImageReferer(cover, seriesUrl(slug));
        String author = names(data, "author");
        String artist = names(data, "artist");
        if (!artist.isEmpty() && !author.toLowerCase(Locale.ROOT).contains(artist.toLowerCase(Locale.ROOT))) author = author.isEmpty() ? artist : author + ", " + artist;
        ArrayList<MangaChapter> chapters = parseChapters(data, slug);
        MangaChapter newest = newestChapter(chapters);
        MangaPost post = new MangaPost(stableSlug(slug), title, cover, author, normalizeStatus(getString(data, "status")), plain(getString(data, "synopsis")), firstNonEmpty(names(data, "genreNames"), names(data, "genreObjects"), names(data, "genres")), typeLabel(getString(data, "type")), newest == null ? "" : newest.title, newest == null ? "" : newest.date)
                .withSource(MangaSettingsManager.MANGA_SOURCE_IKIRU, "Ikiru");
        post.info = names(data, "altTitles");
        post.totalChapters = chapters.size();
        return post;
    }

    private ArrayList<MangaChapter> parseChapters(JsonObject data, String slug) {
        ArrayList<MangaChapter> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (JsonElement element : getArray(data, "chapters")) {
            if (!element.isJsonObject()) continue;
            JsonObject item = element.getAsJsonObject();
            String raw = firstNonEmpty(getString(item, "chapterNumber"), getString(item, "number"));
            if (!raw.matches("[0-9]+(?:[.,][0-9]+)?")) continue;
            double number;
            try { number = Double.parseDouble(raw.replace(',', '.')); } catch (NumberFormatException e) { continue; }
            if (!Double.isFinite(number)) continue;
            String normalized = formatChapterNumber(number);
            if (!seen.add(normalized)) continue;
            JsonElement chapterNumber = item.has("chapterNumber") ? item.get("chapterNumber") : item.get("number");
            String chapterPathNumber = chapterNumber != null && chapterNumber.isJsonPrimitive() && chapterNumber.getAsJsonPrimitive().isNumber() ? normalized : raw.replace(',', '.');
            String path = HttpUrl.parse(seriesUrl(slug)).newBuilder().addPathSegment("chapter").addPathSegment(chapterPathNumber).build().encodedPath();
            String title = cleanChapterTitle(getString(item, "title"));
            if (title.isEmpty()) title = "Chapter " + normalized;
            String date = datePart(firstNonEmpty(getString(item, "publishedAt"), getString(item, "createdAt"), getString(item, "updatedAt")));
            out.add(new MangaChapter(path, (float) number, title, date));
        }
        out.sort((left, right) -> Float.compare(right.index, left.index));
        return out;
    }

    private static String stableSlug(String slug) {
        return "/manga/" + slug + "/";
    }

    private static String seriesUrl(String slug) {
        return HttpUrl.parse(base() + "/series").newBuilder().addPathSegment(slug).build().toString();
    }

    private static String chapterNumberFromUrl(String url) {
        HttpUrl parsed = HttpUrl.parse(url);
        if (parsed == null) return "";
        java.util.List<String> segments = parsed.pathSegments();
        if (segments.size() < 4 || !"chapter".equals(segments.get(2))) return "";
        String value = segments.get(3);
        return value.matches("[0-9]+(?:[.,][0-9]+)?") ? value.replace(',', '.') : "";
    }

    private static String plain(String html) {
        return html == null || html.isEmpty() ? "" : Jsoup.parseBodyFragment(html).text().trim();
    }

    private static String names(JsonObject data, String key) {
        if (data == null || !data.has(key)) return "";
        return names(data.get(key));
    }

    private static String names(JsonElement value) {
        if (value == null || value.isJsonNull()) return "";
        if (value.isJsonPrimitive()) return value.getAsString().trim();
        if (value.isJsonObject()) return getString(value.getAsJsonObject(), "name");
        LinkedHashSet<String> result = new LinkedHashSet<>();
        for (JsonElement item : value.getAsJsonArray()) {
            String name = names(item);
            if (!name.isEmpty()) result.add(name);
        }
        return android.text.TextUtils.join(", ", result);
    }

    private static final class NuxtData {
        private final JsonArray values;
        private final Map<Integer, JsonElement> decoded = new HashMap<>();

        private NuxtData(JsonArray values) { this.values = values; }

        static NuxtData read(Document document) {
            Element script = document.selectFirst("script#__NUXT_DATA__");
            if (script == null) return null;
            try {
                JsonElement element = JsonParser.parseString(script.data());
                if (element.isJsonArray()) return new NuxtData(element.getAsJsonArray());
            } catch (Exception ignored) { }
            return null;
        }

        private int reference(JsonElement value) {
            if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return -1;
            try { return value.getAsInt(); } catch (Exception e) { return -1; }
        }

        private JsonElement dereference(JsonElement value) {
            int index = reference(value);
            return index >= 0 && index < values.size() ? values.get(index) : JsonNull.INSTANCE;
        }

        private JsonElement decode(JsonElement ref, int depth, HashSet<Integer> active) {
            int index = reference(ref);
            if (index < 0 || index >= values.size() || depth > 40 || active.contains(index)) return JsonNull.INSTANCE;
            JsonElement cached = decoded.get(index);
            if (cached != null) return cached;
            active.add(index);
            JsonElement raw = values.get(index);
            JsonElement result = raw;
            if (raw.isJsonObject()) {
                JsonObject object = new JsonObject();
                for (Map.Entry<String, JsonElement> entry : raw.getAsJsonObject().entrySet()) object.add(entry.getKey(), decode(entry.getValue(), depth + 1, active));
                result = object;
            } else if (raw.isJsonArray()) {
                JsonArray array = raw.getAsJsonArray();
                String marker = array.size() > 0 && array.get(0).isJsonPrimitive() && array.get(0).getAsJsonPrimitive().isString() ? array.get(0).getAsString() : "";
                if (array.size() == 2 && ("ShallowReactive".equals(marker) || "Reactive".equals(marker) || "Ref".equals(marker) || "ShallowRef".equals(marker))) result = decode(array.get(1), depth + 1, active);
                else if (array.size() == 2 && ("Date".equals(marker) || "BigInt".equals(marker))) result = array.get(1);
                else {
                    JsonArray list = new JsonArray();
                    for (JsonElement item : array) list.add(decode(item, depth + 1, active));
                    result = list;
                }
            }
            active.remove(index);
            decoded.put(index, result);
            return result;
        }

        JsonObject named(String key) {
            for (JsonElement value : values) {
                if (!value.isJsonObject()) continue;
                for (Map.Entry<String, JsonElement> entry : value.getAsJsonObject().entrySet()) {
                    if (!entry.getKey().equals(key) && !entry.getKey().startsWith(key)) continue;
                    JsonElement result = decode(entry.getValue(), 0, new HashSet<>());
                    if (result.isJsonObject() && result.getAsJsonObject().has("data")) return result.getAsJsonObject();
                }
            }
            return new JsonObject();
        }

        Map<String, JsonObject> series() {
            Map<String, JsonObject> out = new HashMap<>();
            for (int i = 0; i < values.size(); i++) {
                JsonElement value = values.get(i);
                if (!value.isJsonObject()) continue;
                JsonObject raw = value.getAsJsonObject();
                if (!raw.has("slug") || !raw.has("title") || !(raw.has("coverUrl") || raw.has("img") || raw.has("thumb"))) continue;
                JsonElement slugValue = dereference(raw.get("slug"));
                if (!slugValue.isJsonPrimitive()) continue;
                String slug = slugValue.getAsString();
                if (slug.isEmpty()) continue;
                JsonElement item = decode(new com.google.gson.JsonPrimitive(i), 0, new HashSet<>());
                if (!item.isJsonObject()) continue;
                JsonObject object = item.getAsJsonObject();
                JsonObject previous = out.get(slug);
                if (previous == null || object.entrySet().size() > previous.entrySet().size()) out.put(slug, object);
            }
            return out;
        }
    }

    private MangaChapter newestChapter(ArrayList<MangaChapter> chapters) {
        if (chapters == null || chapters.isEmpty()) return null;
        MangaChapter newest = chapters.get(0);
        for (MangaChapter ch : chapters) if (ch.index > newest.index) newest = ch;
        return newest;
    }

    private ArrayList<String> parsePages(Document document) {
        ArrayList<String> out = new ArrayList<>();
        if (document == null) return out;
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        NuxtData payload = NuxtData.read(document);
        if (payload != null) {
            JsonObject data = getObject(payload.named("chapter-detail-"), "data");
            ArrayList<JsonObject> pages = new ArrayList<>();
            for (JsonElement item : getArray(data, "pages")) if (item.isJsonObject()) pages.add(item.getAsJsonObject());
            pages.sort((left, right) -> Integer.compare(pageNumber(left), pageNumber(right)));
            for (JsonObject page : pages) {
                String url = normalizeImageUrl(getString(page, "imageUrl"));
                if (validImage(url) && seen.add(url)) out.add(url);
            }
            if (!out.isEmpty() && out.size() == pages.size()) return out;
            out.clear();
            seen.clear();
        }
        for (Element image : document.select("main img.reader-page-img[src][alt]")) {
            if (!image.attr("alt").matches("(?i).*\\bHalaman\\s+[0-9]+\\s*$")) continue;
            String url = normalizeImageUrl(image.absUrl("src"));
            if (validImage(url) && seen.add(url)) out.add(url);
        }
        return out;
    }

    private static int pageNumber(JsonObject page) {
        try { return Integer.parseInt(getString(page, "pageNumber")); } catch (NumberFormatException e) { return Integer.MAX_VALUE; }
    }

    private static boolean validImage(String url) {
        HttpUrl parsed = HttpUrl.parse(url);
        return parsed != null && "https".equals(parsed.scheme());
    }

    private void getDocument(String url, Result<Document> cb) {
        Request req = request(url, base() + "/").build();
        CloudflareHelper.enqueue(client, req, sourceLabel(), new Callback() {
            @Override public void onFailure(Call call, IOException e) { MangaRequestScope.post(MAIN, () -> cb.onError(CloudflareHelper.errorMessage(e))); }
            @Override public void onResponse(Call call, Response response) throws IOException {
                String body = response.body() != null ? response.body().string() : "";
                if (!response.isSuccessful()) { MangaRequestScope.post(MAIN, () -> cb.onError("HTTP " + response.code())); return; }
                Document document = Jsoup.parse(body, url);
                MangaRequestScope.post(MAIN, () -> cb.onSuccess(document, false));
            }
        });
    }

    private String execute(String url) throws Exception { return execute(url, base() + "/"); }

    private String execute(String url, String referer) throws Exception {
        try (Response response = MangaRequestScope.newCall(client, request(url, referer).cacheControl(CacheControl.FORCE_NETWORK).build()).execute()) {
            if (!response.isSuccessful()) throw new IOException("HTTP " + response.code());
            return response.body() != null ? response.body().string() : "";
        }
    }

    private Request.Builder request(String url, String referer) {
        return new Request.Builder().url(url)
                .header("Referer", referer == null || referer.trim().isEmpty() ? base() + "/" : referer)
                .header("Origin", base())
                .header("Accept", "text/html,application/xhtml+xml,application/json,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "id-ID,id;q=0.7,en-US;q=0.6,en;q=0.5")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/152.0.0.0 Mobile Safari/537.36");
    }

    private static String typeLabel(String value) {
        String v = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if ("manhwa".equals(v)) return "Manhwa";
        if ("manhua".equals(v)) return "Manhua";
        if ("novel".equals(v)) return "Novel";
        if ("manga".equals(v)) return "Manga";
        return "";
    }

    private static String normalizeStatus(String value) {
        String v = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if ("ongoing".equals(v)) return "Ongoing";
        if ("completed".equals(v)) return "Completed";
        if ("cancelled".equals(v)) return "Cancelled";
        if ("hiatus".equals(v)) return "On Hiatus";
        if (v.isEmpty()) return "";
        return v.substring(0, 1).toUpperCase(Locale.ROOT) + v.substring(1);
    }

    private static String formatChapterNumber(double number) {
        if (number == Math.floor(number) && !Double.isInfinite(number)) return String.valueOf((long) number);
        String s = String.valueOf(number);
        return s;
    }

    private static String datePart(String iso) {
        if (iso == null) return "";
        String v = iso.trim();
        int t = v.indexOf('T');
        return t > 0 ? v.substring(0, t) : v;
    }

    private static String cleanTitle(String value) {
        if (value == null) return "";
        return value.trim().replaceAll("\\s+", " ");
    }

    private static String cleanChapterTitle(String value) {
        String out = value == null ? "" : value.trim().replaceAll("\\s+", " ");
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(?i).*?\\bchapter\\s+([0-9]+(?:[.,][0-9]+)?)\\b.*").matcher(out);
        if (matcher.matches()) return "Chapter " + matcher.group(1).replace(",", ".");
        return out;
    }

    private static String firstNonEmpty(String... values) {
        if (values == null) return "";
        for (String value : values) if (value != null && !value.trim().isEmpty()) return value.trim();
        return "";
    }

    private static String normalizeImageUrl(String url) {
        String value = url == null ? "" : url.trim();
        if (value.startsWith("http://") && value.toLowerCase(Locale.ROOT).contains(".ikiru.wtf/")) {
            return "https://" + value.substring("http://".length());
        }
        return value;
    }

    private static String toAbsolute(String url) { return resolveUrl(url); }

    private static String resolveUrl(String url) {
        if (url == null || url.trim().isEmpty()) return base();
        String value = url.trim();
        if (value.startsWith("//")) return "https:" + value;
        if (value.startsWith("http://") || value.startsWith("https://")) return value;
        try {
            HttpUrl baseUrl = HttpUrl.parse(base().endsWith("/") ? base() : base() + "/");
            HttpUrl resolved = baseUrl == null ? null : baseUrl.resolve(value);
            if (resolved != null) return resolved.toString();
        } catch(Exception ignored) { }
        if (!value.startsWith("/")) value = "/" + value;
        return base() + value;
    }

    private static String normalizeMangaSlug(String value) {
        if (value == null || value.trim().isEmpty()) return "";
        String raw = value.trim();
        try {
            HttpUrl parsed = HttpUrl.parse(resolveUrl(raw));
            if (parsed == null) return "";
            java.util.List<String> segments = parsed.pathSegments();
            if (segments.size() >= 2 && ("manga".equals(segments.get(0)) || "series".equals(segments.get(0)))) return segments.get(1);
            if (segments.size() == 1 || (segments.size() == 2 && segments.get(1).isEmpty())) return segments.get(0);
        } catch (Exception ignored) { }
        return "";
    }

    private static ArrayList<GenreItem> fallbackGenres() {
        ArrayList<GenreItem> out = new ArrayList<>();
        for (String name : new String[]{"Action", "Adventure", "Comedy", "Drama", "Fantasy", "Isekai", "Romance", "School Life", "Shounen", "Slice of Life", "Supernatural"}) out.add(new GenreItem(name, "genre:" + name));
        appendStaticFilters(out);
        return out;
    }

    private static JsonObject getObject(JsonObject object, String name) {
        if (object == null || !object.has(name) || !object.get(name).isJsonObject()) return new JsonObject();
        return object.getAsJsonObject(name);
    }

    private static JsonArray getArray(JsonObject object, String name) {
        if (object == null || !object.has(name) || !object.get(name).isJsonArray()) return new JsonArray();
        return object.getAsJsonArray(name);
    }

    private static String getString(JsonObject object, String name) {
        if (object == null || !object.has(name) || object.get(name).isJsonNull()) return "";
        try { return object.get(name).getAsString().trim(); } catch(Exception e) { return ""; }
    }


}
