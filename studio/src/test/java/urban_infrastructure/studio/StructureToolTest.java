package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.SolverDeclaration;
import org.assemblyengine.authoring.api.ToolDeclaration;
import org.assemblyengine.extension.api.ElementKind;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Registry;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Engine;
import urban_infrastructure.authoring.Library;

/// Holds the module's table of tools to what the component publishes.
class StructureToolTest {
  /// The element kinds of the component that are structures: all but its types of structure, whose
  /// names end in `_type`.
  private static Set<String> publishedStructures() {
    var kinds = new ArrayList<String>();
    new Engine()
        .register(
            (Registry)
                Proxy.newProxyInstance(
                    Registry.class.getClassLoader(),
                    new Class<?>[] {Registry.class},
                    (_, method, arguments) -> {
                      if (method.getName().equals("elementKind")) {
                        kinds.add(((ElementKind) arguments[0]).name().text());
                      }
                      return null;
                    }));
    return kinds.stream().filter(kind -> !kind.endsWith("_type")).collect(Collectors.toSet());
  }

  private static List<Object> authoring() {
    var declarations = new ArrayList<>();
    new Library()
        .register(
            (AuthoringRegistry)
                Proxy.newProxyInstance(
                    AuthoringRegistry.class.getClassLoader(),
                    new Class<?>[] {AuthoringRegistry.class},
                    (_, _, arguments) -> {
                      declarations.add(arguments[0]);
                      return null;
                    }));
    return declarations;
  }

  @Test
  void hasARowForEveryKindOfStructureAndNoOther() {
    var rows = StructureTool.ALL.stream().map(StructureTool::kind).collect(Collectors.toSet());

    assertEquals(publishedStructures(), rows);
  }

  @Test
  void givesEachKindAnIconOfItsOwn() {
    var icons = StructureTool.ALL.stream().map(StructureTool::icon).collect(Collectors.toSet());

    assertEquals(StructureTool.ALL.size(), icons.size());
  }

  @Test
  void namesAnAuthoringToolThatPlacesItsKind() {
    var declared = authoring();

    for (var row : StructureTool.ALL) {
      var tool =
          declared.stream()
              .filter(ToolDeclaration.class::isInstance)
              .map(ToolDeclaration.class::cast)
              .filter(each -> each.name().text().equals(row.workerTool()))
              .findFirst()
              .orElseThrow();
      assertEquals(List.of(new Name(row.kind())), tool.kinds(), row.id());
    }
  }

  @Test
  void solvesEachKindWithTheSolverOfItsName() {
    var solvers =
        authoring().stream()
            .filter(SolverDeclaration.class::isInstance)
            .map(SolverDeclaration.class::cast)
            .toList();

    for (var row : StructureTool.ALL) {
      var solver =
          solvers.stream()
              .filter(each -> each.name().text().equals(row.kind()))
              .findFirst()
              .orElseThrow();
      assertEquals(List.of(new Name(row.kind())), solver.kinds(), row.id());
    }
  }
}
