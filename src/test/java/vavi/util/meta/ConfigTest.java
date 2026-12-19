/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.meta;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


class ConfigTest {

    @Test
    void braces() {
        assertEquals(List.of("/src/java", "/src/vavi"), Config.expandBraces("/src/{java,vavi}"));
        assertEquals(List.of("a1x", "a2x", "bx"), Config.expandBraces("{a{1,2},b}x"));
        assertEquals(List.of("plain"), Config.expandBraces("plain"));
    }

    @Test
    void load(@TempDir Path dir) throws Exception {
        Path p = dir.resolve("meta.properties");
        Files.writeString(p, """
                ide.idea.sdk=27 (openjdk arm64)                     # specified
                maven.plugin.compiler=latest
                maven.plugin.surefire=3.6.0                          # specified
                dir.base=/Users/nsano/src/{java,vavi}
                project.excludes=vavi-foo-bar,BazProject
                project.plugin.excludes.github=vavi-foo-bar,xxx
                """);
        Config c = Config.load(p);
        assertEquals("27 (openjdk arm64)", c.get("ide.idea.sdk").get());
        assertEquals("3.6.0", c.getOrLatest("maven.plugin.surefire"));
        assertEquals("latest", c.getOrLatest("maven.plugin.source"));
        assertEquals(List.of(Path.of("/Users/nsano/src/java"), Path.of("/Users/nsano/src/vavi")), c.baseDirs());
        assertTrue(c.projectExcludes().contains("BazProject"));
        assertTrue(c.projectExcludes("github").contains("xxx"));
        assertFalse(c.projectExcludes("maven-plugins").contains("xxx"));
    }

    @Test
    void colonInKey(@TempDir Path dir) throws Exception {
        Path p = dir.resolve("meta.properties");
        Files.writeString(p, """
                maven.dependency.foo.groupId:bar.artifactId=1.2.3  # specified
                maven.plugin.org.eclipse.m2e:lifecycle-mapping = skip
                maven.dependency.a\\:b=1
                maven.repository.urls=https://a/x?y=z,https://b
                """);
        Config c = Config.load(p);
        assertEquals("1.2.3", c.get("maven.dependency.foo.groupId:bar.artifactId").get());
        assertEquals("skip", c.get("maven.plugin.org.eclipse.m2e:lifecycle-mapping").get());
        assertEquals("1", c.get("maven.dependency.a:b").get());
        assertEquals(List.of("https://a/x?y=z", "https://b"), c.getList("maven.repository.urls"));
    }

    @Test
    void latestOfSameKind() {
        assertEquals("2.16.0", Versions.latestRelease(List.of("2.4", "2.16.0", "20030203.000550"), "2.4").get());
        assertEquals("33.6.0-android", Versions.latestRelease(List.of("33.6.0-android", "33.6.0-jre"), "33.0.0-android").get());
        assertEquals("6.0.0", Versions.latestRelease(List.of("6.0.0", "5.0.1.Final", "6.0.0-foo"), "5.0.0.Final").get());
        assertEquals("1.0", Versions.latestRelease(List.of("1.0", "9abcdef012", "master-SNAPSHOT"), "1.0-SNAPSHOT").get());
        assertFalse(Versions.isVersion("[1.0,2.0)"));
        assertFalse(Versions.isVersion("LATEST"));
        assertFalse(Versions.isVersion("9abcdef012"));
        assertTrue(Versions.isVersion("20230227"));
    }

    @Test
    void versions() {
        assertTrue(Versions.isPreRelease("4.0.0-beta-5"));
        assertTrue(Versions.isPreRelease("3.0.0-M5"));
        assertTrue(Versions.isPreRelease("1.0-SNAPSHOT"));
        assertFalse(Versions.isPreRelease("3.16.0"));
        assertFalse(Versions.isPreRelease("v6"));
        assertTrue(Versions.COMPARATOR.compare("3.16.0", "3.12.1") > 0);
        assertTrue(Versions.COMPARATOR.compare("v10", "v9") > 0);
        assertEquals(0, Versions.COMPARATOR.compare("3.0", "3.0.0"));
        assertEquals("3.16.0", Versions.latestRelease(List.of("3.12.1", "3.16.0", "4.0.0-beta-5")).get());
        assertEquals(8, Versions.javaMajor("1.8 (oracle)"));
        assertEquals(27, Versions.javaMajor("27 (openjdk arm64)"));
    }
}
