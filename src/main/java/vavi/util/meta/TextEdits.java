/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.meta;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Collects in-place replacements by offset so that untouched text keeps its formatting.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-01 nsano initial version <br>
 */
public class TextEdits {

    private record Edit(int start, int end, String text) {}

    private final List<Edit> edits = new ArrayList<>();

    public void replace(int start, int end, String text) {
        edits.add(new Edit(start, end, text));
    }

    public boolean isEmpty() {
        return edits.isEmpty();
    }

    public String apply(String source) {
        StringBuilder sb = new StringBuilder(source);
        edits.stream().sorted(Comparator.comparingInt(Edit::start).reversed())
                .forEach(e -> sb.replace(e.start, e.end, e.text));
        return sb.toString();
    }

    private static final Pattern XML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);

    /** replaces xml comments with spaces, offsets are kept */
    public static String maskXmlComments(String xml) {
        return mask(xml, XML_COMMENT);
    }

    /** replaces matched parts with spaces, offsets are kept */
    public static String mask(String text, Pattern pattern) {
        Matcher m = pattern.matcher(text);
        StringBuilder sb = new StringBuilder(text);
        while (m.find()) {
            for (int i = m.start(); i < m.end(); i++) {
                if (sb.charAt(i) != '\n' && sb.charAt(i) != '\r') sb.setCharAt(i, ' ');
            }
        }
        return sb.toString();
    }
}
