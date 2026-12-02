package miku.moe.app;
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
    private static volatile String actionId = "", dpl = "";
    public static String getSourceDomain(String id) { return getDefaultDomain(id); }
    public static boolean shouldLoadLatestChapterLabel() { return true; }
    public static boolean shouldLoadTypeLabel() { return true; }
    public static String getVoratoonActionId() { return actionId; }
    public static String getVoratoonActionDpl() { return dpl; }
    public static void setVoratoonAction(String id, String value) { actionId = id == null ? "" : id; dpl = value == null ? "" : value; }
}
