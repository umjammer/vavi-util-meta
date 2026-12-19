/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package vavi.util.meta.plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import vavi.util.meta.Config;
import vavi.util.meta.TextEdits;
import vavi.util.meta.Versions;

/**
 * Keeps {@code <dependency>} versions in {@code pom.xml} updated.
 * <p>
 * {@code <dependencies>} and {@code <dependencyManagement>} (including imported boms) are checked, also in profiles.
 * Dependencies of {@code <plugin>}s and dependencies without a version (managed) are ignored.
 * Version ranges, commit hashes and system scoped ones are left as is unless a version is specified by the property.
 * "latest" keeps the flavor of the current version, e.g. {@code 33.0.0-android} never becomes {@code 33.6.0-jre}.
 * <p>
 * properties:
 * <ul>
 *  <li>{@code maven.dependency.<groupId>:<artifactId>=latest|skip|<version>}</li>
 *  <li>{@code meta.plugin.maven-dependency.explicitOnly=true|false}, when true, dependencies without
 *      the property above are ignored, default false</li>
 * </ul>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-19 nsano initial version <br>
 */
public class MavenDependenciesPlugin extends AbstractMavenPlugin {

    static final String NAME = "maven-dependency";

    private static final Pattern DEPENDENCY = Pattern.compile("<dependency>(.*?)</dependency>", Pattern.DOTALL);
    /** parts containing coordinates of something else */
    private static final Pattern IGNORED = Pattern.compile("<(plugin|exclusions)>.*?</\\1>", Pattern.DOTALL);
    private static final Pattern SYSTEM_SCOPE = Pattern.compile("<scope>\\s*system\\s*</scope>");

    private boolean explicitOnly;

    public MavenDependenciesPlugin() {
        this(null);
    }

    public MavenDependenciesPlugin(VersionResolver resolver) {
        super(resolver);
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "keep pom.xml dependency versions updated";
    }

    @Override
    public void init(Config config) {
        super.init(config);
        explicitOnly = config.getBoolean("meta.plugin." + NAME + ".explicitOnly");
    }

    private static String key(String groupId, String artifactId) {
        return "maven.dependency." + groupId + ":" + artifactId;
    }

    @Override
    String wanted(Item item) {
        return config.getOrLatest(key(item.groupId(), item.artifactId()));
    }

    @Override
    Optional<String> select(List<String> versions, String current) {
        return Versions.latestRelease(versions, current);
    }

    @Override
    List<Item> find(String xml) {
        List<Item> items = new ArrayList<>();
        Matcher dm = DEPENDENCY.matcher(TextEdits.mask(xml, IGNORED));
        while (dm.find()) {
            int start = dm.start(1);
            String body = dm.group(1);
            Matcher gm = GROUP_ID.matcher(body);
            Matcher am = ARTIFACT_ID.matcher(body);
            Matcher vm = VERSION.matcher(body);
            if (!gm.find() || !am.find() || !vm.find()) continue; // no version: managed elsewhere
            String groupId = gm.group(1), artifactId = am.group(1), version = vm.group(1);
            if (explicitOnly && config.get(key(groupId, artifactId)).isEmpty()) continue;
            String notLatest = null;
            if (groupId.contains("${") || artifactId.contains("${")) notLatest = "coordinates by property";
            else if (SYSTEM_SCOPE.matcher(body).find()) notLatest = "system scope";
            else if (!Versions.isVersion(version)) notLatest = "not a fixed version";
            items.add(new Item(groupId, artifactId, version, start + vm.start(1), start + vm.end(1), notLatest));
        }
        return items;
    }
}
