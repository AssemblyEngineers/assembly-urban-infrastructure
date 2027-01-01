package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SteppedHeights;

/// Reads a road as a structure's solver does: through the solve's target, by the name it gives.
final class HostLineTest {
  private static final Name ROAD = new Name("road");

  /// A member the host's kind does not declare.
  private static final Object UNDECLARED = new Object();

  private static final Box SITE = new Box(new Position(-64, 0, -64), new Position(63, 127, 63));

  private static final List<Position> CROSSING =
      List.of(
          new Position(0, 64, 0),
          new Position(20, 64, 0),
          new Position(20, 64, 20),
          new Position(10, 74, 20),
          new Position(10, 74, -20));

  /// North for four cells, round a corner of radius 2, east to (4, 0), then up two blocks in the
  /// twelve cells to (16, 0).
  private static final Map<String, Object> ROAD_MEMBERS =
      Map.of(
          "line",
          List.of(
              new Position(0, 70, 4),
              new Position(0, 70, 0),
              new Position(4, 70, 0),
              new Position(16, 72, 0)),
          "radius",
          List.of(2L, 0L),
          "width",
          3L);

  @Test
  void givesAStationForEachCellOfTheCurvedLineAtItsHeight() {
    var problem = problem(ROAD_MEMBERS);

    HostLine road = HostLine.read(problem, ROAD);

    List<Position> expected =
        new ArrayList<>(
            List.of(
                new Position(0, 70, 4),
                new Position(0, 70, 3),
                new Position(0, 70, 2),
                new Position(0, 70, 1),
                new Position(1, 70, 1),
                new Position(1, 70, 0),
                new Position(2, 70, 0),
                new Position(3, 70, 0),
                new Position(4, 70, 0),
                new Position(5, 70, 0),
                new Position(6, 70, 0),
                new Position(7, 71, 0),
                new Position(8, 71, 0),
                new Position(9, 71, 0),
                new Position(10, 71, 0),
                new Position(11, 71, 0),
                new Position(12, 71, 0),
                new Position(13, 72, 0),
                new Position(14, 72, 0),
                new Position(15, 72, 0),
                new Position(16, 72, 0)));
    assertEquals(expected, road.stations());
    assertEquals(ROAD_MEMBERS.get("line"), road.corners());
    assertEquals(expected.size(), road.line().stations().size());
  }

  @Test
  void givesEachColumnUnderTheDeckTheHeightSquareAcrossFromIt() {
    var problem = problem(ROAD_MEMBERS);

    List<Position> roadway = HostLine.read(problem, ROAD).roadway();

    for (long x = 4; x <= 16; x++) {
      long height = x <= 6 ? 70 : x <= 12 ? 71 : 72;
      for (long z = -1; z <= 1; z++) {
        var column = new Position(x, height, z);
        assertEquals(
            List.of(column),
            roadway.stream()
                .filter(cell -> cell.x() == column.x() && cell.z() == column.z())
                .toList());
      }
    }
    assertFalse(roadway.stream().anyMatch(cell -> cell.x() == -1 && cell.z() == -1));
  }

  @Test
  void refusesAnElementWithNoLineAndSaysSo() {
    var problem = problem(Map.of("width", 3L));

    var refused = assertThrows(HostLine.Refusal.class, () -> HostLine.read(problem, ROAD));

    assertEquals("The element road has no line.", refused.getMessage());
  }

  @Test
  void refusesMembersItCannotReadALineFrom() {
    var line = List.of(new Position(0, 70, 4), new Position(0, 71, 0), new Position(12, 71, 0));

    assertRefused(
        Map.of("line", line, "radius", List.of(), "width", 3L),
        "needs one radius for each inner corner");
    assertRefused(Map.of("line", line, "radius", List.of(0L), "width", 4L), "needs an odd width");
    assertRefused(Map.of("line", line, "radius", List.of(0L)), "has no width");
    assertRefused(
        Map.of("line", line.subList(0, 1), "width", 3L), "has a line of fewer than two corners");
    assertRefused(Map.of("line", line, "radius", List.of(40L), "width", 3L), "cannot be laid");
  }

  @Test
  void takesAnOmittedRadiusAsSharpCorners() {
    // Climbing into the corner and out of it is only allowed when it is sharp.
    var line = List.of(new Position(0, 70, 0), new Position(6, 71, 0), new Position(6, 72, 6));

    List<Position> stations = read(Map.of("line", line, "width", 1L)).stations();

    assertEquals(
        List.of(
            new Position(0, 70, 0),
            new Position(1, 70, 0),
            new Position(2, 70, 0),
            new Position(3, 71, 0),
            new Position(4, 71, 0),
            new Position(5, 71, 0),
            new Position(6, 71, 0),
            new Position(6, 71, 1),
            new Position(6, 71, 2),
            new Position(6, 72, 3),
            new Position(6, 72, 4),
            new Position(6, 72, 5),
            new Position(6, 72, 6)),
        stations);
  }

  @Test
  void refusesAHostWithNoRadiusMember() {
    var line = List.of(new Position(0, 70, 0), new Position(3, 70, 0));

    assertRefused(Map.of("line", line, "radius", UNDECLARED, "width", 1L), "has no radius member");
  }

  @Test
  void refusesALineThatMissesASharpCorner() {
    // The next leg starts straight back, which takes the corner's own cell out of the walk.
    var line = List.of(new Position(0, 70, 0), new Position(0, 70, 4), new Position(1, 70, 2));

    assertRefused(
        Map.of("line", line, "radius", List.of(0L), "width", 1L),
        "folds back on itself at corner 2");
  }

  @Test
  void refusesAFoldTooDeepThatOnlyWalkingFinds() {
    var line = List.of(new Position(2, 70, 3), new Position(0, 70, 0), new Position(1, 70, 2));

    assertRefused(
        Map.of("line", line, "radius", List.of(0L), "width", 1L),
        "cannot be laid: the line folds back on itself too far");
  }

  @Test
  void refusesALineThatFoldsBackBeforeACornerItStillPasses() {
    // Corner 2's column holds the same station in both walks, but the cells before it differ.
    var line =
        List.of(
            new Position(4, 70, 5),
            new Position(1, 70, 1),
            new Position(2, 70, 2),
            new Position(2, 70, 3),
            new Position(1, 70, 0));

    assertRefused(
        Map.of("line", line, "radius", List.of(0L, 2L, 0L), "width", 1L),
        "folds back on itself at corner 2");
  }

  @Test
  void refusesALineThatEndsBeforeTheCornerItFoldedAt() {
    // The last leg goes straight back, so the whole walk is shorter than the one up to corner 2.
    var line = List.of(new Position(0, 64, 0), new Position(5, 64, 2), new Position(4, 64, 2));

    assertRefused(
        Map.of("line", line, "radius", List.of(0L), "width", 1L),
        "folds back on itself at corner 2");
  }

  @Test
  void refusesADeckTooWideForTheTurnsOfItsLine() {
    var line = List.of(new Position(0, 64, 0), new Position(20, 64, 0), new Position(20, 64, 2));

    assertRefused(
        Map.of("line", line, "radius", List.of(0L), "width", 9L),
        "has a deck 9 wide that its line cannot carry");
  }

  @Test
  void refusesALineWhoseStationsGoBackwards() {
    // Each prefix starts the whole walk, but corner 3 comes a station before corner 2.
    var line =
        List.of(
            new Position(0, 70, 5),
            new Position(1, 70, 0),
            new Position(1, 70, 1),
            new Position(0, 70, 0));

    assertRefused(
        Map.of("line", line, "radius", List.of(0L, 0L), "width", 1L),
        "folds back on itself at corner 3");
  }

  @Test
  void findsACornerThatAnEarlierLegCrossesAtItsOwnStation() {
    // South to (6, 10), round a square and back through (6, 6), then east and up one block.
    var line =
        List.of(
            new Position(6, 64, 2),
            new Position(6, 64, 10),
            new Position(2, 64, 10),
            new Position(2, 64, 6),
            new Position(6, 64, 6),
            new Position(31, 65, 6));

    List<Position> stations =
        read(Map.of("line", line, "radius", List.of(1L, 1L, 1L, 0L), "width", 3L)).stations();

    // 8 cells south, 4 west, 4 north and 4 east reach the corner at station 20, and 25 cells
    // more reach the end. The climb is half done 13 cells on, at x = 19.
    assertEquals(46, stations.size());
    assertEquals(new Position(6, 64, 6), stations.get(4));
    assertEquals(new Position(6, 64, 6), stations.get(20));
    for (int station = 20; station <= 45; station++) {
      int x = station - 14;
      assertEquals(new Position(x, x < 19 ? 64 : 65, 6), stations.get(station));
    }
  }

  @Test
  void climbsFromTheSecondPassThroughACornersColumn() {
    // East, south, west and then north across the first leg, climbing from where it crosses.
    var line =
        List.of(
            new Position(0, 64, 30),
            new Position(40, 64, 30),
            new Position(40, 64, 50),
            new Position(25, 64, 50),
            new Position(25, 64, 30),
            new Position(25, 70, -40));

    List<Position> stations =
        read(Map.of("line", line, "radius", List.of(5L, 5L, 5L, 0L), "width", 3L)).stations();

    // 40, 20, 15 and 20 cells reach the corner at station 95, and 70 cells more reach the end.
    assertEquals(166, stations.size());
    assertEquals(new Position(25, 64, 30), stations.get(25));
    for (int station = 0; station <= 95; station++) {
      assertEquals(64, stations.get(station).y(), "station " + station);
    }
    // 6 blocks in 70 cells: each block starts at the first cell past half of the one before it.
    int[] firstCells = {6, 18, 30, 41, 53, 65};
    for (int step = 0; step <= 70; step++) {
      long height = 64;
      for (int first : firstCells) {
        height += step >= first ? 1 : 0;
      }
      assertEquals(new Position(25, height, 30 - step), stations.get(95 + step));
    }
  }

  @Test
  void takesAsManyCornersAsALineMayHave() {
    HostLine road = HostLine.read(element(Map.of("line", straight(1024), "width", 1L)));

    assertEquals(1024, road.stations().size());
  }

  @Test
  void refusesMoreCornersThanALineMayHave() {
    assertRefused(
        Map.of("line", straight(1025), "width", 1L), "has a line of 1025 corners, more than 1024");
  }

  @Test
  void refusesALineLongerThanASolvedFileHolds() {
    var site = new Box(new Position(0, 0, 0), new Position(2_000_000, 127, 127));
    // The line comes straight back over its last 63 blocks, so one that is laid is refused for
    // that.
    var limit = List.of(at(0, 70, 0), at(1_048_512, 70, 0), at(1_048_449, 70, 0));
    var over = List.of(at(0, 70, 0), at(1_048_513, 70, 0), at(1_048_450, 70, 0));

    var atLimit =
        assertThrows(HostLine.Refusal.class, () -> read(Map.of("line", limit, "width", 1L), site));
    var refused =
        assertThrows(HostLine.Refusal.class, () -> read(Map.of("line", over, "width", 1L), site));

    assertEquals(
        "The element road has a line that cannot be laid: the walked path cannot be laid.",
        atLimit.getMessage());
    assertEquals(
        "The element road has a line 1048576 blocks long, measured along x and z, more than"
            + " 1048575.",
        refused.getMessage());
  }

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  /// A straight line along x with a corner in every cell.
  private static List<Position> straight(int corners) {
    return IntStream.range(0, corners).mapToObj(x -> new Position(x, 70, 0)).toList();
  }

  @Test
  void laysACurveThatAClimbFollows() {
    var line = List.of(new Position(0, 70, 8), new Position(0, 70, 0), new Position(16, 72, 0));

    HostLine road =
        HostLine.read(element(Map.of("line", line, "radius", List.of(4L), "width", 3L)));

    List<Position> stations = road.stations();
    assertEquals(70, stations.getFirst().y());
    assertEquals(72, stations.getLast().y());
    for (int station = 1; station < stations.size(); station++) {
      long rise = stations.get(station).y() - stations.get(station - 1).y();
      assertEquals(true, rise == 0 || rise == 1, "station " + station + " rises " + rise);
    }
  }

  @Test
  void placesTheStepsOfARoadThatClimbsAroundACurveSoThatNoColumnStepsTwo() {
    var line = List.of(new Position(0, 70, 30), new Position(0, 75, 0), new Position(30, 80, 0));

    // Wide enough at a sharp corner that the even grade would step two blocks.
    HostLine road =
        HostLine.read(element(Map.of("line", line, "radius", List.of(0L), "width", 15L)));

    var columns = road.laid().line().cells(15).stream().map(Path.BandCell::at).toList();
    int[] stations = SteppedHeights.stationsOf(road.stations(), columns);
    var heights = new HashMap<Position, Long>();
    for (int i = 0; i < stations.length; i++) {
      Position at = columns.get(i);
      heights.put(new Position(at.x(), 0, at.z()), road.stations().get(stations[i]).y());
    }
    heights.forEach((column, height) -> {
      for (Position beside :
          List.of(
              new Position(column.x() + 1, 0, column.z()),
              new Position(column.x(), 0, column.z() + 1))) {
        long other = heights.getOrDefault(beside, height);
        assertEquals(true, Math.abs(other - height) <= 1, column + " beside " + beside);
      }
    });
  }

  @Test
  void refusesARunThatPassesOverItselfAtAnotherHeight() {
    // Every inner corner is rounded, so the line is one run, and it crosses its own first leg.
    var line =
        List.of(
            new Position(0, 70, 0),
            new Position(20, 72, 0),
            new Position(20, 74, 20),
            new Position(10, 75, 20),
            new Position(10, 78, -10));
    var members = Map.<String, Object>of("line", line, "radius", List.of(5L, 5L, 5L), "width", 3L);

    assertRefused(members, "The element road has a line that passes over itself at [10, 0].");
  }

  @Test
  void takesARadiusOnAStraightCornerAsNoCurve() {
    var line = List.of(new Position(0, 70, 0), new Position(6, 70, 0), new Position(18, 72, 0));

    List<Position> stations =
        read(Map.of("line", line, "radius", List.of(4L), "width", 1L)).stations();

    assertEquals(19, stations.size());
    for (int x = 0; x <= 18; x++) {
      long height = x <= 8 ? 70 : x <= 14 ? 71 : 72;
      assertEquals(new Position(x, height, 0), stations.get(x));
    }
  }

  @Test
  void roundsTheHalvesOfAFallingRunUp() {
    var line = List.of(new Position(0, 70, 0), new Position(12, 68, 0));

    List<Position> stations = read(Map.of("line", line, "width", 1L)).stations();

    for (int x = 0; x <= 12; x++) {
      // Stations 3 and 9 are half a block and a block and a half down.
      long height = x <= 3 ? 70 : x <= 9 ? 69 : 68;
      assertEquals(new Position(x, height, 0), stations.get(x));
    }
  }

  @Test
  void findsHeightsBetweenTheFarthestCornersWithoutOverflowing() {
    var line = List.of(new Position(0, Long.MIN_VALUE, 0), new Position(2, Long.MAX_VALUE, 0));

    HostLine road = HostLine.read(element(Map.of("line", line, "width", 1L)));

    // Half way is half a block below 0, which goes up.
    assertEquals(
        List.of(
            new Position(0, Long.MIN_VALUE, 0),
            new Position(1, 0, 0),
            new Position(2, Long.MAX_VALUE, 0)),
        road.stations());
  }

  @Test
  void givesTheEarlierOfTwoStationsAsNear() {
    var column = new Position(0, 0, 0);

    assertEquals(
        3, HostLine.nearest(column, Map.of(new Position(-2, 0, 0), 9, new Position(2, 0, 0), 3)));
    assertEquals(
        3, HostLine.nearest(column, Map.of(new Position(-2, 0, 0), 3, new Position(2, 0, 0), 9)));
    // As near, but one ring farther out than the other.
    assertEquals(
        2, HostLine.nearest(column, Map.of(new Position(3, 0, 4), 8, new Position(5, 0, 0), 2)));
  }

  @Test
  void givesANearerStationInAFartherRing() {
    var stations = Map.of(new Position(3, 0, 3), 1, new Position(4, 0, 0), 5);

    assertEquals(5, HostLine.nearest(new Position(0, 0, 0), stations));
  }

  @Test
  void reservesBothDecksOfAColumnThatACarriedLinePassesTwice() {
    var types = TypeText.read("bridge_type t {\n abutment = abutment\n}");
    var type = StructureType.read(TypeSite.problem(types), new Name("t"), BRIDGE);
    var frame =
        new Frame(
            type.spec(),
            new TypeRequest(
                TypeSite.line(CROSSING, List.of(0L, 0L, 0L, 0L, 0L)),
                TypeSite.engine(),
                TypeSite.kit(),
                TypeCells.BED,
                TypeSite.ROLES,
                TypeDeck.carried(3, 2),
                TypeRequest.Choices.none()));

    DeckLayout.reserveHost(frame, new TypeDeck.Carried(3, 2));

    for (long z = -1; z <= 1; z++) {
      for (long y : new long[] {63, 64, 73, 74}) {
        assertTrue(frame.hostDeck.contains(new Position(10, y, z)), "y " + y + " z " + z);
        assertTrue(frame.reserved.contains(new Position(10, y, z)), "y " + y + " z " + z);
      }
    }
  }

  /// East at 64, round to the north and up, then south over the first leg at (10, 0). The legs
  /// cross square, so the columns beside the middle one are under both decks too.
  @Test
  void givesAColumnUnderTwoDecksTheHeightOfEach() {
    List<Position> roadway = read(Map.of("line", CROSSING, "width", 3L)).roadway();

    for (long x = 9; x <= 11; x++) {
      for (long z = -1; z <= 1; z++) {
        assertEquals(List.of(64L, 74L), heights(roadway, x, z), "column " + x + ", " + z);
      }
    }
  }

  @Test
  void givesAColumnUnderOneDeckOfACrossingThatDecksHeightAlone() {
    List<Position> roadway = read(Map.of("line", CROSSING, "width", 3L)).roadway();

    assertEquals(List.of(64L), heights(roadway, 8, 0));
    assertEquals(List.of(64L), heights(roadway, 12, 0));
    assertEquals(List.of(74L), heights(roadway, 10, -2));
    assertEquals(List.of(74L), heights(roadway, 10, 2));
  }

  /// The corner at (20, 0) is sharp, and the column outside it is in the band of neither leg alone.
  @Test
  void givesTheColumnThatFillsASharpCornerItsNearestStationsHeight() {
    List<Position> roadway = read(Map.of("line", CROSSING, "width", 3L)).roadway();

    assertEquals(List.of(64L), heights(roadway, 21, -1));
  }

  /// Beside this sharp turn a leg's own band reaches columns that the whole deck does not have.
  @Test
  void givesNoColumnThatTheWholeDeckDoesNotHave() {
    var line = List.of(new Position(5, 64, 58), new Position(58, 64, 36), new Position(55, 64, 31));

    HostLine road = read(Map.of("line", line, "width", 11L));

    var deck = road.line().cells(11).stream().map(cell -> cell.at()).collect(Collectors.toSet());
    var columns =
        road.roadway().stream()
            .map(at -> new Position(at.x(), 0, at.z()))
            .collect(Collectors.toSet());
    assertEquals(deck, columns);
  }

  private static List<Long> heights(List<Position> roadway, long x, long z) {
    return roadway.stream()
        .filter(cell -> cell.x() == x && cell.z() == z)
        .map(Position::y)
        .toList();
  }

  @Test
  void listsTheRoadwayInOrderOfXAndThenZ() {
    var line = List.of(new Position(0, 70, 0), new Position(2, 70, 0));

    List<Position> roadway = read(Map.of("line", line, "width", 3L)).roadway();

    assertEquals(
        List.of(
            new Position(0, 70, -1),
            new Position(0, 70, 0),
            new Position(0, 70, 1),
            new Position(1, 70, -1),
            new Position(1, 70, 0),
            new Position(1, 70, 1),
            new Position(2, 70, -1),
            new Position(2, 70, 0),
            new Position(2, 70, 1)),
        roadway);
  }

  @Test
  void keepsTheRoadwayLevelThroughACurveBetweenTwoClimbs() {
    // Up two blocks going north, level round the corner, and up two more going east.
    var line =
        List.of(
            new Position(0, 68, 20),
            new Position(0, 70, 8),
            new Position(0, 70, 0),
            new Position(8, 70, 0),
            new Position(20, 72, 0));

    List<Position> roadway =
        read(Map.of("line", line, "radius", List.of(0L, 4L, 0L), "width", 3L)).roadway();

    int north = 0;
    int curve = 0;
    int east = 0;
    for (Position cell : roadway) {
      if (cell.z() >= 8) {
        assertEquals(cell.z() >= 18 ? 68 : cell.z() >= 12 ? 69 : 70, cell.y(), cell.toString());
        north++;
      } else if (cell.x() >= 8) {
        assertEquals(cell.x() <= 10 ? 70 : cell.x() <= 16 ? 71 : 72, cell.y(), cell.toString());
        east++;
      } else {
        assertEquals(70, cell.y(), cell.toString());
        curve++;
      }
    }
    assertEquals(39, north);
    assertEquals(39, east);
    assertTrue(curve > 0);
  }

  @Test
  void refusesAHostThatReachesOutsideTheSite() {
    var far = List.of(new Position(0, 70, 0), new Position(30_000_000, 70, 0));
    var high = List.of(new Position(0, 128, 0), new Position(4, 128, 0));
    var line = List.of(new Position(0, 70, 0), new Position(4, 70, 0));

    assertRefused(Map.of("line", far, "width", 3L), "corner 2 of its line outside the assembly");
    assertRefused(Map.of("line", high, "width", 3L), "corner 1 of its line outside the assembly");
    assertRefused(Map.of("line", line, "width", 129L), "129 blocks wide, which is wider");
    assertRefused(
        Map.of("line", line, "width", 1_000_000_000_000_001L), "which is wider than the assembly");
    assertEquals(5 * 127, read(Map.of("line", line, "width", 127L)).roadway().size());
  }

  @Test
  void takesCornersOnEachSideOfTheSiteAndNonePastIt() {
    // No two of the site's faces lie at the same distance from the origin.
    var site = new Box(new Position(-10, -20, -30), new Position(15, 25, 35));

    for (Position inside :
        List.of(
            new Position(-10, 0, 0),
            new Position(15, 0, 0),
            new Position(0, -20, 0),
            new Position(0, 25, 0),
            new Position(0, 0, -30),
            new Position(0, 0, 35))) {
      var line = List.of(inside, new Position(5, inside.y(), 5));
      assertEquals(
          inside, read(Map.of("line", line, "width", 1L), site).stations().get(0), "" + inside);
    }
    for (Position outside :
        List.of(
            new Position(-11, 0, 0),
            new Position(16, 0, 0),
            new Position(0, -21, 0),
            new Position(0, 26, 0),
            new Position(0, 0, -31),
            new Position(0, 0, 36))) {
      var line = List.of(outside, new Position(5, outside.y(), 5));
      var refused =
          assertThrows(HostLine.Refusal.class, () -> read(Map.of("line", line, "width", 1L), site));
      assertTrue(refused.getMessage().contains("corner 1 of its line"), refused.getMessage());
    }
  }

  @Test
  void takesADeckAsWideAsTheLongerSideOfTheSite() {
    var along = List.of(new Position(0, 70, 0), new Position(4, 70, 0));
    var wide = new Box(new Position(-50, 0, -5), new Position(50, 127, 5));
    var deep = new Box(new Position(-5, 0, -50), new Position(5, 127, 50));

    for (Box site : List.of(wide, deep)) {
      assertEquals(5 * 101, read(Map.of("line", along, "width", 101L), site).roadway().size());
      assertThrows(HostLine.Refusal.class, () -> read(Map.of("line", along, "width", 103L), site));
    }
  }

  private static HostLine read(Map<String, Object> members) {
    return read(members, SITE);
  }

  private static HostLine read(Map<String, Object> members, Box site) {
    return HostLine.read(problem(members, site), ROAD);
  }

  private static void assertRefused(Map<String, Object> members, String reason) {
    var problem = problem(members);

    var refused = assertThrows(HostLine.Refusal.class, () -> HostLine.read(problem, ROAD));

    assertEquals(true, refused.getMessage().contains(reason), refused.getMessage());
  }

  /// An element with these members. It answers for a member left out, and for one its kind does not
  /// declare, as the Engine does.
  private static Element element(Map<String, Object> members) {
    return (Element)
        Proxy.newProxyInstance(
            Element.class.getClassLoader(),
            new Class<?>[] {Element.class},
            (_, method, arguments) -> {
              if (method.getName().equals("name")) {
                return ROAD;
              }

              Object value = members.get(((Name) arguments[0]).text());
              if (value == null) {
                throw new IllegalStateException("the design left the member out");
              }
              if (value == UNDECLARED) {
                throw new IllegalArgumentException("no such member");
              }
              return value;
            });
  }

  private static Problem problem(Map<String, Object> members) {
    return problem(members, SITE);
  }

  /// A problem over the site whose target names one element with these members.
  private static Problem problem(Map<String, Object> members, Box site) {
    Element road = element(members);
    return (Problem)
        Proxy.newProxyInstance(
            Problem.class.getClassLoader(),
            new Class<?>[] {Problem.class},
            (_, method, arguments) -> {
              if (method.getName().equals("bounds")) {
                return site;
              }
              assertEquals("named", method.getName());
              assertEquals(ROAD, arguments[0]);
              return road;
            });
  }
}
