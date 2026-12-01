/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.meta;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Version string utilities.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-01 nsano initial version <br>
 */
public final class Versions {

    private Versions() {
    }

    /** qualifiers meaning "not a release" */
    private static final Set<String> PRE_RELEASE = Set.of(
            "alpha", "a", "beta", "b", "rc", "cr", "m", "milestone", "snapshot",
            "preview", "ea", "pre", "dev", "next", "canary", "incubating");

    private static final Pattern TOKEN = Pattern.compile("\\d+|[A-Za-z]+");

    /** splits "v3.0.0-M1" into ["3", "0", "0", "m", "1"] */
    static List<String> tokens(String version) {
        String v = version.startsWith("v") || version.startsWith("V") ? version.substring(1) : version;
        List<String> result = new ArrayList<>();
        Matcher m = TOKEN.matcher(v);
        while (m.find()) {
            result.add(m.group().toLowerCase(Locale.ROOT));
        }
        return result;
    }

    /** @return true when the version has a pre-release qualifier like alpha, beta, rc, M1, SNAPSHOT */
    public static boolean isPreRelease(String version) {
        return tokens(version).stream().anyMatch(PRE_RELEASE::contains);
    }

    /** natural version order, missing components count as 0 */
    public static final Comparator<String> COMPARATOR = (a, b) -> {
        List<String> ta = tokens(a);
        List<String> tb = tokens(b);
        int n = Math.max(ta.size(), tb.size());
        for (int i = 0; i < n; i++) {
            String x = i < ta.size() ? ta.get(i) : "0";
            String y = i < tb.size() ? tb.get(i) : "0";
            boolean nx = Character.isDigit(x.charAt(0));
            boolean ny = Character.isDigit(y.charAt(0));
            int c;
            if (nx && ny) {
                c = new java.math.BigInteger(x).compareTo(new java.math.BigInteger(y));
            } else if (nx) {
                c = 1; // number > qualifier
            } else if (ny) {
                c = -1;
            } else {
                c = x.compareTo(y);
            }
            if (c != 0) return c;
        }
        return 0;
    };

    /** @return the greatest release (non pre-release) version */
    public static Optional<String> latestRelease(Collection<String> versions) {
        return versions.stream().filter(v -> !isPreRelease(v)).max(COMPARATOR);
    }

    /** "1.8" -> 8, "27 (openjdk arm64)" -> 27, otherwise -1 */
    public static int javaMajor(String s) {
        Matcher m = Pattern.compile("^\\s*(\\d+)(?:\\.(\\d+))?").matcher(s);
        if (!m.find()) return -1;
        int major = Integer.parseInt(m.group(1));
        if (major == 1 && m.group(2) != null) {
            major = Integer.parseInt(m.group(2));
        }
        return major;
    }
}
