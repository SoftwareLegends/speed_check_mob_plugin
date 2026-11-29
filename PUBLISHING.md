# Publishing (JitPack)

Distribution is **JitPack only**. There is no Maven Central / OSSRH publishing and no artifact signing.

## Coordinates

| Module | Coordinates |
|---|---|
| Engine | `com.github.SoftwareLegends.speed_check_mob_plugin:fastlink-speedtest-core:<tag>` |
| Compose UI | `com.github.SoftwareLegends.speed_check_mob_plugin:fastlink-speedtest-ui:<tag>` |

`<tag>` is the git tag of the release (for example `1.1.0`). The group comes from `FASTLINK_GROUP`
in `gradle.properties`; the version on JitPack is the tag (JitPack sets `JITPACK=true` and `VERSION=<tag>`,
which the module `build.gradle.kts` files read). Locally the version is `FASTLINK_VERSION`.

## Release steps

1. Make sure `enhancement` (or `main` after merge) is green: `./gradlew lint test`.
2. Update `CHANGELOG.md`: move the *Unreleased* entries under the new version and date.
3. Optionally bump `FASTLINK_VERSION` in `gradle.properties` (only used for local builds).
4. Tag and push: `git tag 1.1.0 && git push origin 1.1.0` (Bilal tags releases).
5. Trigger the build by requesting the artifact once, or open `https://jitpack.io/#SoftwareLegends/speed_check_mob_plugin`
   and click **Get it** next to the tag. Check the build log is green.
6. Verify in a clean consumer project: add `maven("https://jitpack.io")` and the dependency from the table above.

## How JitPack builds it

`jitpack.yml` selects JDK 17 and runs:

```
./gradlew :fastlink-speedtest-core:publishToMavenLocal :fastlink-speedtest-ui:publishToMavenLocal -x test
```

Only a sources JAR is published (no Javadoc JAR). Re-add `withJavadocJar()` only if Maven Central is ever needed.

## Local check

```
./gradlew :fastlink-speedtest-core:publishToMavenLocal :fastlink-speedtest-ui:publishToMavenLocal -x test
ls ~/.m2/repository/com/github/SoftwareLegends/speed_check_mob_plugin/
```

## Troubleshooting

- *Could not find artifact*: the tag has not been built yet, or the build failed; open the JitPack log for the tag.
- Wrong group: a pre-1.1 consumer may still use `com.github.SoftwareLegends:speed_check_mob_plugin`; use the group above.
