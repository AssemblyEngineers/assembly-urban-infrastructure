package urban_infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.ElementKind;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.MemberPresentation;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Registry;
import org.assemblyengine.extension.api.SettingsDeclaration;
import org.junit.jupiter.api.Test;

final class EngineTest {
  @Test
  void declaresTheTwoClearancesAsOptionalIntegersWithTheirDefaultsAndRange() {
    SettingsDeclaration settings = registeredSettings();

    assertEquals(new Name("urban_infrastructure"), settings.group());
    assertEquals(
        List.of(
            Member.optional(new Name("clear_over_road"), Member.Type.INTEGER),
            Member.optional(new Name("clear_over_water"), Member.Type.INTEGER)),
        settings.members());
    assertFacts(settings, 0, "Clearance over roads", 4);
    assertFacts(settings, 1, "Clearance over water", 6);
  }

  private static void assertFacts(
      SettingsDeclaration settings, int place, String label, long blocks) {
    MemberPresentation.Declaration declaration = settings.presentation().members().get(place);
    var expected =
        MemberPresentation.builder()
            .label(label)
            .description(declaration.facts().description().orElseThrow())
            .group(new Name("clearances"))
            .unit("blocks")
            .minimum(0)
            .maximum(64)
            .defaultValue(blocks)
            .build();

    assertEquals(settings.members().get(place), declaration.member());
    assertEquals(expected, declaration.facts());
  }

  private static SettingsDeclaration registeredSettings() {
    var kinds = new ArrayList<String>();
    var registered = new ArrayList<SettingsDeclaration>();
    var registry =
        (Registry)
            Proxy.newProxyInstance(
                Registry.class.getClassLoader(),
                new Class<?>[] {Registry.class},
                (_, method, arguments) -> {
                  switch (method.getName()) {
                    case "settings" -> registered.add((SettingsDeclaration) arguments[0]);
                    case "elementKind" -> kinds.add(((ElementKind) arguments[0]).name().text());
                    case "role", "report" -> {}
                    default -> throw new AssertionError(method);
                  }
                  return null;
                });

    new Engine().register(registry);

    assertEquals(1, registered.size());
    assertEquals(
        List.of(
            "bridge_type",
            "wall_type",
            "tunnel_type",
            "lock_type",
            "bridge",
            "wall",
            "fixtures",
            "tunnel",
            "lock"),
        kinds);
    return registered.getFirst();
  }
}
