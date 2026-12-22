# Urban Infrastructure

Urban Infrastructure is an Assembly Engine extension for the things a city needs that aren't
buildings, such as bridges, tunnels, retaining walls and sewers. It builds on
[Earthworks](https://github.com/AssemblyEngineers/assembly-earthworks), which shapes the
ground around them. What builds today is an empty component: the Engine, the authoring worker
and Studio each have an entry class that registers nothing, so a design cannot declare a
structure yet.

[Structure types](docs/types.md) is the contract for the elements that say how a bridge, a wall or a
tunnel is made.

## Build and check

Start with Git, a Java 25 JDK and Python 3.10 or newer as `python3`. The build uses the Gradle
9.8.1 wrapper and these `org.assemblyengine` modules.

| Package repository | Modules |
| --- | --- |
| Assembly Engine | `extension-api:0.5.23`, `authoring-api:0.2.3` |
| Assembly Studio | `studio-api:1.8.0`, `studio-testkit:1.8.0` (tests only) |
| Earthworks | `earthworks-authoring:0.1.0`, `earthworks:0.1.0` (the component jar, for the offline site) |

The Earthworks version is written once, in
[`gradle/engine-runtime.json`](gradle/engine-runtime.json).

Set `githubPackagesUsername` and `githubPackagesPassword` in your user Gradle properties, or
set `ORG_GRADLE_PROJECT_githubPackagesUsername` and `ORG_GRADLE_PROJECT_githubPackagesPassword`.
Use a GitHub username and a token with read access to the packages.

The checks also run the real Engine, so `build` and `check` need the
[pinned Engine runtime](#provision-the-engine-runtime) and fail without it. `./gradlew assemble`
builds the component without one.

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

## Provision the Engine runtime

[`gradle/engine-runtime.json`](gradle/engine-runtime.json) pins the Engine revision, the Studio
revision whose installer builds it, the digest of the vanilla physics pack, the Earthworks
version and the runtime's `path` below your home directory. The Engine revision is the one
Earthworks pins, so a runtime provisioned for Earthworks 0.1.0 serves both.

To provision it, run the following from the root of this repository. The Studio installer
builds the pinned Engine without opening the desktop app and puts it at the pinned `path`. It
needs a Java 25 JDK, and the revision check stops before building if that installer would build
a different Engine commit.

```sh
engine_revision=$(python3 -c 'import json; print(json.load(open("gradle/engine-runtime.json"))["revision"])')
studio_revision=$(python3 -c 'import json; print(json.load(open("gradle/engine-runtime.json"))["studioInstaller"])')
sources="$PWD/build/integration"
mkdir -p "$sources" &&
git clone --no-checkout https://github.com/AssemblyEngineers/assembly-engine.git "$sources/assembly-engine" &&
git clone --no-checkout https://github.com/AssemblyEngineers/assembly-studio.git "$sources/assembly-studio" &&
git -C "$sources/assembly-engine" checkout --detach "$engine_revision" &&
git -C "$sources/assembly-studio" checkout --detach "$studio_revision" &&
(
  cd "$sources/assembly-studio" &&
  test "$(cat tools/engine-runtime/runtime-revision)" = "$engine_revision" &&
  ./gradlew :app:installEngine -PengineCheckout="$sources/assembly-engine"
)
```

Delete `build/integration` before running this again, since the clones refuse a directory that
already holds one.

To keep the runtime somewhere else, add `-PengineRuntimes=/absolute/path/to/runtimes` to the
`installEngine` line and set `AE_RUNTIME` to the revision's directory inside it.

Before using a runtime, the build checks its `.installed` record against the pin: the revision,
every listed jar's hash, the launcher's hash, the executables and the physics pack.

## Offline checks

`check` runs these without a Minecraft server.

| Task | What it does | Needs the runtime |
| --- | --- | --- |
| `validateRuntimePin` | Checks that the pin is well formed and that the build compiles against the Earthworks it names | No |
| `fixtureTests` | Python tests for runtime validation, site publication and solve acceptance | No |
| `fixtureSite` | Installs the components into a site under `build/fixture` with `ae component add --file` | Yes |
| `planTest` | Solves and plans a dependent kind, and checks that the loader refuses a forbidden class | Yes |

The loader holds every component to the extension API's bytecode allow-list as it is added, so
a forbidden class in this component's Engine part fails `fixtureSite` with the Engine's finding.

Urban Infrastructure has no element kind of its own yet, so the site also holds a small
[fixture component](tests/post/) that requires it. `planTest` solves that component's one kind
with `ae solve --stale` and again with `ae solve`, accepts both results, and compares the saved
bytes and every planned cell against a synthetic one-chunk world. It also installs a second
build of the fixture component that reads a clock, and expects the refusal. The offline checks
do not run `ae check`, which verifies the receipt of an apply to a live world.

`build/fixture` is replaced only after a whole installation succeeds. Copy it before editing
it, since the next build overwrites it.

## What CI runs

Every push runs the [Verify workflow](.github/workflows/verify.yml), which calls the
organization's shared [Java workflow](https://github.com/AssemblyEngineers/.github/blob/main/.github/workflows/java-ci.yml)
at a pinned commit. It assembles the component from the published packages alone, builds and
installs the pinned Engine runtime, runs `spotlessCheck` and `javaQuality`, checks that
Checkstyle covered every tracked `.java` file, then runs `./gradlew build fixtureSite`.
Earthworks comes from its published package at the pinned version. The only credential is the
job's own token.

CI opens no Studio window and connects to no Minecraft server. Finding the packaged module in a
Studio host, taking screenshots and applying a plan in a live sandbox are run by hand.

## Environment variables

| Variable | Read by | Meaning |
| --- | --- | --- |
| `AE_RUNTIME` | `fixtureSite`, `planTest` | Absolute path of the Engine installation to use instead of the pinned `path`. It must be the pinned revision |
| `AE_PLAN_MAX_HEAP` | The runtime's `ae plan`, in `planTest` | Java heap limit for planning, such as `4g`. The launcher uses `6g` when it is unset |
| `AE_STUDIO_RUNTIMES` | The Studio installer, when provisioning | Directory to install runtimes in, as `-PengineRuntimes` gives it. When it is set, set `AE_RUNTIME` too |
| `ORG_GRADLE_PROJECT_githubPackagesUsername` | Gradle | GitHub username for the package repositories, instead of the user property |
| `ORG_GRADLE_PROJECT_githubPackagesPassword` | Gradle | Token with read access to the packages, instead of the user property |

## Install into a site

Urban Infrastructure requires Earthworks, which requires the `vanilla_1_20_1` physics pack.
The command below uses shell variables that the build does not read. Set `ENGINE` to an Engine
installation that accepts extension API 0.5.23, `AE_VANILLA_PACK` to the pack's jar (the pinned
runtime has it at `packs/vanilla-1.20.1/vanilla-1.20.1.jar`), and `EARTHWORKS_JAR` and
`URBAN_INFRASTRUCTURE_JAR` to the absolute paths of the two component jars. Run this from the
site directory.

```sh
"$ENGINE/ae" component add --file "$AE_VANILLA_PACK" --file "$EARTHWORKS_JAR" \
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
