package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTimeout;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.authoring.check.CheckKind;
import urban_infrastructure.authoring.check.CheckReport;
import urban_infrastructure.authoring.check.CheckRequest;
import urban_infrastructure.authoring.check.CheckWorld;
import urban_infrastructure.authoring.check.StructureCheck;

/// The independent check on what the layout and the Engine's lowering give for built-in bridges, on
/// rock up to y 40.
final class CheckedLayoutTest {
  private static final long BED = 40;

  /// Wide enough for the long line of the budget.
  private static final Box SITE =
      new Box(new Position(-512, -64, -512), new Position(2047, 319, 511));

  private static final Kit KIT = ShippedKitTest.shipped("plain_stone");

  private static TypeLayout lay(String type, StructureLine line, Ground ground) {
    var types = TypeLayoutTest.builtIn();
    StructureType read = StructureType.read(TypeSite.problem(types), new Name(type), BRIDGE);
    return TypeLayout.lay(
        read,
        new TypeRequest(
            line,
            forms -> EngineLowering.lower(SITE, forms),
            KIT,
            ground,
            TypeSite.ROLES,
            TypeDeck.section(new Name("deck_5"))));
  }

  private static CheckReport check(TypeLayout layout) {
    return StructureCheck.run(request(layout));
  }

  private static Lowered lowered(TypeLayout layout) {
    return assertInstanceOf(Lowered.class, EngineLowering.lower(SITE, layout.forms()));
  }

  private static CheckRequest request(TypeLayout layout) {
    Lowered lowered = lowered(layout);
    SnapshotWorld rock =
        (SnapshotWorld)
            Proxy.newProxyInstance(
                SnapshotWorld.class.getClassLoader(),
                new Class<?>[] {SnapshotWorld.class},
                (_, _, arguments) ->
                    new BlockState(
                        (int) arguments[1] <= BED ? "minecraft:stone" : "minecraft:air", Map.of()));
    var world =
        new CheckWorld(rock, "minecraft:stone"::equals, "minecraft:stone"::equals, SITE.min().y());
    return new CheckRequest(
        CheckKind.BRIDGE,
        new KeepOut(TestStructure.ARCH, List.of(), List.of()),
        lowered.cells(),
        Set.of(),
        SITE,
        world,
        List.of(),
        List.of(),
        Set.of(),
        Set.of());
  }

  private static List<String> failed(CheckReport report) {
    return report.failures().stream().map(failure -> failure.row()).toList();
  }

  @Test
  void theBridgesOnPiersAndTheBeamPassOnAStraightLine() {
    Map<String, Long> lengths = Map.of("std_piers", 60L, "std_bents", 60L, "std_beam", 16L);

    lengths.forEach((type, length) -> {
      CheckReport report = check(lay(type, EngineSite.straight(length, 0, 0), Ground.level(BED)));

      assertEquals(List.of(), failed(report), type);
    });
  }

  /// The check runs on every solve, so it has a budget, held here on as long a line as any test
  /// lays.
  @Test
  void aBridgeOfTwelveHundredStationsIsCheckedWithinASecond() {
    StructureLine line = EngineSite.straight(1199, 0, 0);
    CheckRequest request = request(lay("std_piers", line, Ground.level(BED)));

    CheckReport report = assertTimeout(Duration.ofSeconds(1), () -> StructureCheck.run(request));

    assertEquals(List.of(), failed(report));
  }

  /// A wrong solver: it takes the rock under one pier for a block higher than it is, so that pier
  /// stands a block short.
  @Test
  void aSupportShortenedByABlockIsCaught() {
    StructureLine line = EngineSite.straight(60, 0, 0);
    var pier = new ArrayList<Position>();
    Ground level = Ground.level(BED);
    for (var cell : lowered(lay("std_piers", line, level)).cells().keySet()) {
      if (cell.y() == BED + 1 && cell.x() > 5 && cell.x() < 30) {
        pier.add(cell);
      }
    }
    Ground wrong = shortUnder(level, pier);

    CheckReport report = check(lay("std_piers", line, wrong));

    assertEquals(List.of("supports_reach_bearing"), failed(report));
    assertEquals(
        pier.stream().map(at -> new Position(at.x(), at.y() + 1, at.z())).sorted().toList(),
        report.failures().getFirst().cells());
  }

  private static Ground shortUnder(Ground level, List<Position> columns) {
    return new Ground() {
      @Override
      public OptionalLong bearing(long x, long z) {
        boolean wrong = columns.stream().anyMatch(at -> at.x() == x && at.z() == z);
        return OptionalLong.of(wrong ? BED + 1 : BED);
      }

      @Override
      public long surface(long x, long z) {
        return BED;
      }

      @Override
      public Stand stand(SupportPlace place) {
        return level.stand(place);
      }

      @Override
      public int abutment(boolean atStart) {
        return 1;
      }

      @Override
      public boolean fallsAway(long x, long z, long top) {
        return false;
      }
    };
  }
}
