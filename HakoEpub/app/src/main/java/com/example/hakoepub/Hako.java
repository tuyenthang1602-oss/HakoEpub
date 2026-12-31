package com.example.hakoepub;

import org.jsoup.*;
import org.jsoup.nodes.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;

/** Đọc trang Hako và đóng gói một tập thành EPUB. */
public class Hako {
    static final String UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36";

    public interface Progress { void show(String message); }

    public static class Chapter { String title, url; }

    public static class Volume {
        String title, cover = "";
        final List<Chapter> chapters = new ArrayList<>();
    }

    public static class Novel {
        String title;
        final List<Volume> volumes = new ArrayList<>();
    }

    static Connection.Response fetch(String url, String referer) throws Exception {
        IOException last = null;
        for (int i = 1; i <= 4; i++) {
            try {
                return Jsoup.connect(url).userAgent(UA).referrer(referer)
                        .timeout(30000).maxBodySize(0).ignoreContentType(true).execute();
            } catch (HttpStatusException e) {
                if (e.getStatusCode() == 404) throw e;
                last = e;
            } catch (IOException e) {
                last = e;
            }
            if (i < 4) Thread.sleep(5000L * i);
        }
        throw last;
    }

    public static Novel load(String url) throws Exception {
        Document doc = fetch(url, url).parse();
        Novel novel = new Novel();
        Element name = doc.selectFirst("span.series-name");
        novel.title = name == null ? "Light novel" : name.text();
        for (Element section : doc.select("section.volume-list")) {
            Volume v = new Volume();
            Element t = section.selectFirst("span.sect-title");
            v.title = t == null ? "Tập" : t.text().replace("*", "").trim();
            Element cover = section.selectFirst(".volume-cover .img-in-ratio");
            if (cover != null) {
                Matcher m = Pattern.compile("url\\(['\"]?(.+?)['\"]?\\)").matcher(cover.attr("style"));
                if (m.find()) v.cover = m.group(1);
            }
            for (Element a : section.select("ul.list-chapters li a[href]")) {
                Chapter c = new Chapter();
                c.title = a.text();
                c.url = a.absUrl("href");
                v.chapters.add(c);
            }
            if (!v.chapters.isEmpty()) novel.volumes.add(v);
        }
        if (novel.volumes.isEmpty())
            throw new IOException("Không thấy danh sách tập. Hãy dán link trang truyện.");
        return novel;
    }

    /** Giải mã nội dung dạng xor_shuffle (theo hako2epub, MIT). */
    static String decode(String json, String key) throws IOException {
        List<String> parts = new ArrayList<>();
        Matcher m = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
        while (m.find()) parts.add(m.group(1).replace("\\/", "/"));
        if (parts.isEmpty() || key.isEmpty()) throw new IOException("Không giải mã được chương");
        java.util.Collections.sort(parts, new Comparator<String>() { public int compare(String a, String b) { return a.substring(0, 4).compareTo(b.substring(0, 4)); } });
        byte[] k = key.getBytes(StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder();
        for (String p : parts) {
            byte[] data = android.util.Base64.decode(p.substring(4), android.util.Base64.DEFAULT);
            for (int i = 0; i < data.length; i++) data[i] ^= k[i % k.length];
            out.append(new String(data, StandardCharsets.UTF_8));
        }
        return out.toString();
    }

    static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    static String page(String title, String body) {
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\">"
                + "<head><title>" + esc(title) + "</title>"
                + "<style>img{max-width:100%;height:auto}</style></head><body>" + body + "</body></html>";
    }

    static void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data);
        zip.closeEntry();
    }

    static void put(ZipOutputStream zip, String name, String text) throws IOException {
        put(zip, name, text.getBytes(StandardCharsets.UTF_8));
    }

    /** Tải ảnh vào EPUB, trả về tên file hoặc null nếu lỗi. */
    static String image(ZipOutputStream zip, StringBuilder manifest, String url,
                        String referer, String id) throws Exception {
        byte[] data;
        String type;
        try {
            Connection.Response r = fetch(url, referer);
            data = r.bodyAsBytes();
            type = r.contentType() == null ? "" : r.contentType().split(";")[0].trim();
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
        String ext = type.equals("image/jpeg") ? "jpg" : type.equals("image/png") ? "png"
                : type.equals("image/gif") ? "gif" : type.equals("image/webp") ? "webp" : null;
        if (ext == null) return null;
        String file = id + "." + ext;
        put(zip, "OEBPS/" + file, data);
        manifest.append("<item id=\"").append(id).append("\" href=\"").append(file)
                .append("\" media-type=\"").append(type).append("\"")
                .append(id.equals("cover") ? " properties=\"cover-image\"" : "").append("/>");
        return file;
    }

    /** Trả về số ảnh không tải được. */
    public static int build(Novel novel, Volume v, OutputStream out, Progress progress) throws Exception {
        StringBuilder manifest = new StringBuilder(), spine = new StringBuilder(), nav = new StringBuilder();
        int images = 0, missing = 0;
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            byte[] mime = "application/epub+zip".getBytes(StandardCharsets.US_ASCII);
            ZipEntry first = new ZipEntry("mimetype");
            CRC32 crc = new CRC32();
            crc.update(mime);
            first.setMethod(ZipEntry.STORED);
            first.setSize(mime.length);
            first.setCrc(crc.getValue());
            zip.putNextEntry(first);
            zip.write(mime);
            zip.closeEntry();
            put(zip, "META-INF/container.xml", "<?xml version=\"1.0\"?><container version=\"1.0\" "
                    + "xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\"><rootfiles>"
                    + "<rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/>"
                    + "</rootfiles></container>");

            if (!v.cover.isEmpty()
                    && image(zip, manifest, v.cover, v.chapters.get(0).url, "cover") == null) missing++;

            for (int i = 0; i < v.chapters.size(); i++) {
                Chapter c = v.chapters.get(i);
                progress.show("Chương " + (i + 1) + "/" + v.chapters.size() + ": " + c.title);
                Document doc = fetch(c.url, c.url).parse();
                Element body = doc.selectFirst("#chapter-content");
                Element locked = doc.selectFirst("#chapter-c-protected[data-s=xor_shuffle]");
                if (locked != null) {
                    Document d = Jsoup.parseBodyFragment(
                            decode(locked.attr("data-c"), locked.attr("data-k")), c.url);
                    body = d.selectFirst("#chapter-content");
                    if (body == null) body = d.body();
                }
                if (body == null) throw new IOException("Không đọc được: " + c.title);
                body.select("script, style, iframe, p[target=__blank], #chapter-c-protected").remove();

                for (Element img : body.select("img")) {
                    String src = img.hasAttr("data-src") ? img.absUrl("data-src") : img.absUrl("src");
                    String file = src.isEmpty() ? null
                            : image(zip, manifest, src, c.url, "img" + (++images));
                    if (file == null) {
                        missing++;
                        img.remove();
                    } else {
                        img.clearAttributes();
                        img.attr("src", file).attr("alt", "");
                    }
                }
                // Chỉ giữ thuộc tính cần thiết để XHTML hợp lệ.
                for (Element e : body.getAllElements())
                    if (!e.tagName().equals("img")) e.clearAttributes();

                Document clean = Document.createShell("");
                clean.outputSettings().syntax(Document.OutputSettings.Syntax.xml)
                        .escapeMode(Entities.EscapeMode.xhtml).prettyPrint(false);
                clean.body().html(body.html());
                String html = clean.body().html();
                for (Element note : doc.select("div[id^=note]")) {
                    Element text = note.selectFirst(".note-content_real");
                    if (text != null)
                        html = html.replace("[" + note.id() + "]", " (Chú thích: " + esc(text.text()) + ")");
                }

                String id = "c" + (i + 1);
                put(zip, "OEBPS/" + id + ".xhtml", page(c.title, "<h2>" + esc(c.title) + "</h2>" + html));
                manifest.append("<item id=\"").append(id).append("\" href=\"").append(id)
                        .append(".xhtml\" media-type=\"application/xhtml+xml\"/>");
                spine.append("<itemref idref=\"").append(id).append("\"/>");
                nav.append("<li><a href=\"").append(id).append(".xhtml\">")
                        .append(esc(c.title)).append("</a></li>");
                Thread.sleep(1500); // tránh gửi quá nhiều yêu cầu tới trang
            }

            put(zip, "OEBPS/nav.xhtml", page("Mục lục",
                    "<nav epub:type=\"toc\"><h1>Mục lục</h1><ol>" + nav + "</ol></nav>"));
            put(zip, "OEBPS/content.opf", "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                    + "<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"uid\">"
                    + "<metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\">"
                    + "<dc:identifier id=\"uid\">urn:uuid:" + UUID.randomUUID() + "</dc:identifier>"
                    + "<dc:title>" + esc(novel.title + " - " + v.title) + "</dc:title>"
                    + "<dc:language>vi</dc:language>"
                    + "<meta property=\"dcterms:modified\">2026-01-01T00:00:00Z</meta></metadata>"
                    + "<manifest><item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" "
                    + "properties=\"nav\"/>" + manifest + "</manifest><spine>" + spine + "</spine></package>");
        }
        return missing;
    }
}
