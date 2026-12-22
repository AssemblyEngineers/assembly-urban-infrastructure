# Urban Infrastructure

Urban Infrastructure is an Assembly Engine extension for the things a city needs that aren't
buildings, such as bridges, tunnels, retaining walls and sewers. It builds on
[Earthworks](https://github.com/AssemblyEngineers/assembly-earthworks), which shapes the
ground around them. What builds today is an empty component: the Engine, the authoring worker
and Studio each have an entry class that registers nothing, so a design cannot declare a
structure yet.

## Build and check

Start with Git and a Java 25 JDK. The build uses the Gradle 9.8.1 wrapper and these
`org.assemblyengine` modules.

| Package repository | Modules |
| --- | --- |
| Assembly Engine | `extension-api:0.5.23`, `authoring-api:0.2.3` |
| Assembly Studio | `studio-api:1.8.0`, `studio-testkit:1.8.0` (tests only) |
| Earthworks | `earthworks-authoring:0.1.0` |

Set `githubPackagesUsername` and `githubPackagesPassword` in your user Gradle properties, or
set `ORG_GRADLE_PROJECT_githubPackagesUsername` and `ORG_GRADLE_PROJECT_githubPackagesPassword`.
Use a GitHub username and a token with read access to the packages.

```sh
git clone https://github.com/AssemblyEngineers/assembly-urban-infrastructure.git
cd assembly-urban-infrastructure
./gradlew spotlessCheck javaQuality build
```

The three production projects keep their source and tests in `src/main/java` and
`src/test/java` respectively.

| Project | Responsibility | Compile-time APIs |
| --- | --- | --- |
| `engine/` | The entry the Engine loads | Extension |
| `authoring/` | The entry the authoring worker loads, and the exported `urban_infrastructure.authoring` package | Authoring, Extension and Earthworks authoring |
| `studio/` | The entry Studio loads | Studio |

The host supplies the APIs, and Earthworks supplies its own classes.
`build/libs/urban_infrastructure.jar` contains the engine classes,
[`component.json`](component.json), and the nested `META-INF/assembly/authoring.jar` and
`META-INF/assembly/studio.jar`. Entries are stored uncompressed with fixed timestamps, so two
builds of one revision give the same bytes.

The tests hold `component.json` to the pinned API levels and the entry classes, check the
contents of the component jar and that packing the same parts twice gives the same bytes, and
run the Studio entry through the published testkit's `StudioModuleChecks` and `TokenLint`.

### Build from a local Maven repository

`-PapiRepository=/absolute/path/to/maven` takes every module in the table from that directory
instead of GitHub Packages. It needs the jars and Maven metadata for each one.

To fill it, run `./gradlew publishAllPublicationsToStagingRepository` in checkouts of the
Engine, Studio and Earthworks at the versions above, and copy each repository it stages into
the one directory. Each README says where its staged repository is. Then run the checks
against the result.

```sh
./gradlew -PapiRepository=/absolute/path/to/maven spotlessCheck javaQuality build
```

## Install into a site

Urban Infrastructure requires Earthworks, which requires the `vanilla_1_20_1` physics pack.
Set `AE_RUNTIME` to an Engine installation that accepts extension API 0.5.23,
`AE_VANILLA_PACK` to the pack's jar, and `EARTHWORKS_JAR` and `URBAN_INFRASTRUCTURE_JAR` to
the absolute paths of the two component jars. Run this from the site directory.

```sh
"$AE_RUNTIME/ae" component add --file "$AE_VANILLA_PACK" --file "$EARTHWORKS_JAR" \
  --file "$URBAN_INFRASTRUCTURE_JAR"
```

Add `"urban_infrastructure"` to `uses` in `site.ae`. The next `ae plan` loads the component.

## Open with the sibling repositories

The folder that holds the Assembly checkouts can have a `settings.gradle.kts` that opens them
as one composite build. That file is not under version control, so add this line to it by
hand.

```kotlin
includeBuild("assembly-urban-infrastructure")
```
