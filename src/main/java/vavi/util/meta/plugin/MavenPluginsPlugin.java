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
 *  <li>{@code meta.plugin.maven-plugins.explicitOnly=true|false}, when true, plugins without
 *      either property above are ignored, default false</li>
 * </ul>
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-01 nsano initial version <br>
 */
public class MavenPluginsPlugin extends AbstractMavenPlugin {

    static final String NAME = "maven-plugins";

    private static final String DEFAULT_GROUP_ID = "org.apache.maven.plugins";

    private static final Pattern PLUGIN = Pattern.compile("<plugin>(.*?)</plugin>", Pattern.DOTALL);
    /** plugin coordinates come before these */
    private static final Pattern HEAD_END = Pattern.compile("<(?:configuration|executions|dependencies|goals|inherited|extensions)\\b");

    public MavenPluginsPlugin() {
        this(null);
    }

    public MavenPluginsPlugin(VersionResolver resolver) {
        super(resolver);
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return "keep pom.xml plugin versions updated";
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
    Optional<String> specified(Item item) {
        return config.get("maven.plugin." + item.groupId() + ":" + item.artifactId())
                .or(() -> config.get("maven.plugin." + shortName(item.artifactId())));
    }

    @Override
    String target(Item item) {
        return item.groupId().equals(DEFAULT_GROUP_ID) ? item.artifactId() : super.target(item);
    }

    @Override
    List<Item> find(String xml) {
        List<Item> items = new ArrayList<>();
        Matcher pm = PLUGIN.matcher(xml);
        while (pm.find()) {
            int start = pm.start(1);
            String body = pm.group(1);
            Matcher he = HEAD_END.matcher(body);
            String head = he.find() ? body.substring(0, he.start()) : body;

            Matcher am = ARTIFACT_ID.matcher(head);
            if (!am.find()) continue;
            Matcher gm = GROUP_ID.matcher(head);
            String groupId = gm.find() ? gm.group(1) : DEFAULT_GROUP_ID;
            Matcher vm = VERSION.matcher(head);
            if (!vm.find()) continue; // version managed elsewhere
            items.add(new Item(groupId, am.group(1), vm.group(1), start + vm.start(1), start + vm.end(1), null));
        }
        return items;
    }
}
