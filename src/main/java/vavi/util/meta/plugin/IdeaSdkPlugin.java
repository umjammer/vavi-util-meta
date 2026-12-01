/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.meta.plugin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import vavi.util.meta.Change;
import vavi.util.meta.Config;
import vavi.util.meta.MetaPlugin;
import vavi.util.meta.TextEdits;
import vavi.util.meta.Versions;


/**
 * Keeps the project SDK ({@code .idea/misc.xml} {@code project-jdk-name}) updated.
 * <p>
 * properties:
 * <ul>
 *  <li>{@code ide.idea.sdk=latest|skip|<sdk name>} e.g. {@code 27 (openjdk arm64)}.
 *      "latest" picks the JavaSDK having the greatest major version registered in IntelliJ IDEA,
 *      the same flavor (the part in parentheses) as the current one is preferred.</li>
 *  <li>{@code ide.idea.jdk.table=<path to jdk.table.xml>} default: the one of the newest IntelliJ IDEA config directory</li>
 * </ul>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-01 nsano initial version <br>
 */
public class IdeaSdkPlugin implements MetaPlugin {

    /** lists JavaSDK names registered in the IDE */
    @FunctionalInterface
    public interface SdkResolver {
        List<String> sdks() throws IOException;
    }

    /** reads IntelliJ IDEA's {@code options/jdk.table.xml} */
    public static class JdkTableSdkResolver implements SdkResolver {

        private final Path table;

        public JdkTableSdkResolver(Path table) {
            this.table = table;
        }

        @Override
        public List<String> sdks() throws IOException {
            if (table == null || !Files.isRegularFile(table)) {
                throw new IOException("jdk.table.xml not found, set ide.idea.jdk.table");
            }
            try {
                DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
                dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                Document doc = dbf.newDocumentBuilder().parse(table.toFile());
                NodeList jdks = doc.getElementsByTagName("jdk");
                List<String> result = new ArrayList<>();
                for (int i = 0; i < jdks.getLength(); i++) {
                    Element jdk = (Element) jdks.item(i);
                    String name = childValue(jdk, "name");
                    String type = childValue(jdk, "type");
                    if (name != null && "JavaSDK".equals(type)) result.add(name);
                }
                return result;
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException(table + ": " + e.getMessage(), e);
            }
        }

        private static String childValue(Element e, String tag) {
            NodeList l = e.getElementsByTagName(tag);
            return l.getLength() > 0 ? ((Element) l.item(0)).getAttribute("value") : null;
        }

        /** @return jdk.table.xml of the newest IntelliJ IDEA (IdeaIC / IntelliJIdea) config directory */
        public static Path defaultTable() {
            String home = System.getProperty("user.home");
            String os = System.getProperty("os.name").toLowerCase();
            Path base;
            if (os.contains("mac")) {
                base = Path.of(home, "Library", "Application Support", "JetBrains");
            } else if (os.contains("win")) {
                String appData = System.getenv("APPDATA");
                base = Path.of(appData != null ? appData : home, "JetBrains");
            } else {
                base = Path.of(home, ".config", "JetBrains");
            }
            if (!Files.isDirectory(base)) return null;
            Pattern dir = Pattern.compile("(?:IdeaIC|IntelliJIdea|IntelliJ)(\\d{4}\\.\\d+)");
            try (Stream<Path> s = Files.list(base)) {
                return s.filter(p -> dir.matcher(p.getFileName().toString()).matches())
                        .filter(p -> Files.isRegularFile(p.resolve("options/jdk.table.xml")))
                        .max(Comparator.comparing((Path p) -> {
                            Matcher m = dir.matcher(p.getFileName().toString());
                            m.matches();
                            return m.group(1);
                        }, Versions.COMPARATOR))
                        .map(p -> p.resolve("options/jdk.table.xml"))
                        .orElse(null);
            } catch (IOException e) {
                return null;
            }
        }
    }

    static final String NAME = "idea";

    private static final Pattern JDK_NAME = Pattern.compile(
            "<component\\s+name=\"ProjectRootManager\"[^>]*?\\sproject-jdk-name=\"([^\"]*)\"");
    private static final Pattern FLAVOR = Pattern.compile("\\(([^)]*)\\)");

    private SdkResolver resolver;
    private Config config = new Config();
    private List<String> sdks;

    public IdeaSdkPlugin() {
    }

    public IdeaSdkPlugin(SdkResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "keep .idea/misc.xml project SDK updated";
    }

    @Override
    public void init(Config config) {
        this.config = config;
        if (resolver == null) {
            resolver = new JdkTableSdkResolver(config.get("ide.idea.jdk.table").map(Path::of).orElseGet(JdkTableSdkResolver::defaultTable));
        }
    }

    @Override
    public List<Change> process(Path project, boolean dryRun) throws IOException {
        Path file = project.resolve(".idea/misc.xml");
        if (!Files.isRegularFile(file)) return List.of();
        Path rel = project.relativize(file);
        String target = "project sdk";
        String text = Files.readString(file, StandardCharsets.UTF_8);
        Matcher m = JDK_NAME.matcher(TextEdits.maskXmlComments(text));
        if (!m.find()) return List.of();
        String current = m.group(1);

        String wanted = config.getOrLatest("ide.idea.sdk");
        if (wanted.equals(Config.SKIP)) {
            return List.of(Change.skipped(NAME, project, rel, target, current, "skip by setting"));
        }
        String newName;
        if (wanted.equals(Config.LATEST)) {
            try {
                Optional<String> latest = latest(current);
                if (latest.isEmpty()) {
                    return List.of(Change.skipped(NAME, project, rel, target, current, "no JavaSDK registered"));
                }
                newName = latest.get();
                if (Versions.javaMajor(newName) <= Versions.javaMajor(current)) {
                    return List.of(Change.upToDate(NAME, project, rel, target, current));
                }
            } catch (IOException e) {
                return List.of(Change.error(NAME, project, rel, target, current, e.getMessage()));
            }
        } else {
            newName = wanted;
            if (newName.equals(current)) {
                return List.of(Change.upToDate(NAME, project, rel, target, current));
            }
        }
        if (!dryRun) {
            TextEdits edits = new TextEdits();
            edits.replace(m.start(1), m.end(1), xmlEscape(newName));
            Files.writeString(file, edits.apply(text), StandardCharsets.UTF_8);
        }
        return List.of(Change.updated(NAME, project, rel, target, current, newName));
    }

    /** the greatest major, same flavor as current preferred */
    Optional<String> latest(String current) throws IOException {
        if (sdks == null) sdks = resolver.sdks();
        int max = sdks.stream().mapToInt(Versions::javaMajor).max().orElse(-1);
        if (max < 0) return Optional.empty();
        List<String> candidates = sdks.stream().filter(s -> Versions.javaMajor(s) == max).toList();
        String flavor = flavor(current);
        return candidates.stream().filter(s -> flavor != null && flavor.equals(flavor(s))).findFirst()
                .or(() -> candidates.stream().findFirst());
    }

    private static String flavor(String name) {
        Matcher m = FLAVOR.matcher(name);
        return m.find() ? m.group(1) : null;
    }

    private static String xmlEscape(String s) {
        return s.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
    }
}
