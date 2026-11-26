package com.nakazawa.realtimeibibp;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.*;

public class TaskDefaultsTest {
    private static final Path CONTRACT = Paths.get(
            "/Users/nakazawa/Desktop/Nozawa_Lab/RealTime-IBI&BP/Analysis/measurement/console/contracts/task_defaults.json");

    @Test
    public void androidStringsMatchFrozenDefaults() throws Exception {
        String defaults = new String(Files.readAllBytes(CONTRACT), StandardCharsets.UTF_8);
        Path stringsFile = Paths.get("src/main/res/values/strings.xml");
        NodeList nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(stringsFile.toFile()).getElementsByTagName("string");
        Map<String, String> strings = new HashMap<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            Element string = (Element) nodes.item(i);
            strings.put(string.getAttribute("name"), string.getTextContent());
        }

        String phases = flatObject(defaults, "phases");
        for (String phase : new String[] {"placement", "rest", "complete"}) {
            assertEquals("phase " + phase, value(phases, phase), strings.get("phase_" + phase));
        }
        for (String task : new String[] {"handgrip", "cold_pressor"}) {
            String builtIn = flatObject(defaults, task);
            assertEquals(value(builtIn, "label"), strings.get("task_" + task + "_label"));
            assertEquals(value(builtIn, "task_text"), strings.get("task_" + task + "_text"));
            assertEquals(value(builtIn, "recovery_text"), strings.get("task_" + task + "_recovery"));
        }
        String custom = flatObject(defaults, "custom");
        assertEquals(value(custom, "label"), strings.get("task_custom_label"));
        assertEquals(TaskSelection.MAX_CHARS,
                Integer.parseInt(match(custom, "\"max_chars\"\\s*:\\s*(\\d+)")));
    }

    // The frozen sections are flat objects containing literal Unicode instructions.
    private static String flatObject(String json, String key) {
        return match(json, Pattern.quote('"' + key + '"') + "\\s*:\\s*\\{([^{}]*)}");
    }

    private static String value(String object, String key) {
        return match(object, Pattern.quote('"' + key + '"') + "\\s*:\\s*\"([^\"\\\\]*)\"");
    }

    private static String match(String input, String pattern) {
        Matcher matcher = Pattern.compile(pattern).matcher(input);
        assertTrue("Missing contract value for " + pattern, matcher.find());
        return matcher.group(1);
    }
}
