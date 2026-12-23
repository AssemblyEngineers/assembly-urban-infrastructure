package urban_infrastructure.authoring;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

/// The design text of the types the tests lay out, read from the files that ship and the fixture.
final class TypeSources {
  /// The library's design files, which hold the built-in types.
  static final List<Path> LIBRARY =
      List.of(
          Path.of("library/bridges.ae"),
          Path.of("library/walls.ae"),
          Path.of("library/tunnels.ae"));

  /// The three types that nobody planned for, which only the fixture site has.
  private static final Path FIXTURE = Path.of("fixture/types.ae");

  private TypeSources() {}

  /// The built-in types.
  static String library() {
    return LIBRARY.stream().map(TypeSources::read).collect(Collectors.joining("\n"));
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
