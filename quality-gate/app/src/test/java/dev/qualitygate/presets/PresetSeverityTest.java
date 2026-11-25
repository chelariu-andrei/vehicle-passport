package dev.qualitygate.presets;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

class PresetSeverityTest {

    private static final Path PRESETS = Path.of("../presets/default");

    private static Document parse(String file) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        return f.newDocumentBuilder().parse(PRESETS.resolve(file).toFile());
    }

    private static Element module(Document d, String name) {
        NodeList l = d.getElementsByTagName("module");
        for (int i = 0; i < l.getLength(); i++) {
            Element e = (Element) l.item(i);
            if (name.equals(e.getAttribute("name"))) {
                return e;
            }
        }
        throw new AssertionError("module not found: " + name);
    }

    private static String prop(Element module, String name) {
        NodeList l = module.getElementsByTagName("property");
        for (int i = 0; i < l.getLength(); i++) {
            Element e = (Element) l.item(i);
            if (name.equals(e.getAttribute("name"))) {
                return e.getAttribute("value");
            }
        }
        return null;
    }

    @Test
    void checkstyleGatingRules() throws Exception {
        Document d = parse("checkstyle.xml");
        assertThat(prop(module(d, "MethodLength"), "max")).isEqualTo("80");
        assertThat(prop(module(d, "ParameterNumber"), "max")).isEqualTo("7");
        assertThat(prop(module(d, "CyclomaticComplexity"), "max")).isEqualTo("15");
        for (String n : new String[] {"TypeName", "MethodName", "ConstantName", "MemberName", "PackageName",
            "MethodLength", "ParameterNumber", "CyclomaticComplexity", "AvoidStarImport", "IllegalImport",
            "EmptyCatchBlock", "EqualsHashCode", "MissingSwitchDefault"}) {
            assertThat(prop(module(d, n), "severity")).as(n).isEqualTo("error");
        }
        assertThat(prop(module(d, "Checker"), "severity")).isEqualTo("warning");
    }

    @Test
    void checkstyleExcludesFormattingRules() throws Exception {
        Document d = parse("checkstyle.xml");
        NodeList l = d.getElementsByTagName("module");
        for (String n : new String[] {"Indentation", "LineLength", "WhitespaceAround", "WhitespaceAfter",
            "NoWhitespaceBefore", "GenericWhitespace", "OperatorWrap", "LeftCurly", "RightCurly",
            "FileTabCharacter"}) {
            for (int i = 0; i < l.getLength(); i++) {
                assertThat(((Element) l.item(i)).getAttribute("name")).isNotEqualTo(n);
            }
        }
    }

    @Test
    void pmdPriorities() throws Exception {
        Document d = parse("pmd-ruleset.xml");
        NodeList refs = d.getElementsByTagName("rule");
        int high = 0;
        int low = 0;
        for (int i = 0; i < refs.getLength(); i++) {
            Element r = (Element) refs.item(i);
            String ref = r.getAttribute("ref");
            if (ref.contains("/errorprone.xml/") || ref.contains("/bestpractices.xml/")) {
                high++;
                assertThat(priority(r)).as(ref).isEqualTo("2");
            }
            if (ref.contains("/codestyle.xml/") || ref.contains("/design.xml/")) {
                low++;
                assertThat(priority(r)).as(ref).isEqualTo("3");
            }
        }
        assertThat(high).isPositive();
        assertThat(low).isPositive();
    }

    private static String priority(Element rule) {
        NodeList l = rule.getElementsByTagName("priority");
        return l.getLength() == 0 ? null : l.item(0).getTextContent().trim();
    }
}
