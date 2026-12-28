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
import org.assemblyengine.authoring.api.SurveyDeclaration;
import org.assemblyengine.authoring.api.ToolDeclaration;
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
  void offersTheSolversOfEachKindTheToolsThatPlaceThemAndCopyStyle() {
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

    assertEquals(
        List.of("bridge", "wall", "tunnel", "fixtures", "lock", "culvert", "weir", "conduit"),
        offered.stream()
            .filter(SolverDeclaration.class::isInstance)
            .map(each -> ((SolverDeclaration) each).kinds().getFirst().text())
            .toList());
    assertEquals(
        List.of("bridge", "wall", "tunnel", "fixtures", "lock", "culvert", "weir", "conduit"),
        offered.stream()
            .filter(ToolDeclaration.class::isInstance)
            .map(each -> ((ToolDeclaration) each).kinds().getFirst().text())
            .toList());
    assertEquals(
        List.of("copy_style"),
        offered.stream()
            .filter(SurveyDeclaration.class::isInstance)
            .map(each -> ((SurveyDeclaration) each).name().text())
            .toList());
    assertEquals(17, offered.size());
  }
}
