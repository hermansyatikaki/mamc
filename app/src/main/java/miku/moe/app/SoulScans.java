package miku.moe.app;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Headers;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class SoulScans extends KomikcastClient {
    public static final String SOURCE_ID = MangaSettingsManager.MANGA_SOURCE_SOULSCANS;
    protected static String base() { return MangaSettingsManager.getSourceDomain(SOURCE_ID); }
    private static final String LABEL = "Soul Scans";
    private static final String API_ORIGIN = "https://imgk.soulscans.fit";
    private static final String API_BASE = API_ORIGIN + "/api";
    private static final long CACHE_TTL = 12L * 60L * 1000L;
    private static final OkHttpClient CLIENT = MangaHttpClient.newBuilder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).retryOnConnectionFailure(true).build();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final MangaMemoryCache<String, MangaPost> DETAIL_CACHE = new MangaMemoryCache<>(64, CACHE_TTL);
    private static final MangaMemoryCache<String, ArrayList<MangaChapter>> CHAPTER_CACHE = new MangaMemoryCache<>(64, CACHE_TTL);
    private static final MangaMemoryCache<String, ArrayList<String>> PAGE_CACHE = new MangaMemoryCache<>(48, CACHE_TTL);
    private static final MangaMemoryCache<String, ListPage> LIST_CACHE = new MangaMemoryCache<>(96, CACHE_TTL);
    private static final MangaMemoryCache<String, JSONArray> HOME_CACHE = new MangaMemoryCache<>(4, CACHE_TTL);
    private static final String HOME_LATEST = "soul_home_latest";
    private static final String HOME_POPULAR = "soul_home_popular";
    private static final String HOME_HERO = "soul_home_hero";
    private static final MangaMemoryCache<String, ArrayList<GenreItem>> GENRE_CACHE = new MangaMemoryCache<>(2, CACHE_TTL);
    private final OkHttpClient client = CLIENT;
    private final Handler main = MAIN;

    @Override protected String sourceLabel() { return LABEL; }

    public static void clearSessionCaches() {
        DETAIL_CACHE.clear();
        CHAPTER_CACHE.clear();
        PAGE_CACHE.clear();
        LIST_CACHE.clear();
        HOME_CACHE.clear();
        GENRE_CACHE.clear();
    }

    public static String homeSort(String sourceId, String sort) {
        if (!SOURCE_ID.equals(sourceId)) return sort;
        if ("latest".equals(sort)) return HOME_LATEST;
        if ("popular".equals(sort)) return HOME_POPULAR;
        if ("hot_weekly".equals(sort)) return HOME_HERO;
        return sort;
    }

    @Override public void list(int page, String sort, String query, Result<ArrayList<MangaPost>> cb) { list(page, sort, query, "", cb); }

    @Override public void list(int page, String sort, String query, String genre, Result<ArrayList<MangaPost>> cb) {
        int safePage = Math.max(1, page);
        String s = sort == null ? "" : sort.trim().toLowerCase(Locale.ROOT);

        if ("latest".equals(s) && (query == null || query.trim().isEmpty()) && (genre == null || genre.trim().isEmpty())) {
            listHomeSection(safePage, HOME_LATEST, cb);
            return;
        }
        if (HOME_LATEST.equals(s) || HOME_POPULAR.equals(s) || HOME_HERO.equals(s)) {
            listHomeSection(safePage, s, cb);
            return;
        }
        if ("az".equals(s) || "a-z".equals(s) || "title".equals(s) || "za".equals(s) || "z-a".equals(s) || "titlereverse".equals(s)) {
            listFromWeb(safePage, sort, query, genre, cb);
            return;
        }
        listFromApi(safePage, sort, query, genre, cb);
    }

    private void listHomeSection(int page, String sort, Result<ArrayList<MangaPost>> cb) {
        String section = HOME_LATEST.equals(sort) ? "latest_comic_updates" : HOME_POPULAR.equals(sort) ? "popular_daily" : "hot_weekly";
        int pageSize = HOME_LATEST.equals(sort) ? 24 : HOME_POPULAR.equals(sort) ? 12 : 6;
        JSONArray cached = HOME_CACHE.get(section);
        if (cached != null) {
            MangaCoroutines.io(() -> deliverHomePage(cached, page, pageSize, cb));
            return;
        }
        String url = API_BASE + "/comic/home-sections?hotLimit=6&popularLimit=16&projectLimit=18&updateLimit=216&sections=" + section;
        getJson(url, base() + "/", new Result<JSONObject>() {
            @Override public void onSuccess(JSONObject root, boolean ignored) {
                MangaCoroutines.io(() -> {
                    JSONArray data = root.optJSONArray(section);
                    if (data == null) {
                        MangaCoroutines.main(() -> cb.onError("Data Home Soul Scans tidak lengkap"));
                        return;
                    }
                    HOME_CACHE.put(section, data);
                    deliverHomePage(data, page, pageSize, cb);
                });
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    private void deliverHomePage(JSONArray data, int page, int pageSize, Result<ArrayList<MangaPost>> cb) {
        try {
            ArrayList<JSONObject> valid = new ArrayList<>();
            LinkedHashSet<String> seen = new LinkedHashSet<>();
            for (int i = 0; i < data.length(); i++) {
                JSONObject item = data.optJSONObject(i);
                if (item == null) continue;
                String slug = firstNonEmpty(apiString(item, "series_slug"), apiString(item, "slug"));
                String title = firstNonEmpty(apiString(item, "series_title"), apiString(item, "title"));
                String kind = apiString(item, "type");
                if (!kind.isEmpty() && !"COMIC".equalsIgnoreCase(kind)) continue;
                if (slug.isEmpty() || title.isEmpty() || !seen.add(slug)) continue;
                valid.add(item);
            }
            int start = (int) Math.min((long) valid.size(), ((long) page - 1L) * pageSize);
            int end = Math.min(valid.size(), start + pageSize);
            ArrayList<MangaPost> out = new ArrayList<>();
            for (int i = start; i < end; i++) out.add(parseHomePost(valid.get(i)));
            MangaCoroutines.main(() -> cb.onSuccess(out, end < valid.size()));
        } catch (Exception e) {
            
            MangaCoroutines.main(() -> cb.onError("Data Home Soul Scans gagal dibaca"));
        }
    }

    private MangaPost parseHomePost(JSONObject item) {
        String slug = firstNonEmpty(apiString(item, "series_slug"), apiString(item, "slug"));
        String title = firstNonEmpty(apiString(item, "series_title"), apiString(item, "title"));
        String cover = absolutizeApiAsset(firstNonEmpty(apiString(item, "poster_image_url"), apiString(item, "banner_image_url")));
        String type = normalizeTypeLabel(firstNonEmpty(apiString(item, "series_comic_type"), apiString(item, "comic_subtype")));
        String status = normalizeStatusLabel(firstNonEmpty(apiString(item, "series_status"), apiString(item, "comic_status")));
        String genre = jsonGenres(item.optJSONArray("genres"));
        String synopsis = apiString(item, "synopsis");
        String chapter = searchLatestLabel(item);
        String date = "";
        JSONArray units = item.optJSONArray("chapters");
        if (units != null) {
            for (int i = 0; i < units.length(); i++) {
                JSONObject unit = units.optJSONObject(i);
                if (unit == null || isLocked(unit) || optBoolean(unit, "is_premium")) continue;
                String raw = apiString(unit, "number");
                if (raw.isEmpty()) continue;
                float number = parseApiNumber(raw);
                if (number < 0 || Float.isNaN(number) || Float.isInfinite(number)) continue;
                chapter = "Chapter " + MangaChapter.formatIndex(number);
                date = relativeChapterTime(apiString(unit, "created_at"));
                break;
            }
        }
        MangaPost cached = DETAIL_CACHE.get(slug);
        if (cached != null) {
            if (genre.isEmpty()) genre = cached.genre;
            if (synopsis.isEmpty()) synopsis = cached.synopsis;
            if (type.isEmpty()) type = normalizeTypeLabel(cached.typeLabel);
            if (status.isEmpty()) status = cached.status;
            if (chapter.isEmpty()) chapter = cached.latestChapter;
            if (date.isEmpty() && chapter.equals(cached.latestChapter)) date = cached.latestChapterDate;
        }
        MangaPost post = new MangaPost(slug, title, cover, apiString(item, "author_name"), status, synopsis.isEmpty() ? "" : cleanSynopsis(synopsis), genre, type, chapter, date).withSource(SOURCE_ID, LABEL);
        post.typeLabel = type;
        if (!cover.isEmpty()) MangaImageLoader.registerImageReferer(cover, seriesUrl(slug));
        return post;
    }

    private void listFromApi(int page, String sort, String query, String genre, Result<ArrayList<MangaPost>> cb) {
        try {
            String url = buildSearchApiUrl(page, sort, query, genre);
            int pageSize = url.contains("project_only=1") ? 20 : 50;
            ListPage cached = LIST_CACHE.get(url);
            if (cached != null) { cb.onSuccess(new ArrayList<>(cached.items), cached.hasNext); return; }
            getJson(url, base() + "/allcomic", new Result<JSONObject>() {
                @Override public void onSuccess(JSONObject root, boolean ignored) {
                    MangaCoroutines.io(() -> {
                        try {
                            if (root.optJSONArray("data") == null) { MangaCoroutines.main(() -> listFromWeb(page, sort, query, genre, cb)); return; }
                            ArrayList<MangaPost> out = parseSearchList(root);
                            int totalPages = root.optInt("total_pages", 0);
                            boolean next = totalPages > 0 ? page < totalPages : out.size() >= pageSize;
                            LIST_CACHE.put(url, new ListPage(out, next));
                            MangaCoroutines.main(() -> cb.onSuccess(out, next));
                        } catch(Exception e) { MangaCoroutines.main(() -> listFromWeb(page, sort, query, genre, cb)); }
                    });
                }
                @Override public void onError(String message) { listFromWeb(page, sort, query, genre, cb); }
            });
        } catch(Exception e) { listFromWeb(page, sort, query, genre, cb); }
    }

    private void listFromWeb(int page, String sort, String query, String genre, Result<ArrayList<MangaPost>> cb) {
        try {
            int safePage = Math.max(1, page);
            String url = buildListUrl(safePage, sort, query, genre);
            int pageSize = url.contains("/projects") ? 20 : 50;
            ListPage cached = LIST_CACHE.get(url);
            if (cached != null) { cb.onSuccess(new ArrayList<>(cached.items), cached.hasNext); return; }
            getDocument(url, new Result<Document>() {
                @Override public void onSuccess(Document document, boolean ignored) {
                    MangaCoroutines.io(() -> {
                        try {
                            ArrayList<MangaPost> out = parseList(document);
                            boolean next = hasNextPage(document, safePage, out.size(), pageSize);
                            LIST_CACHE.put(url, new ListPage(out, next));
                            MangaCoroutines.main(() -> cb.onSuccess(out, next));
                        } catch(Exception e) {  MangaCoroutines.main(() -> cb.onError("Daftar Soul Scans gagal dibaca")); }
                    });
                }
                @Override public void onError(String message) { cb.onError(message); }
            });
        } catch(Exception e) {  cb.onError(CloudflareHelper.errorMessage(e)); }
    }

    private String buildSearchApiUrl(int page, String sort, String query, String genre) throws Exception {
        String s = sort == null ? "" : sort.trim().toLowerCase(Locale.ROOT);
        FilterParts filter = parseFilters(genre);
        if (filter.type.isEmpty() && isTypeSort(s)) filter.type = s;
        if (filter.status.isEmpty() && ("completed".equals(s) || "complete".equals(s))) filter.status = "completed";
        if (filter.status.isEmpty() && ("ongoing".equals(s) || "on-going".equals(s))) filter.status = "ongoing";
        boolean project = "project".equals(s) || "projects".equals(s);
        HttpUrl.Builder builder = HttpUrl.parse(API_BASE + "/search").newBuilder();
        builder.addQueryParameter("type", "COMIC");
        builder.addQueryParameter("limit", project ? "20" : "50");
        builder.addQueryParameter("page", String.valueOf(page));
        String q = query == null ? "" : query.trim();
        if (!q.isEmpty()) builder.addQueryParameter("q", q);
        if (!filter.genre.isEmpty()) builder.addQueryParameter("genre", filter.genre);
        if (!filter.status.isEmpty()) builder.addQueryParameter("status", filter.status.toLowerCase(Locale.ROOT));
        if (!filter.type.isEmpty()) builder.addQueryParameter("comic_type", filter.type.toUpperCase(Locale.ROOT));
        if (!filter.color.isEmpty()) builder.addQueryParameter("color_format", filter.color);
        if (!filter.reading.isEmpty()) builder.addQueryParameter("reading_format", filter.reading);
        if (!filter.author.isEmpty()) builder.addQueryParameter("author", filter.author);
        if (!filter.artist.isEmpty()) builder.addQueryParameter("artist", filter.artist);
        if (!filter.publisher.isEmpty()) builder.addQueryParameter("publisher", filter.publisher);
        if (project) builder.addQueryParameter("project_only", "1");
        builder.addQueryParameter("sort", searchSortParam(s));
        builder.addQueryParameter("order", "desc");
        return builder.build().toString();
    }

    private String searchSortParam(String sort) {
        String s = sort == null ? "" : sort.trim().toLowerCase(Locale.ROOT);
        if ("popular".equals(s) || "popularity".equals(s) || "views".equals(s)) return "views";
        if ("added".equals(s) || "new".equals(s) || "latest_added".equals(s) || "date".equals(s)) return "new";
        if ("rate".equals(s) || "rating".equals(s)) return "rate";
        if ("bookmark".equals(s)) return "bookmark";
        return "latest";
    }

    private ArrayList<MangaPost> parseSearchList(JSONObject root) {
        ArrayList<MangaPost> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        JSONArray data = root == null ? null : root.optJSONArray("data");
        if (data == null) return out;
        for (int i = 0; i < data.length(); i++) {
            JSONObject item = data.optJSONObject(i);
            if (item == null) continue;
            String slug = apiString(item, "slug");
            String title = apiString(item, "title");
            String kind = apiString(item, "type");
            if (!kind.isEmpty() && !"COMIC".equalsIgnoreCase(kind)) continue;
            if (slug.isEmpty() || title.isEmpty() || !seen.add(slug)) continue;
            String cover = absolutizeApiAsset(firstNonEmpty(apiString(item, "poster_image_url"), apiString(item, "banner_image_url")));
            String status = normalizeStatusLabel(firstNonEmpty(apiString(item, "comic_status"), apiString(item, "series_status"), apiString(item, "status")));
            String type = normalizeTypeLabel(apiString(item, "comic_subtype"));
            MangaPost cached = DETAIL_CACHE.get(slug);
            String genre = firstNonEmpty(jsonGenres(item.optJSONArray("genres")), cached == null ? "" : cached.genre, apiString(item, "primary_genre"));
            String latest = searchLatestLabel(item);
            String synopsis = apiString(item, "synopsis");
            MangaPost post = new MangaPost(slug, title, cover, apiString(item, "author_name"), status, synopsis.isEmpty() ? "" : cleanSynopsis(synopsis), genre, type, latest, "").withSource(SOURCE_ID, LABEL);
            post.typeLabel = type;
            if (!cover.isEmpty()) MangaImageLoader.registerImageReferer(cover, seriesUrl(slug));
            out.add(post);
        }
        return out;
    }

    private String searchLatestLabel(JSONObject item) {
        String raw = firstNonEmpty(apiString(item, "series_latest_chapter_number"), apiString(item, "comic_latest_chapter_number"));
        if (raw.isEmpty()) return "";
        float index = parseApiNumber(raw);
        if (index < 0 || Float.isNaN(index) || Float.isInfinite(index)) return "";
        return "Chapter " + MangaChapter.formatIndex(index);
    }

    @Override public void genres(Result<ArrayList<GenreItem>> cb) {
        ArrayList<GenreItem> cached = GENRE_CACHE.get("genres");
        if (cached != null) { cb.onSuccess(new ArrayList<>(cached), false); return; }

        getJsonArray(API_BASE + "/genres", base() + "/allcomic", new Result<JSONArray>() {
            @Override public void onSuccess(JSONArray array, boolean ignored) {
                MangaCoroutines.io(() -> {
                    try {
                        ArrayList<GenreItem> out = parseGenresFromApi(array);
                        if (out.isEmpty()) out = fallbackGenres();
                        GENRE_CACHE.put("genres", new ArrayList<>(out));
                        ArrayList<GenreItem> result = out;
                        MangaCoroutines.main(() -> cb.onSuccess(result, false));
                    } catch(Exception e) {
                        MangaCoroutines.main(() -> loadGenresFromWeb(cb));
                    }
                });
            }
            @Override public void onError(String message) { loadGenresFromWeb(cb); }
        });
    }

    private void loadGenresFromWeb(Result<ArrayList<GenreItem>> cb) {
        getDocument(base() + "/allcomic", new Result<Document>() {
            @Override public void onSuccess(Document document, boolean ignored) {
                MangaCoroutines.io(() -> {
                    try {
                        ArrayList<GenreItem> out = parseGenres(document);
                        if (out.isEmpty()) out = fallbackGenres();
                        GENRE_CACHE.put("genres", new ArrayList<>(out));
                        ArrayList<GenreItem> result = out;
                        MangaCoroutines.main(() -> cb.onSuccess(result, false));
                    } catch(Exception e) {
                        ArrayList<GenreItem> fallback = fallbackGenres();
                        GENRE_CACHE.put("genres", new ArrayList<>(fallback));
                        MangaCoroutines.main(() -> cb.onSuccess(fallback, false));
                    }
                });
            }
            @Override public void onError(String message) {
                ArrayList<GenreItem> fallback = fallbackGenres();
                GENRE_CACHE.put("genres", new ArrayList<>(fallback));
                cb.onSuccess(fallback, false);
            }
        });
    }

    @Override public void enrichLatest(ArrayList<MangaPost> list, Runnable done) {
        if (list == null || list.isEmpty()) { if (done != null) MangaCoroutines.main(done); return; }
        final boolean loadChapter = MangaSettingsManager.shouldLoadLatestChapterLabel();
        final boolean loadType = MangaSettingsManager.shouldLoadTypeLabel();
        if (!loadChapter && !loadType) { if (done != null) MangaCoroutines.main(done); return; }
        final java.util.concurrent.atomic.AtomicInteger remaining = new java.util.concurrent.atomic.AtomicInteger(0);
        for (MangaPost post : list) if (needsEnrichment(post, loadChapter, loadType)) remaining.incrementAndGet();
        if (remaining.get() == 0) { if (done != null) MangaCoroutines.main(done); return; }
        for (MangaPost post : list) {
            if (!needsEnrichment(post, loadChapter, loadType)) continue;
            detail(post.slug, new Result<MangaPost>() {
                @Override public void onSuccess(MangaPost detail, boolean hasNext) {
                    if (detail != null) {
                        if (loadChapter && (post.latestChapter == null || post.latestChapter.trim().isEmpty())) post.latestChapter = detail.latestChapter;
                        if (loadChapter && (post.latestChapterDate == null || post.latestChapterDate.trim().isEmpty())) post.latestChapterDate = detail.latestChapterDate;
                        if (loadType && (post.typeLabel == null || post.typeLabel.trim().isEmpty())) post.typeLabel = detail.typeLabel;
                        if (detail.genre != null && !detail.genre.trim().isEmpty()) post.genre = detail.genre;
                        if (post.status == null || post.status.trim().isEmpty()) post.status = detail.status;
                    }
                    if (remaining.decrementAndGet() <= 0 && done != null) done.run();
                }
                @Override public void onError(String message) { if (remaining.decrementAndGet() <= 0 && done != null) done.run(); }
            });
        }
    }

    @Override public void detail(String slug, Result<MangaPost> cb) {
        String clean = cleanSeriesSlug(slug);
        if (clean.isEmpty()) { cb.onError("Slug Soul Scans kosong"); return; }
        MangaPost cached = DETAIL_CACHE.get(clean);
        if (cached != null && CHAPTER_CACHE.get(clean) != null) { cb.onSuccess(cached, false); return; }
        getJson(apiSeriesUrl(clean), seriesUrl(clean), new Result<JSONObject>() {
            @Override public void onSuccess(JSONObject root, boolean ignored) {
                MangaCoroutines.io(() -> {
                    try {
                        if (!isSeriesData(root, clean)) { MangaCoroutines.main(() -> loadDetailFromWeb(clean, cb)); return; }
                        MangaPost post = parseDetailFromApi(clean, root);
                        ArrayList<MangaChapter> chapters = parseChaptersFromApi(clean, root);
                        fillLatest(post, chapters);
                        DETAIL_CACHE.put(clean, post);
                        CHAPTER_CACHE.put(clean, new ArrayList<>(chapters));
                        MangaCoroutines.main(() -> cb.onSuccess(post, false));
                    } catch(Exception e) { MangaCoroutines.main(() -> loadDetailFromWeb(clean, cb)); }
                });
            }
            @Override public void onError(String message) { loadDetailFromWeb(clean, cb); }
        });
    }

    private void loadDetailFromWeb(String clean, Result<MangaPost> cb) {
        getDocument(seriesUrl(clean), new Result<Document>() {
            @Override public void onSuccess(Document document, boolean ignored) {
                MangaCoroutines.io(() -> {
                    try {
                        JSONObject root = embeddedSeries(document, clean);
                        if (root == null) { MangaCoroutines.main(() -> cb.onError("Data detail Soul Scans tidak lengkap")); return; }
                        MangaPost post = parseDetailFromApi(clean, root);
                        ArrayList<MangaChapter> chapters = parseChaptersFromApi(clean, root);
                        fillLatest(post, chapters);
                        DETAIL_CACHE.put(clean, post);
                        CHAPTER_CACHE.put(clean, new ArrayList<>(chapters));
                        MangaCoroutines.main(() -> cb.onSuccess(post, false));
                    } catch(Exception e) {  MangaCoroutines.main(() -> cb.onError("Detail Soul Scans gagal dibaca")); }
                });
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    private void fillLatest(MangaPost post, ArrayList<MangaChapter> chapters) {
        if (post == null || chapters == null) return;
        post.totalChapters = chapters.size();
        if (chapters.isEmpty()) return;
        MangaChapter newest = chapters.get(0);
        for (MangaChapter chapter : chapters) if (chapter != null && chapter.index > newest.index) newest = chapter;
        post.latestChapter = newest.title == null ? "" : newest.title;
        post.latestChapterDate = newest.date == null ? "" : newest.date;
    }

    @Override public void chapters(String slug, Result<ArrayList<MangaChapter>> cb) {
        String clean = cleanSeriesSlug(slug);
        if (clean.isEmpty()) { cb.onError("Slug Soul Scans kosong"); return; }
        ArrayList<MangaChapter> cached = CHAPTER_CACHE.get(clean);
        if (cached != null) { cb.onSuccess(new ArrayList<>(cached), false); return; }
        detail(clean, new Result<MangaPost>() {
            @Override public void onSuccess(MangaPost data, boolean hasNext) {
                ArrayList<MangaChapter> chapters = CHAPTER_CACHE.get(clean);
                cb.onSuccess(chapters == null ? new ArrayList<>() : new ArrayList<>(chapters), false);
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    @Override public void pages(String slug, float index, Result<ArrayList<String>> cb) {
        String chapterUrl = cleanChapterUrl(slug);
        String clean = cleanSeriesSlug(slug);
        String key = (chapterUrl.isEmpty() ? clean : chapterUrl) + ":" + MangaChapter.formatIndex(index);
        ArrayList<String> cached = PAGE_CACHE.get(key);
        if (cached != null) { cb.onSuccess(new ArrayList<>(cached), false); return; }
        if (!chapterUrl.isEmpty()) { loadPages(chapterUrl, key, cb); return; }
        MangaChapter chapter = findCachedChapter(clean, index);
        if (chapter != null && chapter.chapterId != null && !chapter.chapterId.trim().isEmpty()) {
            loadPages(chapter.chapterId.trim(), key, cb);
            return;
        }
        chapters(clean, new Result<ArrayList<MangaChapter>>() {
            @Override public void onSuccess(ArrayList<MangaChapter> data, boolean hasNext) {
                MangaChapter loaded = findChapter(data, index);
                if (loaded == null) loaded = findCachedChapter(clean, index);
                if (loaded != null && loaded.chapterId != null && !loaded.chapterId.trim().isEmpty()) loadPages(loaded.chapterId.trim(), key, cb);
                else cb.onError("Chapter Soul Scans tidak ditemukan");
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    private void loadPages(String chapterUrl, String key, Result<ArrayList<String>> cb) {
        String seriesSlug = cleanSeriesSlug(chapterUrl);
        String chapterSlug = cleanChapterSlug(chapterUrl);
        if (!seriesSlug.isEmpty() && !chapterSlug.isEmpty()) {
            String webUrl = chapterWebUrl(seriesSlug, chapterSlug);
            getJson(apiChapterUrl(seriesSlug, chapterSlug), webUrl, new Result<JSONObject>() {
                @Override public void onSuccess(JSONObject root, boolean ignored) {
                    MangaCoroutines.io(() -> {
                        try {
                            JSONObject chapter = root.optJSONObject("chapter");
                            if (chapter != null && isLocked(chapter)) { MangaCoroutines.main(() -> cb.onError("Chapter Soul Scans terkunci")); return; }
                            ArrayList<String> pages = isChapterData(root, seriesSlug, chapterSlug) ? parsePagesFromApi(root, webUrl) : new ArrayList<>();
                            if (pages.isEmpty()) { MangaCoroutines.main(() -> loadPagesFromWeb(webUrl, key, cb)); return; }
                            PAGE_CACHE.put(key, new ArrayList<>(pages));
                            MangaCoroutines.main(() -> cb.onSuccess(pages, false));
                        } catch(Exception e) { MangaCoroutines.main(() -> loadPagesFromWeb(webUrl, key, cb)); }
                    });
                }
                @Override public void onError(String message) { loadPagesFromWeb(webUrl, key, cb); }
            });
            return;
        }
        cb.onError("URL chapter Soul Scans tidak valid");
    }

    private void loadPagesFromWeb(String chapterUrl, String key, Result<ArrayList<String>> cb) {
        getDocument(chapterUrl, new Result<Document>() {
            @Override public void onSuccess(Document document, boolean ignored) {
                MangaCoroutines.io(() -> {
                    try {
                        JSONObject root = embeddedChapter(document, cleanSeriesSlug(chapterUrl), cleanChapterSlug(chapterUrl));
                        if (root == null) { MangaCoroutines.main(() -> cb.onError("Data halaman Soul Scans tidak lengkap")); return; }
                        if (isLocked(root.optJSONObject("chapter"))) { MangaCoroutines.main(() -> cb.onError("Chapter Soul Scans terkunci")); return; }
                        ArrayList<String> pages = parsePagesFromApi(root, chapterUrl);
                        if (pages.isEmpty()) { MangaCoroutines.main(() -> cb.onError("Halaman Soul Scans kosong")); return; }
                        PAGE_CACHE.put(key, new ArrayList<>(pages));
                        MangaCoroutines.main(() -> cb.onSuccess(pages, false));
                    } catch(Exception e) {  MangaCoroutines.main(() -> cb.onError("Halaman Soul Scans gagal dibaca")); }
                });
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    private String buildListUrl(int page, String sort, String query, String genre) throws Exception {
        String s = sort == null ? "" : sort.trim().toLowerCase(Locale.ROOT);
        FilterParts filter = parseFilters(genre);
        if (filter.type.isEmpty() && isTypeSort(s)) filter.type = s;
        if (filter.status.isEmpty() && ("completed".equals(s) || "complete".equals(s))) filter.status = "completed";
        if (filter.status.isEmpty() && ("ongoing".equals(s) || "on-going".equals(s))) filter.status = "ongoing";
        boolean project = "project".equals(s) || "projects".equals(s);
        HttpUrl.Builder builder = HttpUrl.parse(base() + (project ? "/projects" : "/allcomic")).newBuilder();

        String q = query == null ? "" : query.trim();

        if (!q.isEmpty()) builder.addQueryParameter("q", q);
        if (!filter.genre.isEmpty()) builder.addQueryParameter("genre", filter.genre);
        if (!filter.status.isEmpty()) builder.addQueryParameter("status", filter.status);

        if (!filter.type.isEmpty()) builder.addQueryParameter("comic_type", filter.type.toUpperCase(Locale.ROOT));
        if (!filter.color.isEmpty()) builder.addQueryParameter("color_format", filter.color);
        if (!filter.reading.isEmpty()) builder.addQueryParameter("reading_format", filter.reading);
        if (!filter.author.isEmpty()) builder.addQueryParameter("author", filter.author);
        if (!filter.artist.isEmpty()) builder.addQueryParameter("artist", filter.artist);
        if (!filter.publisher.isEmpty()) builder.addQueryParameter("publisher", filter.publisher);
        builder.addQueryParameter("sort", sortParam(s));
        builder.addQueryParameter("order", orderParam(s));
        builder.addQueryParameter("page", String.valueOf(page));
        return builder.build().toString();
    }

    private ArrayList<MangaPost> parseList(Document document) {
        ArrayList<MangaPost> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        Elements cards = document.select("article.comic-card-nochap");
        for (Element card : cards) {
            Element link = null;
            for (Element a : card.select("a[href*='/comic/']")) {
                if (isDetailUrl(a.absUrl("href"))) { link = a; break; }
            }
            if (link == null) continue;
            MangaPost post = postFromCard(card, link);
            if (post.slug.isEmpty() || post.title.isEmpty() || !seen.add(post.slug)) continue;
            out.add(post);
        }
        return out;
    }

    private MangaPost postFromCard(Element card, Element link) {
        String href = link.absUrl("href");
        String slug = cleanSeriesSlug(href);

        Element img = link.selectFirst("img");
        if (img == null && card != null) {
            for (Element candidate : card.select("a[href*='/comic/']")) {
                if (!isDetailUrl(candidate.absUrl("href")) || !slug.equals(cleanSeriesSlug(candidate.absUrl("href")))) continue;
                img = candidate.selectFirst("img");
                if (img != null) break;
            }
        }
        if (img == null && card != null) img = card.selectFirst("img[src*='/series/covers/'], img[data-src*='/series/covers/']");

        String title = firstNonEmpty(card == null ? "" : text(card, "h3"), text(link, "h3"), attr(link, "title"), attr(img, "alt"), cleanListTitle(link.text()), titleFromSlug(slug));
        String cover = imageUrl(img);
        if (!cover.isEmpty()) MangaImageLoader.registerImageReferer(cover, seriesUrl(slug));
        String type = cardTypeBadge(card);
        String status = cardStatus(card);
        String latest = cardLatestChapter(card);
        if (latest.equalsIgnoreCase(title)) latest = "";
        return new MangaPost(slug, title, cover, "", status, "", "", type, latest, "").withSource(SOURCE_ID, LABEL);
    }

    private String cardTypeBadge(Element card) {
        if (card == null) return "";
        for (Element span : card.select("span[title]")) {
            String badge = span.attr("title").trim();
            if (badge.isEmpty() || !badge.contains("(")) continue;
            String kind = badge.substring(0, badge.indexOf('(')).trim().toUpperCase(Locale.ROOT);
            if ("MANHWA".equals(kind) || "MANGA".equals(kind) || "MANHUA".equals(kind)) return kind;
        }
        return "";
    }

    private String cardStatus(Element card) {
        if (card == null) return "";
        for (Element span : card.select("span")) {
            String t = span.text().trim();
            if (t.equalsIgnoreCase("ongoing")) return "Ongoing";
            if (t.equalsIgnoreCase("completed") || t.equalsIgnoreCase("complete")) return "Completed";
            if (t.equalsIgnoreCase("hiatus")) return "Hiatus";
        }
        return "";
    }

    private String cardLatestChapter(Element card) {
        if (card == null) return "";
        for (Element p : card.select("p")) {
            String t = p.text().trim();
            Matcher m = Pattern.compile("(?i)\\bchapter\\s*[0-9]+(?:[.,][0-9]+)?").matcher(t);
            if (m.find()) return m.group().replaceAll("\\s+", " ").trim();
        }
        return "";
    }

    private MangaPost parseDetailFromApi(String clean, JSONObject sourceRoot) {
        JSONObject root = seriesObject(sourceRoot);
        String apiSlug = firstNonEmpty(apiString(root, "slug"), clean);
        String title = firstNonEmpty(apiString(root, "title"), titleFromSlug(apiSlug));
        String cover = absolutizeApiAsset(firstNonEmpty(apiString(root, "poster_image_url"), apiString(root, "banner_image_url")));
        String synopsis = cleanSynopsis(apiString(root, "synopsis"));
        String genre = jsonGenres(root.optJSONArray("genres"));
        String status = normalizeStatusLabel(firstNonEmpty(apiString(root, "comic_status"), apiString(root, "series_status"), apiString(root, "status")));
        String type = normalizeTypeLabel(apiString(root, "comic_subtype"));
        MangaPost post = new MangaPost(apiSlug, title, cover, apiString(root, "author_name"), status, synopsis, genre, type).withSource(SOURCE_ID, LABEL);
        post.typeLabel = type;
        post.info = apiDetailInfo(root, genre);
        JSONArray units = root.optJSONArray("units");
        post.totalChapters = units == null ? 0 : units.length();
        if (!cover.isEmpty()) MangaImageLoader.registerImageReferer(cover, seriesUrl(apiSlug));
        return post;
    }

    private JSONArray seriesUnits(JSONObject root) {
        JSONObject series = seriesObject(root);
        JSONArray units = series.optJSONArray("units");
        if (units == null && root != null) units = root.optJSONArray("units");
        if (units == null && root != null && root.optJSONObject("data") != null) units = root.optJSONObject("data").optJSONArray("units");
        return units;
    }

    private boolean isSeriesData(JSONObject root, String slug) {
        JSONObject series = seriesObject(root);
        return slug.equals(apiString(series, "slug")) && !apiString(series, "title").isEmpty() && seriesUnits(root) != null;
    }

    private boolean isChapterData(JSONObject root, String seriesSlug, String chapterSlug) {
        if (root == null) return false;
        JSONObject series = root.optJSONObject("series");
        JSONObject chapter = root.optJSONObject("chapter");
        return series != null && chapter != null && seriesSlug.equals(apiString(series, "slug")) && chapterSlug.equals(apiString(chapter, "slug")) && chapter.optJSONArray("pages") != null;
    }

    private JSONObject embeddedSeries(Document document, String slug) {
        return embeddedData(document, slug, null);
    }

    private JSONObject embeddedChapter(Document document, String seriesSlug, String chapterSlug) {
        return embeddedData(document, seriesSlug, chapterSlug);
    }

    private JSONObject embeddedData(Document document, String slug, String chapterSlug) {
        for (Element script : document.select("script[type=application/json]")) {
            try {
                JSONObject envelope = new JSONObject(script.data());
                if (envelope.has("status") && envelope.optInt("status", 0) != 200) continue;
                Object body = envelope.opt("body");
                JSONObject data = body instanceof JSONObject ? (JSONObject) body : body instanceof String ? new JSONObject((String) body) : envelope;
                if (chapterSlug == null ? isSeriesData(data, slug) : isChapterData(data, slug, chapterSlug)) return data;
            } catch (Exception ignored) { }
        }
        return null;
    }

    private ArrayList<MangaChapter> parseChaptersFromApi(String seriesSlug, JSONObject root) {
        ArrayList<MangaChapter> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        JSONArray units = seriesUnits(root);
        if (units == null) return out;
        for (int i = 0; i < units.length(); i++) {
            JSONObject item = units.optJSONObject(i);
            if (item == null) continue;
            String chapterSlug = cleanChapterSlug(firstNonEmpty(apiString(item, "slug"), apiString(item, "chapter_slug")));
            if (chapterSlug.isEmpty()) continue;
            if (isLocked(item)) continue;
            float index = parseApiNumber(firstNonEmpty(apiString(item, "number"), apiString(item, "sort_number"), apiString(item, "title"), chapterSlug));
            if (index < 0 || Float.isNaN(index) || Float.isInfinite(index)) continue;
            String title = "Chapter " + MangaChapter.formatIndex(index);

            String date = relativeChapterTime(firstNonEmpty(apiString(item, "created_at"), apiString(item, "updated_at")));
            String webUrl = chapterWebUrl(seriesSlug, chapterSlug);
            if (!seen.add(webUrl)) continue;
            MangaChapter chapter = new MangaChapter(seriesSlug, index, title, date);
            chapter.chapterId = webUrl;
            out.add(chapter);
        }
        sortChapters(out);
        return out;
    }

    private ArrayList<String> parsePagesFromApi(JSONObject root, String chapterUrl) {
        ArrayList<String> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        JSONObject chapter = root == null ? null : root.optJSONObject("chapter");
        JSONArray pages = chapter == null ? null : chapter.optJSONArray("pages");
        if (pages == null || isLocked(chapter)) return out;
        ArrayList<JSONObject> ordered = new ArrayList<>();
        for (int i = 0; i < pages.length(); i++) {
            JSONObject item = pages.optJSONObject(i);
            if (item != null) ordered.add(item);
        }
        java.util.Collections.sort(ordered, (a, b) -> Integer.compare(a.optInt("page_number", Integer.MAX_VALUE), b.optInt("page_number", Integer.MAX_VALUE)));
        for (JSONObject item : ordered) {
            String image = firstNonEmpty(apiString(item, "image_url"), apiString(item, "imageUrl"), apiString(item, "url"), apiString(item, "src"), apiString(item, "image"), apiString(item, "page_url"), apiString(item, "file_url"));
            addPage(out, seen, image, chapterUrl);
        }
        return out;
    }

    private void addPage(ArrayList<String> out, LinkedHashSet<String> seen, String raw, String chapterUrl) {
        String url = absolutizeApiAsset(raw);
        int hash = url.indexOf('#');
        if (hash >= 0) url = url.substring(0, hash);
        if (!url.startsWith("http")) return;
        HttpUrl parsed = HttpUrl.parse(url);
        if (parsed == null) return;
        if (seen.add(url)) {
            MangaImageLoader.registerImageReferer(url, chapterUrl == null || chapterUrl.trim().isEmpty() ? base() + "/" : chapterUrl);
            out.add(url);
        }
    }

    private ArrayList<GenreItem> parseGenres(Document document) {
        ArrayList<GenreItem> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (Element option : document.select("select#genre option[value], select[name=genre] option[value]")) {
            String value = option.attr("value").trim();
            String title = option.text().trim();
            if (value.isEmpty() || title.isEmpty() || isNoiseGenre(title) || !seen.add(value.toLowerCase(Locale.ROOT))) continue;
            out.add(new GenreItem(title, value));
        }
        if (out.isEmpty()) {
            for (Element link : document.select("a[href*='genre='], a[href*='/genre/'], a[href*='genres']")) {
                String title = link.text().trim();
                String value = genreValue(link.absUrl("href"));
                if (title.isEmpty() || value.isEmpty() || isNoiseGenre(title) || !seen.add(value)) continue;
                out.add(new GenreItem(title, value));
            }
        }
        return out;
    }

    private boolean hasNextPage(Document document, int page, int size, int pageSize) {
        HttpUrl current = HttpUrl.parse(document.location());
        if (current == null) return size >= pageSize;
        for (Element link : document.select("a[href*='page=']")) {
            HttpUrl target = HttpUrl.parse(link.absUrl("href"));
            if (target == null || !current.host().equals(target.host()) || !current.encodedPath().equals(target.encodedPath())) continue;
            try {
                if (Integer.parseInt(target.queryParameter("page")) > page) return true;
            } catch (Exception ignored) { }
        }
        return document.selectFirst("a[rel=next][href], .pagination a.next[href]") != null;
    }

    private void getDocument(String url, Result<Document> cb) { getDocument(new Request.Builder().url(url).headers(headers()).build(), cb); }

    private void getJson(String url, Result<JSONObject> cb) { getJson(url, base() + "/", cb); }

    private void getJson(String url, String referer, Result<JSONObject> cb) { getJson(new Request.Builder().url(url).headers(apiHeaders(referer)).build(), cb); }

    private void getJsonArray(String url, String referer, Result<JSONArray> cb) { getJsonArray(new Request.Builder().url(url).headers(apiHeaders(referer)).build(), cb); }

    private void getJson(Request req, Result<JSONObject> cb) {
        CloudflareHelper.enqueue(client, req, sourceLabel(), new Callback() {
            @Override public void onFailure(Call call, IOException e) { MangaRequestScope.post(main, () -> cb.onError(CloudflareHelper.errorMessage(e))); }
            @Override public void onResponse(Call call, Response response) throws IOException {
                try (Response closed = response) {
                    if (!closed.isSuccessful()) { MangaRequestScope.post(main, () -> cb.onError("HTTP " + closed.code())); return; }
                    String body = closed.body() == null ? "" : closed.body().string();
                    JSONObject root = new JSONObject(body);
                    MangaRequestScope.post(main, () -> cb.onSuccess(root, false));
                } catch(Exception e) {  MangaRequestScope.post(main, () -> cb.onError("JSON Soul Scans gagal dibaca")); }
            }
        });
    }

    private void getJsonArray(Request req, Result<JSONArray> cb) {
        CloudflareHelper.enqueue(client, req, sourceLabel(), new Callback() {
            @Override public void onFailure(Call call, IOException e) { MangaRequestScope.post(main, () -> cb.onError(CloudflareHelper.errorMessage(e))); }
            @Override public void onResponse(Call call, Response response) throws IOException {
                try (Response closed = response) {
                    if (!closed.isSuccessful()) { MangaRequestScope.post(main, () -> cb.onError("HTTP " + closed.code())); return; }
                    String body = closed.body() == null ? "" : closed.body().string();
                    JSONArray root = new JSONArray(body);
                    MangaRequestScope.post(main, () -> cb.onSuccess(root, false));
                } catch(Exception e) {  MangaRequestScope.post(main, () -> cb.onError("JSON Soul Scans gagal dibaca")); }
            }
        });
    }

    private void getDocument(Request req, Result<Document> cb) {
        CloudflareHelper.enqueue(client, req, sourceLabel(), new Callback() {
            @Override public void onFailure(Call call, IOException e) { MangaRequestScope.post(main, () -> cb.onError(CloudflareHelper.errorMessage(e))); }
            @Override public void onResponse(Call call, Response response) throws IOException {
                try (Response closed = response) {
                    if (!closed.isSuccessful()) { MangaRequestScope.post(main, () -> cb.onError("HTTP " + closed.code())); return; }
                    String body = closed.body() == null ? "" : closed.body().string();
                    Document doc = Jsoup.parse(body, closed.request().url().toString());
                    MangaRequestScope.post(main, () -> cb.onSuccess(doc, false));
                } catch(Exception e) {  MangaRequestScope.post(main, () -> cb.onError("Data Soul Scans gagal dibaca")); }
            }
        });
    }

    private Headers apiHeaders(String referer) {

        String ref = referer == null || referer.trim().isEmpty() ? base() + "/" : MangaSourceImageStrategy.encodeHeaderUrl(referer);
        return new Headers.Builder()
                .set("Referer", ref)
                .set("User-Agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/152.0.0.0 Mobile Safari/537.36")
                .set("Accept", "application/json,text/plain,*/*")
                .set("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
                .set("Cache-Control", "no-cache")
                .set("Pragma", "no-cache")
                .set("X-Requested-With", "XMLHttpRequest")
                .build();
    }

    private Headers headers() {
        String ref = base() + "/";
        return new Headers.Builder()
                .set("Referer", ref)
                .set("Origin", base())
                .set("User-Agent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/152.0.0.0 Mobile Safari/537.36")
                .set("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,image/apng,*/*;q=0.8")
                .set("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
                .set("Cache-Control", "max-age=0")
                .build();
    }

    private String apiSeriesUrl(String slug) { return API_BASE + "/series/comic/" + urlSegment(slug); }

    private String apiChapterUrl(String seriesSlug, String chapterSlug) { return API_BASE + "/series/comic/" + urlSegment(seriesSlug) + "/chapter/" + urlSegment(chapterSlug); }

    private String chapterWebUrl(String seriesSlug, String chapterSlug) { return base() + "/comic/" + urlSegment(seriesSlug) + "/chapter/" + urlSegment(chapterSlug); }

    private String absolutizeApiAsset(String raw) {
        String url = raw == null ? "" : raw.trim().replace("\\/", "/").replace("&amp;", "&");
        if (url.startsWith("//")) url = "https:" + url;
        url = sanitizeInternalOrigin(url);
        if (url.startsWith("/api/")) return API_ORIGIN + url;
        if (url.startsWith("/uploads/")) return API_ORIGIN + "/api" + url;
        if (url.startsWith("/")) return base() + url;
        return MangaSourceImageStrategy.resolveImageUrl(url, SOURCE_ID);
    }

    private String sanitizeInternalOrigin(String url) {
        if (url == null) return "";
        HttpUrl parsed = HttpUrl.parse(url);
        if (parsed == null) return url;
        String host = parsed.host();
        if ("127.0.0.1".equals(host) || "localhost".equals(host) || "img.soulscans.asia".equals(host)) {
            return parsed.newBuilder().scheme("https").host("imgk.soulscans.fit").port(443).build().toString();
        }
        return url;
    }

    private String apiDetailInfo(JSONObject root, String genre) {
        ArrayList<String> values = new ArrayList<>();
        addInfo(values, "Judul Alternatif", apiString(root, "alternative_titles"));
        addInfo(values, "Genre", genre);
        addInfo(values, "Author", apiString(root, "author_name"));
        addInfo(values, "Artist", apiString(root, "artist_name"));
        addInfo(values, "Publisher", apiString(root, "publisher_name"));
        addInfo(values, "Rilis", firstNonEmpty(apiString(root, "release_year"), MangaDateFormatter.format(apiString(root, "first_release_date"))));
        addInfo(values, "Rating", formatRating(apiString(root, "rating_average")));
        addInfo(values, "Views", formatCount(apiString(root, "view_count")));
        addInfo(values, "Followers", formatCount(apiString(root, "followers_count")));
        addInfo(values, "Uploader", primaryUploader(root.optJSONArray("uploaders")));
        addInfo(values, "Diperbarui", MangaDateFormatter.format(apiString(root, "updated_at")));
        return TextUtils.join("\n", values);
    }

    private JSONObject seriesObject(JSONObject root) {
        if (root == null) return new JSONObject();
        JSONObject data = root.optJSONObject("data");
        if (data != null) root = data;
        JSONObject series = root.optJSONObject("series");
        return series == null ? root : series;
    }

    private String apiString(JSONObject object, String key) {
        if (object == null || key == null || !object.has(key) || object.isNull(key)) return "";
        Object value = object.opt(key);
        if (value == null || value == JSONObject.NULL) return "";
        String text = String.valueOf(value).replace("\\/", "/").replace("&amp;", "&").replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
        if (text.equalsIgnoreCase("null") || text.equalsIgnoreCase("undefined")) return "";
        return text;
    }

    private String cleanSynopsis(String raw) {
        String value = raw == null ? "" : Jsoup.parseBodyFragment(raw).wholeText().replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
        if (value.isEmpty() || value.equalsIgnoreCase("null") || value.equalsIgnoreCase("undefined")) return "Belum ada sinopsis.";
        return value;
    }

    private String normalizeStatusLabel(String raw) {
        String value = raw == null ? "" : raw.trim().replace("_", " ");
        value = value.replaceAll("\\s+", " ").trim();
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.equals("ongoing") || lower.equals("on going")) return "Ongoing";
        if (lower.equals("completed") || lower.equals("complete")) return "Completed";
        if (lower.equals("hiatus")) return "Hiatus";
        if (lower.equals("dropped")) return "Dropped";
        return titleCase(value);
    }

    private String normalizeTypeLabel(String raw) {
        String value = raw == null ? "" : raw.trim().replace("_", " ");
        value = value.replaceAll("\\s+", " ").trim();
        String upper = value.toUpperCase(Locale.ROOT);
        return "MANGA".equals(upper) || "MANHWA".equals(upper) || "MANHUA".equals(upper) ? upper : "";
    }

    private String titleCase(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (String part : value.split(" ")) {
            if (part.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(part.substring(0, 1).toUpperCase(Locale.ROOT)).append(part.length() > 1 ? part.substring(1) : "");
        }
        return out.toString();
    }

    private ArrayList<GenreItem> parseGenresFromApi(JSONArray array) {
        ArrayList<GenreItem> out = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                String slug = firstNonEmpty(apiString(item, "slug"), apiString(item, "value"), apiString(item, "id"));
                String title = firstNonEmpty(apiString(item, "name"), apiString(item, "title"), titleFromSlug(slug));
                if (slug.isEmpty() || title.isEmpty() || isNoiseGenre(title) || !seen.add(slug.toLowerCase(Locale.ROOT))) continue;
                out.add(new GenreItem(title, slug));
            }
        }
        if (out.isEmpty()) return out;
        addGenreItem(out, seen, "Manga", "type:manga");
        addGenreItem(out, seen, "Manhwa", "type:manhwa");
        addGenreItem(out, seen, "Manhua", "type:manhua");
        addGenreItem(out, seen, "Ongoing", "status:ongoing");
        addGenreItem(out, seen, "Completed", "status:completed");
        return out;
    }

    private void addGenreItem(ArrayList<GenreItem> out, LinkedHashSet<String> seen, String title, String value) {
        if (out == null || seen == null || title == null || value == null || value.trim().isEmpty()) return;
        if (seen.add(value.toLowerCase(Locale.ROOT))) out.add(new GenreItem(title, value));
    }

    private String jsonGenres(JSONArray array) {
        if (array == null) return "";
        ArrayList<String> values = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < array.length(); i++) {
            String value = "";
            Object item = array.opt(i);
            if (item instanceof JSONObject) {
                JSONObject object = (JSONObject) item;
                value = firstNonEmpty(apiString(object, "name"), apiString(object, "title"), apiString(object, "slug"));
            } else if (item instanceof String) value = (String) item;
            value = value == null ? "" : value.trim();
            if (!value.isEmpty() && seen.add(value.toLowerCase(Locale.ROOT))) values.add(value);
        }
        return TextUtils.join(", ", values);
    }

    private String formatRating(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) return "";
        try { return String.format(Locale.ROOT, "%.1f", Double.parseDouble(value)); } catch(Exception ignored) { }
        return value;
    }

    private String formatCount(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) return "";
        try {
            long number = Long.parseLong(value.replaceAll("[^0-9]", ""));
            return String.format(Locale.ROOT, "%,d", number).replace(',', '.');
        } catch(Exception ignored) {
            return value;
        }
    }

    private String primaryUploader(JSONArray array) {
        if (array == null) return "";
        String fallback = "";
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) continue;
            String username = apiString(item, "username");
            if (username.isEmpty()) continue;
            if (fallback.isEmpty()) fallback = username;
            if (optBoolean(item, "is_primary")) return username;
        }
        return fallback;
    }

    private boolean isLocked(JSONObject item) {
        return optBoolean(item, "is_locked");
    }

    private boolean optBoolean(JSONObject object, String key) {
        Object value = object == null ? null : object.opt(key);
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof Number) return ((Number) value).intValue() != 0;
        return value != null && ("true".equalsIgnoreCase(String.valueOf(value)) || "1".equals(String.valueOf(value)));
    }

    private String relativeChapterTime(String raw) {
        if (raw == null) return "";
        String value = raw.trim();
        if (value.isEmpty()) return "";
        try {
            long millis = parseIsoMillis(value);
            if (millis <= 0) return MangaDateFormatter.format(raw);
            long diff = System.currentTimeMillis() - millis;
            if (diff < 0) diff = 0;
            long seconds = diff / 1000;
            if (seconds < 60) return "Baru saja";
            long minutes = seconds / 60;
            if (minutes < 60) return minutes + " Menit yang lalu";
            long hours = minutes / 60;
            if (hours < 24) return hours + " Jam yang lalu";
            long days = hours / 24;
            if (days < 7) return days + " Hari yang lalu";
            if (days < 30) return (days / 7) + " Minggu yang lalu";
            if (days < 365) return (days / 30) + " Bulan yang lalu";
            return (days / 365) + " Tahun yang lalu";
        } catch (Exception ignored) { }
        return MangaDateFormatter.format(raw);
    }

    private long parseIsoMillis(String value) {
        Matcher m = Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})[T\\s](\\d{1,2}):(\\d{1,2})(?::(\\d{1,2}))?").matcher(value);
        if (!m.find()) return -1;
        try {
            java.util.Calendar cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"), Locale.ROOT);
            cal.set(java.util.Calendar.YEAR, Integer.parseInt(m.group(1)));
            cal.set(java.util.Calendar.MONTH, Integer.parseInt(m.group(2)) - 1);
            cal.set(java.util.Calendar.DAY_OF_MONTH, Integer.parseInt(m.group(3)));
            cal.set(java.util.Calendar.HOUR_OF_DAY, Integer.parseInt(m.group(4)));
            cal.set(java.util.Calendar.MINUTE, Integer.parseInt(m.group(5)));
            cal.set(java.util.Calendar.SECOND, m.group(6) == null ? 0 : Integer.parseInt(m.group(6)));
            cal.set(java.util.Calendar.MILLISECOND, 0);
            return cal.getTimeInMillis();
        } catch (Exception ignored) { return -1; }
    }

    private float parseApiNumber(String raw) {
        String value = raw == null ? "" : raw.trim().replace(",", ".");
        if (!value.isEmpty()) {
            try { return Float.parseFloat(value); } catch(Exception ignored) { }
        }
        return parseChapterIndex(raw);
    }

    private void sortChapters(ArrayList<MangaChapter> chapters) {
        if (chapters == null) return;
        java.util.Collections.sort(chapters, (a, b) -> Float.compare(b == null ? -1f : b.index, a == null ? -1f : a.index));
    }

    private boolean needsEnrichment(MangaPost post, boolean loadChapter, boolean loadType) {
        if (post == null || post.slug == null || post.slug.trim().isEmpty()) return false;
        boolean missingChapter = loadChapter && (post.latestChapter == null || post.latestChapter.trim().isEmpty() || post.latestChapter.equalsIgnoreCase("Belum ada chapter."));
        boolean missingType = loadType && (post.typeLabel == null || post.typeLabel.trim().isEmpty());
        return missingChapter || missingType;
    }

    private MangaChapter findCachedChapter(String clean, float index) {
        ArrayList<MangaChapter> chapters = CHAPTER_CACHE.get(clean);
        return findChapter(chapters, index);
    }

    private MangaChapter findChapter(ArrayList<MangaChapter> chapters, float index) {
        if (chapters == null) return null;
        MangaChapter nearest = null;
        for (MangaChapter chapter : chapters) {
            if (chapter == null) continue;
            if (Math.abs(chapter.index - index) < 0.001f) return chapter;
            if (nearest == null && MangaChapter.formatIndex(chapter.index).equals(MangaChapter.formatIndex(index))) nearest = chapter;
        }
        return nearest;
    }

    private FilterParts parseFilters(String raw) {
        FilterParts out = new FilterParts();
        if (raw == null) return out;
        for (String part : raw.split("[|,]")) {
            String value = part == null ? "" : part.trim();
            if (value.isEmpty()) continue;
            String lower = value.toLowerCase(Locale.ROOT);
            if (lower.startsWith("type:")) { out.type = normalizeType(value.substring(5)); continue; }
            if (lower.startsWith("status:")) { out.status = normalizeStatus(value.substring(7)); continue; }
            if (lower.startsWith("color:")) { out.color = value.substring(6).trim().toUpperCase(Locale.ROOT); continue; }
            if (lower.startsWith("reading:")) { out.reading = value.substring(8).trim().toUpperCase(Locale.ROOT); continue; }
            if (lower.startsWith("author:")) { out.author = value.substring(7).trim(); continue; }
            if (lower.startsWith("artist:")) { out.artist = value.substring(7).trim(); continue; }
            if (lower.startsWith("publisher:")) { out.publisher = value.substring(10).trim(); continue; }
            if (lower.startsWith("genre:")) value = value.substring(6).trim();
            if (!value.isEmpty()) out.genre = normalizeGenreFilter(value);
        }
        return out;
    }

    private String normalizeGenreFilter(String value) {
        ArrayList<GenreItem> genres = GENRE_CACHE.get("genres");
        if (genres != null) {
            for (GenreItem item : genres) {
                if (value.equalsIgnoreCase(item.title) || value.equalsIgnoreCase(item.value)) return item.value;
            }
        }
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", "-");
    }

    private boolean isTypeSort(String sort) { return "manga".equals(sort) || "manhwa".equals(sort) || "manhua".equals(sort); }

    private String sortParam(String sort) {
        String s = sort == null ? "" : sort.trim().toLowerCase(Locale.ROOT);
        if ("popular".equals(s) || "popularity".equals(s) || "views".equals(s)) return "views";
        if ("added".equals(s) || "new".equals(s) || "latest_added".equals(s) || "date".equals(s)) return "new";
        if ("rate".equals(s) || "rating".equals(s)) return "rate";
        if ("bookmark".equals(s)) return "bookmark";
        if ("az".equals(s) || "a-z".equals(s) || "title".equals(s)) return "az";
        if ("za".equals(s) || "z-a".equals(s) || "titlereverse".equals(s)) return "za";
        return "latest";
    }

    private String orderParam(String sort) {
        String s = sort == null ? "" : sort.trim().toLowerCase(Locale.ROOT);
        if ("az".equals(s) || "a-z".equals(s) || "title".equals(s)) return "asc";
        return "desc";
    }

    private String normalizeType(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if ("manga".equals(value)) return "manga";
        if ("manhwa".equals(value)) return "manhwa";
        if ("manhua".equals(value)) return "manhua";
        return value;
    }

    private String normalizeStatus(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if ("completed".equals(value) || "complete".equals(value)) return "completed";
        if ("ongoing".equals(value) || "on-going".equals(value)) return "ongoing";
        return value;
    }

    private String detectStatus(String text) {
        String value = text == null ? "" : text.toLowerCase(Locale.ROOT);
        boolean done = java.util.regex.Pattern.compile("\\b(completed|complete|tamat)\\b").matcher(value).find();
        boolean going = java.util.regex.Pattern.compile("\\b(ongoing|on going|berjalan)\\b").matcher(value).find();
        if (done == going) return "";
        return done ? "Completed" : "Ongoing";
    }

    private String infoValue(Document document, String label) {
        String wanted = label == null ? "" : label.trim().replace(":", "").toLowerCase(Locale.ROOT);
        if (wanted.isEmpty() || document == null) return "";
        for (Element row : document.select("tr, .info, .meta, .property, .properties > *, .detail-info > *, .comic-info > *")) {
            String full = row.text().trim();
            if (full.isEmpty()) continue;
            String lower = full.toLowerCase(Locale.ROOT);
            if (!lower.startsWith(wanted)) continue;
            return full.replaceFirst("(?i)^" + Pattern.quote(label), "").replace(":", "").trim();
        }
        return "";
    }

    private String detailInfo(Document document) {
        ArrayList<String> values = new ArrayList<>();
        addInfo(values, "Artist", infoValue(document, "Artist"));
        addInfo(values, "Released", infoValue(document, "Released"));
        addInfo(values, "Updated", infoValue(document, "Updated"));
        return TextUtils.join("\n", values);
    }

    private void addInfo(ArrayList<String> out, String label, String value) {
        if (out == null || value == null || value.trim().isEmpty()) return;
        out.add(label + ": " + value.trim());
    }

    private boolean isDetailUrl(String href) {
        String lower = href == null ? "" : href.toLowerCase(Locale.ROOT);
        if (!lower.contains("/comic/")) return false;
        if (lower.contains("/chapter/")) return false;
        if (lower.contains("/login") || lower.contains("/profile") || lower.contains("/bookmark") || lower.contains("/history")) return false;
        return !cleanSeriesSlug(href).isEmpty();
    }

    private Element nearestCard(Element element) {
        Element cur = element;
        for (int i = 0; i < 5 && cur != null; i++) {
            String tag = cur.tagName().toLowerCase(Locale.ROOT);
            if ("li".equals(tag) || "article".equals(tag)) return cur;
            String cls = cur.className().toLowerCase(Locale.ROOT);
            if (cls.contains("card") || cls.contains("item") || cls.contains("comic") || cls.contains("series") || cls.contains("chapter")) return cur;
            cur = cur.parent();
        }
        return element == null ? null : element.parent();
    }

    private String cleanListTitle(String text) {
        if (text == null) return "";
        String value = text.replaceAll("(?i)chapter\\s*[0-9]+(?:[.,-][0-9]+)?", "").replace("Belum ada chapter.", "").trim();
        return value.replaceAll("\\s+", " ").trim();
    }

    private String cleanChapterText(String raw) {
        if (raw == null) return "";
        String value = raw.trim().replaceAll("\\s+", " ");
        Matcher matcher = Pattern.compile("(?i)chapter\\s*[#:-]?\\s*[0-9]+(?:[.,-][0-9]+)?").matcher(value);
        if (matcher.find()) return matcher.group().replace("-", ".").replaceAll("\\s+", " ").trim();
        Matcher path = Pattern.compile("(?i)(?:^|/)chapter[-_]?([0-9]+(?:[-_.][0-9]+)?)").matcher(value);
        if (path.find()) return "Chapter " + path.group(1).replace("-", ".");
        return value;
    }

    private String extractDate(String raw) {
        if (raw == null) return "";
        Matcher m = Pattern.compile("(?:\\d{1,2}\\s+[A-Za-z]{3,9}\\s+\\d{4}|[A-Za-z]{3,9}\\s+\\d{1,2},\\s*\\d{4}|\\d{4}-\\d{2}-\\d{2}|\\d{1,2}/\\d{1,2}/\\d{2,4})").matcher(raw);
        return m.find() ? m.group().trim() : "";
    }

    private float parseChapterIndex(String raw) {
        if (raw == null) return -1f;
        Matcher matcher = Pattern.compile("(?i)(?:chapter|chap|ch)?\\s*([0-9]+(?:[.,-][0-9]+)?)").matcher(raw);
        float last = -1f;
        while (matcher.find()) {
            try { last = Float.parseFloat(matcher.group(1).replace(",", ".").replace("-", ".")); } catch(Exception ignored) { }
        }
        return last;
    }

    private String cleanSeriesSlug(String raw) {
        if (raw == null) return "";
        String value = raw.trim();
        if (value.startsWith("http")) {
            try {
                HttpUrl url = HttpUrl.parse(value);
                if (url != null) {
                    for (int i = 0; i < url.pathSize(); i++) {
                        if ("comic".equals(url.pathSegments().get(i)) && i + 1 < url.pathSize()) return url.pathSegments().get(i + 1).trim();
                    }
                }
            } catch(Exception ignored) { }
        }
        value = value.replace(base(), "").trim();
        value = value.replaceAll("^/+", "").replaceAll("/+$", "");
        if (value.startsWith("comic/")) value = value.substring(6);
        int chapter = value.indexOf("/chapter/");
        if (chapter >= 0) value = value.substring(0, chapter);
        int slash = value.indexOf('/');
        if (slash >= 0) value = value.substring(0, slash);
        return value.trim();
    }

    private String cleanChapterUrl(String raw) {
        if (raw == null) return "";
        String value = raw.trim();
        if (value.toLowerCase(Locale.ROOT).contains("/chapter/")) {
            String series = cleanSeriesSlug(value);
            String chapter = cleanChapterSlug(value);
            if (!series.isEmpty() && !chapter.isEmpty()) return chapterWebUrl(series, chapter);
        }
        return "";
    }

    private String cleanChapterSlug(String raw) {
        if (raw == null) return "";
        String value = raw.trim().replaceAll("/+$", "");
        if (value.startsWith("http")) {
            try {
                HttpUrl url = HttpUrl.parse(value);
                if (url != null) {
                    for (int i = 0; i < url.pathSize(); i++) {
                        if ("chapter".equals(url.pathSegments().get(i)) && i + 1 < url.pathSize()) return url.pathSegments().get(i + 1).trim();
                    }
                }
            } catch(Exception ignored) { }
        }
        int pos = value.toLowerCase(Locale.ROOT).indexOf("/chapter/");
        if (pos >= 0) value = value.substring(pos + 9);
        value = value.replaceAll("^/+", "").replaceAll("/+$", "");
        int slash = value.indexOf('/');
        if (slash >= 0) value = value.substring(0, slash);
        return value.trim();
    }

    private String seriesUrl(String slug) { return base() + "/comic/" + urlSegment(slug); }

    private String imageUrl(Element img) {
        if (img == null) return "";
        String url = firstNonEmpty(img.absUrl("data-src"), img.absUrl("data-lazy-src"), img.absUrl("data-original"), img.absUrl("data-pagespeed-lazy-src"), img.absUrl("src"), img.attr("data-src"), img.attr("data-lazy-src"), img.attr("data-original"), img.attr("data-pagespeed-lazy-src"), img.attr("src"), imageFromSrcset(img.attr("data-srcset")), imageFromSrcset(img.attr("srcset")));
        return absolutize(url);
    }

    private String absolutize(String raw) {
        String url = raw == null ? "" : raw.trim().replace("\\/", "/").replace("&amp;", "&");
        url = sanitizeInternalOrigin(url);

        if (url.startsWith("//")) url = "https:" + url;
        if (url.startsWith("/api/")) url = API_ORIGIN + url;
        else if (url.startsWith("/uploads/")) url = API_ORIGIN + "/api" + url;
        else if (url.startsWith("/")) url = base() + url;
        if (url.startsWith("data:")) return "";
        return url.trim();
    }

    private String imageFromSrcset(String raw) {
        if (raw == null) return "";
        String best = "";
        int bestWidth = -1;
        for (String part : raw.split(",")) {
            String item = part == null ? "" : part.trim();
            if (item.isEmpty()) continue;
            String[] pieces = item.split("\\s+");
            String url = pieces.length > 0 ? pieces[0].trim() : "";
            if (url.isEmpty()) continue;
            int width = 0;
            if (pieces.length > 1) {
                try { width = Integer.parseInt(pieces[1].replaceAll("[^0-9]", "")); } catch(Exception ignored) { }
            }
            if (best.isEmpty() || width > bestWidth) {
                best = url;
                bestWidth = width;
            }
        }
        return best;
    }

    private String meta(Document document, String selector) {
        Element element = document == null ? null : document.selectFirst(selector);
        return element == null ? "" : element.attr("content").trim();
    }

    private String text(Document document, String selector) {
        Element element = document == null ? null : document.selectFirst(selector);
        return element == null ? "" : element.text().trim();
    }

    private String text(Element root, String selector) {
        Element element = root == null ? null : root.selectFirst(selector);
        return element == null ? "" : element.text().trim();
    }

    private String text(Element element) { return element == null ? "" : element.text().trim(); }

    private String attr(Element element, String name) {
        if (element == null || name == null) return "";
        return element.attr(name).trim();
    }

    private String joinTexts(Elements elements) {
        ArrayList<String> values = new ArrayList<>();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (Element element : elements) {
            String text = element.text().trim();
            if (!text.isEmpty() && seen.add(text)) values.add(text);
        }
        return TextUtils.join(", ", values);
    }

    private String firstNonEmpty(String... values) {
        for (String value : values) if (value != null && !value.trim().isEmpty()) return value.trim();
        return "";
    }

    private String urlSegment(String value) {
        if (value == null) return "";
        return HttpUrl.parse("https://s2.soulscans.fit/").newBuilder().addPathSegment(value.trim()).build().encodedPath().substring(1);
    }

    private String titleFromSlug(String slug) {
        if (slug == null) return "";
        StringBuilder builder = new StringBuilder();
        for (String part : slug.split("-")) {
            if (part.isEmpty()) continue;
            if (builder.length() > 0) builder.append(' ');
            builder.append(part.substring(0, 1).toUpperCase(Locale.ROOT)).append(part.length() > 1 ? part.substring(1) : "");
        }
        return builder.toString();
    }

    private String genreValue(String href) {
        String value = href == null ? "" : href.trim();
        try {
            HttpUrl url = HttpUrl.parse(value);
            if (url != null) {
                String q = url.queryParameter("genre");
                if (q != null && !q.trim().isEmpty()) return q.trim();
                for (int i = 0; i < url.pathSize(); i++) {
                    String segment = url.pathSegments().get(i);
                    if (("genre".equals(segment) || "genres".equals(segment)) && i + 1 < url.pathSize()) return url.pathSegments().get(i + 1).trim();
                }
            }
        } catch(Exception ignored) { }
        return value.replace(base(), "").replaceAll("^/+", "").replaceAll("/+$", "");
    }

    private boolean isNoiseGenre(String title) {
        if (title == null) return true;
        String value = title.trim().toLowerCase(Locale.ROOT);
        return value.isEmpty() || value.equals("genres") || value.equals("genre") || value.equals("comic") || value.equals("soul scans") || value.equals("soulscans") || value.equals("soul scans id");
    }

    private ArrayList<GenreItem> fallbackGenres() {
        ArrayList<GenreItem> out = new ArrayList<>();
        for (String[] value : fallbackGenrePairs()) out.add(new GenreItem(value[0], value[1]));
        out.add(new GenreItem("Manga", "type:manga"));
        out.add(new GenreItem("Manhwa", "type:manhwa"));
        out.add(new GenreItem("Manhua", "type:manhua"));
        out.add(new GenreItem("Ongoing", "status:ongoing"));
        out.add(new GenreItem("Completed", "status:completed"));
        return out;
    }

    private String[][] fallbackGenrePairs() {
        return new String[][]{{"4 Koma", "4-koma"}, {"Action", "action"}, {"Adaptation", "adaptation"}, {"Adult", "adult"}, {"Adventure", "adventure"}, {"Comedy", "comedy"}, {"Cooking", "cooking"}, {"Crime", "crime"}, {"Crossdressing", "crossdressing"}, {"Cultivation", "cultivation"}, {"Demons", "demons"}, {"Drama", "drama"}, {"Ecchi", "ecchi"}, {"Fantasy", "fantasy"}, {"Game", "game"}, {"Gender Bender", "gender-bender"}, {"Girls Love", "girls-love"}, {"Gore", "gore"}, {"Harem", "harem"}, {"Historical", "historical"}, {"Horror", "horror"}, {"Isekai", "isekai"}, {"Josei", "josei"}, {"Magic", "magic"}, {"Martial Arts", "martial-arts"}, {"Mature", "mature"}, {"Mecha", "mecha"}, {"Medical", "medical"}, {"Military", "military"}, {"Monsters", "monsters"}, {"Murim", "murim"}, {"Music", "music"}, {"Mystery", "mystery"}, {"Necromancer", "necromancer"}, {"One Shot", "one-shot"}, {"Philosophical", "philosophical"}, {"Psychological", "psychological"}, {"Regression", "regression"}, {"Reincarnation", "reincarnation"}, {"Reverse Harem", "reverse-harem"}, {"Romance", "romance"}, {"School", "school"}, {"School Life", "school-life"}, {"Sci-Fi", "sci-fi"}, {"Seinen", "seinen"}, {"Shoujo", "shoujo"}, {"Shounen", "shounen"}, {"Slice of Life", "slice-of-life"}, {"Sports", "sports"}, {"Superhero", "superhero"}, {"Supernatural", "supernatural"}, {"Survival", "survival"}, {"Thriller", "thriller"}, {"Tragedy", "tragedy"}, {"Webtoon", "webtoon"}, {"Wuxia", "wuxia"}, {"Xianxia", "xianxia"}};
    }

    private static final class ListPage {
        final ArrayList<MangaPost> items;
        final boolean hasNext;

        ListPage(ArrayList<MangaPost> items, boolean hasNext) {
            this.items = new ArrayList<>(items);
            this.hasNext = hasNext;
        }
    }

    private static final class FilterParts {
        String genre = "";
        String type = "";
        String status = "";
        String color = "";
        String reading = "";
        String author = "";
        String artist = "";
        String publisher = "";
    }
}
