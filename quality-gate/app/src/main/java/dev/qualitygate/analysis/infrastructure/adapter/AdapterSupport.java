package dev.qualitygate.analysis.infrastructure.adapter;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

/** Shared helpers of the report parsers: hardened XML loading and repo-relative path normalization. */
public final class AdapterSupport {

    private static final Pattern CONTAINER_ROOT = Pattern.compile("^/(?:workspaces/[^/]+|work)/");

    private static final char BACKSLASH = (char) 92;

    private AdapterSupport() {
    }

    public static Document parseXml(Path report) {
        try (InputStream in = Files.newInputStream(report)) {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            return f.newDocumentBuilder().parse(in);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read report " + report, e);
        } catch (ParserConfigurationException | SAXException e) {
            throw new IllegalArgumentException("Malformed report " + report + ": " + e.getMessage(), e);
        }
    }

    /** Direct child elements with the given tag name. */
    public static List<Element> children(Element parent, String name) {
        List<Element> out = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && e.getTagName().equals(name)) {
                out.add(e);
            }
        }
        return out;
    }

    /** All attributes of the element, in document order. */
    public static Map<String, String> attributes(Element e) {
        Map<String, String> out = new LinkedHashMap<>();
        NamedNodeMap attrs = e.getAttributes();
        for (int i = 0; i < attrs.getLength(); i++) {
            out.put(attrs.item(i).getNodeName(), attrs.item(i).getNodeValue());
        }
        return out;
    }

    public static Integer intOrNull(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Repo-relative {@code /} path of a path reported by a tool. Strips the container roots ({@code /work/},
     * {@code /workspaces/<id>/}) and the absolute host repo root; other paths are only normalized.
     */
    public static String repoRelative(String reported, Path repoRoot) {
        String p = reported.replace(BACKSLASH, '/');
        String root = repoRoot.toAbsolutePath().normalize().toString().replace(BACKSLASH, '/');
        if (!root.endsWith("/")) {
            root = root + "/";
        }
        if (p.startsWith(root)) {
            p = p.substring(root.length());
        } else {
            p = CONTAINER_ROOT.matcher(p).replaceFirst("");
        }
        while (p.startsWith("./")) {
            p = p.substring(2);
        }
        return p;
    }
}
