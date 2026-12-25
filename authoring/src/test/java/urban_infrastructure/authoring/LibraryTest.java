package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.SolverDeclaration;
import org.assemblyengine.authoring.api.ToolDeclaration;
import org.assemblyengine.extension.api.Name;
import org.junit.jupiter.api.Test;
import urban_infrastructure.authoring.check.StructureCheck;

/// Holds the authoring member of `component.json` to the build's pin and the classes it names.
final class LibraryTest {
  @Test
  void descriptorNamesThisEntryAndExportsItsPackagesAtThePinnedApi() throws IOException {
    String api = System.getProperty("urban_infrastructure.authoringApi");

    // No value holds a space, so the text can be compared without its layout.
    String descriptor = Files.readString(Path.of("component.json")).replaceAll("\\s", "");

    String expected =
        """
        "authoring":{"api":"%s","entry":"%s","exports":["%s","%s"]}\
        """
            .formatted(
                api,
                Library.class.getName(),
                Library.class.getPackageName(),
                StructureCheck.class.getPackageName());
    assertTrue(descriptor.contains(expected), descriptor);
  }

  @Test
  void offersTheSolverAndTheTwoToolsOfABridge() {
    var offered = new ArrayList<Object>();
    new Library()
        .register(
            (AuthoringRegistry)
                Proxy.newProxyInstance(
                    AuthoringRegistry.class.getClassLoader(),
                    new Class<?>[] {AuthoringRegistry.class},
                    (_, _, arguments) -> {
                      offered.add(arguments[0]);
                      return null;
                    }));

    var solver = (SolverDeclaration) offered.getFirst();
    var tools = offered.stream().skip(1).map(ToolDeclaration.class::cast).toList();

    assertEquals(List.of(new Name("bridge")), solver.kinds());
    assertEquals(
        List.of(new Name("bridge"), new Name("bridge_on_road")),
        tools.stream().map(ToolDeclaration::name).toList());
    for (var tool : tools) assertEquals(List.of(new Name("bridge")), tool.kinds());
  }
}
