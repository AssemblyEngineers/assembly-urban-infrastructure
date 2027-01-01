package urban_infrastructure.authoring;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;

/// The design text of the types the tests lay out, read from the files that ship and the fixture.
final class TypeSources {
  /// The library, whose design files hold the built-in types.
  private static final Path LIBRARY = Path.of("library");

  /// The three types that nobody planned for, which only the fixture site has.
  private static final Path FIXTURE = Path.of("fixture/bay/types.ae");

  private TypeSources() {}

  /// The built-in types.
  static String library() {
    try (var files = Files.list(LIBRARY)) {
      return files
          .filter(file -> file.toString().endsWith(".ae"))
          .sorted()
          .map(TypeSources::read)
          .collect(Collectors.joining("\n"));
    } catch (IOException unreadable) {
      throw new UncheckedIOException(unreadable);
    }
  }

  /// The built-in types and those of the fixture.
  static String all() {
    return library() + "\n" + read(FIXTURE);
  }

  private static String read(Path file) {
    try {
      return Files.readString(file);
    } catch (IOException unreadable) {
      throw new UncheckedIOException(unreadable);
    }
  }
}
