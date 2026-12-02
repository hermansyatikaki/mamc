package miku.moe.app;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;























public class Comicaso extends KomikcastClient {
    protected static String base() { return MangaSettingsManager.getSourceDomain(MangaSettingsManager.MANGA_SOURCE_COMICASO); }
    private static final long CACHE_TTL = 12L * 60L * 1000L;
    private static final int SHELF_LIMIT = 12;
    private static final int BROWSE_LIMIT = 24;
    private static final String USER_AGENT = "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36";
    private static final OkHttpClient CLIENT = MangaHttpClient.newBuilder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).retryOnConnectionFailure(true).build();
    private static final MangaMemoryCache<String, MangaPost> DETAIL_CACHE = new MangaMemoryCache<>(64, CACHE_TTL);
    private static final MangaMemoryCache<String, ArrayList<MangaChapter>> CHAPTER_CACHE = new MangaMemoryCache<>(64, CACHE_TTL);
    private static final MangaMemoryCache<String, ArrayList<String>> PAGE_CACHE = new MangaMemoryCache<>(24, CACHE_TTL);
    private static final MangaMemoryCache<String, ArrayList<MangaPost>> LIST_CACHE = new MangaMemoryCache<>(48, CACHE_TTL);
    private static final MangaMemoryCache<String, ArrayList<GenreItem>> GENRE_CACHE = new MangaMemoryCache<>(2, CACHE_TTL);
    private final OkHttpClient client = CLIENT;

    @Override protected String sourceLabel() { return "Comicaso"; }

    public static void clearSessionCaches() {
        DETAIL_CACHE.clear();
        CHAPTER_CACHE.clear();
        PAGE_CACHE.clear();
        LIST_CACHE.clear();
    }

    @Override public void list(int page, String sort, String query, Result<ArrayList<MangaPost>> cb) { list(page, sort, query, "", cb); }

    @Override public void list(int page, String sort, String query, String genre, Result<ArrayList<MangaPost>> cb) {
        try {
            String q = query == null ? "" : query.trim();
            String genreValue = extractGenre(genre);
            String segmentSource = extractSegmentValue(genre, "source:");
            String segmentTypeRaw = extractSegmentValue(genre, "type:");
            String segmentType = listingTypeForSegment(segmentTypeRaw);
            boolean adult = isAdultSort(sort) || "medusa".equalsIgnoreCase(segmentSource);
            String scope = adult ? "adult" : "general";
            String sortValue = sort == null ? "" : sort.trim().toLowerCase(Locale.ROOT);
            int targetPage = Math.max(1, page);

             
             
            if ((("popular".equals(sortValue) || "popularity".equals(sortValue)) && q.isEmpty() && genreValue.isEmpty() && segmentType.isEmpty())) {
                if (targetPage > 1) { cb.onSuccess(new ArrayList<>(), false); return; }
                String key = base() + "/?period=all&scope=general#trending";
                ArrayList<MangaPost> cached = LIST_CACHE.get(key);
                if (cached != null) { cb.onSuccess(new ArrayList<>(cached), false); return; }
                fetchHtml(base() + "/?period=all&scope=general", new Result<Document>() {
                    @Override public void onSuccess(Document doc, boolean ignored) {
                        MangaCoroutines.io(() -> {
                            try {
                                ArrayList<MangaPost> out = parseTrending(doc);
                                LIST_CACHE.put(key, new ArrayList<>(out));
                                MangaCoroutines.main(() -> cb.onSuccess(out, false));
                            } catch (Exception e) {  MangaCoroutines.main(() -> cb.onError("Daftar Comicaso gagal dibaca")); }
                        });
                    }
                    @Override public void onError(String message) { cb.onError(message); }
                });
                return;
            }

             
             
            String typeParam = !segmentType.isEmpty() ? segmentType : sortType(sortValue);
            if (!q.isEmpty() || !genreValue.isEmpty() || "one-shot".equals(segmentType)) {
                String genreParam = genreValue;
                if ("one-shot".equals(segmentType) && genreParam.isEmpty()) genreParam = "One-shot";
                String mappedGenre = mapGenreValue(genreParam);
                HttpUrl.Builder builder = HttpUrl.parse(base() + "/api/catalog-more").newBuilder()
                        .addQueryParameter("view", "browse")
                        .addQueryParameter("offset", String.valueOf((targetPage - 1) * BROWSE_LIMIT))
                        .addQueryParameter("sort", ("new".equals(sortValue) || "adult_new".equals(sortValue)) ? "new" : "updated");
                if (!q.isEmpty()) builder.addQueryParameter("q", q);
                if (!mappedGenre.isEmpty()) builder.addQueryParameter("genre", mappedGenre);
                if (!"one-shot".equals(segmentType) && !typeParam.isEmpty()) builder.addQueryParameter("type", capitalizeType(typeParam));
                if ("completed".equals(sortValue) || "complete".equals(sortValue) || "adult_completed".equals(sortValue)) builder.addQueryParameter("status", "Completed");
                String url = builder.build().toString();
                fetchShelf(url, capitalizeType("one-shot".equals(segmentType) ? "" : typeParam), cb);
                return;
            }

             
            String shelf = shelfForSort(sortValue);
            HttpUrl.Builder builder = HttpUrl.parse(base() + "/api/home-shelf").newBuilder()
                    .addQueryParameter("shelf", shelf)
                    .addQueryParameter("type", capitalizeType(typeParam))
                    .addQueryParameter("view", "grid")
                    .addQueryParameter("scope", scope)
                    .addQueryParameter("offset", String.valueOf((targetPage - 1) * SHELF_LIMIT));
            fetchShelf(builder.build().toString(), capitalizeType(typeParam), cb);
        } catch (Exception e) {  cb.onError(CloudflareHelper.errorMessage(e)); }
    }

    private void fetchShelf(String url, String typeLabel, Result<ArrayList<MangaPost>> cb) {
        ArrayList<MangaPost> cached = LIST_CACHE.get(url);
        if (cached != null) { cb.onSuccess(new ArrayList<>(cached), cached.size() >= SHELF_LIMIT); return; }
        fetchJson(url, new Result<ShelfResponse>() {
            @Override public void onSuccess(ShelfResponse result, boolean ignored) {
                MangaCoroutines.io(() -> {
                    try {
                        JsonObject root = result.root;
                        String html = getString(root, "html");
                        Document doc = Jsoup.parseBodyFragment(html, ComicasoDomains.origin(result.url) + "/");
                        ArrayList<MangaPost> out = parseGridCards(doc, typeLabel);
                        boolean hasNext = getBoolean(root, "hasMore", out.size() >= SHELF_LIMIT);
                        LIST_CACHE.put(url, new ArrayList<>(out));
                        MangaCoroutines.main(() -> cb.onSuccess(out, hasNext));
                    } catch (Exception e) {  MangaCoroutines.main(() -> cb.onError("Daftar Comicaso gagal dibaca")); }
                });
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    @Override public void genres(Result<ArrayList<GenreItem>> cb) {
        ArrayList<GenreItem> cached = GENRE_CACHE.get("all");
        if (cached != null) { cb.onSuccess(new ArrayList<>(cached), false); return; }
        ArrayList<GenreItem> out = new ArrayList<>();
        for (String[] item : ALL_GENRES) out.add(new GenreItem(item[0], item[1]));
        GENRE_CACHE.put("all", new ArrayList<>(out));
        cb.onSuccess(out, false);
    }

    @Override public void detail(String slug, Result<MangaPost> cb) {
        String plainSlug = decodeSlug(slug);
        if (plainSlug.isEmpty()) { cb.onError("Detail Comicaso kosong"); return; }
        MangaPost cached = DETAIL_CACHE.get(plainSlug);
        if (cached != null) { cb.onSuccess(cached, false); return; }
        String url = HttpUrl.parse(base()).newBuilder().addPathSegment("manga").addPathSegment(plainSlug).build().toString();
        fetchHtml(url, new Result<Document>() {
            @Override public void onSuccess(Document doc, boolean ignored) {
                MangaCoroutines.io(() -> {
                    try {
                        MangaPost post = parseDetailPost(plainSlug, doc);
                        if (post == null) { MangaCoroutines.main(() -> cb.onError("Detail Comicaso kosong")); return; }
                        ArrayList<MangaChapter> chapters = parseChapters(doc);
                        post.totalChapters = chapters.size();
                        DETAIL_CACHE.put(plainSlug, post);
                        CHAPTER_CACHE.put(plainSlug, new ArrayList<>(chapters));
                        MangaCoroutines.main(() -> cb.onSuccess(post, false));
                    } catch (Exception e) {  MangaCoroutines.main(() -> cb.onError("Detail Comicaso gagal dibaca")); }
                });
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    @Override public void chapters(String slug, Result<ArrayList<MangaChapter>> cb) {
        String plainSlug = decodeSlug(slug);
        ArrayList<MangaChapter> cached = CHAPTER_CACHE.get(plainSlug);
        if (cached != null) { cb.onSuccess(new ArrayList<>(cached), false); return; }
        detail(plainSlug, new Result<MangaPost>() {
            @Override public void onSuccess(MangaPost data, boolean hasNext) {
                ArrayList<MangaChapter> cachedChapters = CHAPTER_CACHE.get(plainSlug);
                cb.onSuccess(cachedChapters == null ? new ArrayList<>() : new ArrayList<>(cachedChapters), false);
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    @Override public void pages(String slug, float index, Result<ArrayList<String>> cb) {
        String plainSlug = decodeSlug(slug);
        String pageKey = plainSlug + "#" + MangaChapter.formatIndex(index);
        ArrayList<String> cached = PAGE_CACHE.get(pageKey);
        if (cached != null) { cb.onSuccess(new ArrayList<>(cached), false); return; }
        chapters(plainSlug, new Result<ArrayList<MangaChapter>>() {
            @Override public void onSuccess(ArrayList<MangaChapter> chapters, boolean hasNext) {
                MangaChapter chapter = findChapter(chapters, index);
                if (chapter == null || chapter.slug == null || chapter.slug.trim().isEmpty()) { cb.onError("Chapter Comicaso tidak ditemukan"); return; }
                String url = HttpUrl.parse(base()).newBuilder().addPathSegment("read").addPathSegment(plainSlug).addPathSegment(chapter.slug.trim()).build().toString();
                fetchHtml(url, new Result<Document>() {
                    @Override public void onSuccess(Document doc, boolean ignored) {
                        MangaCoroutines.io(() -> {
                            try {
                                ArrayList<String> out = parsePages(doc);
                                for (String pageUrl : out) MangaImageLoader.registerImageReferer(pageUrl, doc.baseUri());
                                PAGE_CACHE.put(pageKey, new ArrayList<>(out));
                                MangaCoroutines.main(() -> cb.onSuccess(out, false));
                            } catch (Exception e) {  MangaCoroutines.main(() -> cb.onError("Halaman Comicaso gagal dibaca")); }
                        });
                    }
                    @Override public void onError(String message) { cb.onError(message); }
                });
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    @Override public void enrichLatest(ArrayList<MangaPost> list, Runnable done) {
        if (done != null) MangaCoroutines.main(done);
    }

     

    private ArrayList<MangaPost> parseGridCards(Document doc, String typeLabel) {
        ArrayList<MangaPost> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (Element card : doc.select("div.home-grid-item")) {
            Element link = card.selectFirst("a.card");
            if (link == null) continue;
            String slug = slugFromMangaHref(link.attr("href"));
            if (slug.isEmpty()) continue;
            Element img = link.selectFirst("img");
            String cover = img == null ? "" : img.absUrl("src");
            if (!cover.isEmpty()) MangaImageLoader.registerImageReferer(cover, doc.baseUri());
            Element titleEl = card.selectFirst("h3");
            String title = titleEl == null ? "" : titleEl.text().trim();
            if (title.isEmpty()) continue;
            Element statusEl = link.selectFirst("span.type");
            String status = mapStatus(statusEl == null ? "" : statusEl.text());
            Element latestEl = card.selectFirst("a.latest");
            String latest = latestEl == null ? "" : latestEl.text().replace("\u2197", "").trim();
            MangaPost post = new MangaPost(slug, title, cover, "", status, "", "", typeLabel, latest, "").withSource(MangaSettingsManager.MANGA_SOURCE_COMICASO, "Comicaso");
            if (seen.add(slug)) out.add(post);
        }
        if (out.isEmpty()) {
             
            for (Element row : doc.select("article.story-row")) {
                Element coverLink = row.selectFirst("a.story-cover");
                if (coverLink == null) continue;
                String slug = slugFromMangaHref(coverLink.attr("href"));
                if (slug.isEmpty()) continue;
                Element img = coverLink.selectFirst("img");
                String cover = img == null ? "" : img.absUrl("src");
                if (!cover.isEmpty()) MangaImageLoader.registerImageReferer(cover, doc.baseUri());
                Element titleLink = row.selectFirst("h3 a");
                String title = titleLink == null ? "" : titleLink.text().trim();
                if (title.isEmpty()) continue;
                Element typePill = row.selectFirst("span.type-pill");
                String rowType = typePill == null ? "" : typePill.text().trim();
                Element kicker = row.selectFirst("a.chapter-kicker");
                String latest = kicker == null ? "" : kicker.text().trim();
                Element synopsisEl = row.selectFirst("div.story-copy > p");
                String synopsis = synopsisEl == null ? "" : synopsisEl.text().trim();
                MangaPost post = new MangaPost(slug, title, cover, "", "", synopsis, "", rowType, latest, "").withSource(MangaSettingsManager.MANGA_SOURCE_COMICASO, "Comicaso");
                if (seen.add(slug)) out.add(post);
            }
        }
        return out;
    }

    private ArrayList<MangaPost> parseTrending(Document doc) {
        ArrayList<MangaPost> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (Element card : doc.select("a.trending-card")) {
            String slug = slugFromMangaHref(card.attr("href"));
            if (slug.isEmpty()) continue;
            Element img = card.selectFirst("img");
            String cover = img == null ? "" : img.absUrl("src");
            if (!cover.isEmpty()) MangaImageLoader.registerImageReferer(cover, doc.baseUri());
            Element titleEl = card.selectFirst("h3");
            String title = titleEl == null ? "" : titleEl.text().trim();
            if (title.isEmpty()) continue;
            Element statusEl = card.selectFirst("span.trending-status");
            String status = mapStatus(statusEl == null ? "" : statusEl.text());
            MangaPost post = new MangaPost(slug, title, cover, "", status, "", "", "", "", "").withSource(MangaSettingsManager.MANGA_SOURCE_COMICASO, "Comicaso");
            if (seen.add(slug)) out.add(post);
        }
        return out;
    }

     

    private MangaPost parseDetailPost(String slug, Document doc) {
        Element titleEl = doc.selectFirst("h1#manga-title");
        String title = titleEl == null ? "" : titleEl.text().trim();
        if (title.isEmpty()) return null;
        Element coverEl = doc.selectFirst("img.detail-cover");
        String cover = coverEl == null ? "" : coverEl.absUrl("src");
        if (!cover.isEmpty()) MangaImageLoader.registerImageReferer(cover, doc.baseUri());
        Elements capsules = doc.select("div.detail-capsules > span");
        String type = capsules.size() > 0 ? capsules.get(0).text().trim() : "";
        String status = mapStatus(capsules.size() > 1 ? capsules.get(1).text().trim() : "");
        String author = "";
        String artist = "";
        for (Element fact : doc.select("div.detail-facts dl > div")) {
            Element dt = fact.selectFirst("dt");
            Element dd = fact.selectFirst("dd");
            if (dt == null || dd == null) continue;
            String label = dt.text().trim();
            String value = dd.text().trim();
            if ("\u2014".equals(value) || "-".equals(value)) value = "";
            if ("Author".equalsIgnoreCase(label)) author = value;
            else if ("Artist".equalsIgnoreCase(label)) artist = value;
        }
        Element synopsisEl = doc.selectFirst("p.synopsis[data-synopsis-text]");
        if (synopsisEl == null) synopsisEl = doc.selectFirst("section.detail-synopsis p");
        String synopsis = synopsisEl == null ? "" : synopsisEl.text().trim();
        LinkedHashSet<String> genreSeen = new LinkedHashSet<>();
        ArrayList<String> genreValues = new ArrayList<>();
        for (Element link : doc.select("a[href^=\"/genres?genre=\"]")) {
            String label = link.text().trim();
            if (!label.isEmpty() && genreSeen.add(label)) genreValues.add(label);
        }
        String genre = android.text.TextUtils.join(", ", genreValues);
        Element alternativeEl = doc.selectFirst("p.detail-alternative");
        String alternative = alternativeEl == null ? "" : alternativeEl.text().trim();
        ArrayList<MangaChapter> chapters = parseChapters(doc);
        String latest = chapters.isEmpty() ? "" : "Chapter " + MangaChapter.formatIndex(chapters.get(0).index);
        MangaPost post = new MangaPost(slug, title, cover, author, status, synopsis, genre, type, latest, "").withSource(MangaSettingsManager.MANGA_SOURCE_COMICASO, "Comicaso");
        post.info = alternative;
        return post;
    }

    private ArrayList<MangaChapter> parseChapters(Document doc) {
        ArrayList<MangaChapter> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        ArrayList<String> dateParts = new ArrayList<>();
        ArrayList<Element> rows = new ArrayList<>();
        for (Element row : doc.select("a.detail-chapter-row")) {
            String chapterId = row.attr("data-chapter-id").trim();
            if (chapterId.isEmpty()) {
                String href = row.attr("href");
                int slash = href.lastIndexOf('/');
                if (slash >= 0) chapterId = href.substring(slash + 1).trim();
            }
            if (chapterId.isEmpty()) continue;
            Element strong = row.selectFirst("strong");
            String strongText = strong == null ? "" : strong.text().trim();
            float index = parseChapterIndex(strongText, -1f);
            if (index < 0f) continue;
            if (!seen.add(MangaChapter.formatIndex(index))) continue;
            rows.add(row);
            Element time = row.selectFirst("time[datetime]");
            String datetime = time == null ? "" : time.attr("datetime").trim();
            dateParts.add(datetime.length() >= 10 ? datetime.substring(0, 10) : "");
        }
         
         
         
        boolean uniformDate = !dateParts.isEmpty();
        for (int i = 1; uniformDate && i < dateParts.size(); i++) {
            if (dateParts.get(i).isEmpty() || !dateParts.get(i).equals(dateParts.get(0))) uniformDate = false;
        }
        if (rows.size() <= 5) uniformDate = false;
        for (int i = 0; i < rows.size(); i++) {
            Element row = rows.get(i);
            String chapterId = row.attr("data-chapter-id").trim();
            if (chapterId.isEmpty()) {
                String href = row.attr("href");
                int slash = href.lastIndexOf('/');
                if (slash >= 0) chapterId = href.substring(slash + 1).trim();
            }
            Element strong = row.selectFirst("strong");
            String strongText = strong == null ? "" : strong.text().trim();
            float index = parseChapterIndex(strongText, -1f);
            String suffix = chapterTitleSuffix(strongText, index);
            Element time = row.selectFirst("time[datetime]");
            String datetime = uniformDate ? "" : (time == null ? "" : time.attr("datetime").trim());
            MangaChapter chapter = new MangaChapter(chapterId, index, suffix, datetime);
            chapter.chapterId = chapterId;
            out.add(chapter);
        }
        Collections.sort(out, (a, b) -> Float.compare(b.index, a.index));
        return out;
    }

    private ArrayList<String> parsePages(Document doc) {
        ArrayList<String> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (Element img : doc.select("img[data-media-group=storage]")) {
            String url = img.absUrl("src");
            if (url.isEmpty()) url = firstMediaSource(img.attr("data-media-sources"));
            if (url != null && url.startsWith("http") && seen.add(url)) out.add(url);
        }
        if (out.isEmpty()) {
            for (Element img : doc.select("img[data-media-sources]")) {
                String url = firstMediaSource(img.attr("data-media-sources"));
                if (url == null || url.isEmpty()) url = img.absUrl("src");
                if (url != null && url.startsWith("http") && seen.add(url)) out.add(url);
            }
        }
        return out;
    }

    private static String firstMediaSource(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        try {
            JsonElement parsed = JsonParser.parseString(raw.trim());
            if (parsed != null && parsed.isJsonArray()) {
                JsonArray array = parsed.getAsJsonArray();
                if (array.size() > 0 && array.get(0).isJsonObject()) {
                    JsonObject first = array.get(0).getAsJsonObject();
                    String url = getString(first, "url");
                    if (!url.isEmpty()) return url;
                }
            }
        } catch (Exception ignored) {
        }
        return "";
    }

    private MangaChapter findChapter(ArrayList<MangaChapter> chapters, float index) {
        if (chapters == null) return null;
        for (MangaChapter chapter : chapters) if (chapter != null && Math.abs(chapter.index - index) < 0.0001f) return chapter;
        return chapters.isEmpty() ? null : chapters.get(0);
    }

     

    private static final class ShelfResponse {
        final JsonObject root;
        final HttpUrl url;

        ShelfResponse(JsonObject root, HttpUrl url) {
            this.root = root;
            this.url = url;
        }
    }

    private interface ResponseDecoder<T> {
        T decode(String body, HttpUrl url) throws Exception;
    }

    private void fetchJson(String url, Result<ShelfResponse> cb) {
        fetchAcrossDomains(url, true, (body, actualUrl) -> {
            JsonObject obj = JsonParser.parseString(body).getAsJsonObject();
            if (!obj.has("html") || !obj.get("html").isJsonPrimitive() || !obj.getAsJsonPrimitive("html").isString()) throw new IOException("Data Comicaso gagal dibaca");
            return new ShelfResponse(obj, actualUrl);
        }, cb);
    }

    private void fetchHtml(String url, Result<Document> cb) {
        fetchAcrossDomains(url, false, (body, actualUrl) -> {
            Document doc = Jsoup.parse(body, actualUrl.toString());
            String path = actualUrl.encodedPath();
            if (path.startsWith("/manga/") && doc.selectFirst("h1#manga-title") == null) throw new IOException("Detail Comicaso kosong");
            if (path.startsWith("/read/") && doc.selectFirst("img[data-media-group=storage], img[data-media-sources]") == null) throw new IOException("Halaman Comicaso gagal dibaca");
            if (path.equals("/") && doc.selectFirst("a.trending-card") == null) throw new IOException("Daftar Comicaso gagal dibaca");
            return doc;
        }, cb);
    }

    private <T> void fetchAcrossDomains(String url, boolean json, ResponseDecoder<T> decoder, Result<T> cb) {
        HttpUrl original = HttpUrl.parse(url);
        if (original == null) {
            MangaCoroutines.main(() -> cb.onError("URL Comicaso tidak valid"));
            return;
        }
        fetchAttempt(original, ComicasoDomains.ordered(base()), 0, json, decoder, cb);
    }

    private <T> void fetchAttempt(HttpUrl original, ArrayList<HttpUrl> domains, int index, boolean json, ResponseDecoder<T> decoder, Result<T> cb) {
        MangaRequestScope scope = MangaRequestScope.current();
        if (scope != null && scope.isCancelled()) return;
        HttpUrl target = ComicasoDomains.onDomain(original, domains.get(index));
        String origin = ComicasoDomains.origin(target);
        Request.Builder builder = new Request.Builder()
                .url(target)
                .header("Accept", json ? "application/json, text/plain, */*" : "text/html,application/xhtml+xml")
                .header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.6")
                .header("Referer", origin + "/")
                .header("Origin", origin)
                .header("User-Agent", USER_AGENT);
        if (json) builder.header("Cache-Control", "no-cache").header("Pragma", "no-cache");
        CloudflareHelper.enqueue(client, builder.build(), sourceLabel(), new Callback() {
            private void fail(String message, boolean retry) {
                if (scope != null && scope.isCancelled()) return;
                if (retry && index + 1 < domains.size()) {
                    MangaRequestScope.runWith(scope, () -> fetchAttempt(original, domains, index + 1, json, decoder, cb));
                } else {
                    MangaCoroutines.main(() -> cb.onError(message));
                }
            }

            @Override public void onFailure(Call call, IOException e) {
                if (call.isCanceled()) return;
                String message = CloudflareHelper.errorMessage(e);
                fail(message, !CloudflareHelper.isCloudflareRequiredMessage(message) && !"Terlalu banyak request".equals(message));
            }

            @Override public void onResponse(Call call, Response response) {
                String body;
                HttpUrl actualUrl;
                try (Response closed = response) {
                    if (!closed.isSuccessful()) {
                        fail("HTTP " + closed.code(), ComicasoDomains.retryableStatus(closed.code()));
                        return;
                    }
                    actualUrl = closed.request().url();
                    body = closed.body() == null ? "" : closed.body().string();
                } catch (IOException e) {
                    if (!call.isCanceled()) fail(CloudflareHelper.errorMessage(e), true);
                    return;
                }
                MangaCoroutines.io(() -> {
                    T decoded;
                    try {
                        if (body.trim().isEmpty()) throw new IOException("Data Comicaso kosong");
                        decoded = decoder.decode(body, actualUrl);
                    } catch (Exception e) {
                        
                        fail(CloudflareHelper.errorMessage(e), true);
                        return;
                    }
                    MangaCoroutines.main(() -> cb.onSuccess(decoded, false));
                });
            }
        });
    }

     

    private static boolean isAdultSort(String sort) {
        String value = sort == null ? "" : sort.trim().toLowerCase(Locale.ROOT);
        return value.startsWith("adult_");
    }

    private static String shelfForSort(String sortValue) {
        if ("new".equals(sortValue) || "adult_new".equals(sortValue)) return "new";
        if ("completed".equals(sortValue) || "complete".equals(sortValue) || "adult_completed".equals(sortValue)) return "completed";
        return "updates";
    }

    private static String sortType(String sortValue) {
        if ("manga".equals(sortValue) || "adult_manga".equals(sortValue)) return "manga";
        if ("manhwa".equals(sortValue) || "adult_manhwa".equals(sortValue)) return "manhwa";
        if ("manhua".equals(sortValue) || "adult_manhua".equals(sortValue)) return "manhua";
        return "";
    }

    private static String capitalizeType(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if ("manga".equals(value)) return "Manga";
        if ("manhwa".equals(value)) return "Manhwa";
        if ("manhua".equals(value)) return "Manhua";
        return "";
    }

    private static String listingTypeForSegment(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if ("oneshot".equals(value) || "one-shot".equals(value) || "one shot".equals(value)) return "one-shot";
        if ("manga".equals(value) || "manhwa".equals(value) || "manhua".equals(value)) return value;
        return "";
    }

    private static String extractGenre(String value) {
        if (value == null) return "";
        String[] parts = value.split("\\|");
        for (String part : parts) {
            String item = part == null ? "" : part.trim();
            if (item.isEmpty() || item.startsWith("type:") || item.startsWith("status:") || item.startsWith("source:")) continue;
            return item;
        }
        return "";
    }

    private static String extractSegmentValue(String filter, String prefix) {
        if (filter == null) return "";
        for (String part : filter.split("\\|")) {
            String item = part == null ? "" : part.trim();
            if (item.toLowerCase(Locale.ROOT).startsWith(prefix)) return item.substring(prefix.length()).trim();
        }
        return "";
    }

    




    private static String mapGenreValue(String raw) {
        if (raw == null) return "";
        String value = raw.trim();
        if (value.isEmpty()) return "";
        String key = value.toLowerCase(Locale.ROOT);
        switch (key) {
            case "action": return "action";
            case "adaptation": return "Adaptation";
            case "adult": return "Adult";
            case "adventure": return "adventure";
            case "college-life": return "College life";
            case "comedy": return "Comedy";
            case "cooking": return "Cooking";
            case "crime": return "Crime";
            case "drama": return "drama";
            case "ecchi": return "ecchi";
            case "fantasy": return "Fantasy";
            case "full-color": return "Full Color";
            case "harem": return "Harem";
            case "historical": return "Historical";
            case "horror": return "horror";
            case "isekai": return "Isekai";
            case "josei-w": return "Josei";
            case "magic": return "Magic";
            case "martial-arts": return "Martial Arts";
            case "mature": return "Mature";
            case "mystery": return "Mystery";
            case "office-workers": return "Office Workers";
            case "omegaverse": return "Omegaverse";
            case "psychological": return "Psychological";
            case "reincarnation": return "Reincarnation";
            case "romance": return "Romance";
            case "school-life": return "School Life";
            case "sci-fi": return "Sci-Fi";
            case "seinen-m": return "Seinen(M)";
            case "shoujo-g": return "Shoujo(G)";
            case "shounen-ai": return "Shounen ai";
            case "shounen-b": return "Shounen(B)";
            case "showbiz": return "Showbiz";
            case "slice-of-life": return "Slice of Life";
            case "smut": return "Smut";
            case "sports": return "Sports";
            case "supernatural": return "Supernatural";
            case "tragedy": return "Tragedy";
            case "yakuzas": return "Yakuzas";
            case "yaoi-bl": return "Boys' Love";
            case "yuri-gl": return "Yuri(GL)";
            default: return value;
        }
    }

    private static String slugFromMangaHref(String href) {
        if (href == null) return "";
        String value = href.trim();
        if (value.startsWith("/manga/")) value = value.substring("/manga/".length());
        else {
            HttpUrl parsed = HttpUrl.parse(value.startsWith("//") ? "https:" + value : value);
            HttpUrl configured = HttpUrl.parse(base());
            if (parsed == null || (!ComicasoDomains.isKnownHost(parsed.host()) && (configured == null || !configured.host().equals(parsed.host()))) || !parsed.encodedPath().startsWith("/manga/")) return "";
            value = android.net.Uri.decode(parsed.encodedPath().substring("/manga/".length()));
        }
        int cut = value.indexOf('?');
        if (cut >= 0) value = value.substring(0, cut);
        cut = value.indexOf('#');
        if (cut >= 0) value = value.substring(0, cut);
        if (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        return value.trim();
    }

    

    private static String decodeSlug(String raw) {
        String value = raw == null ? "" : raw.trim();
        int index = value.indexOf("::");
        if (index >= 0) value = value.substring(index + 2).trim();
        if (value.startsWith("/manga/")) value = value.substring("/manga/".length());
        if (value.startsWith("manga/")) value = value.substring("manga/".length());
        int cut = value.indexOf('?');
        if (cut >= 0) value = value.substring(0, cut);
        cut = value.indexOf('#');
        if (cut >= 0) value = value.substring(0, cut);
        if (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        return value.trim();
    }

    private static String mapStatus(String raw) {
        String value = raw == null ? "" : raw.trim();
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.equals("berjalan") || lower.equals("on-going") || lower.equals("ongoing")) return "Ongoing";
        if (lower.equals("tamat") || lower.equals("end") || lower.equals("completed") || lower.equals("complete")) return "Completed";
        if (lower.equals("hiatus")) return "Hiatus";
        return value;
    }

    private static float parseChapterIndex(String text, float fallback) {
        String value = text == null ? "" : text.replace(',', '.');
        Matcher matcher = Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(value);
        if (!matcher.find()) return fallback;
        try { return Float.parseFloat(matcher.group(1)); } catch (Exception ignored) { return fallback; }
    }

    

    private static String chapterTitleSuffix(String text, float index) {
        if (text == null) return "";
        String value = text.trim();
        value = value.replaceFirst("(?i)^chapter\\s*\\d+(?:\\.\\d+)?\\s*", "").trim();
        value = value.replaceFirst("^:\\s*", "").trim();
        if (value.isEmpty()) return "";
        if (value.equalsIgnoreCase("end")) return "End";
        return value;
    }

    private static String getString(JsonObject object, String key) {
        try { return object != null && object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : ""; } catch (Exception e) { return ""; }
    }

    private static boolean getBoolean(JsonObject object, String key, boolean def) {
        try { return object != null && object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsBoolean() : def; } catch (Exception e) { return def; }
    }

    private static final String[][] ALL_GENRES = new String[][]{
            {"action","action"},{"Adaptation","Adaptation"},{"Adult","Adult"},{"adventure","adventure"},{"Age Gap","Age Gap"},{"Aliens","Aliens"},{"Animals","Animals"},{"BDSM","BDSM"},{"Beasts","Beasts"},{"Bloody","Bloody"},{"Blowjob","Blowjob"},{"Bodyswap","Bodyswap"},{"boys","boys"},{"Boys' Love","Boys' Love"},{"Cheating/Infidelity","Cheating/Infidelity"},{"Childhood Friends","Childhood Friends"},{"College life","College life"},{"Comedy","Comedy"},{"Contest winning","Contest winning"},{"Cooking","Cooking"},{"Crime","Crime"},{"Crossdressing","Crossdressing"},{"Delinquents","Delinquents"},{"Demons","Demons"},{"Dongyang-pung","Dongyang-pung"},{"Doujinshi","Doujinshi"},{"drama","drama"},{"Dungeons","Dungeons"},{"ecchi","ecchi"},{"Emperor's daughte","Emperor's daughte"},{"Emperor's Daughter","Emperor's Daughter"},{"Fantasy","Fantasy"},{"Fetish","Fetish"},{"Full Color","Full Color"},{"Futanari","Futanari"},{"Game","Game"},{"Gender Bender","Gender Bender"},{"Ghosts","Ghosts"},{"girl","girl"},{"Girls","Girls"},{"gore","gore"},{"Growth","Growth"},{"Harem","Harem"},{"Hentai","Hentai"},{"High School","High School"},{"Historical","Historical"},{"horror","horror"},{"Isekai","Isekai"},{"Josei","Josei"},{"Kids","Kids"},{"Magic","Magic"},{"manga","manga"},{"Manhua","Manhua"},{"manhwa","manhwa"},{"Martial Arts","Martial Arts"},{"Mature","Mature"},{"Medical","Medical"},{"Military","Military"},{"Monster Girls","Monster Girls"},{"Monsters","Monsters"},{"Music","Music"},{"Mystery","Mystery"},{"NTR","NTR"},{"Office Workers","Office Workers"},{"Omegaverse","Omegaverse"},{"One-shot","One-shot"},{"Parenthood","Parenthood"},{"Penghianatan","Penghianatan"},{"Philosophical","Philosophical"},{"Police","Police"},{"Psychological","Psychological"},{"Regression","Regression"},{"Reincarnation","Reincarnation"},{"Revenge","Revenge"},{"Reverse Harem","Reverse Harem"},{"Rofan","Rofan"},{"Romance","Romance"},{"Royal family","Royal family"},{"Royalty","Royalty"},{"School Life","School Life"},{"Sci-Fi","Sci-Fi"},{"Seinen(M)","Seinen(M)"},{"Shoujo(G)","Shoujo(G)"},{"Shoujo ai","Shoujo ai"},{"Shounen(B)","Shounen(B)"},{"Shounen ai","Shounen ai"},{"Showbiz","Showbiz"},{"Slice of Life","Slice of Life"},{"Smut","Smut"},{"Sports","Sports"},{"Superhero","Superhero"},{"Supernatural","Supernatural"},{"Super Power","Super Power"},{"Survival","Survival"},{"Thriller","Thriller"},{"Time Travel","Time Travel"},{"Tower Climbing","Tower Climbing"},{"Tragedy","Tragedy"},{"Transmigration","Transmigration"},{"Vampires","Vampires"},{"Video Games","Video Games"},{"Villainess","Villainess"},{"Violence","Violence"},{"Webtoon","Webtoon"},{"Yakuzas","Yakuzas"},{"Yuri(GL)","Yuri(GL)"},{"Zombies","Zombies"}
    };
}
