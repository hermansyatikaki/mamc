package miku.moe.app;

import java.util.Locale;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;






public final class MangaStatusParser {
    private MangaStatusParser() {}

    public static String fromInfoRows(Document document) {
        if (document == null) return "";
         
        for (Element row : document.select(".infotable tr, .inftable tr, table.infotable tr")) {
            Elements cells = row.select("td, th");
            if (cells.size() < 2) continue;
            String key = cells.get(0).text().replace(":", "").trim().toLowerCase(Locale.ROOT);
            if (key.equals("status")) {
                String value = cells.get(1).text().trim();
                if (!value.isEmpty()) return value;
            }
        }
         
        for (Element item : document.select(".tsinfo .imptdt, .imptdt")) {
            String full = item.text().trim();
            if (!full.toLowerCase(Locale.ROOT).startsWith("status")) continue;
            Element value = item.selectFirst("i, a, span");
            String text = value != null ? value.text().trim() : full.substring("status".length()).replace(":", "").trim();
            if (!text.isEmpty()) return text;
        }
         
        for (Element span : document.select(".infox .spe span, .spe span")) {
            String full = span.text().trim();
            if (!full.toLowerCase(Locale.ROOT).startsWith("status")) continue;
            String text = full.substring("status".length()).replace(":", "").trim();
            if (!text.isEmpty()) return text;
        }
        return "";
    }
}
