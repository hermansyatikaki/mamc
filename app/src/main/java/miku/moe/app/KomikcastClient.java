package miku.moe.app;

import android.os.Handler;
import android.os.Looper;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URLEncoder;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.TimeUnit;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.RequestBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class KomikcastClient {
    public interface Result<T> { void onSuccess(T data, boolean hasNext); void onError(String message); }
    public static class GenreItem {
        public final String title;
        public final String value;
        public GenreItem(String title, String value) {
            this.title = title == null ? "" : title;
            this.value = value == null ? "" : value;
        }
    }

    public void genres(Result<ArrayList<GenreItem>> cb) {
        getHtml(base() + "/browse", new Result<String>() {
            @Override public void onSuccess(String html, boolean ignored) {
                MangaCoroutines.io(() -> {
                    try {
                        ArrayList<GenreItem> out = new ArrayList<>();
                        JsonObject initial = extractInitialData(html);
                        JsonArray data = initial == null ? new JsonArray() : getArray(initial, "genres");
                        LinkedHashSet<String> seen = new LinkedHashSet<>();
                        for (JsonElement el : data) {
                            if (el == null || !el.isJsonObject()) continue;
                            JsonObject item = el.getAsJsonObject();
                            String id = getString(item, "id");
                            JsonObject genreData = getObject(item, "data");
                            String name = getString(genreData, "name");
                            if (!id.isEmpty() && !name.isEmpty() && seen.add(id)) out.add(new GenreItem(name, id));
                        }
                        if (out.isEmpty()) { MangaCoroutines.main(() -> cb.onError("Genre gagal dibaca")); return; }
                        MangaCoroutines.main(() -> cb.onSuccess(out, false));
                    } catch (Exception e) {
                        MangaCoroutines.main(() -> cb.onError("Genre gagal dibaca"));
                    }
                });
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }
    protected static String base() { return MangaSettingsManager.getSourceDomain(MangaSettingsManager.MANGA_SOURCE_KOMIKCAST); }
    public static String voratoonChapterUrl(String slug, float index) { return base() + "/series/" + slug + "/chapter/" + MangaChapter.formatIndex(index); }
    private static final long CACHE_TTL = 12L * 60L * 1000L;
    private static final OkHttpClient CLIENT = MangaHttpClient.newBuilder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).retryOnConnectionFailure(true).build();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final MangaMemoryCache<String, MangaPost> DETAIL_CACHE = new MangaMemoryCache<>(64, CACHE_TTL);
    private static final MangaMemoryCache<String, ArrayList<MangaChapter>> CHAPTER_CACHE = new MangaMemoryCache<>(64, CACHE_TTL);
    private static final MangaMemoryCache<String, ArrayList<String>> PAGE_CACHE = new MangaMemoryCache<>(24, CACHE_TTL);
    private static final MangaMemoryCache<String, ListPage> LIST_CACHE = new MangaMemoryCache<>(48, CACHE_TTL);
    private static final class ListPage {
        final ArrayList<MangaPost> posts;
        final boolean hasNext;
        ListPage(ArrayList<MangaPost> posts, boolean hasNext) {
            this.posts = new ArrayList<>(posts);
            this.hasNext = hasNext;
        }
    }
    public static void clearSessionCaches() {
        DETAIL_CACHE.clear();
        CHAPTER_CACHE.clear();
        PAGE_CACHE.clear();
        LIST_CACHE.clear();
    }

    private final OkHttpClient client = CLIENT;
    private final Handler main = MAIN;

    protected String sourceLabel() { return "VoraToon"; }

    public void list(int page, String sort, String query, Result<ArrayList<MangaPost>> cb) { list(page, sort, query, "", cb); }

    public void list(int page, String sort, String query, String genre, Result<ArrayList<MangaPost>> cb) {
        String browseUrl;
        try {
            browseUrl = voratoonBrowseUrl(page, sort, query, genre);
        } catch (Exception e) {  cb.onError(CloudflareHelper.errorMessage(e)); return; }
        listVoratoonBrowse(browseUrl, page, cb);
    }

    private void listVoratoonBrowse(String browseUrl, int page, Result<ArrayList<MangaPost>> cb) {
        boolean special = browseUrl.startsWith(base() + "/updates") || browseUrl.startsWith(base() + "/ranking");
        ListPage cached = LIST_CACHE.get(browseUrl);
        if (cached != null) {
            cb.onSuccess(new ArrayList<>(cached.posts), cached.hasNext);
            return;
        }
        getHtml(browseUrl, new Result<String>() {
            @Override public void onSuccess(String html, boolean ignored) {
                MangaCoroutines.io(() -> {
                    try {
                        ArrayList<MangaPost> out = new ArrayList<>();
                        boolean hasNext = false;
                        boolean paginationKnown = false;
                        if (special) {
                            Document document = Jsoup.parse(html, browseUrl);
                            parseSpecialCards(document, out, browseUrl.startsWith(base() + "/ranking"));
                            boolean next = hasVoratoonNextPage(document) || document.selectFirst("button[aria-label=Halaman berikutnya]:not([disabled]):not([aria-disabled=true])") != null;
                            if (out.isEmpty()) { MangaCoroutines.main(() -> cb.onError("Daftar manga kosong atau format halaman berubah")); return; }
                            LIST_CACHE.put(browseUrl, new ListPage(out, next));
                            MangaCoroutines.main(() -> cb.onSuccess(out, next));
                            return;
                        }
                        FlightPage flightPage = extractFlightPage(html);
                        JsonObject initial = flightPage.initialData;
                        if (initial != null) {
                            LinkedHashSet<String> seen = new LinkedHashSet<>();
                            JsonArray series = getArray(initial, "series");
                            for (JsonElement el : series) if (el != null && el.isJsonObject()) {
                                MangaPost post = parsePost(el.getAsJsonObject(), flightPage.rows);
                                String key = !post.slug.isEmpty() ? post.slug : post.title;
                                if (key.isEmpty() || !seen.add(key)) continue;
                                post.latestChapter = latestChapterFromSeries(el.getAsJsonObject());
                                out.add(post);
                            }
                            JsonObject meta = getObject(initial, "seriesMeta");
                            if (meta != null) {
                                int currentPage = getInt(meta, "page", page);
                                int lastPage = getInt(meta, "lastPage", -1);
                                if (lastPage >= 0 && currentPage > 0) {
                                    hasNext = currentPage < lastPage;
                                    paginationKnown = true;
                                }
                            }
                        }
                        if (out.isEmpty() || !paginationKnown) {
                            Document document = Jsoup.parse(html, browseUrl);
                            if (out.isEmpty()) {
                                parseLegacyCards(document, out);
                                hasNext = hasVoratoonNextPage(document);
                            } else if (!paginationKnown) {
                                hasNext = hasVoratoonNextPage(document);
                            }
                        }
                        if (out.isEmpty()) { MangaCoroutines.main(() -> cb.onError("Daftar manga kosong atau format halaman berubah")); return; }
                        LIST_CACHE.put(browseUrl, new ListPage(out, hasNext));
                        boolean finalHasNext = hasNext;
                        MangaCoroutines.main(() -> cb.onSuccess(out, finalHasNext));
                    } catch (Exception e) {
                        MangaCoroutines.main(() -> cb.onError("Daftar manga gagal dibaca"));
                    }
                });
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    private static String unwrapVoratoonCover(String cover) {
        if (cover == null) return "";
        String value = cover.trim();
        int marker = value.indexOf("/api/cover?src=");
        if (marker < 0) return value;
        String rest = value.substring(marker + "/api/cover?src=".length());
        int amp = rest.indexOf('&');
        if (amp >= 0) rest = rest.substring(0, amp);
        try { return java.net.URLDecoder.decode(rest, "UTF-8"); } catch (Exception e) { return value; }
    }

    private void parseLegacyCards(Document document, ArrayList<MangaPost> out) {
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (Element card : document.select("article.card")) {
            Element titleLink = card.selectFirst("a.card-title");
            if (titleLink == null) continue;
            String title = titleLink.text().trim();
            String slug = extractSlug(titleLink.attr("abs:href").trim());
            if (slug.isEmpty()) continue;
            Element coverLink = card.selectFirst("a.card-image-wrapper");
            Element image = coverLink == null ? null : coverLink.selectFirst("img:not(.comic-type-flag)");
            String cover = image == null ? "" : unwrapVoratoonCover(image.attr("abs:src").trim());
            Element chapterElement = card.selectFirst(".tag-chapters");
            Element statusElement = card.selectFirst(".tag-status");
            String chapter = chapterElement == null ? "" : chapterElement.text().trim();
            String status = normalizeVoratoonStatus(statusElement == null ? "" : statusElement.text().trim());
            String type = image == null ? "" : inferTypeFromFlag(card);
            MangaPost post = new MangaPost(slug, title, cover, "", status, "", "", type, chapter, "").withSource(MangaSettingsManager.MANGA_SOURCE_KOMIKCAST, "VoraToon");
            post.latestChapter = chapter;
            if (seen.add(slug)) out.add(post);
        }
    }

    private void parseSpecialCards(Document document, ArrayList<MangaPost> out, boolean ranking) {
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (Element card : document.select(ranking ? "a.comic-row[href]" : "article[class*=update-series-card_card]")) {
            Element link = ranking ? card : card.selectFirst("a[class*=update-series-card_title][href]");
            Element image = card.selectFirst(ranking ? "img.comic-cover" : "img[class*=update-series-card_mainCover]");
            if (link == null || image == null) continue;
            String slug = extractSlug(link.absUrl("href"));
            String title = ranking ? image.attr("alt").replaceFirst("(?i)^Cover\\s+", "").trim() : link.text().trim();
            if (slug.isEmpty() || title.isEmpty() || !seen.add(slug)) continue;
            String cover = unwrapVoratoonCover(image.absUrl("src"));
            String type = "";
            Element flag = card.selectFirst("img[class*=update-series-card_flag]");
            if (flag != null) {
                String src = flag.attr("src");
                if (src.contains("/jp.png")) type = "MANGA";
                else if (src.contains("/kr.png")) type = "MANHWA";
                else if (src.contains("/cn.png")) type = "MANHUA";
            }
            String chapter = "";
            if (!ranking) {
                Element latest = card.selectFirst("a[class*=update-series-card_chapter][href]");
                if (latest != null) {
                    Matcher matcher = Pattern.compile("(?i)Chapter\\s+[0-9]+(?:\\.[0-9]+)?").matcher(latest.text());
                    if (matcher.find()) chapter = matcher.group();
                }
            }
            MangaPost post = new MangaPost(slug, title, cover, "", "", "", "", type, chapter, "").withSource(MangaSettingsManager.MANGA_SOURCE_KOMIKCAST, "VoraToon");
            if (type.isEmpty()) post.typeLabel = "";
            out.add(post);
        }
    }

    private static String latestChapterFromSeries(JsonObject item) {
        try {
            JsonArray chapters = getArray(item, "chapters");
            if (chapters == null || chapters.size() == 0 || !chapters.get(0).isJsonObject()) return "";
            JsonObject first = chapters.get(0).getAsJsonObject();
            JsonElement index = first.get("chapterIndex");
            if (index == null || index.isJsonNull()) return "";
            String value = index.getAsString().trim();
            return value.isEmpty() ? "" : "Chapter " + value;
        } catch (Exception e) { return ""; }
    }

    private static JsonObject extractInitialData(String html) {
        return extractFlightPage(html).initialData;
    }

    private static final class FlightPage {
        final JsonObject initialData;
        final Map<String, String> rows;
        FlightPage(JsonObject initialData, Map<String, String> rows) { this.initialData = initialData; this.rows = rows; }
    }

    private static String flightText(String html) {
        if (html == null || html.isEmpty()) return "";
        StringBuilder flight = new StringBuilder();
        String marker = "self.__next_f.push([1,\"";
        int from = 0;
        while (true) {
            int start = html.indexOf(marker, from);
            if (start < 0) break;
            int quote = start + marker.length() - 1;
            int i = quote + 1;
            while (i < html.length()) {
                char c = html.charAt(i);
                if (c == '\\') { i += 2; continue; }
                if (c == '"') break;
                i++;
            }
            if (i >= html.length()) break;
            try { flight.append(JsonParser.parseString(html.substring(quote, i + 1)).getAsString()); } catch (Exception ignored) { }
            from = i + 1;
        }
        return flight.length() > 0 ? flight.toString() : html;
    }

    private static Map<String, String> parseFlightRows(String text) {
        Map<String, String> rows = new java.util.HashMap<>();
        if (text == null || text.isEmpty()) return rows;
        int len = text.length();
        int pos = 0;
        while (pos < len) {
            int lineEnd = text.indexOf('\n', pos);
            if (lineEnd < 0) lineEnd = len;
            int colon = -1;
            for (int k = pos; k < lineEnd; k++) {
                char c = text.charAt(k);
                if (c == ':') { colon = k; break; }
                if (!Character.isLetterOrDigit(c)) break;
            }
            if (colon > pos && isFlightRowId(text.substring(pos, colon))) {
                String id = text.substring(pos, colon);
                int bodyStart = colon + 1;
                if (bodyStart < len && text.charAt(bodyStart) == 'T') {
                    int comma = bodyStart + 1;
                    while (comma < len && Character.digit(text.charAt(comma), 16) >= 0) comma++;
                    if (comma > bodyStart + 1 && comma - bodyStart - 1 <= 7 && comma < len && text.charAt(comma) == ',') {
                        int byteLen = Integer.parseInt(text.substring(bodyStart + 1, comma), 16);
                        int textStart = comma + 1;
                        int end = textStart;
                        int bytes = 0;
                        while (end < len && bytes < byteLen) {
                            char c = text.charAt(end);
                            if (Character.isHighSurrogate(c) && end + 1 < len) { bytes += 4; end += 2; }
                            else { bytes += c < 0x80 ? 1 : (c < 0x800 ? 2 : 3); end++; }
                        }
                        rows.put(id, new com.google.gson.JsonPrimitive(text.substring(textStart, end)).toString());
                        pos = end;
                        continue;
                    }
                }
                rows.put(id, text.substring(bodyStart, lineEnd));
            }
            pos = lineEnd + 1;
        }
        return rows;
    }

    private static boolean isFlightRowId(String id) {
        if (id.isEmpty() || id.length() > 8) return false;
        for (int k = 0; k < id.length(); k++) {
            char c = id.charAt(k);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'z'))) return false;
        }
        return true;
    }

    private static final Pattern FLIGHT_REF = Pattern.compile("^\\$([0-9a-z]{1,8})$");

    private static void resolveFlightRefs(JsonElement element, Map<String, String> rows, int depth) {
        if (element == null || rows == null || rows.isEmpty() || depth > 3) return;
        if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            for (String key : new ArrayList<>(obj.keySet())) {
                JsonElement value = obj.get(key);
                JsonElement resolved = resolveFlightValue(value, rows);
                if (resolved != null) { obj.add(key, resolved); resolveFlightRefs(resolved, rows, depth + 1); }
                else resolveFlightRefs(value, rows, depth + 1);
            }
        } else if (element.isJsonArray()) {
            JsonArray arr = element.getAsJsonArray();
            for (int k = 0; k < arr.size(); k++) {
                JsonElement value = arr.get(k);
                JsonElement resolved = resolveFlightValue(value, rows);
                if (resolved != null) { arr.set(k, resolved); resolveFlightRefs(resolved, rows, depth + 1); }
                else resolveFlightRefs(value, rows, depth + 1);
            }
        }
    }

    private static JsonElement resolveFlightValue(JsonElement value, Map<String, String> rows) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) return null;
        Matcher m = FLIGHT_REF.matcher(value.getAsString());
        if (!m.matches()) return null;
        String payload = rows.get(m.group(1));
        if (payload == null || payload.isEmpty() || payload.charAt(0) != '"') return null;
        try { return JsonParser.parseString(payload); } catch (Exception e) { return null; }
    }

    private static FlightPage extractFlightPage(String html) {
        String text = flightText(html);
        Map<String, String> rows = parseFlightRows(text);
        int key = text.indexOf("\"initialData\":");
        if (key < 0) return new FlightPage(null, rows);
        int begin = text.indexOf('{', key);
        if (begin < 0) return new FlightPage(null, rows);
        int depth = 0;
        boolean inString = false, escaped = false;
        for (int k = begin; k < text.length(); k++) {
            char c = text.charAt(k);
            if (inString) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') inString = false;
            } else if (c == '"') inString = true;
            else if (c == '{') depth++;
            else if (c == '}' && --depth == 0) {
                try { return new FlightPage(JsonParser.parseString(text.substring(begin, k + 1)).getAsJsonObject(), rows); } catch (Exception e) { return new FlightPage(null, rows); }
            }
        }
        return new FlightPage(null, rows);
    }

    private static String voratoonBrowseUrl(int page, String sort, String query, String genreFilter) throws Exception {
        String safeSort = sort == null ? "" : sort.trim().toLowerCase(Locale.ROOT);
        if ("updates_feed".equals(safeSort) || "ranking_daily".equals(safeSort)) {
            String path = "updates_feed".equals(safeSort) ? "/updates" : "/ranking";
            return base() + path + (page > 1 ? "?page=" + page : "");
        }
        String formatParam = "";
        String statusParam = "";
        String animeParam = "";
        String minParam = "";
        StringBuilder genreParam = new StringBuilder();
        if (genreFilter != null && !genreFilter.trim().isEmpty()) {
            for (String part : genreFilter.trim().split("\\|")) {
                String token = part.trim();
                if (token.isEmpty()) continue;
                if (token.startsWith("type:")) formatParam = token.substring("type:".length()).trim().toLowerCase(Locale.ROOT);
                else if (token.startsWith("status:")) statusParam = token.substring("status:".length()).trim().toLowerCase(Locale.ROOT);
                else if (token.startsWith("anime:")) {
                    String animeValue = token.substring("anime:".length()).trim().toLowerCase(Locale.ROOT);
                    if (animeValue.equals("yes") || animeValue.equals("no")) animeParam = animeValue;
                }
                else if (token.startsWith("min:")) {
                    String minValue = token.substring("min:".length()).trim();
                    try {
                        int minParsed = Integer.parseInt(minValue);
                        if (minParsed > 0) minParam = String.valueOf(minParsed);
                    } catch (NumberFormatException ignored) {
                    }
                }
                else {
                    if (genreParam.length() > 0) genreParam.append(',');
                    genreParam.append(token);
                }
            }
        }
        if ("completed".equals(safeSort)) statusParam = "completed";
        StringBuilder params = new StringBuilder();
        if (query != null && !query.trim().isEmpty()) appendBrowseParam(params, "q", URLEncoder.encode(query.trim(), "UTF-8"));
        if (!formatParam.isEmpty()) appendBrowseParam(params, "format", URLEncoder.encode(formatParam, "UTF-8"));
        if (!statusParam.isEmpty()) appendBrowseParam(params, "status", URLEncoder.encode(statusParam, "UTF-8"));
        if (genreParam.length() > 0) appendBrowseParam(params, "genre", URLEncoder.encode(genreParam.toString(), "UTF-8"));
        if (!animeParam.isEmpty()) appendBrowseParam(params, "anime", URLEncoder.encode(animeParam, "UTF-8"));
        if (!minParam.isEmpty()) appendBrowseParam(params, "min", minParam);
        String typeParam = "";
        String sortParam = "";
        switch (safeSort) {
            case "project": typeParam = "project"; break;
            case "mirror": typeParam = "mirror"; break;
            case "popular": case "popularity": case "views": case "totalviews": sortParam = "popular"; break;
            case "bookmark": case "bookmarks": sortParam = "bookmark"; break;
            case "rating": sortParam = "rating"; break;
            case "az": case "za": case "title": sortParam = "az"; break;
            case "newseries": case "new": case "created": sortParam = "newseries"; break;
            default: break;
        }
        if (!typeParam.isEmpty()) appendBrowseParam(params, "type", typeParam);
        if (!sortParam.isEmpty()) appendBrowseParam(params, "sort", sortParam);
        if (page > 1) appendBrowseParam(params, "page", String.valueOf(page));
        return base() + "/browse" + (params.length() > 0 ? "?" + params : "");
    }

    private static void appendBrowseParam(StringBuilder params, String name, String value) {
        if (params.length() > 0) params.append('&');
        params.append(name).append('=').append(value);
    }

    private static String extractSlug(String href) {
        if (href == null || href.trim().isEmpty()) return "";
        String value = href.trim();
        int queryIndex = value.indexOf('?');
        if (queryIndex >= 0) value = value.substring(0, queryIndex);
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        int slash = value.lastIndexOf('/');
        return slash >= 0 && slash + 1 < value.length() ? value.substring(slash + 1) : "";
    }

    private static String inferTypeFromFlag(Element card) {
        Element image = card.selectFirst("img.comic-type-flag");
        if (image == null) return "";
        String alt = image.attr("alt").trim().toLowerCase(Locale.ROOT);
        if (alt.contains("mangatoon")) return "MANGATOON";
        if (alt.contains("manhwa")) return "MANHWA";
        if (alt.contains("manhua")) return "MANHUA";
        if (alt.contains("manga")) return "MANGA";
        return "";
    }

    private static boolean hasVoratoonNextPage(Document document) {
        Element next = document.selectFirst("nav[aria-label=Pagination] a[aria-label=Halaman berikutnya]");
        return next != null && !next.attr("href").trim().isEmpty();
    }

    public void enrichLatest(ArrayList<MangaPost> list, Runnable done) {
        if (list == null || list.isEmpty()) { if (done != null) MangaCoroutines.main(done); return; }
        if (!MangaSettingsManager.shouldLoadLatestChapterLabel()) { if (done != null) MangaCoroutines.main(done); return; }
        final java.util.concurrent.atomic.AtomicInteger remaining = new java.util.concurrent.atomic.AtomicInteger(0);
        for (MangaPost p : list) {
            if (p != null && (p.latestChapter == null || p.latestChapter.trim().isEmpty()) && p.slug != null && !p.slug.isEmpty()) {
                remaining.incrementAndGet();
            }
        }
        if (remaining.get() == 0) { if (done != null) MangaCoroutines.main(done); return; }
        for (MangaPost p : list) {
            if (p == null || (p.latestChapter != null && !p.latestChapter.trim().isEmpty()) || p.slug == null || p.slug.isEmpty()) continue;
            chapters(p.slug, new Result<ArrayList<MangaChapter>>() {
                @Override public void onSuccess(ArrayList<MangaChapter> chapters, boolean hasNext) {
                    if (chapters != null && !chapters.isEmpty()) {
                        MangaChapter newest = chapters.get(0);
                        for (MangaChapter ch : chapters) if (ch.index > newest.index) newest = ch;
                        p.latestChapter = "Chapter " + MangaChapter.formatIndex(newest.index);
                        p.latestChapterDate = newest.date == null ? "" : newest.date;
                    }
                    if (remaining.decrementAndGet() <= 0 && done != null) done.run();
                }
                @Override public void onError(String message) {
                    if (remaining.decrementAndGet() <= 0 && done != null) done.run();
                }
            });
        }
    }

    public void detail(String slug, Result<MangaPost> cb) {
        MangaPost cached = DETAIL_CACHE.get(slug);
        if (cached != null) { cb.onSuccess(cached, false); return; }
        getHtml(base() + "/series/" + slug, new Result<String>() {
            @Override public void onSuccess(String html, boolean ignored) {
                MangaCoroutines.io(() -> {
                    try {
                        MangaPost parsed = parseDetailFlight(html, slug);
                        if (parsed == null || parsed.coverImage.isEmpty() || parsed.synopsis.isEmpty() || parsed.author.isEmpty() || parsed.status.isEmpty() || parsed.genre.isEmpty() || parsed.totalChapters <= 0) {
                            MangaPost fallback = null;
                            try {
                                fallback = parseDetailFallback(html, slug);
                            } catch (Exception e) {
                                
                            }
                            if (parsed == null) parsed = fallback;
                            else if (fallback != null) {
                                parsed.coverImage = firstNonEmpty(parsed.coverImage, fallback.coverImage);
                                parsed.synopsis = firstNonEmpty(parsed.synopsis, fallback.synopsis);
                                parsed.author = firstNonEmpty(parsed.author, fallback.author);
                                parsed.status = firstNonEmpty(parsed.status, fallback.status);
                                parsed.genre = firstNonEmpty(parsed.genre, fallback.genre);
                                if (parsed.totalChapters <= 0) parsed.totalChapters = fallback.totalChapters;
                            }
                        }
                        if (parsed == null) { MangaCoroutines.main(() -> cb.onError("Detail kosong")); return; }
                        MangaPost result = parsed;
                        DETAIL_CACHE.put(slug, result);
                        MangaCoroutines.main(() -> cb.onSuccess(result, false));
                    } catch (Exception e) {  MangaCoroutines.main(() -> cb.onError("Detail manga gagal dibaca")); }
                });
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    private MangaPost parseDetailFlight(String html, String slug) {
        try {
            FlightPage flightPage = extractFlightPage(html);
            JsonArray series = getArray(flightPage.initialData, "series");
            for (JsonElement el : series) {
                if (el == null || !el.isJsonObject()) continue;
                MangaPost post = parsePost(el.getAsJsonObject(), flightPage.rows);
                if (slug.equals(post.slug) && !post.title.trim().isEmpty() && !post.title.matches("^\\$[0-9a-z]{1,8}$")) return post;
            }
        } catch (Exception e) {
            
        }
        return null;
    }

    private static JsonObject findComicSeries(JsonElement value, String slug, int depth) {
        if (value == null || value.isJsonNull() || depth > 12) return null;
        if (value.isJsonArray()) {
            for (JsonElement child : value.getAsJsonArray()) {
                JsonObject found = findComicSeries(child, slug, depth + 1);
                if (found != null) return found;
            }
        } else if (value.isJsonObject()) {
            JsonObject object = value.getAsJsonObject();
            String url = firstNonEmpty(getString(object, "url"), getString(object, "@id"));
            if ("ComicSeries".equalsIgnoreCase(getString(object, "@type")) && (url.isEmpty() || slug.equals(extractSlug(url)))) return object;
            return findComicSeries(object.get("@graph"), slug, depth + 1);
        }
        return null;
    }

    private static String detailText(Element root, String selector) {
        Element node = root.selectFirst(selector);
        return node == null ? "" : node.text().trim();
    }

    private MangaPost parseDetailFallback(String html, String slug) {
        String seriesUrl = base() + "/series/" + slug;
        Document document = Jsoup.parse(html, seriesUrl);
        JsonObject schema = null;
        for (Element script : document.select("script[type='application/ld+json']")) {
            try {
                schema = findComicSeries(JsonParser.parseString(script.data()), slug, 0);
                if (schema != null) break;
            } catch (Exception ignored) {
            }
        }
        String title = firstNonEmpty(detailText(document, "h1.series-title"), getString(schema, "name"), detailText(document, "h1"));
        if (title.isEmpty() || (schema == null && document.selectFirst("h1.series-title, .cover-wrapper, .mobile-top-cover, ul.chapter-list") == null)) return null;
        Element coverNode = document.selectFirst(".cover-wrapper img, .mobile-top-cover img");
        String cover = firstNonEmpty(coverNode == null ? "" : coverNode.absUrl("src"), getString(schema, "image"));
        String author = firstNonEmpty(getString(getObject(schema, "author"), "name"), getString(schema, "author"));
        String status = "";
        String format = "";
        String info = "";
        for (Element item : document.select(".info-item")) {
            String label = detailText(item, ".info-label").toLowerCase(Locale.ROOT);
            String value = detailText(item, ".info-val");
            if (label.equals("status")) status = value;
            else if (label.equals("format") || label.equals("type") || label.equals("tipe")) format = value;
            else if (label.equals("author") || label.equals("penulis")) author = firstNonEmpty(author, value);
            else if ((label.equals("release date") || label.equals("rilis")) && !value.isEmpty()) info = "Rilis: " + value;
        }
        status = normalizeVoratoonStatus(firstNonEmpty(status, detailText(document, "span[class*=series-status_status]")));
        LinkedHashSet<String> genres = new LinkedHashSet<>();
        for (Element genre : document.select("a.tag[href*='genre=']")) {
            String name = genre.text().trim();
            if (!name.isEmpty()) genres.add(name);
        }
        for (JsonElement genre : getArray(schema, "genre")) {
            if (genre.isJsonPrimitive() && genre.getAsJsonPrimitive().isString() && !genre.getAsString().trim().isEmpty()) genres.add(genre.getAsString().trim());
        }
        String genre = android.text.TextUtils.join(", ", genres);
        String synopsis = cleanSynopsis(firstNonEmpty(getString(schema, "description"), detailText(document, "p.synopsis")));
        MangaPost post = new MangaPost(slug, title, unwrapVoratoonCover(cover), author, status, synopsis, genre, format, "", "").withSource(MangaSettingsManager.MANGA_SOURCE_KOMIKCAST, "VoraToon");
        ArrayList<MangaChapter> chapters = new ArrayList<>();
        parseChapterListDom(html, seriesUrl, slug, chapters, new LinkedHashSet<>());
        post.totalChapters = Math.max(schema == null ? 0 : getInt(schema, "numberOfEpisodes", 0), chapters.size());
        post.info = info;
        return post;
    }

    public void chapters(String slug, Result<ArrayList<MangaChapter>> cb) {
        ArrayList<MangaChapter> cached = CHAPTER_CACHE.get(slug);
        if (cached != null) { cb.onSuccess(new ArrayList<>(cached), false); return; }
        String seriesUrl = base() + "/series/" + slug;
        getHtml(seriesUrl, new Result<String>() {
            @Override public void onSuccess(String html, boolean ignored) {
                MangaCoroutines.io(() -> {
                    try {
                        ArrayList<MangaChapter> out = new ArrayList<>();
                        LinkedHashSet<String> seen = new LinkedHashSet<>();
                        JsonObject initial = extractInitialData(html);
                        JsonArray data = initial == null ? new JsonArray() : getArray(initial, "chapters");
                        for (JsonElement el : data) {
                            if (el == null || !el.isJsonObject()) continue;
                            JsonObject item = el.getAsJsonObject(); JsonObject d = getObject(item, "data"); if (d == null) d = item;
                            float idx = getFloat(d, "index", getFloat(item, "chapterIndex", -1));
                            if (idx < 0) continue;
                            String key = MangaChapter.formatIndex(idx);
                            if (!seen.add(key)) continue;
                            String rawDate = firstNonEmpty(getString(item, "createdAt"), getString(item, "updatedAt"), getString(d, "createdAt"), getString(d, "updatedAt"));
                            out.add(new MangaChapter(slug, idx, getString(d, "title"), prettyDate(rawDate)));
                        }
                        ArrayList<MangaChapter> domOut = new ArrayList<>();
                        LinkedHashSet<String> domSeen = new LinkedHashSet<>();
                        parseChapterListDom(html, seriesUrl, slug, domOut, domSeen);
                        if (domOut.size() > out.size()) { out.clear(); out.addAll(domOut); seen.clear(); seen.addAll(domSeen); }
                        else if (!domOut.isEmpty()) {
                            java.util.HashMap<String, String> domDates = new java.util.HashMap<>();
                            for (MangaChapter domChapter : domOut) {
                                if (domChapter.date != null && !domChapter.date.trim().isEmpty()) domDates.put(MangaChapter.formatIndex(domChapter.index), domChapter.date);
                            }
                            for (MangaChapter jsonChapter : out) {
                                if (jsonChapter.date == null || jsonChapter.date.trim().isEmpty()) {
                                    String domDate = domDates.get(MangaChapter.formatIndex(jsonChapter.index));
                                    if (domDate != null) jsonChapter.date = domDate;
                                }
                            }
                        }
                        if (out.isEmpty()) { MangaCoroutines.main(() -> cb.onError("Daftar chapter gagal dibaca")); return; }
                        CHAPTER_CACHE.put(slug, new ArrayList<>(out)); MangaCoroutines.main(() -> cb.onSuccess(out, false));
                    } catch(Exception e) {  MangaCoroutines.main(() -> cb.onError("Daftar chapter gagal dibaca")); }
                });
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    private static void parseChapterListDom(String html, String seriesUrl, String slug, ArrayList<MangaChapter> out, LinkedHashSet<String> seen) {
        Document document = Jsoup.parse(html, seriesUrl);
        for (Element link : document.select("ul.chapter-list a.chapter-item")) {
            String href = link.attr("abs:href").trim();
            String tail = href;
            int marker = tail.indexOf("/chapter/");
            if (marker < 0) continue;
            tail = tail.substring(marker + "/chapter/".length());
            int cut = tail.length();
            int query = tail.indexOf('?'); if (query >= 0) cut = Math.min(cut, query);
            int hash = tail.indexOf('#'); if (hash >= 0) cut = Math.min(cut, hash);
            int slash = tail.indexOf('/'); if (slash >= 0) cut = Math.min(cut, slash);
            tail = tail.substring(0, cut).trim();
            float idx;
            try { idx = Float.parseFloat(tail.replace(",", ".")); } catch (Exception e) { continue; }
            String key = MangaChapter.formatIndex(idx);
            if (!seen.add(key)) continue;
            Element number = link.selectFirst(".chapter-number");
            String title = number == null ? "" : number.text().trim();
            Element date = link.selectFirst(".chapter-date");
            String dateText = date == null ? "" : date.text().trim();
            out.add(new MangaChapter(slug, idx, title, dateText));
        }
    }

    public void pages(String slug, float index, Result<ArrayList<String>> cb) {
        String pageKey = slug + ":" + MangaChapter.formatIndex(index);
        ArrayList<String> cached = PAGE_CACHE.get(pageKey);
        if (cached != null) { cb.onSuccess(new ArrayList<>(cached), false); return; }
        String chapterUrl = base() + "/series/" + slug + "/chapter/" + MangaChapter.formatIndex(index);
        getHtml(chapterUrl, new Result<String>() {
            @Override public void onSuccess(String html, boolean ignored) {
                MangaCoroutines.io(() -> {
                    try {
                        ArrayList<String> out = new ArrayList<>();
                        LinkedHashSet<String> seen = new LinkedHashSet<>();
                        JsonObject initial = extractInitialData(html);
                        JsonObject item = initial == null ? null : getObject(initial, "chapter");
                        if (item != null) {
                            JsonObject d = getObject(item, "data"); if (d == null) d = item;
                            JsonArray images = getArray(d, "images");
                            for (JsonElement image : images) if (image != null && !image.isJsonNull()) {
                                String url = "";
                                try { url = image.getAsString(); } catch (Exception ignored2) { }
                                if (url != null && url.startsWith("http") && seen.add(url)) out.add(url);
                            }
                        }
                        ArrayList<String> domOut = new ArrayList<>();
                        LinkedHashSet<String> domSeen = new LinkedHashSet<>();
                        Document document = Jsoup.parse(html, chapterUrl);
                        for (Element img : document.select("img[data-chapter-page]")) {
                            String url = img.attr("data-chapter-page").trim();
                            if (url.isEmpty()) url = img.attr("abs:src").trim();
                            if (url.startsWith("http") && domSeen.add(url)) domOut.add(url);
                        }
                        if (domOut.size() > out.size()) { out.clear(); out.addAll(domOut); seen.clear(); seen.addAll(domSeen); }
                        if (out.isEmpty()) {
                            ArrayList<String> viaAction = fetchVoratoonActionImages(html, chapterUrl, slug, index);
                            if (viaAction != null && !viaAction.isEmpty()) out.addAll(viaAction);
                        }
                        if (out.isEmpty()) { MangaCoroutines.main(() -> cb.onError("Chapter kosong")); return; }
                        PAGE_CACHE.put(pageKey, new ArrayList<>(out)); MangaCoroutines.main(() -> cb.onSuccess(out, false));
                    } catch(Exception e) {  MangaCoroutines.main(() -> cb.onError("Halaman chapter gagal dibaca")); }
                });
            }
            @Override public void onError(String message) { cb.onError(message); }
        });
    }

    private static final String VORATOON_KNOWN_ACTION = "605b45501da4fac116927b939594513ffb6f865309";
    private static volatile String voratoonActionId = VORATOON_KNOWN_ACTION;
    private static volatile boolean voratoonChallengeSeen;
    private static final Pattern VORATOON_FLIGHT_TOKEN = Pattern.compile("self\\.__next_f\\.push\\(\\[1,\"(?:[0-9a-fA-F]+:T[0-9a-fA-F]+,)?(p\\d+\\.[A-Za-z0-9_\\-.]{200,})\"\\]\\)");
    private static final Pattern VORATOON_PAGES_TICKET = Pattern.compile("pagesTicket\\\\*\"\\s*:\\s*\\\\*\"(p\\d+\\.[A-Za-z0-9_\\-.]{100,})");
    private static final Pattern VORATOON_DPL = Pattern.compile("data-dpl-id=\"([^\"]+)\"");
    private static final Pattern VORATOON_SCRIPT_SRC = Pattern.compile("<script[^>]+src=\"([^\"]+\\.js[^\"]*)\"");
    private static final Pattern VORATOON_ACTION_REF = Pattern.compile("createServerReference[^\"]{0,60}\"([0-9a-f]{40,64})\"");
    private static final Pattern VORATOON_UNLOCK_REF = Pattern.compile("\"([0-9a-f]{40,64})\"[^)]{0,160}?\"unlockChapterPages\"");

    private ArrayList<String> fetchVoratoonActionImages(String html, String chapterUrl, String slug, float index) {
        try {
            if (html == null) return null;
            String token;
            Matcher tokenMatcher = VORATOON_FLIGHT_TOKEN.matcher(html);
            if (tokenMatcher.find()) {
                token = tokenMatcher.group(1);
            } else {
                Matcher ticketMatcher = VORATOON_PAGES_TICKET.matcher(html);
                if (!ticketMatcher.find()) return null;
                token = ticketMatcher.group(1);
            }
            Matcher dplMatcher = VORATOON_DPL.matcher(html);
            String dpl = dplMatcher.find() ? dplMatcher.group(1) : "";
            String tree = voratoonRouterStateTree(slug, MangaChapter.formatIndex(index));
            LinkedHashSet<String> candidates = new LinkedHashSet<>();
            String stored = MangaSettingsManager.getVoratoonActionId();
            String storedDpl = MangaSettingsManager.getVoratoonActionDpl();
            if (!stored.isEmpty() && storedDpl.equals(dpl)) candidates.add(stored);
            candidates.add(VORATOON_KNOWN_ACTION);
            if (!stored.isEmpty()) candidates.add(stored);
            ArrayList<String> images = new ArrayList<>();
            for (String candidate : candidates) {
                images = postVoratoonAction(chapterUrl, candidate, token, dpl, tree);
                if (!images.isEmpty()) { rememberVoratoonAction(candidate, dpl); return images; }
                if (voratoonChallengeSeen) { rememberVoratoonAction(candidate, dpl); return images; }
            }
            int tried = candidates.size();
            for (String candidate : discoverVoratoonActionIds(html, chapterUrl)) {
                if (candidates.contains(candidate)) continue;
                if (++tried > 14) break;
                images = postVoratoonAction(chapterUrl, candidate, token, dpl, tree);
                if (!images.isEmpty()) { rememberVoratoonAction(candidate, dpl); return images; }
                if (voratoonChallengeSeen) { rememberVoratoonAction(candidate, dpl); return images; }
            }
            if (!stored.isEmpty()) MangaSettingsManager.setVoratoonAction("", "");
        } catch (Exception e) {
            
        }
        return null;
    }

    private static void rememberVoratoonAction(String actionId, String dpl) {
        voratoonActionId = actionId;
        try { MangaSettingsManager.setVoratoonAction(actionId, dpl); } catch (Exception ignored) { }
    }

    private static String voratoonRouterStateTree(String slug, String chapter) throws Exception {
        String tree = "[\"\",{\"children\":[\"series\",{\"children\":[[\"slug\",\"" + slug + "\",\"d\",null],{\"children\":[\"chapter\",{\"children\":[[\"chapter\",\"" + chapter + "\",\"d\",null],{\"children\":[\"__PAGE__\",{},null,null,0]},null,null,4]},null,null,8]},null,null,12]},null,null,8]},null,null,28]";
        return URLEncoder.encode(tree, "UTF-8").replace("+", "%20");
    }

    private ArrayList<String> postVoratoonAction(String chapterUrl, String actionId, String token, String dpl, String stateTree) throws IOException {
        ArrayList<String> out = new ArrayList<>();
        HttpUrl url = HttpUrl.parse(chapterUrl);
        if (url == null) return out;
        String ua = CloudflareHelper.userAgentForHost(url.host());
        Request.Builder b = new Request.Builder().url(url)
                .post(RequestBody.create("[\"" + token + "\"]", MediaType.parse("text/plain;charset=UTF-8")))
                .header("Accept", "text/x-component")
                .header("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7")
                .header("Next-Action", actionId)
                .header("Next-Router-State-Tree", stateTree)
                .header("Origin", "https://" + url.host())
                .header("Referer", chapterUrl)
                .header("User-Agent", ua)
                .header("sec-fetch-site", "same-origin")
                .header("sec-fetch-mode", "cors")
                .header("sec-fetch-dest", "empty");
        applyClientHints(b, ua);
        if (dpl != null && !dpl.isEmpty()) b.header("x-deployment-id", dpl);
        voratoonChallengeSeen = false;
        try (Response response = MangaRequestScope.newCall(client, b.build()).execute()) {
            String text = response.body() != null ? response.body().string() : "";
            if (!response.isSuccessful() || text.isEmpty()) return out;
            LinkedHashSet<String> seen = new LinkedHashSet<>();
            for (String line : text.split("\n")) {
                int colon = line.indexOf(':');
                if (colon <= 0) continue;
                String payload = line.substring(colon + 1).trim();
                if (!payload.startsWith("{")) continue;
                try {
                    JsonObject obj = JsonParser.parseString(payload).getAsJsonObject();
                    if ("challenge".equals(getString(obj, "reason"))) voratoonChallengeSeen = true;
                    for (JsonElement image : getArray(obj, "images")) {
                        if (image == null || image.isJsonNull()) continue;
                        String u = image.getAsString();
                        if (u != null && u.startsWith("http") && seen.add(u)) out.add(u);
                    }
                } catch (Exception ignored) { }
            }
        }
        return out;
    }

    private static int voratoonScriptPriority(HttpUrl script) {
        String path = script.encodedPath();
        if (path.contains("/chapter/")) return 2;
        if (path.contains("/series/")) return 1;
        return 0;
    }

    private ArrayList<String> discoverVoratoonActionIds(String html, String chapterUrl) {
        LinkedHashSet<String> unlockIds = new LinkedHashSet<>();
        LinkedHashSet<String> pageIds = new LinkedHashSet<>();
        LinkedHashSet<String> otherIds = new LinkedHashSet<>();
        try {
            HttpUrl page = HttpUrl.parse(chapterUrl);
            if (page == null) return new ArrayList<>();
            String ua = CloudflareHelper.userAgentForHost(page.host());
            ArrayList<HttpUrl> scripts = new ArrayList<>();
            Matcher scriptMatcher = VORATOON_SCRIPT_SRC.matcher(html);
            while (scriptMatcher.find()) {
                HttpUrl script = page.resolve(scriptMatcher.group(1).replace("&amp;", "&"));
                if (script == null || !script.host().equals(page.host())) continue;
                scripts.add(script);
            }
            scripts.sort((a, b) -> Integer.compare(voratoonScriptPriority(b), voratoonScriptPriority(a)));
            int fetched = 0;
            for (HttpUrl script : scripts) {
                if (fetched >= 28) break;
                fetched++;
                Request req = new Request.Builder().url(script).header("User-Agent", ua).header("Referer", chapterUrl).header("Accept", "*/*").build();
                try (Response response = MangaRequestScope.newCall(client, req).execute()) {
                    String js = response.body() != null ? response.body().string() : "";
                    Matcher unlock = VORATOON_UNLOCK_REF.matcher(js);
                    while (unlock.find()) unlockIds.add(unlock.group(1));
                    LinkedHashSet<String> bucket = voratoonScriptPriority(script) > 0 ? pageIds : otherIds;
                    Matcher m = VORATOON_ACTION_REF.matcher(js);
                    while (m.find()) bucket.add(m.group(1));
                } catch (Exception ignored) { }
            }
        } catch (Exception ignored) { }
        ArrayList<String> out = new ArrayList<>();
        out.addAll(unlockIds);
        out.addAll(pageIds);
        out.addAll(otherIds);
        return out;
    }

    private static void applyClientHints(Request.Builder b, String ua) {
        if (ua != null && ua.contains("Android")) {
            Matcher v = Pattern.compile("Chrome/(\\d+)").matcher(ua);
            String ver = v.find() ? v.group(1) : "120";
            boolean webView = ua.contains("; wv)");
            b.header("sec-ch-ua", webView
                    ? "\"Chromium\";v=\"" + ver + "\", \"Not.A/Brand\";v=\"24\", \"Android WebView\";v=\"" + ver + "\""
                    : "\"Chromium\";v=\"" + ver + "\", \"Not.A/Brand\";v=\"24\", \"Google Chrome\";v=\"" + ver + "\"");
            b.header("sec-ch-ua-mobile", "?1");
            b.header("sec-ch-ua-platform", "\"Android\"");
        } else {
            b.header("sec-ch-ua", VORATOON_SEC_CH_UA);
            b.header("sec-ch-ua-mobile", "?0");
            b.header("sec-ch-ua-platform", "\"Linux\"");
        }
    }

    private static final String VORATOON_USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/153.0.0.0 Safari/537.36";
    private static final String VORATOON_SEC_CH_UA = "\"Chromium\";v=\"153\", \"Not_A Brand\";v=\"8\"";
    private static String voratoonReferer() { return base() + "/"; }

    private static String effectiveVoratoonUa(String url) {
        try {
            HttpUrl parsed = HttpUrl.parse(url);
            String ua = parsed == null ? "" : CloudflareHelper.userAgentForHost(parsed.host());
            if (ua != null && ua.contains("Android") && ua.contains("; wv)")) return ua;
        } catch (Throwable ignored) { }
        return VORATOON_USER_AGENT;
    }

    private void getHtml(String url, Result<String> cb) {
        Request.Builder reqBuilder = new Request.Builder().url(url)
                .header("Accept", "text/html,application/xhtml+xml")
                .header("Accept-Language", "id-ID,id;q=0.7")
                .header("Referer", voratoonReferer())
                .header("Origin", base())
                .header("User-Agent", effectiveVoratoonUa(url))
                .header("sec-fetch-site", "same-origin")
                .header("sec-fetch-mode", "navigate")
                .header("sec-fetch-dest", "document");
        applyClientHints(reqBuilder, effectiveVoratoonUa(url));
        Request req = reqBuilder.build();
        CloudflareHelper.enqueue(client, req, sourceLabel(), new Callback() {
            @Override public void onFailure(Call call, IOException e) { MangaCoroutines.main(() -> cb.onError(CloudflareHelper.errorMessage(e))); }
            @Override public void onResponse(Call call, Response response) throws IOException {
                String body = response.body() != null ? response.body().string() : "";
                if (!response.isSuccessful()) { MangaCoroutines.main(() -> cb.onError("HTTP " + response.code())); return; }
                MangaCoroutines.main(() -> cb.onSuccess(body, false));
            }
        });
    }

    private MangaPost parsePost(JsonObject item, Map<String, String> flightRows) {
        JsonObject d = getObject(item, "data");
        if (d == null) d = item;
        resolveFlightRefs(d, flightRows, 0);
        String slug = getString(d, "slug");
        ArrayList<String> gs = new ArrayList<>();
        JsonArray genres = getArray(d, "genres");
        for (JsonElement g : genres) {
            if (g == null || !g.isJsonObject()) continue;
            JsonObject genreItem = g.getAsJsonObject();
            JsonObject genreData = getObject(genreItem, "data");
            String name = getString(genreData, "name");
            if (!name.isEmpty()) gs.add(name);
        }
        String genre = android.text.TextUtils.join(", ", gs);
        String format = getString(d, "format");
        String typeLabel = format.isEmpty() ? inferTypeFromGenres(genre) : format;
        MangaPost post = new MangaPost(slug, getString(d, "title"), getString(d, "coverImage"), getString(d, "author"), normalizeVoratoonStatus(getString(d, "status")), cleanSynopsis(getString(d, "synopsis")), genre, typeLabel, "", "").withSource(MangaSettingsManager.MANGA_SOURCE_KOMIKCAST, "VoraToon");
        post.totalChapters = getInt(d, "totalChapters", 0);
        String releaseDate = getString(d, "releaseDate");
        if (!releaseDate.isEmpty()) post.info = "Rilis: " + releaseDate;
        return post;
    }

    private static String cleanSynopsis(String raw) {
        if (raw == null) return "";
        String text = raw.trim();
        if (text.matches("^\\$[0-9a-z]{1,8}$")) return "";
        text = text.replace("\\r\\n", "\n").replace("\\n", "\n").replace("\\r", "\n");
        return text.trim();
    }

    private static String normalizeVoratoonStatus(String value) {
        String status = value == null ? "" : value.trim();
        if (status.isEmpty()) return "";
        if (status.equalsIgnoreCase("ongoing")) return "Ongoing";
        if (status.equalsIgnoreCase("completed")) return "Completed";
        if (status.equalsIgnoreCase("hiatus")) return "Hiatus";
        if (status.equalsIgnoreCase("cancelled") || status.equalsIgnoreCase("canceled")) return "Cancelled";
        return status.substring(0, 1).toUpperCase(Locale.ROOT) + status.substring(1);
    }

    private static String inferTypeFromGenres(String genre) {
        String text = genre == null ? "" : genre.toLowerCase(Locale.ROOT);
        if (text.contains("manhwa")) return "manhwa";
        if (text.contains("manhua")) return "manhua";
        if (text.contains("webtoon")) return "webtoon";
        return "manga";
    }
    public static String prettyDate(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        Date date = parseDate(raw.trim());
        if (date == null) return raw;
        long elapsedSeconds = Math.max(0L, (System.currentTimeMillis() - date.getTime()) / 1000L);
        if (elapsedSeconds < 10L) return "Baru saja";
        if (elapsedSeconds < 60L) return elapsedSeconds + " detik lalu";
        long elapsedMinutes = elapsedSeconds / 60L;
        if (elapsedMinutes < 60L) return elapsedMinutes + " menit lalu";
        long elapsedHours = elapsedMinutes / 60L;
        if (elapsedHours < 24L) return elapsedHours + " jam lalu";
        long elapsedDays = elapsedHours / 24L;
        if (elapsedDays < 30L) return elapsedDays + " hari lalu";
        long elapsedMonths = elapsedDays / 30L;
        if (elapsedMonths < 12L) return elapsedMonths + " bulan lalu";
        return (elapsedMonths / 12L) + " tahun lalu";
    }

    private static Date parseDate(String raw) {
        String[] patterns = new String[]{
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd'T'HH:mmXXX",
                "yyyy-MM-dd HH:mm:ss"
        };
        for (String pattern : patterns) {
            try {
                SimpleDateFormat input = new SimpleDateFormat(pattern, Locale.ROOT);
                input.setLenient(false);
                input.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date date = input.parse(raw);
                if (date != null) return date;
            } catch (Exception ignored) { }
        }
        return null;
    }
    private static JsonObject getObject(JsonObject o, String k) { try { return o != null && o.has(k) && o.get(k).isJsonObject() ? o.getAsJsonObject(k) : null; } catch(Exception e){return null;} }
    private static JsonArray getArray(JsonObject o, String k) { try { return o != null && o.has(k) && o.get(k).isJsonArray() ? o.getAsJsonArray(k) : new JsonArray(); } catch(Exception e){return new JsonArray();} }
    private static String getString(JsonObject o, String k) { try { return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : ""; } catch(Exception e){return "";} }
    private static String firstNonEmpty(String... values) { for (String v : values) if (v != null && !v.trim().isEmpty()) return v.trim(); return ""; }
    private static int getInt(JsonObject o, String k, int def) { try { return o.has(k) ? Integer.parseInt(o.get(k).getAsString()) : def; } catch(Exception e){return def;} }
    private static float getFloat(JsonObject o, String k, float def) { try { return o.has(k) ? Float.parseFloat(o.get(k).getAsString()) : def; } catch(Exception e){return def;} }
}
