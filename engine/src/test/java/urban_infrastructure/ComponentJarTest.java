package urban_infrastructure;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

/// Checks the assembled component jar, the only file a site installs.
final class ComponentJarTest {
  private static final Path JAR = Path.of(System.getProperty("urban_infrastructure.jar"));
  private static final String AUTHORING = "META-INF/assembly/authoring.jar";
  private static final String STUDIO = "META-INF/assembly/studio.jar";
  private static final String LIBRARY = "META-INF/assembly/library/";

  /// The words that the authoring part and the Studio part both say. Neither part's loader reaches
  /// the other's classes, so each jar holds them.
  private static final String SHARED = "urban_infrastructure/words/";

  @Test
  void holdsOnlyTheEngineClassesTheDescriptorTheTwoPartsAndTheLibrary() throws IOException {
    Map<String, Entry> entries = entries(Files.readAllBytes(JAR));

    Set<String> topLevel =
        entries.keySet().stream().map(name -> name.split("/", 2)[0]).collect(Collectors.toSet());
    assertEquals(Set.of("META-INF", "component.json", "urban_infrastructure"), topLevel);
    assertEquals(
        List.of(
                "META-INF/LICENSE",
                "META-INF/MANIFEST.MF",
                AUTHORING,
                STUDIO,
                LIBRARY + "bridges.ae",
                LIBRARY + "conduits.ae",
                LIBRARY + "culverts.ae",
                LIBRARY + "data/kits/modern_concrete.aekit",
                LIBRARY + "data/kits/plain_stone.aekit",
                LIBRARY + "library.json",
                LIBRARY + "locks.ae",
                LIBRARY + "tunnels.ae",
                LIBRARY + "walls.ae",
                LIBRARY + "weirs.ae")
            .stream()
            .sorted()
            .toList(),
        files(entries, "META-INF/"));
    for (String name : files(entries, "urban_infrastructure/")) {
      assertTrue(name.matches("urban_infrastructure/[^/]+\\.class"), name);
    }
    assertArrayEquals(
        Files.readAllBytes(Path.of("component.json")), entries.get("component.json").content());
  }

  @Test
  void carriesTheLicenseAndTheVersionThatTheBuildWasGiven() throws IOException {
    Map<String, Entry> entries = entries(Files.readAllBytes(JAR));
    String version = System.getProperty("urban_infrastructure.version");

    assertArrayEquals(
        Files.readAllBytes(Path.of("LICENSE")), entries.get("META-INF/LICENSE").content());
    var manifest =
        new Manifest(new ByteArrayInputStream(entries.get("META-INF/MANIFEST.MF").content()));
    assertEquals(
        version.equals("unspecified") ? null : version,
        manifest.getMainAttributes().getValue("Implementation-Version"));
  }

  @Test
  void eachNestedPartHoldsItsEntryItsOwnPackageAndTheSharedWords() throws IOException {
    Map<String, Entry> entries = entries(Files.readAllBytes(JAR));

    assertPart(entries.get(AUTHORING), "urban_infrastructure/authoring/", "Library");
    assertPart(entries.get(STUDIO), "urban_infrastructure/studio/", "UrbanInfrastructureStudio");
  }

  /// A review and the Inspector would otherwise tell one reason in two ways.
  @Test
  void theSharedWordsAreTheSameInBothParts() throws IOException {
    Map<String, Entry> entries = entries(Files.readAllBytes(JAR));
    Map<String, Entry> authoring = entries(entries.get(AUTHORING).content());
    Map<String, Entry> studio = entries(entries.get(STUDIO).content());

    List<String> words = files(authoring, SHARED);
    assertTrue(words.contains(SHARED + "ReasonWords.class"), words.toString());
    assertEquals(words, files(studio, SHARED));
    for (String name : words) {
      assertArrayEquals(authoring.get(name).content(), studio.get(name).content(), name);
    }
  }

  /// Stored entries with one fixed time keep the bytes the same between checkouts, whatever the
  /// files being packed say about when they were written.
  @Test
  void storesEveryEntryWithOneTimestamp() throws IOException {
    Map<String, Entry> outer = entries(Files.readAllBytes(JAR));

    for (var jar :
        List.of(
            outer, entries(outer.get(AUTHORING).content()), entries(outer.get(STUDIO).content()))) {
      for (var entry : jar.entrySet()) {
        assertEquals(ZipEntry.STORED, entry.getValue().method(), entry.getKey());
      }
      assertEquals(1, jar.values().stream().map(Entry::time).distinct().count(), jar.toString());
    }
  }

  @Test
  void assemblingTheSameInputsAgainGivesTheSameBytes() throws IOException {
    Path again = Path.of(System.getProperty("urban_infrastructure.reassembled"));

    assertArrayEquals(Files.readAllBytes(JAR), Files.readAllBytes(again));
  }

  /// One zip entry as written, with the storage method and time its header records.
  private record Entry(int method, long time, byte[] content) {}

  private static Map<String, Entry> entries(byte[] jar) throws IOException {
    var entries = new LinkedHashMap<String, Entry>();
    try (var zip = new ZipInputStream(new ByteArrayInputStream(jar))) {
      for (var next = zip.getNextEntry(); next != null; next = zip.getNextEntry()) {
        var entry = new Entry(next.getMethod(), next.getTime(), zip.readAllBytes());
        entries.put(next.getName(), entry);
      }
    }
    return entries;
  }

  /// The names of the files under a directory, leaving out the directory entries themselves.
  private static List<String> files(Map<String, Entry> entries, String directory) {
    return entries.keySet().stream()
        .filter(name -> name.startsWith(directory) && !name.endsWith("/"))
        .sorted()
        .toList();
  }

  private static void assertPart(Entry part, String directory, String entryClass)
      throws IOException {
    List<String> classes =
        entries(part.content()).keySet().stream().filter(name -> name.endsWith(".class")).toList();
    assertTrue(classes.contains(directory + entryClass + ".class"), classes.toString());
    for (String name : classes) {
      assertTrue(name.startsWith(directory) || name.startsWith(SHARED), name);
    }
  }
}
