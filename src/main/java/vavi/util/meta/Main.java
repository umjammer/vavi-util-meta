/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.meta;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import vavi.util.meta.Change.Status;


/**
 * Command line entry point.
 * <pre>
 * usage: vavi-util-meta [options] [project-dir ...]
 * </pre>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-01 nsano initial version <br>
 */
public class Main {

    static final String USAGE = """
            usage: vavi-util-meta [options] [project-dir ...]

            Keeps versions in many projects updated. Projects are the sub directories of
            "dir.base" in the config file, or the directories given as arguments.

            options:
              -c, --config FILE    properties file (default: ./meta.properties, then ~/.vavi-util-meta.properties)
              -p, --plugins LIST   comma separated plugins to run (default: all)
              -n, --dry-run        show what would change, do not write files
              -a, --all            report up-to-date items too
              -e, --explicit-only LIST
                                   comma separated plugins which update only artifacts having a property
                                   (maven-plugins: maven.plugin.*, maven-dependency: maven.dependency.*),
                                   no effect on other plugins
              -D key=value         override a property
              -l, --list           list plugins and exit
              -h, --help           show this help
            """;

    private final PrintStream out;
    private final List<MetaPlugin> available;

    Main(PrintStream out, List<MetaPlugin> available) {
        this.out = out;
        this.available = available;
    }

    public static void main(String[] args) throws Exception {
        List<MetaPlugin> plugins = ServiceLoader.load(MetaPlugin.class).stream().map(ServiceLoader.Provider::get).toList();
        try {
            System.exit(new Main(System.out, plugins).run(args));
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        }
    }

    /** @return exit code */
    int run(String[] args) throws IOException {
        Path configFile = null;
        List<String> selected = null;
        boolean dryRun = false;
        boolean all = false;
        Map<String, String> overrides = new LinkedHashMap<>();
        List<Path> projects = new ArrayList<>();

        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            switch (a) {
                case "-c", "--config" -> configFile = Path.of(requireArg(args, ++i, a));
                case "-p", "--plugins" -> selected = Config.splitList(requireArg(args, ++i, a));
                case "-n", "--dry-run" -> dryRun = true;
                case "-a", "--all" -> all = true;
                // plugins not supporting this (github, idea) just don't read the property
                case "-e", "--explicit-only" -> selectPlugins(Config.splitList(requireArg(args, ++i, a)))
                        .forEach(p -> overrides.put("meta.plugin." + p.name() + ".explicitOnly", "true"));
                case "-l", "--list" -> {
                    available.forEach(p -> out.printf("%-16s %s%n", p.name(), p.description()));
                    return 0;
                }
                case "-h", "--help" -> {
                    out.print(USAGE);
                    return 0;
                }
                default -> {
                    if (a.startsWith("-D")) {
                        String kv = a.length() > 2 ? a.substring(2) : requireArg(args, ++i, a);
                        int eq = kv.indexOf('=');
                        if (eq < 0) throw new IllegalArgumentException("-D needs key=value: " + kv);
                        overrides.put(kv.substring(0, eq), kv.substring(eq + 1));
                    } else if (a.startsWith("-")) {
                        throw new IllegalArgumentException("unknown option: " + a + "\n" + USAGE);
                    } else {
                        projects.add(Path.of(a));
                    }
                }
            }
        }

        Config config = loadConfig(configFile);
        overrides.forEach(config::set);

        List<MetaPlugin> plugins = selectPlugins(selected);
        for (MetaPlugin plugin : plugins) {
            plugin.init(config);
        }

        if (projects.isEmpty()) {
            projects = discover(config);
        }
        if (projects.isEmpty()) {
            out.println("no project, set dir.base in the config file or give project directories");
            return 1;
        }

        Set<String> excludes = config.projectExcludes();
        List<Change> changes = new ArrayList<>();
        int processed = 0;
        for (Path project : projects) {
            String name = project.toAbsolutePath().normalize().getFileName().toString();
            if (excludes.contains(name)) continue;
            processed++;
            System.err.printf("\r\033[K[%d/%d] %s", processed, projects.size(), name);
            for (MetaPlugin plugin : plugins) {
                if (config.projectExcludes(plugin.name()).contains(name)) continue;
                try {
                    changes.addAll(plugin.process(project, dryRun));
                } catch (IOException | RuntimeException e) {
                    changes.add(Change.error(plugin.name(), project, Path.of("."), "-", "", String.valueOf(e)));
                }
            }
        }
        System.err.print("\r\033[K");

        report(changes, processed, plugins, dryRun, all);
        return changes.stream().anyMatch(c -> c.status() == Status.ERROR) ? 2 : 0;
    }

    private static String requireArg(String[] args, int i, String option) {
        if (i >= args.length) throw new IllegalArgumentException(option + " needs an argument");
        return args[i];
    }

    static Config loadConfig(Path configFile) throws IOException {
        if (configFile != null) {
            return Config.load(configFile);
        }
        for (Path p : List.of(Path.of("meta.properties"), Path.of(System.getProperty("user.home"), ".vavi-util-meta.properties"))) {
            if (Files.isRegularFile(p)) return Config.load(p);
        }
        return new Config();
    }

    List<MetaPlugin> selectPlugins(List<String> names) {
        if (names == null) return available;
        List<MetaPlugin> result = new ArrayList<>();
        for (String n : names) {
            result.add(available.stream().filter(p -> p.name().equals(n)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("unknown plugin: " + n + ", available: " +
                            available.stream().map(MetaPlugin::name).collect(Collectors.joining(",")))));
        }
        return result;
    }

    /** sub directories of base dirs, hidden ones excluded */
    static List<Path> discover(Config config) throws IOException {
        List<Path> result = new ArrayList<>();
        for (Path base : config.baseDirs()) {
            if (!Files.isDirectory(base)) {
                System.err.println("not a directory, ignored: " + base);
                continue;
            }
            try (Stream<Path> s = Files.list(base)) {
                s.filter(Files::isDirectory)
                        .filter(p -> !p.getFileName().toString().startsWith("."))
                        .sorted()
                        .forEach(result::add);
            }
        }
        return result;
    }

    void report(List<Change> changes, int projects, List<MetaPlugin> plugins, boolean dryRun, boolean all) {
        Map<Path, List<Change>> byProject = changes.stream()
                .filter(c -> all || c.status() != Status.UP_TO_DATE)
                .collect(Collectors.groupingBy(Change::project, LinkedHashMap::new, Collectors.toList()));
        for (Map.Entry<Path, List<Change>> e : byProject.entrySet()) {
            out.println(e.getKey().toAbsolutePath().normalize().getFileName());
            List<Change> list = e.getValue();
            // column widths per project keep lines short
            int wPlugin = list.stream().mapToInt(c -> c.plugin().length()).max().orElse(0);
            int wFile = list.stream().mapToInt(c -> c.file().toString().length()).max().orElse(0);
            int wTarget = list.stream().mapToInt(c -> c.target().length()).max().orElse(0);
            String format = "  %-" + wPlugin + "s  %-" + wFile + "s  %-" + wTarget + "s  %s%n";
            for (Change c : list) {
                String value = switch (c.status()) {
                    case UPDATED -> c.from() + " -> " + c.to() + (dryRun ? "  (would update)" : "  (updated)");
                    case UP_TO_DATE -> c.from() + "  (up to date)";
                    case SKIPPED -> c.from() + "  (skipped: " + c.note() + ")";
                    case ERROR -> c.from() + "  (ERROR: " + c.note() + ")";
                };
                out.printf(format, c.plugin(), c.file(), c.target(), value);
            }
        }

        Map<Status, Long> counts = new EnumMap<>(Status.class);
        changes.forEach(c -> counts.merge(c.status(), 1L, Long::sum));
        long touched = changes.stream().filter(c -> c.status() == Status.UPDATED).map(Change::project).distinct().count();
        out.println();
        out.printf("%s%d projects checked by [%s]: %d %s in %d projects, %d up to date, %d skipped, %d errors%n",
                dryRun ? "(dry-run) " : "",
                projects,
                plugins.stream().map(MetaPlugin::name).collect(Collectors.joining(",")),
                counts.getOrDefault(Status.UPDATED, 0L), dryRun ? "to update" : "updated", touched,
                counts.getOrDefault(Status.UP_TO_DATE, 0L),
                counts.getOrDefault(Status.SKIPPED, 0L),
                counts.getOrDefault(Status.ERROR, 0L));
    }
}
