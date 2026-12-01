/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.meta.plugin;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import vavi.util.meta.Change;
import vavi.util.meta.Config;
import vavi.util.meta.MetaPlugin;
import vavi.util.meta.TextEdits;
import vavi.util.meta.Versions;


/**
 * Keeps {@code uses: owner/repo@ref} in {@code .github/**.yml} updated.
 * <p>
 * The precision of the current ref is kept: {@code @v4} becomes {@code @v6},
 * {@code @v2.7.0} becomes {@code @v3.1.2}. Only refs that exist as tags are used.
 * Commit sha pins and branches are skipped.
 * <p>
 * properties: {@code github.action.<owner>/<repo>=latest|skip|<ref>}
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-01 nsano initial version <br>
 */
public class GitHubActionsPlugin implements MetaPlugin {

    /** lists tag names of a github repository "owner/repo" */
    @FunctionalInterface
    public interface TagResolver {
        List<String> tags(String repo) throws IOException;
    }

    /** uses {@code git ls-remote}, no api rate limit, no token needed for public repos */
    public static class GitLsRemoteTagResolver implements TagResolver {
        @Override
        public List<String> tags(String repo) throws IOException {
            ProcessBuilder pb = new ProcessBuilder("git", "ls-remote", "--tags", "--refs", "https://github.com/" + repo + ".git");
            pb.environment().put("GIT_TERMINAL_PROMPT", "0");
            pb.redirectErrorStream(true);
            Process p = pb.start();
            List<String> tags = new ArrayList<>();
            List<String> lines = new ArrayList<>();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    lines.add(line);
                    int i = line.indexOf("refs/tags/");
                    if (i >= 0) tags.add(line.substring(i + "refs/tags/".length()));
                }
            }
            try {
                if (!p.waitFor(60, TimeUnit.SECONDS)) {
                    p.destroyForcibly();
                    throw new IOException("git ls-remote timeout: " + repo);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException(e);
            }
            if (p.exitValue() != 0) {
                throw new IOException("git ls-remote failed: " + repo + ": " + String.join(" ", lines).trim());
            }
            return tags;
        }
    }

    static final String NAME = "github";

    /** group 1: prefix, 2: owner/repo, 3: sub path, 4: ref */
    static final Pattern USES = Pattern.compile(
            "^([ \\t]*(?:-[ \\t]*)?uses:[ \\t]*[\"']?)([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+)(/[^@\\s\"'#]*)?@([^\\s\"'#]+)",
            Pattern.MULTILINE);

    private static final Pattern SHA = Pattern.compile("[0-9a-f]{40}");
    private static final Pattern NUMERIC_REF = Pattern.compile("(v?)(\\d+(?:\\.\\d+)*)");

    private final TagResolver resolver;
    private final Map<String, Object> cache = new ConcurrentHashMap<>();
    private Config config = new Config();

    public GitHubActionsPlugin() {
        this(new GitLsRemoteTagResolver());
    }

    public GitHubActionsPlugin(TagResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "keep .github/**/*.yml action versions (uses: owner/repo@ref) updated";
    }

    @Override
    public void init(Config config) {
        this.config = config;
    }

    @Override
    public List<Change> process(Path project, boolean dryRun) throws IOException {
        Path dir = project.resolve(".github");
        if (!Files.isDirectory(dir)) return List.of();
        List<Path> files;
        try (Stream<Path> s = Files.walk(dir)) {
            files = s.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().matches(".*\\.ya?ml"))
                    .sorted().toList();
        }
        List<Change> changes = new ArrayList<>();
        for (Path file : files) {
            changes.addAll(processFile(project, file, dryRun));
        }
        return changes;
    }

    List<Change> processFile(Path project, Path file, boolean dryRun) throws IOException {
        Path rel = project.relativize(file);
        String text = Files.readString(file, StandardCharsets.UTF_8);
        TextEdits edits = new TextEdits();
        List<Change> changes = new ArrayList<>();
        Matcher m = USES.matcher(text);
        while (m.find()) {
            String repo = m.group(2);
            String target = repo + (m.group(3) != null ? m.group(3) : "");
            String ref = m.group(4);
            String wanted = config.getOrLatest("github.action." + repo);
            if (wanted.equals(Config.SKIP)) {
                changes.add(Change.skipped(NAME, project, rel, target, ref, "skip by setting"));
                continue;
            }
            String newRef;
            if (wanted.equals(Config.LATEST)) {
                if (SHA.matcher(ref).matches()) {
                    changes.add(Change.skipped(NAME, project, rel, target, ref, "pinned by sha"));
                    continue;
                }
                Matcher rm = NUMERIC_REF.matcher(ref);
                if (!rm.matches()) {
                    changes.add(Change.skipped(NAME, project, rel, target, ref, "not a version"));
                    continue;
                }
                try {
                    Optional<String> latest = latest(repo, rm.group(1), rm.group(2).split("\\.").length);
                    if (latest.isEmpty()) {
                        changes.add(Change.skipped(NAME, project, rel, target, ref, "no tag found"));
                        continue;
                    }
                    newRef = latest.get();
                    if (Versions.COMPARATOR.compare(newRef, ref) <= 0) {
                        changes.add(Change.upToDate(NAME, project, rel, target, ref));
                        continue;
                    }
                } catch (IOException e) {
                    changes.add(Change.error(NAME, project, rel, target, ref, e.getMessage()));
                    continue;
                }
            } else {
                newRef = wanted;
                if (newRef.equals(ref)) {
                    changes.add(Change.upToDate(NAME, project, rel, target, ref));
                    continue;
                }
            }
            edits.replace(m.start(4), m.end(4), newRef);
            changes.add(Change.updated(NAME, project, rel, target, ref, newRef));
        }
        if (!dryRun && !edits.isEmpty()) {
            Files.writeString(file, edits.apply(text), StandardCharsets.UTF_8);
        }
        return changes;
    }

    /** @return the greatest release tag having the same "v" prefix and the same number of components */
    @SuppressWarnings("unchecked")
    Optional<String> latest(String repo, String prefix, int components) throws IOException {
        Object cached = cache.computeIfAbsent(repo, k -> {
            try {
                return resolver.tags(k);
            } catch (IOException e) {
                return e;
            }
        });
        if (cached instanceof IOException e) throw e;
        return ((List<String>) cached).stream()
                .filter(t -> {
                    Matcher m = NUMERIC_REF.matcher(t);
                    return m.matches() && m.group(1).equals(prefix) && m.group(2).split("\\.").length == components;
                })
                .max(Versions.COMPARATOR);
    }
}
