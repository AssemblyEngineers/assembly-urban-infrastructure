package fixture.structure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.extension.api.Component;
import org.assemblyengine.extension.api.ElementKind;
import org.assemblyengine.extension.api.Registry;
import org.junit.jupiter.api.Test;
import urban_infrastructure.StructureMembers;

/// Holds the reference's table of what a structure reads to the reads that the kinds of structure
/// declare. A kind of structure is one with the member `carries`, in this extension or in the test
/// component. Run from the root of the repository, where the reference is.
final class StructureReadsTest {
  private static final String HEADING = "### What a structure reads";

  /// The cell of a row whose input is not declared as a read.
  private static final String NO_READ = "none";

  @Test
  void everyKindOfStructureDeclaresTheReadsThatTheReadmeLists() throws IOException {
    Set<String> listed = listedReads();
    List<ElementKind> structures = structureKinds(new urban_infrastructure.Engine(), new Engine());

    assertFalse(structures.isEmpty(), "no kind of structure was registered");
    var declared = new HashSet<String>();
    for (ElementKind kind : structures) {
      // A row is for the kinds that have its member. Not every kind crosses something.
      Set<String> members =
          kind.members().stream()
              .map(member -> "`" + member.name().text() + "`")
              .collect(Collectors.toSet());
      Set<String> expected =
          listed.stream()
              .filter(row -> members.contains(row.substring(0, row.indexOf(' '))))
              .collect(Collectors.toSet());
      assertEquals(expected, declaredReads(kind), kind.name().text());
      declared.addAll(expected);
    }
    assertEquals(listed, declared, "a row is for no kind");
  }

  /// Each read as the member it goes through and the class of the read, such as "`carries`
  /// `Read.OfDigest`".
  private static Set<String> declaredReads(ElementKind kind) {
    return kind.reads().stream()
        .map(
            read -> "`" + read.member().text() + "` `Read." + read.getClass().getSimpleName() + "`")
        .collect(Collectors.toSet());
  }

  private static List<ElementKind> structureKinds(Component... components) {
    var kinds = new ArrayList<ElementKind>();
    var registry =
        (Registry)
            Proxy.newProxyInstance(
                Registry.class.getClassLoader(),
                new Class<?>[] {Registry.class},
                (_, method, arguments) -> {
                  if (method.getName().equals("elementKind")) {
                    kinds.add((ElementKind) arguments[0]);
                  }
                  return null;
                });
    for (Component component : components) {
      component.register(registry);
    }
    return kinds.stream()
        .filter(kind -> kind.members().contains(StructureMembers.CARRIES))
        .toList();
  }

  /// The member and the declared read of each row of the table under [#HEADING].
  private static Set<String> listedReads() throws IOException {
    List<String> lines = Files.readAllLines(Path.of("docs/reference.md"));
    int heading = lines.indexOf(HEADING);
    assertFalse(heading < 0, "docs/reference.md has no section " + HEADING);

    List<String> table =
        lines.stream()
            .skip(heading + 1)
            .dropWhile(line -> !line.startsWith("|"))
            .takeWhile(line -> line.startsWith("|"))
            .toList();
    // The first two lines are the header and the rule under it.
    return table.stream()
        .skip(2)
        .map(line -> line.split("\\|"))
        .filter(cells -> !cells[3].strip().equals(NO_READ))
        .map(cells -> cells[2].strip() + " " + cells[3].strip())
        .collect(Collectors.toSet());
  }
}
