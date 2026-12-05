/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.meta.plugin;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

import vavi.util.meta.Change;
import vavi.util.meta.Config;
import vavi.util.meta.MetaPlugin;
import vavi.util.meta.TextEdits;
import vavi.util.meta.Versions;


/**
 * Keeps {@code <plugin>} versions in {@code pom.xml} updated.
 * <p>
 * Plugins without a version (inherited) are ignored, versions given by a property ({@code ${...}}) are skipped.
 * Sub modules ({@code <modules><module>}, also in profiles, and maven 4 {@code <subprojects><subproject>})
 * are followed recursively.
 * "latest" never downgrades and ignores pre-releases (alpha, beta, M1, RC, ...).
 * <p>
 * properties:
 * <ul>
 *  <li>{@code maven.plugin.<short name>=latest|skip|<version>}, short name is the artifactId
 *      without "maven-" and "-plugin", e.g. {@code compiler}, {@code surefire}, {@code jacoco}</li>
 *  <li>{@code maven.plugin.<groupId>:<artifactId>=...} has priority over the short name</li>
 *  <li>{@code maven.repository.urls} comma separated, tried in order, default {@code https://repo.maven.apache.org/maven2}</li>
 * </ul>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-01 nsano initial version <br>
 */
public class MavenPluginsPlugin implements MetaPlugin {

    /** lists all versions of an artifact */
    @FunctionalInterface
    public interface VersionResolver {
        List<String> versions(String groupId, String artifactId) throws IOException;
    }

    /** reads {@code maven-metadata.xml} of maven repositories, the first one found is used */
    public static class MavenMetadataResolver implements VersionResolver {

        private final List<String> baseUrls;
        private final HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(20))
                .build();

        public MavenMetadataResolver(List<String> baseUrls) {
            this.baseUrls = baseUrls.stream().map(u -> u.endsWith("/") ? u : u + "/").toList();
        }

        @Override
        public List<String> versions(String groupId, String artifactId) throws IOException {
            IOException last = null;
            for (String baseUrl : baseUrls) {
                try {
                    return versions(baseUrl, groupId, artifactId);
                } catch (IOException e) {
                    last = e;
                }
            }
            throw last != null ? last : new IOException("no repository");
        }

        private List<String> versions(String baseUrl, String groupId, String artifactId) throws IOException {
            URI uri = URI.create(baseUrl + groupId.replace('.', '/') + "/" + artifactId + "/maven-metadata.xml");
            try {
                HttpResponse<byte[]> res = client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30)).GET().build(),
                        HttpResponse.BodyHandlers.ofByteArray());
                if (res.statusCode() != 200) {
                    throw new IOException("HTTP " + res.statusCode() + ": " + uri);
                }
                DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
                dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                Document doc = dbf.newDocumentBuilder().parse(new ByteArrayInputStream(res.body()));
                NodeList l = doc.getElementsByTagName("version");
                List<String> versions = new ArrayList<>();
                for (int i = 0; i < l.getLength(); i++) {
                    versions.add(l.item(i).getTextContent().trim());
                }
                return versions;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException(e);
            } catch (IOException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException(uri + ": " + e.getMessage(), e);
            }
        }
    }

    static final String NAME = "maven";

    private static final Pattern PLUGIN = Pattern.compile("<plugin>(.*?)</plugin>", Pattern.DOTALL);
    /** plugin coordinates come before these */
    private static final Pattern HEAD_END = Pattern.compile("<(?:configuration|executions|dependencies|goals|inherited|extensions)\\b");
    private static final Pattern GROUP_ID = Pattern.compile("<groupId>\\s*([^<]*?)\\s*</groupId>");
    private static final Pattern ARTIFACT_ID = Pattern.compile("<artifactId>\\s*([^<]*?)\\s*</artifactId>");
    private static final Pattern VERSION = Pattern.compile("<version>\\s*([^<]*?)\\s*</version>");
    private static final Pattern MODULE = Pattern.compile("<(module|subproject)>\\s*([^<]*?)\\s*</\\1>");

    private VersionResolver resolver;
    private Config config = new Config();
    private final Map<String, Object> cache = new ConcurrentHashMap<>();

    public MavenPluginsPlugin() {
    }

    public MavenPluginsPlugin(VersionResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "keep pom.xml plugin versions updated";
    }

    @Override
    public void init(Config config) {
        this.config = config;
        if (resolver == null) {
            List<String> urls = config.getList("maven.repository.urls");
            resolver = new MavenMetadataResolver(urls.isEmpty() ? List.of("https://repo.maven.apache.org/maven2") : urls);
        }
    }

    /** "maven-compiler-plugin" -> "compiler", "jacoco-maven-plugin" -> "jacoco" */
    static String shortName(String artifactId) {
        String s = artifactId;
        if (s.endsWith("-plugin")) s = s.substring(0, s.length() - "-plugin".length());
        if (s.startsWith("maven-")) s = s.substring("maven-".length());
        if (s.endsWith("-maven")) s = s.substring(0, s.length() - "-maven".length());
        return s;
    }

    @Override
    public List<Change> process(Path project, boolean dryRun) throws IOException {
        Path root = project.resolve("pom.xml");
        if (!Files.isRegularFile(root)) return List.of();
        List<Change> changes = new ArrayList<>();
        for (Path file : poms(root)) {
            changes.addAll(process(project, file, dryRun));
        }
        return changes;
    }

    /**
     * Collects the pom and its sub modules' poms recursively, depth first, the given pom comes first.
     * A module is a directory containing pom.xml or a pom file itself, missing ones are ignored.
     */
    static List<Path> poms(Path root) throws IOException {
        Set<Path> result = new LinkedHashSet<>();
        Deque<Path> stack = new ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            Path pom = stack.pop().toAbsolutePath().normalize();
            if (!result.add(pom)) continue; // cycle or duplicated
            String masked = TextEdits.maskXmlComments(Files.readString(pom, StandardCharsets.UTF_8));
            List<Path> modules = new ArrayList<>();
            Matcher mm = MODULE.matcher(masked);
            while (mm.find()) {
                String name = mm.group(2);
                if (name.isEmpty() || name.contains("${")) continue;
                Path p = pom.getParent().resolve(name);
                if (Files.isDirectory(p)) p = p.resolve("pom.xml");
                if (Files.isRegularFile(p)) modules.add(p);
            }
            for (int i = modules.size() - 1; i >= 0; i--) stack.push(modules.get(i)); // keep declared order
        }
        return new ArrayList<>(result);
    }

    /** processes one pom file */
    private List<Change> process(Path project, Path file, boolean dryRun) throws IOException {
        Path rel = project.toAbsolutePath().normalize().relativize(file);
        String text = Files.readString(file, StandardCharsets.UTF_8);
        String masked = TextEdits.maskXmlComments(text);
        TextEdits edits = new TextEdits();
        List<Change> changes = new ArrayList<>();

        Matcher pm = PLUGIN.matcher(masked);
        while (pm.find()) {
            int start = pm.start(1);
            String body = pm.group(1);
            Matcher he = HEAD_END.matcher(body);
            String head = he.find() ? body.substring(0, he.start()) : body;

            Matcher am = ARTIFACT_ID.matcher(head);
            if (!am.find()) continue;
            String artifactId = am.group(1);
            Matcher gm = GROUP_ID.matcher(head);
            String groupId = gm.find() ? gm.group(1) : "org.apache.maven.plugins";
            Matcher vm = VERSION.matcher(head);
            if (!vm.find()) continue; // version managed elsewhere
            String version = vm.group(1);
            String target = groupId.equals("org.apache.maven.plugins") ? artifactId : groupId + ":" + artifactId;

            String wanted = config.get("maven.plugin." + groupId + ":" + artifactId)
                    .orElse(config.getOrLatest("maven.plugin." + shortName(artifactId)));
            if (wanted.equals(Config.SKIP)) {
                changes.add(Change.skipped(NAME, project, rel, target, version, "skip by setting"));
                continue;
            }
            if (version.contains("${")) {
                changes.add(Change.skipped(NAME, project, rel, target, version, "version by property"));
                continue;
            }
            String newVersion;
            if (wanted.equals(Config.LATEST)) {
                try {
                    Optional<String> latest = latest(groupId, artifactId);
                    if (latest.isEmpty()) {
                        changes.add(Change.skipped(NAME, project, rel, target, version, "no release found"));
                        continue;
                    }
                    newVersion = latest.get();
                    if (Versions.COMPARATOR.compare(newVersion, version) <= 0) {
                        changes.add(Change.upToDate(NAME, project, rel, target, version));
                        continue;
                    }
                } catch (IOException e) {
                    changes.add(Change.error(NAME, project, rel, target, version, e.getMessage()));
                    continue;
                }
            } else {
                newVersion = wanted;
                if (newVersion.equals(version)) {
                    changes.add(Change.upToDate(NAME, project, rel, target, version));
                    continue;
                }
            }
            edits.replace(start + vm.start(1), start + vm.end(1), newVersion);
            changes.add(Change.updated(NAME, project, rel, target, version, newVersion));
        }
        if (!dryRun && !edits.isEmpty()) {
            Files.writeString(file, edits.apply(text), StandardCharsets.UTF_8);
        }
        return changes;
    }

    @SuppressWarnings("unchecked")
    Optional<String> latest(String groupId, String artifactId) throws IOException {
        Object cached = cache.computeIfAbsent(groupId + ":" + artifactId, k -> {
            try {
                return resolver.versions(groupId, artifactId);
            } catch (IOException e) {
                return e;
            }
        });
        if (cached instanceof IOException e) throw e;
        return Versions.latestRelease((List<String>) cached);
    }
}
