package miku.moe.app;
import android.content.Context;
public final class MangaSettingsManager {
    public static final String MANGA_SOURCE_KOMIKCAST = "komikcast";
    public static final String MANGA_SOURCE_SHINIGAMI = "shinigami";
    public static final String MANGA_SOURCE_DOUJINDESU = "doujindesu";
    public static final String MANGA_SOURCE_WESTMANGA = "westmanga";
    public static final String MANGA_SOURCE_BACAKOMIK = "bacakomik";
    public static final String MANGA_SOURCE_KOMIKINDO = "komikindo";
    public static final String MANGA_SOURCE_IKIRU = "ikiru";
    public static final String MANGA_SOURCE_KOMIKU = "komiku";
    public static final String MANGA_SOURCE_MANGASUSU = "mangasusu";
    public static final String MANGA_SOURCE_KOMIKU_ORG = "komiku_org";
    public static final String MANGA_SOURCE_COSMICSCANS = "cosmicscans";
    public static final String MANGA_SOURCE_KIRYUU_OFFICIAL = "kiryuu_official";
    public static final String MANGA_SOURCE_NATSU = "natsu";
    public static final String MANGA_SOURCE_AINZSCANSS = "ainzscanss";
    public static final String MANGA_SOURCE_APKOMIK = "apkomik";
    public static final String MANGA_SOURCE_COMICASO = "comicaso";
    public static final String MANGA_SOURCE_KUMOPOI = "kumopoi";
    public static final String MANGA_SOURCE_CROTPEDIA = "crotpedia";
    public static final String MANGA_SOURCE_NGOMIK = "ngomik";
    public static final String MANGA_SOURCE_MGKOMIK = "mgkomik";
    public static final String MANGA_SOURCE_KOMIKTAP = "komiktap";
    public static final String MANGA_SOURCE_MANHWAINDO = "manhwaindo";
    public static final String MANGA_SOURCE_SOULSCANS = "soulscans";
    public static final String MANGA_SOURCE_KUROMANGA = "kuromanga";
    public static final String MANGA_SOURCE_ISEKAIKOMIK = "isekaikomik";
    public static final String MANGA_SOURCE_LUVYAA = "luvyaa";
    public static final String MANGA_SOURCE_SEKTEDOUJIN = "sektedoujin";
    public static final String MANGA_SOURCE_KLIKMANGA = "klikmanga";
    public static final String MANGA_SOURCE_MANHWALIST = "manhwalist";
public static boolean isValidSource(String source) {
        if (MANGA_SOURCE_KOMIKCAST.equals(source)) return true;
        if (MANGA_SOURCE_SHINIGAMI.equals(source)) return true;
        if (MANGA_SOURCE_DOUJINDESU.equals(source)) return true;
        if (MANGA_SOURCE_WESTMANGA.equals(source)) return true;
        if (MANGA_SOURCE_BACAKOMIK.equals(source)) return true;
        if (MANGA_SOURCE_KOMIKINDO.equals(source)) return true;
        if (MANGA_SOURCE_IKIRU.equals(source)) return true;
        if (MANGA_SOURCE_KOMIKU.equals(source)) return true;
        if (MANGA_SOURCE_MANGASUSU.equals(source)) return true;
        if (MANGA_SOURCE_KOMIKU_ORG.equals(source)) return true;
        if (MANGA_SOURCE_COSMICSCANS.equals(source)) return true;
        if (MANGA_SOURCE_KIRYUU_OFFICIAL.equals(source)) return true;
        if (MANGA_SOURCE_NATSU.equals(source)) return true;
        if (MANGA_SOURCE_AINZSCANSS.equals(source)) return true;
        if (MANGA_SOURCE_APKOMIK.equals(source)) return true;
        if (MANGA_SOURCE_COMICASO.equals(source)) return true;
        if (MANGA_SOURCE_KUMOPOI.equals(source)) return true;
        if (MANGA_SOURCE_CROTPEDIA.equals(source)) return true;
        if (MANGA_SOURCE_NGOMIK.equals(source)) return true;
        if (MANGA_SOURCE_MGKOMIK.equals(source)) return true;
        if (MANGA_SOURCE_KOMIKTAP.equals(source)) return true;
        if (MANGA_SOURCE_MANHWAINDO.equals(source)) return true;
        if (MANGA_SOURCE_SOULSCANS.equals(source)) return true;
        if (MANGA_SOURCE_ISEKAIKOMIK.equals(source)) return true;
        if (MANGA_SOURCE_LUVYAA.equals(source)) return true;
        if (MANGA_SOURCE_KLIKMANGA.equals(source)) return true;
        if (MANGA_SOURCE_MANHWALIST.equals(source)) return true;
        return MANGA_SOURCE_SEKTEDOUJIN.equals(source);
    }
public static String getDefaultDomain(String source) {
        if (MANGA_SOURCE_SHINIGAMI.equals(source)) return "https://s1.shinigami.mx";
        if (MANGA_SOURCE_DOUJINDESU.equals(source)) return "https://doujin.desu.xxx";
        if (MANGA_SOURCE_WESTMANGA.equals(source)) return "https://v1.westmanga.my";
        if (MANGA_SOURCE_BACAKOMIK.equals(source)) return "https://bacakomik.my";
        if (MANGA_SOURCE_KOMIKINDO.equals(source)) return "https://komikindo.ch";
        if (MANGA_SOURCE_IKIRU.equals(source)) return "https://v1.ikiru.wtf";
        if (MANGA_SOURCE_KOMIKU.equals(source)) return "https://01.komiku.asia";
        if (MANGA_SOURCE_MANGASUSU.equals(source)) return "https://mangasusuku.com";
        if (MANGA_SOURCE_KOMIKU_ORG.equals(source)) return "https://komiku.org";
        if (MANGA_SOURCE_COSMICSCANS.equals(source)) return "https://04.cosmicscans.to";
        if (MANGA_SOURCE_KIRYUU_OFFICIAL.equals(source)) return "https://v7.kiryuu.to";
        if (MANGA_SOURCE_NATSU.equals(source)) return "https://natsu.one";
        if (MANGA_SOURCE_AINZSCANSS.equals(source)) return "https://v3.ainzscans01.com";
        if (MANGA_SOURCE_APKOMIK.equals(source)) return "https://01.apkomik.com";
        if (MANGA_SOURCE_COMICASO.equals(source)) return ComicasoDomains.PRIMARY;
        if (MANGA_SOURCE_KUMOPOI.equals(source)) return "https://beta.kumopoi.com";
        if (MANGA_SOURCE_CROTPEDIA.equals(source)) return "https://crotpedia.net";
        if (MANGA_SOURCE_NGOMIK.equals(source)) return "https://02.ngomik.cc";
        if (MANGA_SOURCE_MGKOMIK.equals(source)) return "https://web1.mgkomik.cc";
        if (MANGA_SOURCE_KOMIKTAP.equals(source)) return "https://komiktap.info";
        if (MANGA_SOURCE_MANHWAINDO.equals(source)) return "https://www.manhwaindo.my";
        if (MANGA_SOURCE_SOULSCANS.equals(source)) return "https://s2.soulscans.fit";
        if (MANGA_SOURCE_KUROMANGA.equals(source)) return "https://kuromanga.id";
        if (MANGA_SOURCE_ISEKAIKOMIK.equals(source)) return "https://ch1.isekaikomik.site";
        if (MANGA_SOURCE_LUVYAA.equals(source)) return "https://v6.luvyaa.co";
        if (MANGA_SOURCE_SEKTEDOUJIN.equals(source)) return "https://sektedoujin.cc";
        if (MANGA_SOURCE_KLIKMANGA.equals(source)) return "https://klikmanga.org";
        if (MANGA_SOURCE_MANHWALIST.equals(source)) return "https://m1.manhwalist.my.id";
        return "https://13.voratoon.com";
    }
public static boolean isHiddenSource(String source) { return MANGA_SOURCE_KUROMANGA.equals(source); }

    private static final String PREFS = "miku_manga_settings";
    private static final String KEY_MANGA_SOURCE_DOMAIN_PREFIX = "manga_source_domain_";
    private static final String KEY_MANGA_SOURCE_DOMAIN_SET_PREFIX = "manga_domain_explicit_";
    private static volatile Context appContext;
    public static void initialize(Context context) { appContext = context.getApplicationContext(); }
    public static boolean shouldLoadLatestChapterLabel() { return true; }
    public static boolean shouldLoadTypeLabel() { return true; }

    public static String getSourceDomain(Context context, String source) {
        Context c = context != null ? context : appContext;
        String def = getDefaultDomain(source);
        if (c == null) return def;
        String value = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MANGA_SOURCE_DOMAIN_PREFIX + source, def);
        if (MANGA_SOURCE_DOUJINDESU.equals(source)) return def;
        if (value == null || value.trim().isEmpty()) return def;
        value = value.trim();
        if (!value.startsWith("http://") && !value.startsWith("https://")) value = "https://" + value;
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        if (MANGA_SOURCE_COMICASO.equals(source)) {
            okhttp3.HttpUrl configured = okhttp3.HttpUrl.parse(value);
            if (configured != null && ComicasoDomains.isKnownHost(configured.host())) return def;
        }
        if (MANGA_SOURCE_MGKOMIK.equals(source)) {
            okhttp3.HttpUrl configured = okhttp3.HttpUrl.parse(value);
            if (configured != null) {
                String host = configured.host().toLowerCase(java.util.Locale.ROOT);
                if (host.equals("mgkomik.cc") || host.endsWith(".mgkomik.cc") || host.equals("mgkomik.my.id") || host.endsWith(".mgkomik.my.id")) return def;
            }
        }
        if (MANGA_SOURCE_SOULSCANS.equals(source)) {
            okhttp3.HttpUrl configured = okhttp3.HttpUrl.parse(value);
            if (configured != null) {
                String host = configured.host();
                if (host.equals("soulscans.asia") || host.endsWith(".soulscans.asia")) return def;
            }
        }
        if (MANGA_SOURCE_IKIRU.equals(source) && value.matches("(?i)https?://(?:0[5-9]|10|11)\\.ikiru\\.wtf")) return def;
        String explicit = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MANGA_SOURCE_DOMAIN_SET_PREFIX + source, null);
        if (isExpiredDefaultDomain(source, value) && !value.equals(explicit)) return def;
        return value;
    }

    public static String getSourceDomain(String source) { return getSourceDomain(null, source); }

    private static boolean isExpiredDefaultDomain(String source, String value) {
        if (MANGA_SOURCE_IKIRU.equals(source) && ("https://09.ikiru.wtf".equals(value) || "http://09.ikiru.wtf".equals(value))) return true;
        if (MANGA_SOURCE_LUVYAA.equals(source) && ("https://v5.luvyaa.co".equals(value) || "http://v5.luvyaa.co".equals(value))) return true;
        if (MANGA_SOURCE_IKIRU.equals(source) && ("https://05.ikiru.wtf".equals(value) || "http://05.ikiru.wtf".equals(value) || "https://06.ikiru.wtf".equals(value) || "http://06.ikiru.wtf".equals(value) || "https://07.ikiru.wtf".equals(value) || "http://07.ikiru.wtf".equals(value) || "https://08.ikiru.wtf".equals(value) || "http://08.ikiru.wtf".equals(value))) return true;
        if (MANGA_SOURCE_KOMIKCAST.equals(source) && (value.matches("(?i)https?://v?[0-9]+\\.voratoon\\.com") && !value.toLowerCase(java.util.Locale.ROOT).endsWith("://13.voratoon.com"))) return true;
        if (MANGA_SOURCE_KOMIKCAST.equals(source) && (value.contains("komikcast.fit") || value.contains("komikcast.cc") || value.contains("komikcast.com") || "https://v1.voratoon.com".equals(value) || "http://v1.voratoon.com".equals(value) || "https://v2.voratoon.com".equals(value) || "http://v2.voratoon.com".equals(value))) return true;
        if (MANGA_SOURCE_WESTMANGA.equals(source) && ("https://westmanga.co".equals(value) || "http://westmanga.co".equals(value))) return true;
        if (MANGA_SOURCE_KOMIKU.equals(source) && ("https://komiku.org".equals(value) || "http://komiku.org".equals(value))) return true;
        if (MANGA_SOURCE_NATSU.equals(source) && ("https://natsu.tv".equals(value) || "http://natsu.tv".equals(value))) return true;
        if (MANGA_SOURCE_KOMIKINDO.equals(source) && ("https://komikindo.ch".equals(value) || "http://komikindo.ch".equals(value))) return true;
        if (MANGA_SOURCE_SHINIGAMI.equals(source) && (value.matches("(?i)https?://(?:[0-9]+|[a-z])\\.shinigami\\.asia") || value.equalsIgnoreCase("https://shinigami.asia") || value.equalsIgnoreCase("http://shinigami.asia"))) return true;
        if (MANGA_SOURCE_SHINIGAMI.equals(source) && ("https://c.shinigami.asia".equals(value) || "http://c.shinigami.asia".equals(value) || "https://g.shinigami.asia".equals(value) || "http://g.shinigami.asia".equals(value))) return true;
        if (MANGA_SOURCE_COSMICSCANS.equals(source) && ("https://lc1.cosmicscans.to".equals(value)
    || "http://lc1.cosmicscans.to".equals(value)
    || "https://lc2.cosmicscans.to".equals(value)
    || "http://lc2.cosmicscans.to".equals(value)
    || "http://01.cosmicscans.to".equals(value)
    || "https://01.cosmicscans.to".equals(value)
    || "https://02.cosmicscans.to".equals(value)
    || "https://03.cosmicscans.to".equals(value)
    || "http://03.cosmicscans.to".equals(value)
    || "https://03.cosmicscans.to/".equals(value))) return true;
        if (MANGA_SOURCE_KIRYUU_OFFICIAL.equals(source) && ("https://v5.kiryuu.to".equals(value) || "http://v5.kiryuu.to".equals(value) || "https://v6.kiryuu.to".equals(value) || "http://v6.kiryuu.to".equals(value))) return true;
        if (MANGA_SOURCE_AINZSCANSS.equals(source) && ("https://v1.ainzscans01.com".equals(value) || "http://v1.ainzscans01.com".equals(value) || "https://v2.ainzscans01.com".equals(value) || "http://v2.ainzscans01.com".equals(value))) return true;
        if (MANGA_SOURCE_KUMOPOI.equals(source) && ("https://kumopoi.org".equals(value) || "http://kumopoi.org".equals(value))) return true;
        return false;
    }

    private static final String KEY_VORATOON_ACTION_ID = "voratoon_action_id";
    private static final String KEY_VORATOON_ACTION_DPL = "voratoon_action_dpl";

    public static String getVoratoonActionId() {
        if (appContext == null) return "";
        String value = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_VORATOON_ACTION_ID, "");
        return value == null ? "" : value.trim();
    }

    public static String getVoratoonActionDpl() {
        if (appContext == null) return "";
        String value = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_VORATOON_ACTION_DPL, "");
        return value == null ? "" : value.trim();
    }

    public static void setVoratoonAction(String actionId, String dpl) {
        if (appContext == null) return;
        String id = actionId == null ? "" : actionId.trim();
        android.content.SharedPreferences.Editor editor = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        if (id.isEmpty()) editor.remove(KEY_VORATOON_ACTION_ID).remove(KEY_VORATOON_ACTION_DPL);
        else editor.putString(KEY_VORATOON_ACTION_ID, id).putString(KEY_VORATOON_ACTION_DPL, dpl == null ? "" : dpl.trim());
        editor.apply();
    }
}
