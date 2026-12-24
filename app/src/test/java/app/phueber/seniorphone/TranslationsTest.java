package app.phueber.seniorphone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * The languages' texts. German is complete; the others hold only what the
 * senior sees, the same texts in each, and the helper's texts appear in
 * English. Lint cannot tell the two apart (MissingTranslation is off for it),
 * so this test does. The same class in every Senior app.
 */
public class TranslationsTest {
    private static final String[] SENIOR_ONLY = {"fr", "it", "pt-rPT", "es", "nl"};
    private static final Pattern PLACEHOLDER = Pattern.compile("%(?:\\d\\$)?[ds]|%%");

    /** Name to text, a plural's forms joined; without translatable="false". */
    private static Map<String, List<String>> texts(String dir) throws Exception {
        Map<String, List<String>> out = new TreeMap<>();
        File[] files = new File("src/main/res/" + dir).listFiles((d, n) -> n.endsWith(".xml"));
        assertTrue(dir + " is missing", files != null && files.length > 0);
        for (File f : files) {
            NodeList all = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f)
                    .getDocumentElement().getChildNodes();
            for (int i = 0; i < all.getLength(); i++) {
                if (!(all.item(i) instanceof Element)) continue;
                Element e = (Element) all.item(i);
                String tag = e.getTagName();
                if (!tag.equals("string") && !tag.equals("plurals") && !tag.equals("string-array")) continue;
                if (e.getAttribute("translatable").equals("false")) continue;
                List<String> t = new ArrayList<>();
                if (tag.equals("string")) t.add(e.getTextContent());
                for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
                    if (n instanceof Element && n.getNodeName().equals("item")) t.add(n.getTextContent());
                }
                out.put(e.getAttribute("name"), t);
            }
        }
        return out;
    }

    private static List<String> placeholders(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = PLACEHOLDER.matcher(text);
        while (m.find()) out.add(m.group());
        Collections.sort(out);
        return out;
    }

    private static void assertFits(String lang, Map<String, List<String>> english, String name, List<String> texts) {
        assertTrue(lang + ": no English text " + name, english.containsKey(name));
        List<String> en = english.get(name);
        for (String t : texts) {
            assertFalse(lang + ": empty " + name, t.trim().isEmpty());
            assertEquals(lang + ": placeholders of " + name,
                    placeholders(en.get(en.size() - 1)), placeholders(t));
        }
    }

    @Test public void germanIsComplete() throws Exception {
        Map<String, List<String>> en = texts("values"), de = texts("values-de");
        assertEquals(en.keySet(), de.keySet());
    }

    @Test public void theSeniorsTextsAreTheSameInEveryLanguage() throws Exception {
        Map<String, List<String>> en = texts("values");
        Map<String, List<String>> first = texts("values-" + SENIOR_ONLY[0]);
        for (String lang : SENIOR_ONLY) {
            Map<String, List<String>> t = texts("values-" + lang);
            assertEquals(lang, first.keySet(), t.keySet());
            for (Map.Entry<String, List<String>> e : t.entrySet()) assertFits(lang, en, e.getKey(), e.getValue());
        }
    }
}
