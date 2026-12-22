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

Earthworks has not published `earthworks-authoring:0.1.0` yet, so for now the whole build
needs a [local Maven repository](#build-from-a-local-maven-repository). With GitHub Packages
alone, `./gradlew :studio:build` works. The `engine` tests check the whole component jar, so
they need the authoring part too.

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
contents and reproducibility of the component jar, and run the Studio entry through the
published testkit's `StudioModuleChecks` and `TokenLint`.

### Build from a local Maven repository

`-PapiRepository=/absolute/path/to/maven` takes every module in the table from that directory
instead of GitHub Packages. It needs the jars and Maven metadata for each one.

To supply `earthworks-authoring:0.1.0` before it is published, take the authoring part out of
an `earthworks.jar` built from an Earthworks checkout and give it a minimal POM.

```sh
api_repository=/absolute/path/to/maven
earthworks_jar=/absolute/path/to/earthworks.jar
version_dir="$api_repository/org/assemblyengine/earthworks-authoring/0.1.0"
mkdir -p "$version_dir" &&
unzip -p "$earthworks_jar" META-INF/assembly/authoring.jar \
  > "$version_dir/earthworks-authoring-0.1.0.jar" &&
cat > "$version_dir/earthworks-authoring-0.1.0.pom" <<'POM'
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>org.assemblyengine</groupId>
  <artifactId>earthworks-authoring</artifactId>
  <version>0.1.0</version>
</project>
POM
```

Then run the checks against it.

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
