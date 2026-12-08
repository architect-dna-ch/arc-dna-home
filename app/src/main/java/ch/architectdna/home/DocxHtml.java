package ch.architectdna.home;

import android.util.Base64;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Word (.docx / .dotx) → simple HTML: headings, bold/italic/underline, colours, lists, tables,
 *  pictures, tabs and line breaks. Enough to read and work through a school sheet next to the board. */
final class DocxHtml {
    private DocxHtml() {}

    static String convert(InputStream raw, boolean night) throws IOException {
        Map<String, byte[]> files = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(raw)) {
            ZipEntry e;
            byte[] buf = new byte[16384];
            long total = 0;
            while ((e = zip.getNextEntry()) != null) {
                String n = e.getName();
                if (!n.startsWith("word/document") && !n.startsWith("word/_rels/") && !n.startsWith("word/media/")) continue;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int r;
                while ((r = zip.read(buf)) > 0) {
                    out.write(buf, 0, r);
                    total += r;
                    if (total > 60_000_000) throw new IOException("Datei zu gross");
                }
                files.put(n, out.toByteArray());
            }
        }
        byte[] doc = files.get("word/document.xml");
        if (doc == null) throw new IOException("Keine Word-Datei");
        Map<String, String> rels = rels(files.get("word/_rels/document.xml.rels"));
        StringBuilder h = new StringBuilder(doc.length / 3);
        String ink = night ? "#EDEDE8" : "#1A1A1A", bg = night ? "#121211" : "#FFFFFF", line = night ? "#3A3A38" : "#D8D8D0";
        h.append("<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><style>")
            .append("body{font:17px/1.5 -apple-system,'Segoe UI',Roboto,sans-serif;color:").append(ink).append(";background:").append(bg)
            .append(";margin:0;padding:18px 20px 80px;word-wrap:break-word}p{margin:0 0 .55em}h1{font-size:1.5em}h2{font-size:1.25em}h3{font-size:1.1em}")
            .append("h1,h2,h3{margin:.9em 0 .4em;letter-spacing:-.02em}table{border-collapse:collapse;margin:.6em 0;width:100%}")
            .append("td{border:1px solid ").append(line).append(";padding:5px 7px;vertical-align:top}td p{margin:0}img{max-width:100%;height:auto}")
            .append("li{margin:0 0 .3em;list-style:none}.b{display:inline-block;width:1.2em}</style></head><body>");
        parse(doc, files, rels, h);
        return h.append("</body></html>").toString();
    }

    private static Map<String, String> rels(byte[] xml) {
        Map<String, String> m = new HashMap<>();
        if (xml == null) return m;
        try {
            XmlPullParser p = Xml.newPullParser();
            p.setInput(new ByteArrayInputStream(xml), "UTF-8");
            for (int t = p.getEventType(); t != XmlPullParser.END_DOCUMENT; t = p.next()) {
                if (t == XmlPullParser.START_TAG && "Relationship".equals(p.getName()))
                    m.put(p.getAttributeValue(null, "Id"), p.getAttributeValue(null, "Target"));
            }
        } catch (Exception ignored) { }
        return m;
    }

    private static void parse(byte[] xml, Map<String, byte[]> files, Map<String, String> rels, StringBuilder h) throws IOException {
        try {
            XmlPullParser p = Xml.newPullParser();
            p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
            p.setInput(new ByteArrayInputStream(xml), "UTF-8");
            String pTag = "p";
            boolean b = false, i = false, u = false, inRun = false, inText = false, list = false;
            String colour = null, mark = null;
            StringBuilder para = new StringBuilder();
            for (int t = p.getEventType(); t != XmlPullParser.END_DOCUMENT; t = p.next()) {
                String n = p.getName();
                if (t == XmlPullParser.START_TAG) {
                    switch (n) {
                        case "w:p": pTag = "p"; list = false; para.setLength(0); break;
                        case "w:pStyle": {
                            String v = String.valueOf(p.getAttributeValue(null, "w:val")).toLowerCase();
                            if (v.contains("title") || v.contains("titel") || v.matches(".*(heading|berschrift)1")) pTag = "h1";
                            else if (v.matches(".*(heading|berschrift)2") || v.contains("subtitle") || v.contains("untertitel")) pTag = "h2";
                            else if (v.matches(".*(heading|berschrift)[3-9]")) pTag = "h3";
                            else if (v.contains("list")) list = true;
                            break;
                        }
                        case "w:numPr": list = true; break;
                        case "w:r": inRun = true; b = i = u = false; colour = mark = null; break;
                        case "w:b": if (inRun) b = on(p); break;
                        case "w:i": if (inRun) i = on(p); break;
                        case "w:u": if (inRun) u = !"none".equals(p.getAttributeValue(null, "w:val")); break;
                        case "w:color": {
                            String v = p.getAttributeValue(null, "w:val");
                            if (inRun && v != null && v.matches("[0-9A-Fa-f]{6}") && !v.equalsIgnoreCase("000000")) colour = v;
                            break;
                        }
                        case "w:highlight": if (inRun) mark = p.getAttributeValue(null, "w:val"); break;
                        case "w:t": inText = true; break;
                        case "w:tab": if (inRun) para.append("&emsp;&emsp;"); break;
                        case "w:br": case "w:cr": para.append("<br>"); break;
                        case "w:sym": para.append("☐"); break;
                        case "w:tbl": h.append("<table>"); break;
                        case "w:tr": h.append("<tr>"); break;
                        case "w:tc": h.append("<td>"); break;
                        case "a:blip": {
                            String id = p.getAttributeValue(null, "r:embed");
                            String target = id == null ? null : rels.get(id);
                            if (target != null) {
                                String path = target.startsWith("/") ? target.substring(1) : "word/" + target;
                                byte[] img = files.get(path);
                                String mime = mime(path);
                                if (img != null && mime != null)
                                    para.append("<img src='data:").append(mime).append(";base64,").append(Base64.encodeToString(img, Base64.NO_WRAP)).append("'>");
                            }
                            break;
                        }
                        default:
                    }
                } else if (t == XmlPullParser.TEXT && inText) {
                    String s = esc(p.getText());
                    if (s.isEmpty()) continue;
                    if (b) s = "<b>" + s + "</b>";
                    if (i) s = "<i>" + s + "</i>";
                    if (u) s = "<u>" + s + "</u>";
                    if (colour != null) s = "<span style='color:#" + colour + "'>" + s + "</span>";
                    if (mark != null && !"none".equals(mark)) s = "<mark style='background:" + mark + "'>" + s + "</mark>";
                    para.append(s);
                } else if (t == XmlPullParser.END_TAG) {
                    switch (n) {
                        case "w:t": inText = false; break;
                        case "w:r": inRun = false; break;
                        case "w:p":
                            if (list) h.append("<li><span class=b>•</span>").append(para).append("</li>");
                            else if (para.length() == 0) h.append("<p>&nbsp;</p>");
                            else h.append('<').append(pTag).append('>').append(para).append("</").append(pTag).append('>');
                            para.setLength(0);
                            break;
                        case "w:tc": h.append("</td>"); break;
                        case "w:tr": h.append("</tr>"); break;
                        case "w:tbl": h.append("</table>"); break;
                        default:
                    }
                }
            }
        } catch (org.xmlpull.v1.XmlPullParserException e) {
            throw new IOException("Word-Datei beschädigt");
        }
    }

    private static boolean on(XmlPullParser p) {
        String v = p.getAttributeValue(null, "w:val");
        return v == null || !(v.equals("0") || v.equals("false") || v.equals("off"));
    }

    private static String mime(String path) {
        String l = path.toLowerCase();
        if (l.endsWith(".png")) return "image/png";
        if (l.endsWith(".jpg") || l.endsWith(".jpeg")) return "image/jpeg";
        if (l.endsWith(".gif")) return "image/gif";
        if (l.endsWith(".bmp")) return "image/bmp";
        if (l.endsWith(".webp")) return "image/webp";
        return null;        // emf/wmf: Android can't show them
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
