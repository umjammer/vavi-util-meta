/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.meta.plugin;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vavi.util.meta.Change;
import vavi.util.meta.Change.Status;
import vavi.util.meta.Config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


class PluginsTest {

    static final String WORKFLOW = """
            jobs:
              build:
                steps:
                - uses: actions/checkout@v4
                - name: Init
                  uses: github/codeql-action/init@v3
                # - uses: actions/checkout@v1
                - uses: "actions/setup-java@v5.0.0"
                - uses: actions/cache@3d3c42e5aac5ba805825da76410c181273ba90b1 # v4
                - uses: ./local-action
            """;

    static final Map<String, List<String>> TAGS = Map.of(
            "actions/checkout", List.of("v4", "v5", "v6", "v6.0.0", "v7", "v7.0.1", "v8-beta"),
            "github/codeql-action", List.of("v3", "v4", "v4.1.0"),
            "actions/setup-java", List.of("v5", "v5.0.0", "v5.1.2", "v5.10.0"),
            "actions/cache", List.of("v5"));

    @Test
    void github(@TempDir Path project) throws Exception {
        Path file = Files.createDirectories(project.resolve(".github/workflows")).resolve("maven.yml");
        Files.writeString(file, WORKFLOW);
        GitHubActionsPlugin plugin = new GitHubActionsPlugin(TAGS::get);
        plugin.init(new Config());

        List<Change> dry = plugin.process(project, true);
        assertEquals(WORKFLOW, Files.readString(file), "dry-run must not write");
        assertEquals(3, dry.stream().filter(c -> c.status() == Status.UPDATED).count());

        plugin.process(project, false);
        String result = Files.readString(file);
        assertTrue(result.contains("- uses: actions/checkout@v7\n"), result);
        assertTrue(result.contains("uses: github/codeql-action/init@v4\n"), result);
        assertTrue(result.contains("# - uses: actions/checkout@v1\n"), result);
        assertTrue(result.contains("\"actions/setup-java@v5.10.0\""), result);
        assertTrue(result.contains("actions/cache@3d3c42e5aac5ba805825da76410c181273ba90b1 # v4"), result);
    }

    @Test
    void githubSpecified(@TempDir Path project) throws Exception {
        Path file = Files.createDirectories(project.resolve(".github/workflows")).resolve("maven.yml");
        Files.writeString(file, WORKFLOW);
        GitHubActionsPlugin plugin = new GitHubActionsPlugin(TAGS::get);
        plugin.init(new Config(Map.of("github.action.actions/checkout", "v6", "github.action.github/codeql-action", "skip")));
        plugin.process(project, false);
        String result = Files.readString(file);
        assertTrue(result.contains("- uses: actions/checkout@v6\n"), result);
        assertTrue(result.contains("uses: github/codeql-action/init@v3\n"), result);
    }

    static final String POM = """
            <project>
              <build>
                <plugins>
                  <plugin>
                    <groupId>org.apache.maven.plugins</groupId>
                    <artifactId>maven-compiler-plugin</artifactId>
                    <version>3.12.1</version>
                    <configuration><release>26</release></configuration>
                  </plugin>
                  <plugin>
                    <artifactId>maven-surefire-plugin</artifactId>
                    <version>3.2.5</version>
                    <dependencies>
                      <dependency>
                        <groupId>foo</groupId>
                        <artifactId>bar</artifactId>
                        <version>1.0</version>
                      </dependency>
                    </dependencies>
                  </plugin>
                  <!--
                  <plugin>
                    <artifactId>maven-source-plugin</artifactId>
                    <version>1.0</version>
                  </plugin>
                  -->
                  <plugin>
                    <groupId>org.codehaus.mojo</groupId>
                    <artifactId>exec-maven-plugin</artifactId>
                    <version>${exec.version}</version>
                  </plugin>
                  <plugin>
                    <artifactId>maven-jar-plugin</artifactId>
                  </plugin>
                </plugins>
              </build>
            </project>
            """;

    @Test
    void maven(@TempDir Path project) throws Exception {
        Path file = project.resolve("pom.xml");
        Files.writeString(file, POM);
        Map<String, List<String>> versions = Map.of(
                "maven-compiler-plugin", List.of("3.12.1", "3.16.0", "4.0.0-beta-5"),
                "maven-surefire-plugin", List.of("3.2.5", "3.6.1"));
        MavenPluginsPlugin plugin = new MavenPluginsPlugin((g, a) -> {
            if (!versions.containsKey(a)) throw new IOException("not found: " + a);
            return versions.get(a);
        });
        plugin.init(new Config(Map.of("maven.plugin.surefire", "3.6.0")));
        List<Change> changes = plugin.process(project, false);
        String result = Files.readString(file);
        assertTrue(result.contains("<version>3.16.0</version>"), result);
        assertTrue(result.contains("<version>3.6.0</version>"), result);
        // plugin dependency and commented out plugin are untouched
        assertEquals(2, result.split("<version>1\\.0</version>", -1).length - 1, result);
        assertTrue(result.contains("<version>${exec.version}</version>"), result);
        assertEquals(2, changes.stream().filter(c -> c.status() == Status.UPDATED).count());
        assertEquals(1, changes.stream().filter(c -> c.status() == Status.SKIPPED).count());
        assertEquals(0, changes.stream().filter(c -> c.status() == Status.ERROR).count());
    }

    static final String DEPENDENCIES = """
            <project>
              <dependencyManagement>
                <dependencies>
                  <dependency>
                    <groupId>org</groupId>
                    <artifactId>bom</artifactId>
                    <version>5.0</version>
                  </dependency>
                </dependencies>
              </dependencyManagement>
              <build><plugins><plugin>
                <artifactId>maven-surefire-plugin</artifactId>
                <version>1.0</version>
                <dependencies>
                  <dependency>
                    <groupId>org</groupId>
                    <artifactId>up</artifactId>
                    <version>1.1</version>
                  </dependency>
                </dependencies>
              </plugin></plugins></build>
              <dependencies>
                  <dependency>
                    <groupId>org</groupId>
                    <artifactId>up</artifactId>
                    <exclusions><exclusion><groupId>x</groupId><artifactId>y</artifactId></exclusion></exclusions>
                    <version>1.2</version>
                  </dependency>
                  <dependency>
                    <groupId>org</groupId>
                    <artifactId>fixed</artifactId>
                    <version>1.3</version>
                  </dependency>
                  <dependency>
                    <groupId>org</groupId>
                    <artifactId>skip</artifactId>
                    <version>1.4</version>
                  </dependency>
                  <dependency>
                    <groupId>org</groupId>
                    <artifactId>prop</artifactId>
                    <version>${v}</version>
                  </dependency>
                  <dependency>
                    <groupId>org</groupId>
                    <artifactId>range</artifactId>
                    <version>[1,2)</version>
                  </dependency>
                  <dependency>
                    <groupId>org</groupId>
                    <artifactId>newer</artifactId>
                    <version>9.0-SNAPSHOT</version>
                  </dependency>
                  <dependency>
                    <groupId>org</groupId>
                    <artifactId>missing</artifactId>
                    <version>1.5</version>
                  </dependency>
                <!--
                  <dependency>
                    <groupId>org</groupId>
                    <artifactId>up</artifactId>
                    <version>1.6</version>
                  </dependency>
                -->
                  <dependency>
                    <groupId>org</groupId>
                    <artifactId>managed</artifactId>
                  </dependency>
              </dependencies>
            </project>
            """;

    @Test
    void mavenDependencies(@TempDir Path project) throws Exception {
        Path file = project.resolve("pom.xml");
        Files.writeString(file, DEPENDENCIES);
        MavenDependenciesPlugin plugin = new MavenDependenciesPlugin((g, a) -> {
            if (a.equals("missing")) throw new IOException("not found: " + a);
            return List.of("1.0", "8.0", "9.0-beta1");
        });
        plugin.init(new Config(Map.of("maven.dependency.org:fixed", "1.2.3", "maven.dependency.org:skip", "skip")));

        plugin.process(project, true);
        assertEquals(DEPENDENCIES, Files.readString(file), "dry-run must not write");

        List<Change> changes = plugin.process(project, false);
        assertEquals(DEPENDENCIES
                .replace("<version>5.0<", "<version>8.0<")
                .replace("<version>1.2<", "<version>8.0<")
                .replace("<version>1.3<", "<version>1.2.3<"), Files.readString(file));
        assertEquals(List.of("org:bom UPDATED", "org:up UPDATED", "org:fixed UPDATED", "org:skip SKIPPED",
                        "org:prop SKIPPED", "org:range SKIPPED", "org:newer UP_TO_DATE", "org:missing ERROR"),
                changes.stream().map(c -> c.target() + " " + c.status()).toList());
    }

    @Test
    void mavenDependenciesExplicitOnly(@TempDir Path base) throws Exception {
        Path file = Files.createDirectories(base.resolve("p1")).resolve("pom.xml");
        Path conf = base.resolve("meta.properties");
        String settings = "maven.dependency.org:up=latest\nmaven.dependency.org:skip=skip\n";
        String onlyUp = DEPENDENCIES.replace("<version>1.2<", "<version>8.0<");
        String explicitOnly = "meta.plugin.maven-dependency.explicitOnly=";
        MavenDependenciesPlugin.VersionResolver resolver = (g, a) -> {
            if (!a.equals("up") && !a.equals("fixed")) throw new IOException("must not be looked up: " + a);
            return List.of("1.0", "8.0");
        };

        // by settings
        Files.writeString(file, DEPENDENCIES);
        Files.writeString(conf, settings + explicitOnly + "true\n");
        assertEquals(0, run(resolver, "-c", conf.toString(), "-p", "maven-dependency", file.getParent().toString()));
        assertEquals(onlyUp, Files.readString(file));

        // by option, wins over settings, -D adds a dependency
        Files.writeString(file, DEPENDENCIES);
        Files.writeString(conf, settings + explicitOnly + "false\n");
        assertEquals(0, run(resolver, "-c", conf.toString(), "-p", "maven-dependency", "-e", "maven-dependency", "-D", "maven.dependency.org:fixed=1.2.3", file.getParent().toString()));
        assertEquals(onlyUp.replace("<version>1.3<", "<version>1.2.3<"), Files.readString(file));

        // default is all
        Files.writeString(conf, settings);
        assertEquals(2, run(resolver, "-c", conf.toString(), "-p", "maven-dependency", "-n", file.getParent().toString()));

        // typo
        Files.writeString(conf, settings + explicitOnly + "ture\n");
        assertThrows(IllegalArgumentException.class, () -> run(resolver, "-c", conf.toString(), "-p", "maven-dependency", file.getParent().toString()));
    }

    @Test
    void mavenPluginsExplicitOnly(@TempDir Path base) throws Exception {
        Path file = Files.createDirectories(base.resolve("p1")).resolve("pom.xml");
        Path conf = base.resolve("meta.properties");
        String project = file.getParent().toString();
        String onlySurefire = POM.replace("<version>3.2.5<", "<version>3.6.1<");
        String explicitOnly = "meta.plugin.maven-plugins.explicitOnly=true\n";
        MavenPluginsPlugin.VersionResolver resolver = (g, a) -> {
            if (!a.equals("maven-surefire-plugin")) throw new IOException("must not be looked up: " + a);
            return List.of("3.2.5", "3.6.1");
        };

        // by settings, short name and groupId:artifactId
        for (String key : List.of("surefire", "org.apache.maven.plugins:maven-surefire-plugin")) {
            Files.writeString(file, POM);
            Files.writeString(conf, "maven.plugin." + key + "=latest\n" + explicitOnly);
            assertEquals(0, run(resolver, "-c", conf.toString(), "-p", "maven-plugins", project));
            assertEquals(onlySurefire, Files.readString(file), key);
        }

        // by option, github and idea are accepted but ignored
        Files.writeString(file, POM);
        Files.writeString(conf, "maven.plugin.surefire=latest\n");
        assertEquals(0, run(resolver, "-c", conf.toString(), "-p", "maven-plugins",
                "--explicit-only", "github,idea,maven-plugins", project));
        assertEquals(onlySurefire, Files.readString(file));

        // other plugins in the list don't affect this plugin
        assertEquals(2, run(resolver, "-c", conf.toString(), "-p", "maven-plugins", "-n",
                "-e", "github,idea,maven-dependency", project));

        // unknown plugin, missing list
        assertThrows(IllegalArgumentException.class, () -> run(resolver, "-c", conf.toString(), "-e", "maven", project));
        assertThrows(IllegalArgumentException.class, () -> run(resolver, "-c", conf.toString(), "-e"));
    }

    static int run(AbstractMavenPlugin.VersionResolver resolver, String... args) throws IOException {
        return new vavi.util.meta.MainAccess(new PrintStream(new ByteArrayOutputStream()),
                List.of(new GitHubActionsPlugin(TAGS::get), new IdeaSdkPlugin(List::of),
                        new MavenPluginsPlugin(resolver), new MavenDependenciesPlugin(resolver))).run(args);
    }

    static String pom(String modules, String version) {
        return """
                <project>
                  <modules>
                %s
                  </modules>
                  <build>
                    <plugins>
                      <plugin>
                        <artifactId>maven-compiler-plugin</artifactId>
                        <version>%s</version>
                      </plugin>
                    </plugins>
                  </build>
                </project>
                """.formatted(modules, version);
    }

    @Test
    void mavenModules(@TempDir Path project) throws Exception {
        Files.writeString(project.resolve("pom.xml"), pom("""
                    <module>a</module>
                    <module>b/pom.xml</module>
                    <module>missing</module>
                    <!-- <module>ignored</module> -->
                """, "3.12.1"));
        Files.writeString(Files.createDirectories(project.resolve("a")).resolve("pom.xml"), pom("""
                    <subproject>c</subproject>
                    <module>..</module>
                """, "3.12.1"));
        Files.writeString(Files.createDirectories(project.resolve("a/c")).resolve("pom.xml"), pom("", "3.13.0"));
        Files.writeString(Files.createDirectories(project.resolve("b")).resolve("pom.xml"), pom("", "3.16.0"));
        Files.writeString(Files.createDirectories(project.resolve("ignored")).resolve("pom.xml"), pom("", "3.0.0"));

        MavenPluginsPlugin plugin = new MavenPluginsPlugin((g, a) -> List.of("3.12.1", "3.13.0", "3.16.0"));
        plugin.init(new Config());
        List<Change> changes = plugin.process(project, false);
        changes.forEach(System.out::println);

        assertEquals(List.of(Path.of("pom.xml"), Path.of("a/pom.xml"), Path.of("a/c/pom.xml"), Path.of("b/pom.xml")),
                changes.stream().map(Change::file).toList());
        assertEquals(3, changes.stream().filter(c -> c.status() == Status.UPDATED).count());
        for (String p : List.of("pom.xml", "a/pom.xml", "a/c/pom.xml", "b/pom.xml")) {
            assertTrue(Files.readString(project.resolve(p)).contains("<version>3.16.0</version>"), p);
        }
        assertTrue(Files.readString(project.resolve("ignored/pom.xml")).contains("<version>3.0.0</version>"));
    }

    static final String MISC = """
            <?xml version="1.0" encoding="UTF-8"?>
            <project version="4">
              <component name="ProjectRootManager" version="2" languageLevel="JDK_17" project-jdk-name="25 (openjdk arm64)" project-jdk-type="JavaSDK" />
            </project>
            """;

    @Test
    void idea(@TempDir Path project) throws Exception {
        Path file = Files.createDirectories(project.resolve(".idea")).resolve("misc.xml");
        Files.writeString(file, MISC);
        IdeaSdkPlugin plugin = new IdeaSdkPlugin(() -> List.of("21 (jbr)", "27 (graalvm)", "27 (openjdk arm64)", "1.8 (oracle)"));
        plugin.init(new Config());
        List<Change> changes = plugin.process(project, false);
        assertEquals(Status.UPDATED, changes.getFirst().status());
        assertEquals(MISC.replace("25 (openjdk arm64)", "27 (openjdk arm64)"), Files.readString(file));

        plugin.init(new Config(Map.of("ide.idea.sdk", "21 (jbr)")));
        plugin.process(project, false);
        assertEquals(MISC.replace("25 (openjdk arm64)", "21 (jbr)"), Files.readString(file));
    }

    @Test
    void main(@TempDir Path base) throws Exception {
        Path p1 = Files.createDirectories(base.resolve("p1/.idea"));
        Files.writeString(p1.resolve("misc.xml"), MISC);
        Path p2 = Files.createDirectories(base.resolve("p2/.idea"));
        Files.writeString(p2.resolve("misc.xml"), MISC);
        Path conf = base.resolve("meta.properties");
        Files.writeString(conf, "dir.base=" + base + "\nproject.plugin.excludes.idea=p2\nide.idea.sdk=27 (openjdk arm64)\n");

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        int r = new vavi.util.meta.MainAccess(new PrintStream(baos),
                List.of(new IdeaSdkPlugin(List::of), new MavenPluginsPlugin((g, a) -> List.of())))
                .run("-c", conf.toString(), "-p", "idea");
        String out = baos.toString();
        System.out.println(out);
        assertEquals(0, r);
        assertTrue(out.contains("would update") || out.contains("updated"), out);
        assertTrue(Files.readString(p1.resolve("misc.xml")).contains("27 (openjdk arm64)"));
        assertTrue(Files.readString(p2.resolve("misc.xml")).contains("25 (openjdk arm64)"));
    }
}
