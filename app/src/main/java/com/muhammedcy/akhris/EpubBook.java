package com.muhammedcy.akhris;

import android.net.Uri;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

/** Minimal EPUB reader: metadata, spine, table of contents, resources. */
public class EpubBook implements Closeable {

    public static class Toc {
        public String title = "";
        public int chapter;
        public String frag = "";
        public int level;
    }

    public String title = "";
    public String author = "";
    public String lang = "";
    public final List<String> spine = new ArrayList<>();
    public final List<Toc> toc = new ArrayList<>();
    public String coverPath;

    private ZipFile zip;
    private final Map<String, String> names = new HashMap<>();
    private String opfDir = "";

    public static EpubBook open(File f) throws Exception {
        EpubBook b = new EpubBook();
        b.zip = new ZipFile(f);
        Enumeration<? extends ZipEntry> en = b.zip.entries();
        while (en.hasMoreElements()) {
            String n = en.nextElement().getName();
            b.names.put(n.toLowerCase(Locale.ROOT), n);
        }
        try {
            b.parse();
        } catch (Exception e) {
            b.close();
            throw e;
        }
        return b;
    }

    @Override
    public void close() {
        try {
            if (zip != null) zip.close();
        } catch (Exception ignored) {
        }
    }

    // ---------------- resources ----------------

    private String realName(String path) {
        if (path == null) return null;
        String n = names.get(path.toLowerCase(Locale.ROOT));
        if (n == null) n = names.get(Uri.decode(path).toLowerCase(Locale.ROOT));
        return n;
    }

    public boolean has(String path) {
        return realName(path) != null;
    }

    public byte[] read(String path) {
        try {
            String n = realName(path);
            if (n == null) return null;
            ZipEntry e = zip.getEntry(n);
            if (e == null) return null;
            try (InputStream in = zip.getInputStream(e)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                return out.toByteArray();
            }
        } catch (Exception e) {
            return null;
        }
    }

    public String text(String path) {
        byte[] b = read(path);
        if (b == null) return null;
        Charset cs = Charset.forName("UTF-8");
        String head = new String(b, 0, Math.min(b.length, 300), Charset.forName("ISO-8859-1"));
        Matcher m = Pattern.compile("encoding\\s*=\\s*[\"']([A-Za-z0-9_\\-]+)[\"']").matcher(head);
        if (m.find()) {
            try {
                cs = Charset.forName(m.group(1));
            } catch (Exception ignored) {
            }
        }
        return new String(b, cs);
    }

    public byte[] coverBytes() {
        return coverPath == null ? null : read(coverPath);
    }

    public int chapterOf(String path) {
        if (path == null) return -1;
        for (int i = 0; i < spine.size(); i++) if (spine.get(i).equalsIgnoreCase(path)) return i;
        String d = Uri.decode(path);
        for (int i = 0; i < spine.size(); i++) if (spine.get(i).equalsIgnoreCase(d)) return i;
        return -1;
    }

    // ---------------- parsing ----------------

    private static String dirOf(String p) {
        int i = p.lastIndexOf('/');
        return i < 0 ? "" : p.substring(0, i + 1);
    }

    public static String resolve(String dir, String href) {
        String full = href.startsWith("/") ? href.substring(1) : dir + href;
        String[] parts = full.split("/");
        List<String> out = new ArrayList<>();
        for (String s : parts) {
            if (s.equals("..")) {
                if (!out.isEmpty()) out.remove(out.size() - 1);
            } else if (!s.equals(".") && !s.isEmpty()) {
                out.add(s);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) sb.append('/');
            sb.append(out.get(i));
        }
        return sb.toString();
    }

    private static Document xml(byte[] bytes) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(false);
        f.setValidating(false);
        DocumentBuilder db = f.newDocumentBuilder();
        db.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
        return db.parse(new ByteArrayInputStream(bytes));
    }

    private static List<Element> elems(Document d, String name) {
        List<Element> out = new ArrayList<>();
        for (String n : new String[]{name, "opf:" + name}) {
            NodeList nl = d.getElementsByTagName(n);
            for (int i = 0; i < nl.getLength(); i++) out.add((Element) nl.item(i));
        }
        return out;
    }

    private static String firstText(Document d, String... tags) {
        for (String t : tags) {
            NodeList nl = d.getElementsByTagName(t);
            if (nl.getLength() > 0) {
                String s = nl.item(0).getTextContent();
                if (s != null && !s.trim().isEmpty()) return s.trim();
            }
        }
        return "";
    }

    private void parse() throws Exception {
        byte[] cb = read("META-INF/container.xml");
        if (cb == null) throw new Exception("Not an EPUB");
        Matcher m = Pattern.compile("full-path\\s*=\\s*\"([^\"]+)\"").matcher(new String(cb, Charset.forName("UTF-8")));
        if (!m.find()) throw new Exception("No OPF");
        String opf = m.group(1);
        opfDir = dirOf(opf);
        Document d = xml(read(opf));

        title = firstText(d, "dc:title", "title");
        author = firstText(d, "dc:creator", "creator");
        lang = firstText(d, "dc:language", "language");

        Map<String, String[]> man = new LinkedHashMap<>();
        for (Element e : elems(d, "item")) {
            String id = e.getAttribute("id");
            String href = e.getAttribute("href");
            if (href.isEmpty()) continue;
            man.put(id, new String[]{resolve(opfDir, Uri.decode(href)), e.getAttribute("media-type"), e.getAttribute("properties")});
        }

        String tocId = "";
        for (Element e : elems(d, "spine")) tocId = e.getAttribute("toc");
        List<String> all = new ArrayList<>();
        for (Element e : elems(d, "itemref")) {
            String[] it = man.get(e.getAttribute("idref"));
            if (it == null) continue;
            String type = it[1] == null ? "" : it[1];
            if (!(type.contains("html") || type.contains("xml"))) continue;
            all.add(it[0]);
            if (!"no".equalsIgnoreCase(e.getAttribute("linear"))) spine.add(it[0]);
        }
        if (spine.isEmpty()) spine.addAll(all);
        if (spine.isEmpty()) throw new Exception("Empty spine");

        // cover
        String coverId = "";
        for (Element e : elems(d, "meta")) {
            if ("cover".equals(e.getAttribute("name"))) coverId = e.getAttribute("content");
        }
        if (!coverId.isEmpty() && man.get(coverId) != null) coverPath = man.get(coverId)[0];
        if (coverPath == null) {
            for (String[] it : man.values()) {
                if (it[2] != null && it[2].contains("cover-image")) {
                    coverPath = it[0];
                    break;
                }
            }
        }
        if (coverPath == null) {
            for (Map.Entry<String, String[]> en : man.entrySet()) {
                String[] it = en.getValue();
                if (it[1] != null && it[1].startsWith("image/")
                        && (en.getKey().toLowerCase(Locale.ROOT).contains("cover") || it[0].toLowerCase(Locale.ROOT).contains("cover"))) {
                    coverPath = it[0];
                    break;
                }
            }
        }

        // table of contents
        try {
            String navPath = null, ncxPath = null;
            for (String[] it : man.values()) {
                if (it[2] != null && it[2].contains("nav")) navPath = it[0];
            }
            if (!tocId.isEmpty() && man.get(tocId) != null) ncxPath = man.get(tocId)[0];
            if (ncxPath == null) {
                for (String[] it : man.values()) {
                    if ("application/x-dtbncx+xml".equals(it[1])) ncxPath = it[0];
                }
            }
            if (navPath != null) parseNav(navPath);
            if (toc.isEmpty() && ncxPath != null) parseNcx(ncxPath);
        } catch (Exception ignored) {
        }
        if (toc.isEmpty()) {
            for (int i = 0; i < spine.size(); i++) {
                Toc t = new Toc();
                t.title = "Part " + (i + 1);
                t.chapter = i;
                toc.add(t);
            }
        }
        if (title.isEmpty()) title = "";
    }

    private void addToc(String dir, String href, String label, int level) {
        if (href == null) return;
        String path = href, frag = "";
        int h = href.indexOf('#');
        if (h >= 0) {
            path = href.substring(0, h);
            frag = href.substring(h + 1);
        }
        int ch;
        if (path.isEmpty()) return;
        ch = chapterOf(resolve(dir, Uri.decode(path)));
        if (ch < 0) return;
        Toc t = new Toc();
        t.title = plain(label);
        if (t.title.isEmpty()) t.title = "—";
        t.chapter = ch;
        t.frag = frag;
        t.level = Math.max(0, level);
        toc.add(t);
    }

    private void parseNav(String navPath) {
        String s = text(navPath);
        if (s == null) return;
        String dir = dirOf(navPath);
        Matcher nm = Pattern.compile("<nav\\b[^>]*epub:type\\s*=\\s*\"toc\"[^>]*>(.*?)</nav>", Pattern.DOTALL).matcher(s);
        String block;
        if (nm.find()) {
            block = nm.group(1);
        } else {
            Matcher n2 = Pattern.compile("<nav\\b[^>]*>(.*?)</nav>", Pattern.DOTALL).matcher(s);
            if (!n2.find()) return;
            block = n2.group(1);
        }
        Matcher m = Pattern.compile("<(/?)(?:ol|ul)\\b[^>]*>|<a\\b[^>]*href\\s*=\\s*\"([^\"]*)\"[^>]*>(.*?)</a>", Pattern.DOTALL).matcher(block);
        int depth = 0;
        while (m.find()) {
            if (m.group(2) != null) {
                addToc(dir, m.group(2), m.group(3), depth - 1);
            } else if ("/".equals(m.group(1))) {
                depth--;
            } else {
                depth++;
            }
        }
    }

    private void parseNcx(String ncxPath) {
        String s = text(ncxPath);
        if (s == null) return;
        String dir = dirOf(ncxPath);
        Matcher m = Pattern.compile("<navPoint\\b[^>]*>|</navPoint>|<navLabel>\\s*<text>(.*?)</text>|<content\\b[^>]*src\\s*=\\s*\"([^\"]*)\"", Pattern.DOTALL).matcher(s);
        int depth = 0;
        String label = "";
        while (m.find()) {
            String g = m.group();
            if (g.startsWith("<navPoint")) {
                depth++;
            } else if (g.startsWith("</navPoint")) {
                depth--;
            } else if (m.group(1) != null) {
                label = m.group(1);
            } else if (m.group(2) != null) {
                addToc(dir, m.group(2), label, depth - 1);
            }
        }
    }

    /** Title of the table-of-contents section the chapter belongs to. */
    public String sectionFor(int ch) {
        String best = null;
        for (Toc t : toc) {
            if (t.chapter <= ch) best = t.title;
            else break;
        }
        return best == null ? title : best;
    }

    // ---------------- text helpers ----------------

    public static String plain(String html) {
        if (html == null) return "";
        String s = html.replaceAll("(?is)<(script|style)\\b.*?</\\1>", " ");
        s = s.replaceAll("(?i)</?(p|div|br|li|tr|h[1-6]|section|blockquote|table|ul|ol)\\b[^>]*>", " ");
        s = s.replaceAll("(?s)<[^>]*>", "");
        s = decode(s);
        s = s.replaceAll("\\s+", " ").trim();
        return s;
    }

    private static String decode(String s) {
        if (s.indexOf('&') < 0) return s;
        Matcher m = Pattern.compile("&(#x?[0-9A-Fa-f]+|[A-Za-z]+);").matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String e = m.group(1);
            String r;
            try {
                if (e.startsWith("#x") || e.startsWith("#X")) r = new String(Character.toChars(Integer.parseInt(e.substring(2), 16)));
                else if (e.startsWith("#")) r = new String(Character.toChars(Integer.parseInt(e.substring(1))));
                else if (e.equals("amp")) r = "&";
                else if (e.equals("lt")) r = "<";
                else if (e.equals("gt")) r = ">";
                else if (e.equals("quot")) r = "\"";
                else if (e.equals("apos")) r = "'";
                else if (e.equals("nbsp")) r = " ";
                else r = " ";
            } catch (Exception ex) {
                r = " ";
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(r));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
