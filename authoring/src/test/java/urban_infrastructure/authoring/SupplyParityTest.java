package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;

/// A design can give the same blocks as a solved crossing, or just a bound on its footprint.
final class SupplyParityTest {
  private static final Name LANE = new Name("lane");
  private static final Name ROAD = new Name("road");
  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  private static BridgeSite fixed() {
    var site = BridgeSite.straight("fixed", 40);
    site.types =
        """
        bridge_type fixed {
          abutment = abutment
          supports = [{ part = pier at = 1/2 within = 0 long = 1 wide = 1 }]
        }
        """;
    site.ground = (x, _) -> x <= 2 || x >= 38 ? 63 : 48;
    return site;
  }

  private static TypeSupports.Settled trial(
      BridgeDesign design, Supports.Below crossing, TypeSupports.Supply supply) {
    return TypeSupports.of(design.type(), design.request())
        .settle(
            design.problem(),
            design.problem().world(),
            Set.of(),
            List.of(crossing),
            design.inWater(),
            Set.of(LANE),
            Optional.empty(),
            Map.of(LANE, supply));
  }

  @ParameterizedTest
  @ValueSource(strings = {"hand", "lane", "shown", "both", "taken", "stranger"})
  void aSolidAtTheWaterSurfaceBarsAWadingPier(String source) {
    var site = fixed();
    site.bridge.put("in_water", 1);
    var surface = new ArrayList<Position>();
    for (int x = 3; x < 38; x++) {
      for (int z = -6; z <= 6; z++) {
        for (int y = 49; y <= 54; y++) {
          var at = new Position(x, y, z);
          site.blocks.put(at, "minecraft:water");
          if (y == 54) surface.add(at);
        }
      }
    }
    var shown = new TreeMap<Position, BlockState>();
    var taken = new TreeSet<Position>();
    for (int z = -3; z <= 3; z++) {
      var at = new Position(20, 54, z);
      if (source.equals("shown") || source.equals("both")) shown.put(at, SolvedExample.BRICKS);
      if (source.equals("taken") || source.equals("both")) taken.add(at);
      if (source.equals("hand") || source.equals("lane") || source.equals("stranger")) {
        site.blocks.put(at, "minecraft:bricks");
        if (!source.equals("hand")) site.builders.put(at, new Builder(new Name(source), false));
      }
    }
    var canal = new Supports.Below(LANE, Supports.Below.Kind.WATER, surface);

    var result = trial(site.design(), canal, new TypeSupports.Supply(taken, shown));

    assertEquals(List.of(LANE), result.designOnly());
    if (source.equals("stranger")) {
      var unknown = assertInstanceOf(Supports.Answer.Unknown.class, result.answer());
      assertEquals(new Name(source), unknown.element());
    } else {
      assertInstanceOf(Supports.Answer.Refused.class, result.answer());
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aShownStoneWallIsNoGroundForTheFooting(boolean standing) {
    var site = fixed();
    var shown = new TreeMap<Position, BlockState>();
    for (int x = 18; x <= 22; x++) {
      for (int z = -3; z <= 3; z++) {
        for (int y = 49; y <= 53; y++) {
          var at = new Position(x, y, z);
          shown.put(at, SolvedExample.STONE);
          if (standing) {
            site.blocks.put(at, "minecraft:stone");
            site.builders.put(at, new Builder(LANE, false));
          }
        }
      }
    }
    var road =
        new Supports.Below(LANE, Supports.Below.Kind.ROADWAY, List.of(new Position(8, 49, 0)));

    var result = trial(site.design(), road, new TypeSupports.Supply(Set.of(), shown));

    var refusal = assertInstanceOf(Supports.Answer.Refused.class, result.answer());
    assertEquals(Optional.of(LANE), refusal.rejections().getFirst().crossed());
    var blocks = result.question().below().getLast();
    assertEquals(Supports.Below.Kind.BLOCKS, blocks.kind());
    assertEquals(shown.keySet(), Set.copyOf(blocks.cells()));
  }

  @Test
  void aThreeBlockWallUnderThePierBearsInNeitherTheNamedTrialNorTheBridgeSolve() {
    var site = fixed();
    var cells = new ArrayList<SolvedCell>();
    for (int y = 49; y <= 51; y++) {
      cells.add(new SolvedCell(new Position(20, y, 0), null, SolvedExample.DECK));
    }

    var result = compare(site, Supports.Below.Kind.ROADWAY, cells, "stone wall");

    var refusal = assertInstanceOf(Supports.Answer.Refused.class, result.answer());
    assertEquals(Optional.of(LANE), refusal.rejections().getFirst().crossed());
    assertEquals(refusal, TypeSupports.place(site.design()).outcome().answer());
    var stop = site.stopped().stops().getFirst();
    assertEquals(refusal.rejections().getFirst().box(), stop.box());
  }

  @Test
  void onlyTheGroundTheNeighborGivesBackIsShownAsStone() {
    var site = fixed();
    var returned = new Position(20, 51, 0);
    var wall = new Position(20, 52, 0);
    var cells =
        List.of(
            new SolvedCell(returned, SolvedExample.BRICKS, SolvedExample.GROUND),
            new SolvedCell(wall, null, SolvedExample.DECK));

    var trial = compare(site, Supports.Below.Kind.BESIDE, cells, "returned ground");

    assertEquals(List.of(wall), trial.question().below().getFirst().cells());
    assertEquals(SolvedExample.STONE, trial.question().world().block(returned).orElseThrow());
    assertEquals(AIR, trial.question().world().block(wall).orElseThrow());
  }

  @Test
  void aNeighborsReturnedGroundCannotGiveBearingToAnUnknownRoadBlock() {
    var design = fixed().design();
    var road =
        new Supports.Below(ROAD, Supports.Below.Kind.ROADWAY, List.of(new Position(8, 49, 0)));
    var neighbor = new Supports.Below(LANE, Supports.Below.Kind.BESIDE, List.of());
    var claimed = new Position(20, 53, 0);
    var ground =
        Map.of(
            claimed,
            SolvedExample.STONE,
            new Position(20, 52, 0),
            SolvedExample.STONE,
            new Position(20, 51, 0),
            SolvedExample.STONE);
    var supplies =
        Map.of(
            ROAD, new TypeSupports.Supply(Set.of(claimed), Map.of()),
            LANE, new TypeSupports.Supply(Set.of(), ground, ground.keySet()));

    var result =
        TypeSupports.of(design.type(), design.request())
            .settle(
                design.problem(),
                design.problem().world(),
                Set.of(),
                List.of(road, neighbor),
                false,
                Set.of(LANE),
                Optional.empty(),
                supplies);

    assertEquals(SolvedExample.STONE, result.question().world().block(claimed).orElseThrow());
    var refusal = assertInstanceOf(Supports.Answer.Refused.class, result.answer());
    assertEquals(Optional.of(ROAD), refusal.rejections().getFirst().crossed());
  }

  @Test
  void refusesGroundThatIsAlsoTakenOrHasNoState() {
    var design = fixed().design();
    var at = new Position(20, 51, 0);
    var road = new Supports.Below(LANE, Supports.Below.Kind.ROADWAY, List.of());
    var missing = new TypeSupports.Supply(Set.of(), Map.of(), Set.of(at));
    var claimed = new TypeSupports.Supply(Set.of(at), Map.of(at, SolvedExample.STONE), Set.of(at));

    assertThrows(IllegalArgumentException.class, () -> trial(design, road, missing));
    assertThrows(IllegalArgumentException.class, () -> trial(design, road, claimed));
  }

  @ParameterizedTest
  @ValueSource(ints = {204, 10464})
  void threeStackedBlocksOfACrossedStructureGiveNoBearingAsInItsFile(int seed) {
    // Keep only the three blocks of each seeded world that a footing could stand on.
    boolean piers = seed == 204;
    int length = piers ? 49 : 24;
    int floor = piers ? 44 : 45;
    int bank = piers ? 4 : 2;
    int slope = piers ? 2 : 4;
    var site = BridgeSite.straight(piers ? "std_piers" : "std_suspension", length);
    site.ground =
        (x, _) -> Math.max(floor, 63 - Math.max(0, Math.min(x, length - x) - bank) * slope);
    if (piers) {
      site.road.put("line", List.of(new Position(9, 47, -30), new Position(21, 47, 30)));
      site.road.put("width", 3L);
      site.roadFiles.put("solved", BridgeSite.emptyRoadway("road"));
    }
    var cells = new ArrayList<SolvedCell>();
    int bottom = piers ? 46 : 61;
    int column = piers ? 19 : 20;
    for (int y = bottom; y < bottom + 3; y++) {
      cells.add(new SolvedCell(new Position(column, y, -1), null, SolvedExample.DECK));
    }

    var result = compare(site, Supports.Below.Kind.BUILT, cells, "seed " + seed);

    var placed = assertInstanceOf(Supports.Answer.Placed.class, result.answer());
    var onTheStack = OptionalLong.of(bottom + 3);
    for (var place : placed.places()) {
      assertFalse(
          place.station() == column && place.footings().contains(onTheStack), place.toString());
    }
    assertEquals(placed, TypeSupports.place(site.design()).outcome().answer());
  }

  @Test
  void matchesTheNamedAnswerAndFootingsAcrossRandomWorlds() {
    var random = new Random(495);
    for (int seed = 0; seed < 180; seed++) {
      var site = BridgeSite.straight("std_piers", 40);
      int floor = 38 + random.nextInt(12);
      site.ground = (x, _) -> Math.max(floor, 63 - Math.min(x, 40 - x) * 2);
      int x = 6 + random.nextInt(29);
      int z = random.nextInt(7) - 3;
      int bottom = floor + random.nextInt(16);
      var cells = new ArrayList<SolvedCell>();
      cells.add(new SolvedCell(new Position(x, bottom, z), null, SolvedExample.DECK));
      int height = 2 + random.nextInt(5);
      for (int y = bottom + 1; y < bottom + height; y++) {
        var at = new Position(x, y, z);
        cells.add(
            switch (random.nextInt(4)) {
              case 0 -> new SolvedCell(at, null, SolvedExample.DECK);
              case 1 -> new SolvedCell(at, null, SolvedExample.RAIL);
              case 2 -> new SolvedCell(at, SolvedExample.BRICKS, SolvedExample.GROUND);
              default -> new SolvedCell(at, SolvedExample.BRICKS, null);
            });
      }
      var kind =
          switch (seed % 3) {
            case 0 -> Supports.Below.Kind.BUILT;
            case 1 -> Supports.Below.Kind.ROADWAY;
            default -> Supports.Below.Kind.BESIDE;
          };
      compare(site, kind, cells, "world " + seed);
    }
  }

  /// Supply the writes and clears of the same element, with no access to its solved file.
  private static TypeSupports.Settled compare(
      BridgeSite site, Supports.Below.Kind kind, List<SolvedCell> cells, String world) {
    if (kind == Supports.Below.Kind.BESIDE) {
      site.peers.put("lane", site.lane);
      site.bridge.put("beside", List.of("lane"));
    } else {
      site.bridge.put(
          "crosses", site.roadFiles.isEmpty() ? List.of("lane") : List.of("road", "lane"));
      if (kind == Supports.Below.Kind.BUILT) {
        site.tunnels.add("lane");
      } else {
        site.lane.put("line", List.of(new Position(8, 49, -10), new Position(8, 49, 10)));
        site.lane.put("width", 1L);
      }
    }
    var inputs = new SolvedInputs(LANE, SolvedExample.digest(1));
    site.laneFiles.put("solved", SolvedWriter.write(1, inputs, null, null, cells));
    var exact = site.trial();
    var design = site.design();
    var below =
        exact.question().below().stream()
            .filter(one -> one.kind() != Supports.Below.Kind.BLOCKS)
            .toList();
    var shown = new TreeMap<Position, BlockState>();
    var ground = new TreeSet<Position>();
    for (var cell : cells) {
      var part = cell.part();
      shown.put(cell.at(), part == null ? AIR : part.content());
      if (part != null && part.role().spatialClass() == SpatialClass.EARTH) ground.add(cell.at());
    }
    var supplies =
        new TreeMap<Name, TypeSupports.Supply>(java.util.Comparator.comparing(Name::text));
    if (!site.roadFiles.isEmpty()) supplies.put(ROAD, new TypeSupports.Supply(Set.of(), Map.of()));
    supplies.put(LANE, new TypeSupports.Supply(Set.of(), shown, ground));
    site.hidden.addAll(supplies.keySet());

    var supplied =
        TypeSupports.of(design.type(), design.request())
            .settle(
                design.problem(),
                design.problem().world(),
                Set.of(),
                below,
                false,
                Set.of(LANE),
                Optional.empty(),
                supplies);
    site.hidden.clear();

    assertEquals(List.of(), exact.designOnly(), world);
    assertEquals(below.stream().map(Supports.Below::name).toList(), supplied.designOnly(), world);
    assertEquals(exact.question().below(), supplied.question().below(), world);
    assertEquals(exact.answer(), supplied.answer(), world);
    return supplied;
  }
}
