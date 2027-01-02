package urban_infrastructure.authoring;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.assemblyengine.engine.kit.Kit;
import org.assemblyengine.extension.api.space.BlockState;
import urban_infrastructure.authoring.BlockDrawing.Cell;

/// Draws one bay of each section of each shipped kit, the four blocks of each brace and each part,
/// and writes the page that shows them. `writeKitPictures` writes [#PAGE] and [#FOLDER], and
/// `KitPicturesTest` fails when a file of them is missing, out of date or left over.
final class KitPictures {
  static final Path PAGE = Path.of("docs/kits.md");
  static final Path FOLDER = Path.of("docs/kits");

  private static final Path KITS = Path.of("library/data/kits");

  private static final String INTRODUCTION =
      """
      <!-- Written by ./gradlew writeKitPictures from the kits, so do not edit it by hand. -->

      # The shipped kits

      These pictures are drawn from the files of the [two kits](reference.md#the-shipped-kits). Each
      is seen from above and to the right, looking along the path, as Studio's preview of a bay is.
      A section's picture shows one bay of it, and its walls and panes carry on into the bays on
      either side. The colors are flat and chosen to tell the blocks apart, so they are not the
      game's textures. Sizes are in blocks, and what follows a size is the kit's own comment.
      """;

  private final Map<Path, String> files = new LinkedHashMap<>();
  private final StringBuilder page = new StringBuilder(INTRODUCTION);

  private KitPictures() {}

  /// Writes the files from the checkout's root, and removes the pictures that are no longer drawn.
  public static void main(String[] args) throws IOException {
    Map<Path, String> drawn = draw();
    for (Path old : written()) {
      Files.delete(old);
    }
    for (var file : drawn.entrySet()) {
      Files.createDirectories(file.getKey().getParent());
      Files.writeString(file.getKey(), file.getValue());
    }
  }

  /// The pictures under [#FOLDER] as they are in the checkout. Other files there, such as those a
  /// file browser leaves, are not this task's.
  static List<Path> written() throws IOException {
    if (!Files.exists(FOLDER)) {
      return List.of();
    }
    try (Stream<Path> found = Files.walk(FOLDER)) {
      return found.filter(file -> file.toString().endsWith(".svg")).sorted().toList();
    }
  }

  /// The text of the page and of each picture, by its path from the checkout's root.
  static Map<Path, String> draw() {
    var pictures = new KitPictures();
    for (String name : kitNames()) {
      pictures.kit(name);
    }
    pictures.files.put(PAGE, pictures.page.toString());
    return pictures.files;
  }

  private static List<String> kitNames() {
    try (Stream<Path> found = Files.list(KITS)) {
      return found
          .map(file -> file.getFileName().toString())
          .filter(file -> file.endsWith(".aekit"))
          .map(file -> file.substring(0, file.length() - ".aekit".length()))
          .sorted()
          .toList();
    } catch (IOException unreadable) {
      throw new UncheckedIOException(unreadable);
    }
  }

  private void kit(String name) {
    Kit kit = ShippedKitTest.read(name);
    if (!kit.name().equals(name)) {
      throw new AssertionError("the file " + name + ".aekit holds the kit " + kit.name());
    }
    String source = source(name);
    String told = Character.toUpperCase(name.charAt(0)) + name.substring(1).replace('_', ' ');

    page.append("\n## " + told + "\n\n");
    page.append("A design writes `\"urban_infrastructure:kits/" + name + ".aekit\"`.\n");
    colors(kit);
    sections(kit, source);
    braces(kit, source);
    parts(kit, source);
  }

  /// The color of each block, with the roles and braces that place it.
  private void colors(Kit kit) {
    var uses = new LinkedHashMap<String, List<String>>();
    for (Kit.Role role : kit.roles()) {
      use(uses, role.block(), "`" + role.name() + "`");
    }
    for (Kit.Brace brace : kit.braces()) {
      for (BlockState block : bands(brace)) {
        use(uses, block, "brace `" + brace.name() + "`");
      }
    }

    page.append("\n### Colors\n\n| Color | Block | Used by |\n| --- | --- | --- |\n");
    uses.forEach((block, names) -> {
      String name = block.substring(block.indexOf(':') + 1);
      int color = BlockLooks.of(block).material().color();
      files.put(FOLDER.resolve("colors/" + name + ".svg"), swatch(name, color));
      page.append("| ![" + name + "](kits/colors/" + name + ".svg) | `" + name + "` | ");
      page.append(String.join(", ", names) + " |\n");
    });
  }

  private static void use(Map<String, List<String>> uses, BlockState block, String name) {
    List<String> names = uses.computeIfAbsent(block.block(), _ -> new ArrayList<>());
    if (!names.contains(name)) {
      names.add(name);
    }
  }

  private static String swatch(String block, int color) {
    return "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"20\" height=\"20\">\n<title>"
        + block
        + "</title>\n<rect width=\"20\" height=\"20\" fill=\""
        + BlockDrawing.hex(color)
        + "\"/>\n</svg>\n";
  }

  private void sections(Kit kit, String source) {
    page.append("\n### Sections\n");
    for (Kit.Section section : kit.sections()) {
      var cells = new LinkedHashMap<Cell, BlockState>();
      for (int row = 0; row < section.height(); row++) {
        for (int column = 0; column < section.width(); column++) {
          var paint = section.cells().get(row).get(column).paint();
          if (paint.isEmpty()) {
            continue;
          }
          BlockState block = painted(kit, paint.orElseThrow());
          for (int station = 0; station < section.bay(); station++) {
            cells.put(new Cell(column, section.height() - 1 - row, station), block);
          }
        }
      }
      String size =
          section.width()
              + " wide and "
              + section.height()
              + " high, with a bay of "
              + section.bay()
              + ". ";
      describe(section.name(), size + comment(source, "section", section.name()));
      picture(kit, section.name(), section.name(), cells, true);
    }
  }

  private void braces(Kit kit, String source) {
    page.append("\n### Braces\n\n");
    page.append("From left to right, the block for a line that is flat, gentle, diagonal and ");
    page.append("steep.\n");
    for (Kit.Brace brace : kit.braces()) {
      var cells = new LinkedHashMap<Cell, BlockState>();
      List<BlockState> bands = bands(brace);
      for (int band = 0; band < bands.size(); band++) {
        cells.put(new Cell(2 * band, 0, 0), bands.get(band));
      }
      describe(brace.name(), comment(source, "brace", brace.name()));
      picture(kit, "brace_" + brace.name(), brace.name(), cells, false);
    }
  }

  private void parts(Kit kit, String source) {
    page.append("\n### Parts\n");
    for (Kit.Part part : kit.parts()) {
      long back = part.cells().stream().mapToLong(Kit.Cell::forward).min().orElseThrow();
      long low = part.cells().stream().mapToLong(Kit.Cell::up).min().orElseThrow();
      long left = part.cells().stream().mapToLong(Kit.Cell::right).min().orElseThrow();
      var cells = new LinkedHashMap<Cell, BlockState>();
      for (Kit.Cell cell : part.cells()) {
        var at =
            new Cell(
                (int) (cell.right() - left),
                (int) (cell.up() - low),
                (int) (cell.forward() - back));
        cells.put(at, painted(kit, cell.role()));
      }
      String size =
          extent(cells, Cell::x)
              + " wide, "
              + extent(cells, Cell::y)
              + " high and "
              + extent(cells, Cell::z)
              + " long. ";
      describe(part.name(), size + comment(source, "part", part.name()));
      picture(kit, "part_" + part.name(), part.name(), cells, false);
    }
  }

  private static int extent(Map<Cell, BlockState> cells, ToIntFunction<Cell> at) {
    return 1 + cells.keySet().stream().mapToInt(at).max().orElseThrow();
  }

  private void describe(String name, String text) {
    page.append("\n#### `" + name + "`\n\n" + text + "\n\n");
  }

  /// Draws the cells into the file of that name and shows it on the page.
  private void picture(
      Kit kit, String file, String name, Map<Cell, BlockState> cells, boolean run) {
    String path = kit.name() + "/" + file + ".svg";
    String svg = BlockDrawing.svg(kit.name() + " " + file, cells, run);
    if (files.put(FOLDER.resolve(path), svg) != null) {
      throw new AssertionError("two entries of " + kit.name() + " would share " + path);
    }
    page.append("![" + name + " of " + kit.name() + "](kits/" + path + ")\n");
  }

  private static List<BlockState> bands(Kit.Brace brace) {
    return List.of(brace.flat(), brace.gentle(), brace.diagonal(), brace.steep());
  }

  /// The block of a paint of a section or a part, which in the shipped kits is a role.
  private static BlockState painted(Kit kit, String paint) {
    return kit.roles().stream()
        .filter(role -> role.name().equals(paint))
        .map(Kit.Role::block)
        .findFirst()
        .orElseThrow(() -> new AssertionError("the pictures draw no paint but a role: " + paint));
  }

  private static String source(String name) {
    try {
      return Files.readString(KITS.resolve(name + ".aekit"));
    } catch (IOException unreadable) {
      throw new UncheckedIOException(unreadable);
    }
  }

  /// The comment lines directly above an entry of a kit, as one line.
  private static String comment(String source, String kind, String name) {
    var found =
        Pattern.compile("(?m)((?:^# .*\\n)+)^" + kind + " " + name + " \\{").matcher(source);
    if (!found.find()) {
      throw new AssertionError("the " + kind + " " + name + " has no comment above it");
    }
    return found
        .group(1)
        .lines()
        .map(line -> line.substring(2))
        .reduce((a, b) -> a + " " + b)
        .get();
  }
}
