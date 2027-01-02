# Urban Infrastructure

Urban Infrastructure is an Assembly Engine component. It requires Earthworks. Never write a world outside the Engine plan, apply and rollback path. Live checks use only an isolated sandbox.

Keep lowerers deterministic and inside the extension API bytecode allow-list. It governs engine main classes (including fixture engines), not tests or authoring. The one exception is `tests/post/engine/src/forbidden`, which breaks the list so `planTest` can see the loader refuse it. No clocks, random state, filesystem access, iteration in unspecified order, lambdas, own records or enums in the engine part. Where Java guidance calls for an unavailable feature, the loader contract wins. Solver code follows the same rule on order: never loop over `Set.of`, `Map.of` or a copy that the JDK orders anew at every start (`orderedSources` refuses the copies). Keep solver and writer code out of the engine classpath. Define binary format changes before implementation and give each format change a version and a fixture.

Run the repository's pinned Gradle 9.8.1 wrapper from this checkout. Do not use `clean` or stop the daemon. Use plain imperative commit subjects with no tool attribution. No em dashes in source or documentation.

## Working

Work directly in this repository: make the change, run the checks it touches and show the result.
Follow [build and check](docs/reference.md#build-and-check) to resolve the APIs and build with Java 25. `check` and `build` also need Python 3.10 or newer and
the pinned Engine runtime, which the same section explains how to provision.

## Studio tests

The Studio module has three layers of tests. [Testing the Studio
module](docs/reference.md#testing-the-studio-module) says what each needs and how to add a case.

* Headless tests, `./gradlew :studio:check`. They run in `check` and CI, and include `TokenLint` and
  the color check of the resources. Every change under `studio/` needs them, with a case for each
  contribution or action it adds and for what a new overlay or profile produces from a solved file.
* Screenshot tests, `./gradlew :studio:studioScreenshots`, run by hand. A change to anything the
  module shows (a toolbar item, pane, inspector section, overlay layer or profile) needs a picture
  of it in dark, light and high contrast, attached to the change.
* The discovery test, `./gradlew :studio:studioDiscoveryTest`, run by hand with Studio at the pin. A
  change to `component.json`, the component jar's contents, the Studio entry class, the fixture
  site's components or a Studio pin needs it.

A hand run that was skipped has not been done. Say which ones you ran.

## Java

Write readable Java with clear domain names, explicit invariants and immutable values where
practical. These rules apply to tests and fixture components as well as production code.

* Keep the three production parts in their own Gradle projects. The engine uses the
  extension API, authoring also sees the authoring API and Earthworks' authoring API, and
  Studio's main code depends only on the Studio API, and its tests may also see authoring. Put each
  project's tests in its `src/test/java`.
* Use Java 25. Name each imported type explicitly. Keep declarations and statements on their
  own lines, and choose names that explain what the values mean in the structure model.
* Organize a method into visible phases separated by blank lines. Extract a helper for a
  distinct operation, not just to shorten a method. Keep the successful path easy to follow.
* Use `///` markdown comments on types, public methods and non-trivial methods. Explain the
  rule in words. Overrides may inherit their contract. `commentCheck`, part of `check`, fails on a
  public name in the engine or authoring part that has no comment.
* `@Nullable` marks what can be null, and `@NotNull` isn't used. Everything else is non-null,
  and compiling main source checks it with NullAway.
* Use immutable values and collections where possible. Sort all persisted output in its
  specified order. Keep authoring records, lambdas and method references out of lowerers.
* Use JUnit on the current major (JUnit 6). Name each case for the behavior it protects,
  give it a fresh fixture and separate setup, action and assertions.
* Run `./gradlew spotlessApply` to format Java. `spotlessCheck` must pass as part of the build.
  Review changed Java for readability as well as formatting.

## Printing and logging

Product code never uses `System.out`, `System.err`, `IO.println`, `printStackTrace()` or
`Thread.dumpStack()`. The `strayPrinting` check refuses them in every `src/main`, in
`authoring/src/words` and in the components that only tests use. Test code is free to print. Report
what a builder can act on as a finding: an error when the result cannot be built, a warning when it
can but may surprise. In the Studio module, show a message where the builder is working. Say nothing
about the rest. An extension has no logger.

Findings and messages end up in reports and screenshots that people share. Never put a password, key or
token, the name of a user, the name or address of a server, or a path outside the world into one.

## Java checks

Use explicit imports, named domain types and operations with one clear responsibility. Keep parsing,
validation and state changes distinct. Document the invariant, failure mode or ordering that a reader
cannot infer from the code. Give changes a focused regression test.

Run `./gradlew spotlessApply` from the Gradle build root, inspect the diff and run the affected
tests. [Publish a release](docs/reference.md#publish-a-release) has the steps of a release.
Run `./gradlew check` before publishing. Spotless uses Google Java Format. Checkstyle
checks imports, spacing, nesting, method length (80 nonblank lines) and cyclomatic complexity
(15) across the source tree. Split work at a boundary that has a clear name and invariant.
See `build/reports/checkstyle/javaQuality.html` for the full report.

Write comments, tests and examples that a reader can understand from this checkout alone.
Use portable paths and synthetic examples. Keep credentials and personal data out of commits.
