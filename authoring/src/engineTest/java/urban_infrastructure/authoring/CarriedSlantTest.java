package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.LongBinaryOperator;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.RoleName;
import org.assemblyengine.extension.api.Scope;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/// Bridges that carry a road, mostly on a slant, solved again once they and the road are built. The
/// road's deck is at height 64, on rock a block under it for a number of stations at each end, over
/// a bed at height 14. The road is laid as the stand-in road lays it and claims its deck as that
/// road does.
final class CarriedSlantTest {
  private static final long DECK = 64;
  private static final long BED = 14;
  private static final String GRAY = "minecraft:gray_concrete";
  private static final Position FROM = new Position(14, DECK, 16);
  private static final Position TO = new Position(81, DECK, 49);

  /// Every shipped type at a slope of 1/2, the suspension bridge toward each quarter, straight, at
  /// 45 degrees and at the other slopes and widths.
  @ParameterizedTest
  @CsvSource({
    "std_suspension, 67, 33, 5, 30",
    "std_suspension, -33, 67, 7, 30",
    "std_suspension, -67, -33, 3, 30",
    "std_suspension, 33, -67, 9, 30",
    "std_suspension, 75, -25, 5, 30",
    "std_suspension, 30, 75, 7, 30",
    "std_suspension, -75, 50, 9, 30",
    "std_suspension, -15, -75, 3, 30",
    "std_suspension, 68, 0, 5, 30",
    "std_suspension, 68, 68, 5, 20",
    "std_piers, 67, 33, 5, 6",
    "std_bents, 67, 33, 9, 6",
    "std_beam, 14, 7, 5, 4",
    "std_truss, 67, 33, 5, 6",
    "std_arch, 67, 33, 5, 6"
  })
  void aBridgeOnASlantSolvesTheSameOverItsBuiltRoad(
      String type, long dx, long dz, long width, long bank) {
    var from = new Position(30, DECK, 30);
    var to = new Position(from.x() + dx, DECK, from.z() + dz);
    var site = new Carried(type, from, to, width, DECK - 1, bank);
    Solution first = site.solved();

    site.build(first);

    Solution again = site.solved();
    assertEquals(first.data(), again.data());
    assertEquals(first.others().getFirst().data(), again.others().getFirst().data());
  }

  /// Every shipped type straight, at 45 degrees and at slopes of 1/2, 1/3 and 2/3, with rock under,
  /// at and above the deck at each end. The first solve is made before anything is built, and the
  /// next two once the road stands and once the bridge does too.
  @ParameterizedTest
  @MethodSource("table")
  void aBridgeSolvesTheSameBeforeAndAfterItsRoadIsBuilt(
      String type, long dx, long dz, long rock, long bank) {
    var from = new Position(30, DECK, 30);
    var to = new Position(from.x() + dx, DECK, from.z() + dz);
    var site = new Carried(type, from, to, 5, rock, bank);
    Solution first = site.solved();

    site.road.forEach(site::put);
    assertSameAnswer(first, site.solved());

    site.build(first);
    assertSameAnswer(first, site.solved());
  }

  /// A bent road with rock one block over its deck around both ends.
  @Test
  void aBridgeOnABentRoadSolvesTheSameOverItsBuiltRoad() {
    var line =
        List.of(new Position(4, DECK, 6), new Position(45, DECK, -12), new Position(88, DECK, 11));
    var site = new Carried("std_suspension", line, 3, aroundEnds(line, DECK + 1, 20), GRAY);
    Solution first = site.solved();

    site.build(first);

    assertSameAnswer(first, site.solved());
  }

  /// Stone is natural ground, and a deck laid of it over rock would read as more of that rock.
  @Test
  void aDeckOfStoneIsTheRoadsAndNoRock() {
    var line = List.of(new Position(30, DECK, 30), new Position(98, DECK, 30));
    var ends = aroundEnds(line, DECK - 1, 30);
    var site = new Carried("std_piers", line, 5, ends, "minecraft:stone");
    Solution first = site.solved();

    site.build(first);

    assertSameAnswer(first, site.solved());
  }

  /// The deck past a bridge's ends is the road's too. Here the rock reaches over it, and the road
  /// has yet to cut it at the first solve.
  @Test
  void aBridgeAlongAPartOfItsRoadSolvesTheSameOverTheBuiltRoad() {
    var from = new Position(0, DECK, 0);
    var to = new Position(48, DECK, 24);
    var site = new Carried("std_truss", from, to, 7, DECK + 1, 11);
    site.site.bridge.put("from", 5L);
    site.site.bridge.put("to", 38L);
    Solution first = site.solved();

    site.road.forEach(site::put);
    assertSameAnswer(first, site.solved());

    site.build(first);
    assertSameAnswer(first, site.solved());
  }

  private static LongBinaryOperator aroundEnds(List<Position> line, long rock, long reach) {
    Position start = line.getFirst();
    Position end = line.getLast();
    return (x, z) -> near(start, x, z, reach) || near(end, x, z, reach) ? rock : BED;
  }

  private static boolean near(Position at, long x, long z, long reach) {
    return (x - at.x()) * (x - at.x()) + (z - at.z()) * (z - at.z()) <= reach * reach;
  }

  private static Stream<Arguments> table() {
    var rows = new ArrayList<Arguments>();
    for (String type :
        List.of(
            "std_piers",
            "std_bents",
            "std_flared",
            "std_beam",
            "std_truss",
            "std_arch",
            "std_suspension")) {
      boolean beam = type.equals("std_beam");
      long[][] directions =
          beam
              ? new long[][] {{14, 0}, {12, 12}, {14, 7}, {15, 5}, {12, 8}}
              : new long[][] {{68, 0}, {48, 48}, {66, 33}, {66, 22}, {66, 44}};
      for (long[] direction : directions) {
        for (long rock : new long[] {DECK - 1, DECK, DECK + 2}) {
          long bank = beam ? 4 : type.equals("std_suspension") ? 30 : 6;
          rows.add(Arguments.of(type, direction[0], direction[1], rock, bank));
        }
      }
    }
    return rows.stream();
  }

  private static void assertSameAnswer(Solution first, Solution again) {
    assertEquals(first.data(), again.data());
    assertEquals(first.others().getFirst().data(), again.others().getFirst().data());
  }

  /// The road claims the rest of its deck, and somebody's blocks stand where its curb would be at
  /// the start.
  @Test
  void blocksThatTheRoadDoesNotClaimStopTheSolve() {
    var site = new Carried("std_suspension", FROM, TO, 5);
    List<Position> theirs = site.road.keySet().stream().filter(at -> at.x() <= 30).toList();
    theirs.forEach(site.road::remove);
    site.claim(Formation.Holding.HELD);
    theirs.forEach(at -> site.put(at, "minecraft:stone_bricks"));

    assertStopsAt(site, "minecraft:stone_bricks at [13, 64, 18]");
  }

  /// The curb is the road's by the columns of its line alone, and not by anything it says it holds.
  @ParameterizedTest
  @EnumSource(names = {"GIVING_BACK", "OWED"})
  void aBlockOfTheDeckStopsTheSolveWhereTheRoadNoLongerHoldsTheCell(Formation.Holding holding) {
    var site = new Carried("std_suspension", FROM, TO, 5);
    site.claim(holding);
    site.road.forEach(site::put);

    assertStopsAt(site, "minecraft:smooth_stone at [13, 64, 18]");
  }

  /// A structure that carries a road knows of its deck alone, so a claim elsewhere excuses no
  /// block.
  @Test
  void aClaimAboveTheDeckIsNotTheRoadsDeck() {
    var site = new Carried("std_suspension", FROM, TO, 5);
    List<Position> above =
        site.road.keySet().stream()
            .filter(at -> at.x() <= 30)
            .map(at -> new Position(at.x(), at.y() + 1, at.z()))
            .toList();
    above.forEach(at -> site.road.put(at, "minecraft:stone_bricks"));
    site.claim(Formation.Holding.HELD);
    above.forEach(at -> site.put(at, "minecraft:stone_bricks"));

    assertStopsAt(site, "minecraft:stone_bricks at [18, 65, 15]");
  }

  /// A road may claim the course under its deck with the deck, in one run of a column.
  @Test
  void aDeckAtTheTopOfALongerClaimIsTheRoads() {
    var site = new Carried("std_suspension", FROM, TO, 5);
    site.claim(Formation.Holding.HELD, 1);
    Solution first = site.solved();

    site.build(first);

    assertEquals(first.data(), site.solved().data());
  }

  /// A block of somebody's in each anchorage, so that the box around them takes in the curb.
  @Test
  void theReasonNamesSomebodysBlockAndNotTheRoadBesideIt() {
    var site = new Carried("std_suspension", FROM, TO, 5);
    site.road.forEach(site::put);
    site.put(new Position(16, DECK, 22), "minecraft:stone_bricks");
    site.put(new Position(20, DECK, 14), "minecraft:stone_bricks");

    assertStopsAt(site, "minecraft:stone_bricks at [16, 64, 22]");
  }

  /// A road that is solved and not yet built claims cells where the rock still is. The road will
  /// cut it, so no support stands on it, as none does once the road is built. A road that keeps no
  /// formation says nothing, and there the rock bears.
  @Test
  void rockThatTheRoadHasYetToBuildOverIsNoRock() {
    var unclaimed = new Carried("std_suspension", FROM, TO, 5, DECK, 30);
    unclaimed.site.roadFiles.clear();
    var claimed = new Carried("std_suspension", FROM, TO, 5, DECK, 30);

    assertNotEquals(unclaimed.solved().data(), claimed.solved().data());
  }

  /// The arch reaches the curb of the return beside it. The road is known from the line alone, and
  /// the same stop must name it once the road stands.
  @Test
  void anArchKeepsClearOfTheLowerReturnOfItsRoad() {
    var line =
        List.of(
            new Position(2, 64, 8),
            new Position(118, 64, 8),
            new Position(118, 64, 52),
            new Position(102, 64, 52),
            new Position(83, 61, 52),
            new Position(50, 61, 52),
            new Position(50, 61, 14),
            new Position(2, 61, 14));
    var site =
        new Carried("std_arch", line, 5, (x, z) -> z >= 11 ? 60 : x < 7 || x > 86 ? 63 : 50, GRAY);
    site.site.bridge.put("from", 1L);
    site.site.bridge.put("to", 88L);

    var first = assertInstanceOf(Stopped.class, site.site.solve());
    site.road.forEach(site::put);
    var built = assertInstanceOf(Stopped.class, site.site.solve());

    assertEquals(first.summary(), built.summary());
    assertTrue(first.summary().contains("station "), first.summary());
    assertTrue(first.summary().contains("road"), first.summary());
    assertNamesRoadwayCell(site, first);
    assertEquals("carries", first.stops().getFirst().subject().orElseThrow().member().text());
  }

  /// A sloping crossing has filled columns on the inside of the bend. Each column takes the nearest
  /// station of its own pass, including those between the walked offsets.
  @Test
  void theFullBandOfASlopingReturnHasItsOwnHeights() {
    var line =
        List.of(
            new Position(54, 53, -4),
            new Position(30, 67, 52),
            new Position(0, 67, 52),
            new Position(0, 64, 24),
            new Position(84, 64, 24));
    var site = approach("std_piers", line, List.of(0L, 0L, 0L), false, 81);
    var road = HostLine.read(site.site.problem(), new Name("road")).roadway();
    var lower = site.site.design().roadways().getLast().cells();

    assertEquals(
        road.stream().filter(CarriedSlantTest::underTheCrossing).toList(),
        lower.stream().filter(CarriedSlantTest::underTheCrossing).toList());
  }

  private static boolean underTheCrossing(Position at) {
    return at.y() < 64 && at.z() >= 22 && at.z() <= 26 && at.x() >= 30 && at.x() <= 54;
  }

  /// The corner of the box around all the conflicts is not necessarily on the road. Name the cell
  /// with least clearance, at its own station, even if another cell comes first in plan.
  @Test
  void theStopNamesTheRoadwayCellWithLeastClearance() {
    var line =
        List.of(
            new Position(65, 61, -4),
            new Position(65, 61, 52),
            new Position(34, 62, 52),
            new Position(34, 62, 0),
            new Position(0, 62, 0),
            new Position(0, 64, 24),
            new Position(84, 64, 24));
    var site = approach("std_piers", line, List.of(0L, 0L, 0L, 0L, 0L), false, 81);

    var stopped = assertInstanceOf(Stopped.class, site.site.solve());

    assertTrue(stopped.summary().contains("station 229"), stopped.summary());
    assertTrue(stopped.summary().contains("at [32, 62, 23]"), stopped.summary());
    assertNamesRoadwayCell(site, stopped);
  }

  /// The reported place has to be an actual cell of the lower road inside the stop's box.
  private static void assertNamesRoadwayCell(Carried site, Stopped stopped) {
    var roadway = HostLine.read(site.site.problem(), new Name("road")).roadway();
    Box box = stopped.stops().getFirst().box();
    assertTrue(
        roadway.stream()
            .filter(at -> HostLine.contains(box, at))
            .anyMatch(at -> stopped.summary().contains("at " + BridgeCheck.told(at))),
        stopped.summary());
  }

  /// The lower pass through the same columns has its own height, even where the earlier pass owns
  /// the column. The pier wanted at the crossing must move or be left out.
  @Test
  void piersKeepClearOfTheRoadPassingUnderItself() {
    var line =
        List.of(
            new Position(0, 64, 0),
            new Position(108, 64, 0),
            new Position(108, 64, 68),
            new Position(44, 54, 68),
            new Position(44, 54, -12));
    var site = new Carried("std_piers", line, 5, (x, z) -> BED, GRAY);
    site.site.bridge.put("to", 80L);

    Solution first = site.solved();
    site.build(first);

    assertSameAnswer(first, site.solved());
    assertTrue(
        site.site.changes().keySet().stream()
            .filter(at -> !site.road.containsKey(at))
            .noneMatch(at -> Math.abs(at.x() - 44) <= 2 && at.y() >= 54 && at.y() <= 58));
  }

  /// A climb straight into the bridge meets its abutment at the end of the stretch.
  @Test
  void anApproachCanClimbStraightToTheBridge() {
    var site = new Carried("std_piers", new Position(0, 62, 0), new Position(96, 68, 0), 5, BED, 1);
    site.site.bridge.put("from", 24L);
    site.site.bridge.put("to", 80L);

    Solution first = site.solved();
    site.build(first);

    assertSameAnswer(first, site.solved());
  }

  /// An intermediate waypoint on a straight climb does not turn the curb beside an abutment into a
  /// return. Its nearest station can lie past the walked band of the bridge.
  @Test
  void aStraightClimbWithAnIntermediateWaypointHasNoReturn() {
    var line =
        List.of(new Position(0, 64, 0), new Position(67, 66, 63), new Position(134, 68, 126));
    var site = new Carried("std_piers", line, 9, (x, z) -> BED, GRAY);
    site.site.bridge.put("from", 5L);
    site.site.bridge.put("to", 64L);

    Solution first = site.solved();
    site.road.forEach(site::put);

    assertSameAnswer(first, site.solved());
  }

  /// A corner near either end of the bridge belongs to the approach even where the inside edge of
  /// the bend and the abutment stand in the same column.
  @ParameterizedTest
  @CsvSource({"2, false", "3, false", "4, false", "2, true", "3, true", "4, true"})
  void theApproachCanTurnOnAClimb(int distance, boolean reverse) {
    var line = List.of(new Position(0, 59, 30), new Position(0, 64, 0), new Position(80, 64, 0));
    var site = approach("std_piers", line, List.of(0L), reverse, 80 - distance);

    Solution first = site.solved();
    site.road.forEach(site::put);

    assertSameAnswer(first, site.solved());
  }

  /// The road leaves the deck behind and returns underneath. Rounding both corners of the approach
  /// puts the crossing in adjacent runs, which alone would lose the lower pass.
  @ParameterizedTest
  @CsvSource({"0, false", "0, true", "10, false", "10, true"})
  void aHairpinReturnsBelowTheBridge(long radius, boolean reverse) {
    var line =
        List.of(
            new Position(44, 61, 60),
            new Position(44, 61, 0),
            new Position(0, 61, 0),
            new Position(0, 64, 24),
            new Position(84, 64, 24));
    var site = approach("std_piers", line, List.of(0L, radius, radius), reverse, 81);

    assertStopsAt(site, "2 blocks clear over road");
    site.road.forEach(site::put);
    assertStopsAt(site, "2 blocks clear over road");
  }

  /// The band of the lower leg still touches the upper deck. Only the first five stations beyond
  /// the stretch are approach, so the arch cannot take the curb of the lower leg.
  @ParameterizedTest
  @CsvSource({"false", "true"})
  void aTurnThatNeverLeavesTheDeckStillHasAnEndToItsApproach(boolean reverse) {
    var line =
        List.of(
            new Position(84, 63, 5),
            new Position(0, 63, 5),
            new Position(0, 64, 0),
            new Position(84, 64, 0));
    var site = approach("std_arch", line, List.of(0L, 0L), reverse, 83);

    assertStopsAt(site, "blocks of road at [3, 63, 3]");
  }

  /// Carry the last part of the route, or the first part of the same route in reverse.
  private static Carried approach(
      String type, List<Position> line, List<Long> radii, boolean reverse, int length) {
    var site = new Carried(type, reverse ? line.reversed() : line, radii);
    int end = StructureLine.read(site.site.problem()).stations().size() - 1;
    site.site.bridge.put("from", reverse ? 0L : (long) end - length);
    site.site.bridge.put("to", reverse ? (long) length : (long) end);
    return site;
  }

  @ParameterizedTest
  @CsvSource({"3, 74", "0, 68", "8, 71"})
  void aBuiltBridgeMovesToAnotherStretchOfItsRoad(long first, long last) {
    var site = new Carried("std_suspension", FROM, TO, 5);
    site.build(site.solved());
    site.site.bridge.put("from", first);
    site.site.bridge.put("to", last);
    site.build(site.solved());
    Map<Position, String> moved = site.site.changes();

    site.build(site.solved());

    assertEquals(moved, site.site.changes());
  }

  private static void assertStopsAt(Carried site, String block) {
    var stopped = assertInstanceOf(Stopped.class, site.site.solve());
    assertTrue(stopped.summary().contains(block), stopped.summary());
  }

  /// A site with a bridge that carries a level road.
  private static final class Carried {
    final BridgeSite site;
    final Map<Position, String> road = new LinkedHashMap<>();

    Carried(String type, Position from, Position to, long width) {
      this(type, from, to, width, DECK - 1, 30);
    }

    /// @param rock the height of the rock under each end of the road
    /// @param bank how many stations at each end have that rock under them
    Carried(String type, Position from, Position to, long width, long rock, long bank) {
      this(type, List.of(from, to), width, banks(from, to, rock, bank), GRAY);
    }

    Carried(
        String type, List<Position> line, long width, LongBinaryOperator ground, String surface) {
      this(type, line, width, ground, surface, Collections.nCopies(line.size() - 2, 0L));
    }

    Carried(String type, List<Position> line, List<Long> radii) {
      this(type, line, 5, (x, z) -> BED, GRAY, radii);
    }

    Carried(
        String type,
        List<Position> line,
        long width,
        LongBinaryOperator ground,
        String surface,
        List<Long> radii) {
      site = BridgeSite.straight(type, 40);
      site.road.put("line", line);
      site.road.put("radius", radii);
      site.road.put("width", width);
      site.bridge.remove("path");
      site.bridge.remove("width");
      site.bridge.put("carries", "road");
      site.bounds = new Box(new Position(-128, 0, -128), new Position(191, 127, 191));
      site.engine = forms -> EngineLowering.lower(EngineSite.BOX, forms);
      site.ground = ground;
      if (line.stream().anyMatch(at -> at.y() != line.getFirst().y())) {
        site.bridge.put("max_grade", new Rational(1, 5));
        // A walked sweep has one height. Give a climbing road the deck of each pass instead.
        var carried = StructureLine.read(site.problem());
        CarriedDeck.whole(carried, width).forEach(at -> road.put(at, surface));
      } else {
        lay(line, width, surface);
      }
      claim(Formation.Holding.HELD);
    }

    Solution solved() {
      Object outcome = site.solve();
      if (outcome instanceof Stopped stopped) {
        throw new AssertionError(stopped.summary());
      }
      return (Solution) outcome;
    }

    /// Accepts a solve and builds it and the road.
    void build(Solution solution) {
      site.build(site.accept(solution));
      road.forEach(this::put);
    }

    private static LongBinaryOperator banks(Position from, Position to, long rock, long bank) {
      long dx = to.x() - from.x();
      long dz = to.z() - from.z();
      long stations = Math.max(Math.abs(dx), Math.abs(dz));
      return (x, z) -> {
        double along =
            (double) ((x - from.x()) * dx + (z - from.z()) * dz) / (dx * dx + dz * dz) * stations;
        return along < bank || along > stations - bank ? rock : BED;
      };
    }

    /// The deck of the stand-in road: one walked sweep, with its curbs outermost.
    private void lay(List<Position> line, long width, String surface) {
      var sections = new ArrayList<Section>();
      for (long across = -width / 2; across <= width / 2; across++) {
        boolean curb = Math.abs(across) == width / 2;
        var role =
            new Role(
                new RoleName(curb ? "roadfixture:edge" : "roadfixture:deck"),
                curb ? SpatialClass.EDGE : SpatialClass.SURFACE,
                Scope.UNSCOPED);
        var block = new BlockState(curb ? "minecraft:smooth_stone" : surface, Map.of());
        var part = Part.of(role, curb ? "edge" : "deck", block);
        var name = Optional.of(new Name("s" + (across + width / 2)));
        sections.add(new Section(across, 0, 0, part, name));
      }
      var sweep =
          new Form.Sweep(
              line.stream().<Anchor>map(Anchor.At::new).toList(),
              Collections.nCopies(line.size(), 0L),
              Path.Laying.WALKED,
              List.of(),
              List.of(),
              List.of(new Key(new Place.Station(0), sections)),
              List.of());
      var lowered = (Lowered) EngineLowering.lower(EngineSite.BOX, List.of(sweep));
      lowered.cells().forEach((at, cell) -> road.put(at, cell.state().block()));
    }

    /// Writes the road's formation, which claims every cell of its deck.
    void claim(Formation.Holding holding) {
      claim(holding, 0);
    }

    /// @param under how many cells under the deck each claim takes in
    void claim(Formation.Holding holding, int under) {
      var formation = Formation.builder();
      var air = new BlockState("minecraft:air", Map.of());
      for (Position at : road.keySet()) {
        int x = Math.toIntExact(at.x());
        int y = Math.toIntExact(at.y());
        int z = Math.toIntExact(at.z());
        switch (holding) {
          case HELD -> formation.hold(x, z, y - under, y, air);
          case GIVING_BACK -> formation.giveBack(x, z, y - under, y, air);
          case OWED -> formation.owe(x, z, y - under, y, air);
        }
      }
      var bytes = new ByteArrayOutputStream();
      try {
        formation.writeTo(bytes);
      } catch (IOException impossible) {
        throw new UncheckedIOException(impossible);
      }
      site.roadFiles.put("formation", ByteBuffer.wrap(bytes.toByteArray()));
    }

    /// Puts a block into the world as it now is.
    void put(Position at, String block) {
      site.put(at, new BlockState(block, Map.of()));
    }
  }
}
