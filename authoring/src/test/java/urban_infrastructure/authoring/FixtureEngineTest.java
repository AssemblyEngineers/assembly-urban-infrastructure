package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.assemblyengine.extension.api.ElementKind;
import org.assemblyengine.extension.api.Registry;
import org.assemblyengine.extension.api.ReportDeclaration;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.read.Facet;
import org.assemblyengine.extension.api.report.Report;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Engine;

/// What the Engine part does with what the solver of fixtures saved.
final class FixtureEngineTest {
  /// What the component registers for the kind `fixtures`.
  private static <T> T registered(Class<T> type) {
    var found = new ArrayList<Object>();
    new Engine()
        .register(
            (Registry)
                Proxy.newProxyInstance(
                    Registry.class.getClassLoader(),
                    new Class<?>[] {Registry.class},
                    (_, _, arguments) -> {
                      found.addAll(List.of(arguments));
                      return null;
                    }));
    return found.stream()
        .filter(type::isInstance)
        .map(type::cast)
        .filter(one ->
            one instanceof ReportDeclaration report
                ? report.kind().text().equals("fixtures")
                : ((ElementKind) one).name().text().equals("fixtures"))
        .findFirst()
        .orElseThrow();
  }

  private static List<Form> lower(FixtureSite site) throws LoweringRefusal {
    return registered(ElementKind.class).lowerer().lower(site.problem().element());
  }

  private static String refusal(FixtureSite site) {
    return assertThrows(LoweringRefusal.class, () -> lower(site)).getMessage();
  }

  @Test
  void laysTheSavedBlocksWhereTheSolverPutThem() throws LoweringRefusal {
    FixtureSite site = FixtureSite.path(48);
    site.save(site.solved());

    var cells = (Form.Cells) lower(site).getFirst();

    assertEquals(
        List.of(new Position(0, 41, 0), new Position(24, 41, 0), new Position(48, 41, 0)),
        cells.parts().keySet().stream().toList());
  }

  @Test
  void refusesUntilSolvedAndOnceWhatItWasSolvedFromChanges() {
    FixtureSite site = FixtureSite.carrying("road");
    assertEquals("missing_solution", refusal(site));
    site.save(site.solved());

    site.hosted = "moved";
    assertEquals("stale_solution", refusal(site));
    site.hosted = "as written";
    site.kitted = "redrawn";
    assertEquals("stale_solution", refusal(site));
    site.kitted = "as written";
    site.lamps.put("every", 12L);
    assertEquals("stale_solution", refusal(site));
  }

  @Test
  void countsThePartsPlacedTheSpotsSkippedAndTheRunsLeftOut() {
    FixtureSite site = FixtureSite.path(96);
    site.lamps.put("part", "mast");
    site.lamps.put("link", "cable");
    site.blocks.put(new Position(48, 41, 0), "minecraft:stone_bricks");
    for (long y = 41; y <= 48; y++) {
      site.blocks.put(new Position(84, y, 0), "minecraft:stone_bricks");
    }
    site.save(site.solved());

    var report =
        (Report.Obj)
            registered(ReportDeclaration.class)
                .contributor()
                .contribute(site.problem().element(), (Facet) null);

    assertEquals(
        "parts_placed 4, parts_skipped 1, runs_left_out 1",
        report.members().entrySet().stream()
            .map(member -> member.getKey() + " " + ((Report.Int) member.getValue()).integer())
            .collect(Collectors.joining(", ")));
  }
}
