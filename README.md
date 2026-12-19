[![Release](https://jitpack.io/v/umjammer/vavi-util-meta.svg)](https://jitpack.io/#umjammer/vavi-util-meta)
[![Java CI](https://github.com/umjammer/vavi-util-meta/actions/workflows/maven.yml/badge.svg)](https://github.com/umjammer/vavi-util-meta/actions/workflows/maven.yml)
[![CodeQL](https://github.com/umjammer/vavi-util-meta/actions/workflows/codeql.yml/badge.svg)](https://github.com/umjammer/vavi-util-meta/actions/workflows/codeql.yml)
![Java](https://img.shields.io/badge/Java-26-b07219)

# vavi-util-meta

<img alt="logo" src="src/test/resources/duke_idea_github_maven.png" width="160" />

manager for whole project settings

## Install

 * [maven](https://jitpack.io/#umjammer/vavi-util-meta)

## Usage

keeps versions in many projects updated, each functionality is a plugin.

| plugin   | target                        | property                                                  |
|----------|-------------------------------|-----------------------------------------------------------|
| `github` | `.github/**/*.yml` `uses: owner/repo@ref` | `github.action.<owner>/<repo>`                |
| `idea`   | `.idea/misc.xml` project SDK  | `ide.idea.sdk`                                            |
| `maven-plugins` | `pom.xml` `<plugin>` versions | `maven.plugin.<short name>`, `maven.plugin.<groupId>:<artifactId>` |
| `maven-dependency` | `pom.xml` `<dependency>` versions | `maven.dependency.<groupId>:<artifactId>` |

values are `latest` (default), `skip` or a specific version. see [meta.properties.sample](meta.properties.sample).

```shell
$ mvn package
$ cp meta.properties.sample ~/.vavi-util-meta.properties   # and edit
$ java -jar target/vavi-util-meta.jar -n                   # dry-run, shows what would change
$ java -jar target/vavi-util-meta.jar -p github,maven-plugins  # update by selected plugins
$ java -jar target/vavi-util-meta.jar ~/src/vavi/foo       # only given projects
$ java -jar target/vavi-util-meta.jar -p maven-dependency -e maven-dependency -D maven.dependency.org.junit:junit-bom=latest  # only given (and configured) dependencies
```

```
usage: vavi-util-meta [options] [project-dir ...]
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
```

 * `latest` ignores pre-releases (alpha, beta, M1, RC...) and never downgrades
 * github: the precision of the ref is kept (`@v4` → `@v7`, `@v2.7.0` → `@v3.5.0`), sha pins and branches are skipped
 * idea: `latest` picks the greatest JavaSDK in IntelliJ IDEA's `jdk.table.xml`, the same flavor (`(openjdk arm64)`) preferred
 * maven-plugins, maven-dependency: versions by property (`${...}`) are skipped, sub modules (`<module>`, `<subproject>`, also in profiles) are walked recursively
 * maven-dependency: `<dependencyManagement>` and boms are included, dependencies of `<plugin>`s are not. ranges, commit hashes and
   system scoped ones are skipped, the flavor is kept (`-android` never becomes `-jre`)
 * maven-plugins, maven-dependency: all artifacts are updated by default. with `-e <plugin>,...` or `meta.plugin.<plugin>.explicitOnly=true`,
   only ones having a property in the table above (in the config file or by `-D`) are. `github` and `idea` ignore this
 * a plugin is a `vavi.util.meta.MetaPlugin` registered in `META-INF/services`

## References

- [careless-maven-plugin](https://github.com/umjammer/careless-maven-plugin)

## TODO

---

<sub>image designed by @umjammer, drawn by nano banana</sub>
