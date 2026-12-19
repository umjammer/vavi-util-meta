/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.meta;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;


/**
 * Settings.
 * <pre>
 * ide.idea.sdk=27 (openjdk arm64)       # specified, "latest" (default) picks the newest JDK in IntelliJ's jdk.table.xml
 * maven.plugin.compiler=latest          # short name (artifactId w/o "maven-" and "-plugin")
 * maven.plugin.surefire=3.6.0           # specified
 * maven.plugin.org.codehaus.mojo:exec-maven-plugin=latest   # or groupId:artifactId
 * maven.dependency.com.google.code.gson:gson=2.11.0         # groupId:artifactId
 * meta.plugin.maven-plugins.explicitOnly=true               # ignore plugins without a property above, default false
 * meta.plugin.maven-dependency.explicitOnly=true            # ignore dependencies without a property above, default false
 * github.action.actions/checkout=v6     # specified, "latest" (default)
 *
 * dir.base=/Users/nsano/src/{java,vavi}
 * project.excludes=vavi-foo-bar,BazProject
 * project.plugin.excludes.github=vavi-foo-bar,xxx
 * </pre>
 * Values may be "latest" (the default when absent), "skip" (leave as is), or a specific value.
 * Trailing {@code # comments} after whitespace are ignored.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-01 nsano initial version <br>
 */
public class Config {

    public static final String LATEST = "latest";
    public static final String SKIP = "skip";

    /** a key before '=', containing unescaped ':' */
    private static final Pattern KEY_WITH_COLON = Pattern.compile("(?m)^[ \\t]*[^\\s#!=:\\\\][^\\s=:\\\\]*(?::[^\\s=:\\\\]+)+(?=[ \\t]*=)");

    private final Map<String, String> props = new TreeMap<>();

    public Config() {
    }

    public Config(Map<String, String> props) {
        props.forEach(this::set);
    }

    public static Config load(Path file) throws IOException {
        Properties p = new Properties();
        p.load(new StringReader(escapeColons(Files.readString(file, StandardCharsets.UTF_8))));
        Config config = new Config();
        p.stringPropertyNames().forEach(k -> config.set(k, p.getProperty(k)));
        return config;
    }

    /** {@link Properties} takes ':' as a separator also, escape it for keys like "maven.dependency.groupId:artifactId=..." */
    private static String escapeColons(String text) {
        return KEY_WITH_COLON.matcher(text).replaceAll(r -> Matcher.quoteReplacement(r.group().replace(":", "\\:")));
    }

    public void set(String key, String value) {
        props.put(key.trim(), stripComment(value));
    }

    /** removes " # comment" at the end of a value */
    static String stripComment(String value) {
        int i = 0;
        while ((i = value.indexOf('#', i)) >= 0) {
            if (i > 0 && Character.isWhitespace(value.charAt(i - 1))) {
                value = value.substring(0, i);
                break;
            }
            i++;
        }
        return value.trim();
    }

    public Optional<String> get(String key) {
        return Optional.ofNullable(props.get(key)).filter(s -> !s.isEmpty());
    }

    /** @return the value, {@link #LATEST} when absent */
    public String getOrLatest(String key) {
        return get(key).orElse(LATEST);
    }

    /**
     * @return false when absent
     * @throws IllegalArgumentException neither "true" nor "false", a typo must not change what gets updated
     */
    public boolean getBoolean(String key) {
        String value = get(key).orElse("false");
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException(key + " must be true or false: " + value);
        };
    }

    public List<String> getList(String key) {
        return get(key).map(Config::splitList).orElse(List.of());
    }

    static List<String> splitList(String value) {
        return Arrays.stream(value.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    /** @return base directories, shell like braces "{a,b}" are expanded */
    public List<Path> baseDirs() {
        return get("dir.base").stream()
                .flatMap(s -> expandBraces(s).stream())
                .flatMap(s -> splitList(s).stream())
                .map(s -> s.startsWith("~/") ? System.getProperty("user.home") + s.substring(1) : s)
                .distinct()
                .map(Path::of)
                .toList();
    }

    /** "a/{b,c}/d" -> ["a/b/d", "a/c/d"], nested braces are supported */
    static List<String> expandBraces(String s) {
        int open = s.indexOf('{');
        if (open < 0) return List.of(s);
        int depth = 0, close = -1;
        List<Integer> commas = new ArrayList<>();
        for (int i = open; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '{') depth++;
            else if (c == '}') {
                if (--depth == 0) { close = i; break; }
            } else if (c == ',' && depth == 1) commas.add(i);
        }
        if (close < 0) return List.of(s);
        String prefix = s.substring(0, open);
        String suffix = s.substring(close + 1);
        List<String> alternatives = new ArrayList<>();
        int start = open + 1;
        for (int comma : commas) {
            alternatives.add(s.substring(start, comma));
            start = comma + 1;
        }
        alternatives.add(s.substring(start, close));
        List<String> result = new ArrayList<>();
        for (String alt : alternatives) {
            result.addAll(expandBraces(prefix + alt + suffix));
        }
        return result;
    }

    /** project names excluded from all plugins */
    public Set<String> projectExcludes() {
        return Set.copyOf(getList("project.excludes"));
    }

    /** project names excluded from the plugin */
    public Set<String> projectExcludes(String plugin) {
        return Set.copyOf(getList("project.plugin.excludes." + plugin));
    }

    /** @return properties starting with the prefix, prefix removed */
    public Map<String, String> subset(String prefix) {
        return props.entrySet().stream().filter(e -> e.getKey().startsWith(prefix))
                .collect(Collectors.toMap(e -> e.getKey().substring(prefix.length()), Map.Entry::getValue, (a, b) -> b, TreeMap::new));
    }
}
