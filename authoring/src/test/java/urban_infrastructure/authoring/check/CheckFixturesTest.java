package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Bridge;
import urban_infrastructure.authoring.KeepOut;

/// The rows about parts and runs, each on cells written by hand that break exactly that row. The
/// world is stone up to height 0.
final class CheckFixturesTest {
  private static final String PART = "part/0";

  private final Map<Position, LoweredCell> cells = new HashMap<>();

  /// A cell of the ground that is air.
  private Position hole;

  /// The cells of the world that hold a water source.
  private final Set<Position> water = new HashSet<>();

  /// The cells that the element recorded as its own.
  private final Set<Position> own = new HashSet<>();

  @Test
  void twoMastsOnTheGroundWithARunBetweenThemPassEveryRow() {
    mast(0);
    mast(4);
    run(1, 2, "0:4");
    run(2, 2, "0:4");
    run(3, 2, "0:4");

    CheckReport report = check(Set.of());

    assertEquals(
        List.of(
            "clearance_below",
            "cells_allowed",
            "inside_declared_box",
            "removals_allowed",
            "water_unchanged",
            "parts_stand",
            "links_meet_parts"),
        report.ran());
    assertEquals(List.of(), report.failures());
  }

  @Test
  void aPartOverAirBreaksOnlyTheStanding() {
    set(at(0, 2, 0), PART);

    assertOnly(check(Set.of()), "parts_stand", at(0, 2, 0));
  }

  @Test
  void anArmThatOverhangsStandsWithItsPart() {
    mast(0);
    set(at(0, 2, 1), PART);

    assertEquals(List.of(), check(Set.of()).failures());
  }

  @Test
  void aFootOverAirBreaksTheStandingWhereAnotherFootStands() {
    mast(0);
    set(at(1, 2, 0), PART);
    set(at(1, 1, 0), PART);
    set(at(1, 1, 1), PART);
    set(at(1, 1, 2), PART);

    // The piece's lowest cells are at height 1, over stone at z 0 to 2 but for the hole.
    hole = at(1, 0, 2);

    assertOnly(check(Set.of()), "parts_stand", at(1, 1, 2));
  }

  @Test
  void aPartStandsOnABlockOfTheHost() {
    set(at(0, 6, 0), PART);

    assertEquals(List.of(), check(Set.of(at(0, 5, 0))).failures());
  }

  @Test
  void aPartDoesNotStandOnACellThatTheSolveSetsAnew() {
    mast(0);
    set(at(0, 0, 0), "other");

    assertOnly(check(Set.of()), "parts_stand", at(0, 1, 0));
  }

  @Test
  void aRunMeetsTwoPartsThatTouchElsewhere() {
    mast(0);
    mast(2);
    set(at(1, 1, 0), "part/0");
    run(1, 2, "0:2");

    assertEquals(List.of(), check(Set.of()).failures());
  }

  @Test
  void aCellOfTheHostBreaksOnlyTheCellsAllowed() {
    mast(0);

    assertOnly(check(Set.of(at(0, 2, 0))), "cells_allowed", at(0, 2, 0));
  }

  @Test
  void aRunThatStopsShortOfAPartBreaksOnlyTheLinks() {
    mast(0);
    mast(4);
    run(1, 2, "0:4");
    run(2, 2, "0:4");

    assertOnly(check(Set.of()), "links_meet_parts", at(1, 2, 0), at(2, 2, 0));
  }

  @Test
  void aRunInTwoPiecesDoesNotJoinItsParts() {
    mast(0);
    mast(4);
    run(1, 2, "0:4");
    run(3, 2, "0:4");

    assertOnly(check(Set.of()), "links_meet_parts", at(1, 2, 0), at(3, 2, 0));
  }

  @Test
  void aRunWithAnEndThatMeetsNoPartBreaksOnlyTheLinks() {
    mast(0);
    mast(4);
    run(1, 2, "0:4");
    run(2, 2, "0:4");
    run(3, 2, "0:4");
    run(2, 3, "0:4");

    assertOnly(
        check(Set.of()), "links_meet_parts", at(1, 2, 0), at(2, 2, 0), at(3, 2, 0), at(2, 3, 0));
  }

  @Test
  void aRunOfOneCellMeetsAPartOnTwoOfItsSides() {
    mast(0);
    run(1, 2, "0:2");

    assertOnly(check(Set.of()), "links_meet_parts", at(1, 2, 0));
  }

  @Test
  void aRunThatEndsOnAnotherRunsPartDoesNotMeetItsOwn() {
    mast(0);
    mast(2);
    mast(8);
    run(1, 2, "0:8");

    assertOnly(check(Set.of()), "links_meet_parts", at(1, 2, 0));
  }

  @Test
  void aClosedLoopOfTwoRunsPassesWhereEachMeetsItsParts() {
    // Two rows of two masts, their runs side by side so that every cell has two neighbors.
    mast(0);
    mast(3);
    for (long x = 0; x <= 3; x += 3) {
      set(at(x, 1, 1), "part/" + (x + 10));
      set(at(x, 2, 1), "part/" + (x + 10));
    }
    run(1, 2, "0:3");
    run(2, 2, "0:3");
    set(at(1, 2, 1), "link/10:13");
    set(at(2, 2, 1), "link/10:13");

    assertEquals(List.of(), check(Set.of()).failures());
  }

  @Test
  void aCellOfTwoRunsBelongsToBoth() {
    mast(0);
    mast(2);
    run(1, 2, "0:2,0:2");

    assertEquals(List.of(), check(Set.of()).failures());
  }

  @Test
  void aBlockThatCanBeWaterloggedStandsWetWhereWaterWouldForm() {
    water.addAll(List.of(at(-1, 1, 0), at(1, 1, 0), at(0, 1, -1), at(0, 1, 1)));
    fence(at(0, 1, 0), "true");

    assertEquals(List.of(), check(Set.of()).failures());

    fence(at(0, 1, 0), "false");
    assertOnly(check(Set.of()), "water_unchanged", at(0, 1, 0));
  }

  @Test
  void aBlockMayHoldTheWaterOfItsOwnCellAndOfNoOther() {
    water.add(at(0, 1, 0));
    fence(at(0, 1, 0), "true");

    assertOnly(check(Set.of()), "water_unchanged", at(0, 1, 0));

    own.add(at(0, 1, 0));
    assertEquals(List.of(), check(Set.of()).failures());
  }

  @Test
  void aBlockThatCannotBeWaterloggedTakesNoWaterEvenOfItsOwnCell() {
    water.add(at(0, 1, 0));
    own.add(at(0, 1, 0));
    set(at(0, 1, 0), PART);

    assertOnly(check(Set.of()), "water_unchanged", at(0, 1, 0));
  }

  @Test
  void namesWhereTheWaterOfASourceCouldPourOut() {
    water.addAll(List.of(at(-1, 1, 0), at(1, 1, 0), at(0, 1, -1)));
    fence(at(0, 1, 0), "true");

    String sentence = check(Set.of()).failures().getFirst().sentence();

    assertTrue(
        sentence.endsWith(" A source at [0, 1, 0] could pour out into [0, 1, 1]."), sentence);
  }

  @Test
  void aCellThatIsLeftAsItStandsIsNoSourceForTheCellsBesideIt() {
    water.addAll(List.of(at(-1, 1, 0), at(0, 1, -1), at(1, 1, -1)));
    fence(at(0, 1, 0), "false");
    fence(at(1, 1, 0), "false");

    assertEquals(List.of(), check(Set.of(), Set.of(at(0, 1, 0))).failures());
  }

  private void fence(Position at, String waterlogged) {
    var fence = new BlockState("minecraft:oak_fence", Map.of("waterlogged", waterlogged));
    cells.put(at, new LoweredCell(fence, Optional.of(Part.of(Bridge.FIXTURE, PART, fence))));
  }

  private CheckReport check(Set<Position> host) {
    return check(host, Set.of());
  }

  private CheckReport check(Set<Position> host, Set<Position> left) {
    return StructureCheck.run(
        new CheckRequest(
            CheckKind.FIXTURES,
            new KeepOut(new Name("lamps"), List.of(), List.of()),
            cells,
            Set.of(),
            new Box(at(-8, -8, -8), at(16, 16, 8)),
            new CheckWorld(world(), "minecraft:stone"::equals, "minecraft:stone"::equals, -64),
            List.of(),
            List.of(),
            Set.of(),
            host,
            Set.of(),
            own,
            Set.of(),
            Set.of(),
            left));
  }

  private SnapshotWorld world() {
    return new SnapshotWorld() {
      @Override
      public String block(int x, int y, int z) {
        var at = new Position(x, y, z);
        if (water.contains(at)) {
          return "minecraft:water";
        }
        boolean air = y > 0 || at.equals(hole);
        return air ? "minecraft:air" : "minecraft:stone";
      }

      @Override
      public BlockState blockState(int x, int y, int z) {
        String block = block(x, y, z);
        boolean level = block.equals("minecraft:water");
        return new BlockState(block, level ? Map.of("level", "0") : Map.of());
      }

      @Override
      public boolean hasBlockEntity(int x, int y, int z) {
        return false;
      }

      @Override
      public String biome(int x, int y, int z) {
        return "minecraft:plains";
      }
    };
  }

  /// A part two blocks high on the ground.
  private void mast(long x) {
    set(at(x, 1, 0), "part/" + x);
    set(at(x, 2, 0), "part/" + x);
  }

  /// A cell of the run between the masts at two places.
  private void run(long x, long y, String joins) {
    set(at(x, y, 0), "link/" + joins);
  }

  private void set(Position at, String tag) {
    var fence = new BlockState("minecraft:oak_fence", Map.of());
    cells.put(at, new LoweredCell(fence, Optional.of(Part.of(Bridge.FIXTURE, tag, fence))));
  }

  private static void assertOnly(CheckReport report, String row, Position... at) {
    assertEquals(List.of(row), report.failures().stream().map(CheckFailure::row).toList());
    assertEquals(List.of(at), report.failures().getFirst().cells());
  }

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }
}
