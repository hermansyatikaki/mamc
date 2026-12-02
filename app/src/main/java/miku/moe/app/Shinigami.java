package miku.moe.app;

import android.os.Handler;
import android.os.Looper;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class Shinigami extends KomikcastClient {
    private static final String DEFAULT_BASE = "https://s1.shinigami.mx";
    protected static String base() { return MangaSettingsManager.getSourceDomain(MangaSettingsManager.MANGA_SOURCE_SHINIGAMI); }
    private static final String API = "https://api.shinigami.io";
    private static final String FALLBACK_CDN = "https://cdn.shinigami.gg";

    private static final long CACHE_TTL = 12L * 60L * 1000L;
    private static final OkHttpClient CLIENT = MangaHttpClient.newBuilder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).retryOnConnectionFailure(true).build();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final MangaMemoryCache<String, MangaPost> DETAIL_CACHE = new MangaMemoryCache<>(64, CACHE_TTL);
    private static final MangaMemoryCache<String, ArrayList<MangaChapter>> CHAPTER_CACHE = new MangaMemoryCache<>(64, CACHE_TTL);
    private static final MangaMemoryCache<String, ArrayList<String>> PAGE_CACHE = new MangaMemoryCache<>(24, CACHE_TTL);
    private static final MangaMemoryCache<String, String> CHAPTER_ID_CACHE = new MangaMemoryCache<>(400, CACHE_TTL);
    private static final MangaMemoryCache<String, ArrayList<MangaPost>> LIST_CACHE = new MangaMemoryCache<>(48, CACHE_TTL);
    private static final MangaMemoryCache<String, Boolean> LIST_NEXT_CACHE = new MangaMemoryCache<>(48, CACHE_TTL);
    public static void clearSessionCaches() {
        DETAIL_CACHE.clear();
        CHAPTER_CACHE.clear();
        PAGE_CACHE.clear();
        LIST_CACHE.clear();
        LIST_NEXT_CACHE.clear();
    }

    private final OkHttpClient client = CLIENT;
    private final Handler main = MAIN;

    @Override protected String sourceLabel() { return "Shinigami"; }

    @Override public void list(int page, String sort, String query, Result<ArrayList<MangaPost>> cb) { list(page, sort, query, "", cb); }

    @Override public void list(int page, String sort, String query, String genre, Result<ArrayList<MangaPost>> cb) {
        try {
            int safePage = Math.max(1, page);
            String safeQuery = query == null ? "" : query.trim();
            java.util.Map<String,String> filters = parseFilters(genre);
            String safeSort = firstNonEmpty(filters.get("sort"), sort, "latest").toLowerCase(Locale.ROOT);
            if (safeSort.equals("popular") || safeSort.equals("populer") || safeSort.equals("views") || safeSort.equals("trending")) safeSort = "popularity";
            if (safeSort.equals("newseries") || safeSort.equals("new") || safeSort.equals("added")) safeSort = "new_manga";
            if (safeSort.equals("az")) safeSort = "title";
            if (!safeSort.equals("popularity") && !safeSort.equals("rating") && !safeSort.equals("latest") && !safeSort.equals("title") && !safeSort.equals("new_manga") && !safeSort.equals("bookmark")) safeSort = "latest";
            String sortOrder = firstNonEmpty(filters.get("sort_order"), "title".equals(safeSort) ? "asc" : "desc").toLowerCase(Locale.ROOT);
            if (!sortOrder.equals("asc") && !sortOrder.equals("desc")) sortOrder = "desc";

            int pageSize = 24;
            StringBuilder url = new StringBuilder(API + "/v1/manga/list?sort=" + URLEncoder.encode(safeSort, "UTF-8") + "&sort_order=" + sortOrder + "&offset=" + ((safePage - 1) * pageSize) + "&limit=" + pageSize);
            if (!safeQuery.isEmpty()) appendQuery(url, "q", safeQuery);
            appendQuery(url, "status", filters.get("status"));
            appendQuery(url, "format", filters.get("format"));
            appendQuery(url, "type", filters.get("type"));
            appendQuery(url, "genre", filters.get("genre_include"));
            appendQuery(url, "genre_exclude", filters.get("genre_exclude"));
            appendQuery(url, "author", filters.get("author"));
            appendQuery(url, "artist", filters.get("artist"));
            appendQuery(url, "release_year", filters.get("release_year"));
            appendQuery(url, "subformat", filters.get("subformat"));
            appendQuery(url, "theme", filters.get("theme"));
            appendQuery(url, "min_chapters", filters.get("min_chapter"));

            String key = url.toString();
            ArrayList<MangaPost> cached = LIST_CACHE.get(key);
            if (cached != null) { Boolean cachedNext = LIST_NEXT_CACHE.get(key); cb.onSuccess(new ArrayList<>(cached), cachedNext != null ? cachedNext : cached.size() >= pageSize); return; }
            get(key, new Result<JsonObject>() {
                @Override public void onSuccess(JsonObject root, boolean ignored) {
                    MangaCoroutines.io(() -> {
                        try {
                            ArrayList<MangaPost> out = new ArrayList<>();
                            LinkedHashSet<String> seen = new LinkedHashSet<>();
                            JsonArray data = getArray(root, "data");
                            for (JsonElement el : data) if (el != null && el.isJsonObject()) {
                                MangaPost p = parsePost(el.getAsJsonObject());
                                String k = !p.slug.isEmpty() ? p.slug : p.title;
                                if (!k.isEmpty() && seen.add(k)) out.add(p);
                            }
                            JsonObject meta = getObject(root, "meta");
                            boolean hasNext = meta != null && meta.has("has_next") ? getBoolean(meta, "has_next", false) : out.size() >= pageSize;
                            LIST_CACHE.put(key, new ArrayList<>(out));
                            LIST_NEXT_CACHE.put(key, hasNext);
                            MangaCoroutines.main(() -> cb.onSuccess(out, hasNext));
                        } catch (Exception e) {  MangaCoroutines.main(() -> cb.onError("Daftar Shinigami gagal dibaca")); }
                    });
                }
                @Override public void onError(String message) { cb.onError(message); }
            });
        } catch (Exception e) {  cb.onError(CloudflareHelper.errorMessage(e)); }
    }

    @Override public void genres(Result<ArrayList<GenreItem>> cb) {
        loadTaxonomy("genre", 0, new ArrayList<>(), new LinkedHashSet<>(), cb);
    }

    private void loadTaxonomy(String type, int offset, ArrayList<GenreItem> values, LinkedHashSet<String> seen, Result<ArrayList<GenreItem>> cb) {
        get(API + "/v1/taxonomy/list?type=" + type + "&offset=" + offset + "&limit=100", new Result<JsonObject>() {
            @Override public void onSuccess(JsonObject root, boolean ignored) {
                JsonArray data = getArray(root, "data");
                for (JsonElement el : data) {
                    if (el == null || !el.isJsonObject()) continue;
                    JsonObject item = el.getAsJsonObject();
                    String name = getString(item, "name");
                    String value = getString(item, "slug");
                    if (!name.isEmpty() && !value.isEmpty() && seen.add(value)) values.add(new GenreItem(name, value));
                }
                JsonObject meta = getObject(root, "meta");
                if (getBoolean(meta, "has_next", false) && data.size() > 0 && offset < 1000) {
                    loadTaxonomy(type, offset + data.size(), values, seen, cb);
                } else cb.onSuccess(values, false);
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    private static java.util.Map<String,String> parseFilters(String raw) {
        java.util.Map<String,String> out = new java.util.HashMap<>();
        if (raw == null) return out;
        for (String part : raw.split("\\|")) {
            String p = part == null ? "" : part.trim(); if (p.isEmpty()) continue;
            int i = p.indexOf(':');
            if (i < 0) { out.put("genre_include", appendCsv(out.get("genre_include"), slug(p))); continue; }
            String key = p.substring(0,i).trim().toLowerCase(Locale.ROOT);
            String val = p.substring(i+1).trim(); if (val.isEmpty()) continue;
            switch (key) {
                case "genre": out.put("genre_include", appendCsv(out.get("genre_include"), slug(val))); break;
                case "genre_exclude": out.put("genre_exclude", appendCsv(out.get("genre_exclude"), slug(val))); break;
                case "format": out.put("format", appendCsv(out.get("format"), slug(val))); break;
                case "subformat": case "theme": out.put(key, appendCsv(out.get(key), slug(val))); break;
                case "min": case "min_chapter": out.put("min_chapter", val.replaceAll("[^0-9]", "")); break;
                case "type": out.put("type", appendCsv(out.get("type"), slug(val))); break;
                case "order": out.put("sort_order", slug(val)); break;
                case "author": out.put("author", val); break;
                case "artist": out.put("artist", val); break;
                case "year": out.put("release_year", val); break;
                case "status": case "sort": case "sort_order": out.put(key, slug(val)); break;
                default: out.put("genre_include", appendCsv(out.get("genre_include"), slug(val))); break;
            }
        }
        return out;
    }
    private static String appendCsv(String a, String b) { return empty(a) ? b : a + "," + b; }
    private static boolean empty(String s) { return s == null || s.trim().isEmpty(); }
    private static String slug(String s) { return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", ""); }
    private static void appendQuery(StringBuilder b, String k, String v) { if (!empty(v)) { try { b.append("&").append(k).append("=").append(URLEncoder.encode(v, "UTF-8")); } catch(Exception ignored) {} } }

    private String normalizeFilterValue(String raw) {
        if (raw == null) return "";
        String[] parts = raw.split("\\|");
        for (String part : parts) {
            String value = part == null ? "" : part.trim();
            if (value.isEmpty()) continue;
            if (value.toLowerCase(Locale.ROOT).startsWith("type:")) value = value.substring(5).trim();
            value = value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+", "").replaceAll("-+$", "");
            if (!value.isEmpty()) return value;
        }
        return "";
    }

    @Override public void enrichLatest(ArrayList<MangaPost> list, Runnable done) {
        if (list == null || list.isEmpty()) { if (done != null) MangaCoroutines.main(done); return; }
        final boolean loadChapter = MangaSettingsManager.shouldLoadLatestChapterLabel();
        final boolean loadType = MangaSettingsManager.shouldLoadTypeLabel();
        if (!loadChapter && !loadType) { if (done != null) MangaCoroutines.main(done); return; }
        final java.util.concurrent.atomic.AtomicInteger remaining = new java.util.concurrent.atomic.AtomicInteger(0);
        for (MangaPost p : list) if (p != null && p.slug != null && !p.slug.isEmpty()) remaining.incrementAndGet();
        if (remaining.get() == 0) { if (done != null) MangaCoroutines.main(done); return; }
        for (MangaPost p : list) {
            if (p == null || p.slug == null || p.slug.isEmpty()) continue;
            if (!loadType) {
                chapters(p.slug, chapterCallback(p, remaining, done));
                continue;
            }
            detail(p.slug, new Result<MangaPost>() {
                @Override public void onSuccess(MangaPost d, boolean ignored) {
                    if (d != null) {
                        if (p.genre == null || p.genre.trim().isEmpty()) p.genre = d.genre;
                        if (d.typeLabel != null && !d.typeLabel.trim().isEmpty()) p.typeLabel = d.typeLabel;
                        if (p.author == null || p.author.trim().isEmpty()) p.author = d.author;
                        if (p.status == null || p.status.trim().isEmpty()) p.status = d.status;
                    }
                    if (loadChapter) chapters(p.slug, chapterCallback(p, remaining, done)); else if (remaining.decrementAndGet() <= 0 && done != null) done.run();
                }
                @Override public void onError(String message) { if (loadChapter) chapters(p.slug, chapterCallback(p, remaining, done)); else if (remaining.decrementAndGet() <= 0 && done != null) done.run(); }
            });
        }
    }
    private Result<ArrayList<MangaChapter>> chapterCallback(MangaPost p, java.util.concurrent.atomic.AtomicInteger remaining, Runnable done) {
        return new Result<ArrayList<MangaChapter>>() {
            @Override public void onSuccess(ArrayList<MangaChapter> chapters, boolean hasNext) {
                if (chapters != null && !chapters.isEmpty()) {
                    MangaChapter newest = chapters.get(0);
                    for (MangaChapter ch : chapters) if (ch.index > newest.index) newest = ch;
                    p.latestChapter = "Chapter " + MangaChapter.formatIndex(newest.index);
                    p.latestChapterDate = newest.date == null ? "" : newest.date;
                }
                if (remaining.decrementAndGet() <= 0 && done != null) done.run();
            }
            @Override public void onError(String message) { if (remaining.decrementAndGet() <= 0 && done != null) done.run(); }
        };
    }
    @Override public void detail(String slug, Result<MangaPost> cb) {
        MangaPost cached = DETAIL_CACHE.get(slug);
        if (cached != null) { cb.onSuccess(cached, false); return; }
        get(API + "/v1/manga/detail/" + slug, new Result<JsonObject>() {
            @Override public void onSuccess(JsonObject root, boolean ignored) {
                MangaCoroutines.io(() -> {
                    try {
                        JsonObject data = getObject(root, "data");
                        if (data == null) { MangaCoroutines.main(() -> cb.onError("Detail manga Shinigami kosong")); return; }
                        MangaPost parsed = parseDetail(slug, data);
                        DETAIL_CACHE.put(slug, parsed);
                        MangaCoroutines.main(() -> cb.onSuccess(parsed, false));
                    } catch (Exception e) {  MangaCoroutines.main(() -> cb.onError("Detail Shinigami gagal dibaca")); }
                });
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    @Override public void chapters(String slug, Result<ArrayList<MangaChapter>> cb) {
        ArrayList<MangaChapter> cached = CHAPTER_CACHE.get(slug);
        if (cached != null) { cb.onSuccess(new ArrayList<>(cached), false); return; }
        loadChapters(slug, "", new ArrayList<>(), new LinkedHashSet<>(), cb, 0);
    }

    private void loadChapters(String slug, String cursor, ArrayList<MangaChapter> out, LinkedHashSet<String> seen, Result<ArrayList<MangaChapter>> cb, int depth) {
        String url = API + "/v1/chapter/" + slug + "/list?sort_by=chapter_number&sort_order=desc&limit=100";
        if (!cursor.isEmpty()) {
            try { url += "&cursor=" + URLEncoder.encode(cursor, "UTF-8"); }
            catch (Exception e) { cb.onError("Cursor chapter tidak valid"); return; }
        }
        get(url, new Result<JsonObject>() {
            @Override public void onSuccess(JsonObject root, boolean ignored) {
                MangaCoroutines.io(() -> {
                    try {
                        JsonArray data = getArray(root, "data");
                        for (JsonElement el : data) {
                            if (el == null || !el.isJsonObject()) continue;
                            JsonObject item = el.getAsJsonObject();
                            float idx = getFloat(item, "chapter_number", -1f);
                            if (idx < 0) continue;
                            String key = MangaChapter.formatIndex(idx);
                            if (!seen.add(key)) continue;
                            String chapterId = firstNonEmpty(getString(item, "chapter_id"), getString(item, "chapterId"), getString(item, "id"));
                            if (!chapterId.isEmpty()) {
                                CHAPTER_ID_CACHE.put(slug + ":" + key, chapterId);
                                CHAPTER_ID_CACHE.put(slug + ":" + idx, chapterId);
                            }
                            MangaChapter chapter = new MangaChapter(slug, idx, getString(item, "chapter_title"), KomikcastClient.prettyDate(getString(item, "release_date")));
                            chapter.chapterId = chapterId;
                            out.add(chapter);
                        }
                        JsonObject meta = getObject(root, "meta");
                        String nextCursor = getString(meta, "next_cursor");
                        if (getBoolean(meta, "has_next", false) && !nextCursor.isEmpty() && !nextCursor.equals(cursor) && depth < 99 && data.size() > 0) {
                            MangaCoroutines.main(() -> loadChapters(slug, nextCursor, out, seen, cb, depth + 1));
                        } else {
                            CHAPTER_CACHE.put(slug, new ArrayList<>(out));
                            MangaCoroutines.main(() -> cb.onSuccess(out, false));
                        }
                    } catch (Exception e) {
                        
                        MangaCoroutines.main(() -> cb.onError("Daftar chapter Shinigami gagal dibaca"));
                    }
                });
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    @Override public void pages(String slug, float index, Result<ArrayList<String>> cb) {
        String chapterKey = slug + ":" + MangaChapter.formatIndex(index);
        String pageKey = "shinigami:" + chapterKey;
        ArrayList<String> cached = PAGE_CACHE.get(pageKey);
        if (cached != null) { cb.onSuccess(new ArrayList<>(cached), false); return; }
        String chapterId = CHAPTER_ID_CACHE.get(chapterKey);
        if (chapterId == null || chapterId.trim().isEmpty()) chapterId = CHAPTER_ID_CACHE.get(slug + ":" + index);
        if (chapterId == null || chapterId.trim().isEmpty()) chapterId = findChapterIdFromCachedList(slug, index);
        if (chapterId == null || chapterId.trim().isEmpty()) {
            chapters(slug, new Result<ArrayList<MangaChapter>>() {
                @Override public void onSuccess(ArrayList<MangaChapter> data, boolean hasNext) {
                    if (data == null || data.isEmpty() || findChapterIdFromCachedList(slug, index).isEmpty()) { cb.onError("Chapter Shinigami tidak ditemukan"); return; }
                    pages(slug, index, cb);
                }
                @Override public void onError(String message) { cb.onError(message); }
            });
            return;
        }
        get(API + "/v1/chapter/detail/" + chapterId, new Result<JsonObject>() {
            @Override public void onSuccess(JsonObject root, boolean ignored) {
                MangaCoroutines.io(() -> {
                    try {
                        ArrayList<String> out = new ArrayList<>();
                        LinkedHashSet<String> seen = new LinkedHashSet<>();
                        JsonObject data = getObject(root, "data");
                        JsonObject chapter = getObject(data, "chapter");
                        if (chapter == null) chapter = data;
                        String cdnBase = firstNonEmpty(getString(data, "base_url"), getString(data, "baseUrl"), getString(root, "base_url"), FALLBACK_CDN);
                        String path = firstNonEmpty(getString(chapter, "path"), getString(chapter, "image_path"), getString(chapter, "imagePath"), getString(chapter, "directory"));
                        JsonArray pages = getArray(chapter, "data");
                        if (pages.size() == 0) pages = getArray(chapter, "pages");
                        if (pages.size() == 0) pages = getArray(chapter, "images");
                        for (JsonElement image : pages) if (image != null && !image.isJsonNull()) {
                            String name = image.isJsonObject() ? firstNonEmpty(getString(image.getAsJsonObject(), "url"), getString(image.getAsJsonObject(), "src"), getString(image.getAsJsonObject(), "image"), getString(image.getAsJsonObject(), "filename"), getString(image.getAsJsonObject(), "name")) : image.getAsString();
                            String url = buildImageUrl(cdnBase, path, name);
                            if (url.startsWith("http") && seen.add(url)) out.add(url);
                        }
                        if (!out.isEmpty()) PAGE_CACHE.put(pageKey, new ArrayList<>(out));
                        MangaCoroutines.main(() -> cb.onSuccess(out, false));
                    } catch(Exception e) {  MangaCoroutines.main(() -> cb.onError("Halaman Shinigami gagal dibaca")); }
                });
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    private String findChapterIdFromCachedList(String slug, float index) {
        ArrayList<MangaChapter> cached = CHAPTER_CACHE.get(slug);
        if (cached == null || cached.isEmpty()) return "";
        for (MangaChapter ch : cached) {
            if (ch == null) continue;
            if (Math.abs(ch.index - index) < 0.001f && ch.chapterId != null && !ch.chapterId.trim().isEmpty()) return ch.chapterId.trim();
        }
        return "";
    }

    private String buildImageUrl(String cdnBase, String path, String name) {
        String safeBase = normalizeBaseUrl(firstNonEmpty(cdnBase, FALLBACK_CDN));
        String safeName = name == null ? "" : name.trim();
        if (safeName.startsWith("http://") || safeName.startsWith("https://")) {
            return replaceLegacyCdn(safeName, safeBase);
        }
        String safePath = path == null ? "" : path.trim();
        if (safePath.startsWith("http://") || safePath.startsWith("https://")) {
            if (!safePath.endsWith("/")) safePath = safePath + "/";
            while (safeName.startsWith("/")) safeName = safeName.substring(1);
            return replaceLegacyCdn(safePath, safeBase) + safeName;
        }
        while (safePath.startsWith("/")) safePath = safePath.substring(1);
        while (safePath.endsWith("/")) safePath = safePath.substring(0, safePath.length() - 1);
        while (safeName.startsWith("/")) safeName = safeName.substring(1);
        if (safePath.isEmpty()) return safeBase + "/" + safeName;
        return safeBase + "/" + safePath + "/" + safeName;
    }

    private String normalizeBaseUrl(String value) {
        String base = value == null ? "" : value.trim();
        if (base.isEmpty()) base = FALLBACK_CDN;
        if (!base.startsWith("http://") && !base.startsWith("https://")) base = "https://" + base;
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        return base;
    }

    private String replaceLegacyCdn(String url, String dynamicBase) {
        String value = url == null ? "" : url.trim();
        String[] legacyBases = {
                "https://storage.shngm.id", "http://storage.shngm.id",
                "https://storage.shngm.io", "http://storage.shngm.io",
                "https://storage.shinigami.id", "http://storage.shinigami.id"
        };
        for (String legacy : legacyBases) {
            if (value.startsWith(legacy)) return dynamicBase + value.substring(legacy.length());
        }
        return value;
    }

    private void get(String url, Result<JsonObject> cb) {
        Request req = new Request.Builder().url(url)
                .header("Referer", base() + "/")
                .header("Origin", base())
                .header("Accept", "application/json")
                .header("DNT", "1")
                .header("Sec-GPC", "1")
                .header("Accept-Language", "id,en-US;q=0.9")
                .header("User-Agent", "Mozilla/5.0")
                .build();
        CloudflareHelper.enqueue(client, req, sourceLabel(), new Callback() {
            @Override public void onFailure(Call call, IOException e) { MangaCoroutines.main(() -> cb.onError(CloudflareHelper.errorMessage(e))); }
            @Override public void onResponse(Call call, Response response) throws IOException {
                String body = response.body() != null ? response.body().string() : "";
                if (!response.isSuccessful()) { MangaCoroutines.main(() -> cb.onError("HTTP " + response.code())); return; }
                try { JsonObject obj = JsonParser.parseString(body).getAsJsonObject(); MangaCoroutines.main(() -> cb.onSuccess(obj, false)); }
                catch(Exception e) {  MangaCoroutines.main(() -> cb.onError("Data Shinigami gagal dibaca")); }
            }
        });
    }

    private MangaPost parsePost(JsonObject item) {
        String slug = firstNonEmpty(getString(item, "manga_id"), getString(item, "mangaId"), getString(item, "id"), getString(item, "slug"));
        String title = getString(item, "title");
        String cover = firstNonEmpty(getString(item, "cover_image_url"), getString(item, "coverImageUrl"), getString(item, "thumbnail"), getString(item, "cover"));
        String format = firstNonEmpty(getString(item, "format"), getString(item, "type"), getString(item, "comic_type"), taxonomyText(item, "Format"));
        String genre = taxonomyText(item, "Genre");
        MangaPost post = new MangaPost(slug, title, cover, "", statusLabel(getInt(item, "status", 0)), getString(item, "description"), genre, firstNonEmpty(format, inferTypeFromText(title + " " + genre)), "", "").withSource(MangaSettingsManager.MANGA_SOURCE_SHINIGAMI, "Shinigami");
        float latest = getFloat(item, "latest_chapter_number", -1f);
        if (latest >= 0f) post.latestChapter = "Chapter " + MangaChapter.formatIndex(latest);
        return post;
    }

    private MangaPost parseDetail(String slug, JsonObject data) {
        String description = getString(data, "description");
        String status = statusLabel(getInt(data, "status", 0));
        JsonObject taxonomy = getObject(data, "taxonomy");
        String author = joinTaxonomy(taxonomy, "Author");
        String artist = joinTaxonomy(taxonomy, "Artist");
        String genres = joinTaxonomy(taxonomy, "Genre");
        String format = joinTaxonomy(taxonomy, "Format");
        String creator = firstNonEmpty(author, artist);
        return new MangaPost(slug, getString(data, "title"), firstNonEmpty(getString(data, "cover_image_url"), getString(data, "coverImageUrl"), getString(data, "thumbnail")), creator, status, description, genres, firstNonEmpty(format, inferTypeFromText(genres)), "", "").withSource(MangaSettingsManager.MANGA_SOURCE_SHINIGAMI, "Shinigami");
    }

    private String taxonomyText(JsonObject item, String key) {
        JsonObject taxonomy = getObject(item, "taxonomy");
        String joined = joinTaxonomy(taxonomy, key);
        if (!joined.isEmpty()) return joined;
        JsonArray arr = getArray(item, key.toLowerCase(Locale.ROOT));
        ArrayList<String> out = new ArrayList<>();
        for (JsonElement el : arr) {
            if (el == null || el.isJsonNull()) continue;
            if (el.isJsonObject()) {
                String name = getString(el.getAsJsonObject(), "name");
                if (!name.isEmpty()) out.add(name);
            } else {
                String name = el.getAsString();
                if (name != null && !name.trim().isEmpty()) out.add(name.trim());
            }
        }
        return android.text.TextUtils.join(", ", out);
    }

    private String joinTaxonomy(JsonObject taxonomy, String key) {
        JsonArray arr = getArray(taxonomy, key);
        ArrayList<String> out = new ArrayList<>();
        for (JsonElement el : arr) if (el != null && el.isJsonObject()) {
            String name = getString(el.getAsJsonObject(), "name");
            if (!name.isEmpty()) out.add(name);
        }
        return android.text.TextUtils.join(", ", out);
    }

    private String inferTypeFromText(String text) {
        String t = text == null ? "" : text.toLowerCase(Locale.ROOT);
        if (t.contains("manhwa")) return "manhwa";
        if (t.contains("manhua")) return "manhua";
        if (t.contains("webtoon")) return "webtoon";
        return "manga";
    }

    private String statusLabel(int status) {
        if (status == 1) return "Ongoing";
        if (status == 2) return "Completed";
        if (status == 3) return "Hiatus";
        return "Unknown";
    }

    private static JsonObject getObject(JsonObject o, String k) { try { return o != null && o.has(k) && o.get(k).isJsonObject() ? o.getAsJsonObject(k) : null; } catch(Exception e){return null;} }
    private static JsonArray getArray(JsonObject o, String k) { try { return o != null && o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray(); } catch(Exception e){return new JsonArray();} }
    private static String getString(JsonObject o, String k) { try { return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : ""; } catch(Exception e){return "";} }
    private static String firstNonEmpty(String... values) { for (String v : values) if (v != null && !v.trim().isEmpty()) return v.trim(); return ""; }
    private static boolean getBoolean(JsonObject o, String k, boolean def) { try { return o != null && o.has(k) ? o.get(k).getAsBoolean() : def; } catch(Exception e){return def;} }
    private static int getInt(JsonObject o, String k, int def) { try { return o != null && o.has(k) ? o.get(k).getAsInt() : def; } catch(Exception e){return def;} }
    private static int firstPositive(int... values) { for (int v : values) if (v > 0) return v; return 0; }
    private static float getFloat(JsonObject o, String k, float def) { try { return o != null && o.has(k) ? o.get(k).getAsFloat() : def; } catch(Exception e){return def;} }
}
