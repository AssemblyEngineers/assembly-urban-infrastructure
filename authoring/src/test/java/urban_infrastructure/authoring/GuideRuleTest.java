package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;
import static urban_infrastructure.authoring.StructureType.Kind.TUNNEL;
import static urban_infrastructure.authoring.StructureType.Kind.WALL;

import earthworks.authoring.Refusal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalLong;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.SolvedSupport;

/// The cells that the points of a guide give under each join, and what follows a guide that changes
/// across. The deck is 5 wide, its offsets run from -2 to 2 and its surface is at height 0, so a
/// guide at `across = 1` on the right stands at offset 3.
final class GuideRuleTest {
  private static TypeCells bridge(String members, long length) {
    return TypeCells.of(BRIDGE, "abutment = abutment " + members, length);
  }

  private static String points(String guide, String... points) {
    return " points = [ "
        + Arrays.stream(points)
            .map(point -> "{ guide = " + guide + " " + point + " }")
            .collect(Collectors.joining(", "))
        + " ]";
  }

  // Names

  @Test
  void theColumnThatCarriesAGuidesNameMovesWithIt() {
    TypeLayout layout =
        TypeLayoutTest.lay(
            TypeText.read(
                "bridge_type t { abutment = abutment guides = [ { name = g side = right across = 1"
                    + " part = parapet } ]"
                    + points("g", "at = 0", "at = 1 across = 3")
                    + " }"),
            "t",
            TypeSite.straight(16));

    var named = new ArrayList<Long>();
    for (var key : layout.line().sweep().keys()) {
      for (var section : key.sections()) {
        if (section.name().map(new Name("g")::equals).orElse(false)) {
          named.add(section.across());
        }
      }
    }

    // The deck's right edge is at offset 2, and the guide goes from 3 to 6.
    assertEquals(List.of(3L, 4L, 5L, 6L), named.stream().distinct().toList());
  }

  /// A tunnel whose clear space is from offset -2 to 2 and 4 high, with a band along it that steps.
  private static TypeCells bore(String first, String second) {
    return TypeCells.of(
        TUNNEL,
        "clear_width = 5 clear_height = 4 portal_form = flush lining = [{ part = one }]"
            + " guides = [ { name = g side = right across = 1 join = steps part = g } ]"
            + points("g", first, second),
        12);
  }

  // Tunnels

  @Test
  void aFillThatWouldTakeTheClearSpaceIsMadeAtTheStationThatStaysOutOfIt() {
    // Beside the bore, then on its roof. At station 5 the fill would cross the bore, and at station
    // 6 it goes over it.
    TypeCells cells = bore("at = 0 up = 2", "at = 1/2 up = 4 across = -3");

    assertEquals("", band(cells, 5, 2));
    assertEquals("3", band(cells, 5, 3));
    assertEquals("5", band(cells, 6, 0));
    assertEquals("3..5", band(cells, 6, 3));

    // The other way round the fill is over the bore at the first station of the two.
    TypeCells back = bore("at = 0 up = 4 across = -3", "at = 1/2 up = 2");
    assertEquals("5", band(back, 5, 0));
    assertEquals("3", band(back, 6, 3));
  }

  /// The heights of the band in a column, empty where it has none.
  private static String band(TypeCells cells, long station, long across) {
    return Arrays.stream(cells.column(station, across).split(", "))
        .filter(run -> run.endsWith(" g"))
        .map(run -> run.substring(0, run.length() - 2))
        .collect(Collectors.joining(", "));
  }

  @Test
  void aFillWhoseClimbWouldCrossTheClearSpaceIsMadeAtTheOtherStation() {
    // Beside the bore over its roof, then in under its floor. A fill at the higher station would
    // climb down through the bore.
    TypeCells cells = bore("at = 0 up = 6", "at = 1/2 up = -3 across = -3");

    // The floor takes the columns out, and they climb beside the bore.
    assertEquals("", band(cells, 5, 0));
    assertEquals("-2..7", band(cells, 5, 3));
    assertEquals("-2", band(cells, 6, 0));
    assertEquals("-2", band(cells, 6, 3));
  }

  @Test
  void stopsAFillWhoseClimbCrossesTheClearSpaceFromEitherStation() {
    var refused =
        assertThrows(
            Refusal.class, () -> bore("at = 0 up = -3 across = -2", "at = 1/2 up = 6 across = -4"));

    assertTrue(refused.getMessage().contains("cell of the clear space"), refused.getMessage());
  }

  @Test
  void stopsAFillThatTakesTheClearSpaceFromEitherStation() {
    var refused =
        assertThrows(Refusal.class, () -> bore("at = 0 up = 2", "at = 1/2 up = 2 across = -6"));

    assertTrue(
        refused.getMessage().endsWith("it would take a cell of the clear space at station 5."),
        refused.getMessage());
  }

  // Heights

  @Test
  void straightJoinsThePointsByLinesWhoseClimbsAreFilled() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g across = 6 part = g } ]"
                + points("g", "at = 0", "at = 1/4 up = 4", "at = 1 up = 1"),
            16);

    assertEquals("0 g", cells.column(0, 6));
    assertEquals("0..1 g", cells.column(1, 6));
    assertEquals("3..4 g", cells.column(4, 6));
    assertEquals("4 g", cells.column(5, 6));
    // 4 - 4(6/16 - 1/4) is 7/2 at station 6, which goes up to 4 and fills down to station 7.
    assertEquals("3..4 g", cells.column(6, 6));
    assertEquals("3 g", cells.column(8, 6));
    assertEquals("1 g", cells.column(16, 6));
  }

  @Test
  void stepsHoldEachHeightUpToTheStationOfTheNextPoint() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g across = 6 join = steps part = g } ]"
                + points("g", "at = 0 up = 2", "at = 1/4 up = 6", "at = 3/4 up = 1"),
            16);

    assertEquals("2 g", cells.column(3, 6));
    assertEquals("2..6 g", cells.column(4, 6));
    assertEquals("6 g", cells.column(5, 6));
    assertEquals("1..6 g", cells.column(11, 6));
    assertEquals("1 g", cells.column(12, 6));
    assertEquals("1 g", cells.column(16, 6));
  }

  @Test
  void smoothIsACurveThroughThePoints() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g across = 6 join = smooth part = g } ]"
                + points("g", "at = 0", "at = 1/2 up = 8", "at = 1"),
            16);

    // The heights are 0 1 2 4 5 6 7 8 8 and then the same back.
    assertEquals("0 g", cells.column(0, 6));
    assertEquals("0..1 g", cells.column(1, 6));
    assertEquals("1..2 g", cells.column(2, 6));
    assertEquals("2..4 g", cells.column(3, 6));
    assertEquals("4..5 g", cells.column(4, 6));
    assertEquals("5..6 g", cells.column(5, 6));
    assertEquals("6..7 g", cells.column(6, 6));
    assertEquals("7..8 g", cells.column(7, 6));
    assertEquals("8 g", cells.column(8, 6));
    for (int k = 0; k <= 16; k++) {
      assertEquals(cells.column(k, 6), cells.column(16 - k, 6), "station " + k);
    }
  }

  @Test
  void theGuidesOwnUpAndShareAreAddedToEveryPoint() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g across = 6 up = 2 share = 1/8 join = steps part = g } ]"
                + points("g", "at = 0", "at = 1/2 up = 4 share = 1/4"),
            16);

    assertEquals("4 g", cells.column(0, 6));
    assertEquals("12 g", cells.column(16, 6));
  }

  @Test
  void theFirstAndTheLastPointHoldToTheEndsOfTheStretch() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g across = 6 part = g } ]"
                + points("g", "at = 1/4 up = 3", "at = 3/4 up = 5"),
            16);

    assertEquals("3 g", cells.column(0, 6));
    assertEquals("3 g", cells.column(4, 6));
    assertEquals("5 g", cells.column(12, 6));
    assertEquals("5 g", cells.column(16, 6));
  }

  @Test
  void pointsAreSharesOfTheGuidesStretchAndOfEachSpan() {
    TypeCells stretched =
        bridge(
            "guides = [ { name = g across = 6 from = 1/4 to = 3/4 join = steps part = g } ]"
                + points("g", "at = 0 up = 1", "at = 1/2 up = 4"),
            16);
    TypeCells spanned =
        bridge(
            "supports = [ { part = pier every = 8 long = 1 } ]"
                + " guides = [ { name = g across = 6 over = span part = g } ]"
                + points("g", "at = 0", "at = 1/2 share = 1/2", "at = 1"),
            16);

    assertEquals("", stretched.column(3, 6));
    assertEquals("1 g", stretched.column(7, 6));
    assertEquals("1..4 g", stretched.column(8, 6));
    assertEquals("", stretched.column(13, 6));
    // The spans are stations 0 to 7 and 9 to 16, where half of 7 is 7/2.
    assertEquals("0 g", spanned.column(0, 6));
    assertEquals("2..3 g", spanned.column(3, 6));
    assertEquals("2..3 g", spanned.column(4, 6));
    assertEquals("", spanned.column(8, 6));
    assertEquals("2..3 g", spanned.column(12, 6));
  }

  // Across

  @Test
  void aChangeAcrossIsFilledAtTheStationFartherOut() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g side = both across = 1 up = 3 part = g } ]"
                + points("g", "at = 0", "at = 1/2 across = 4", "at = 1"),
            8);

    for (int sign : new int[] {-1, 1}) {
      assertEquals("3 g", cells.column(0, sign * 3));
      assertEquals("", cells.column(0, sign * 4));
      // Station k stands k farther out and takes the column of the station inside it too.
      assertEquals("3 g", cells.column(1, sign * 3));
      assertEquals("3 g", cells.column(1, sign * 4));
      assertEquals("", cells.column(1, sign * 5));
      // The farthest station is out from both its neighbors.
      assertEquals("3 g", cells.column(4, sign * 6));
      assertEquals("3 g", cells.column(4, sign * 7));
      assertEquals("", cells.column(4, sign * 5));
      assertEquals("3 g", cells.column(7, sign * 4));
      assertEquals("", cells.column(8, sign * 4));
    }
  }

  @Test
  void theFillReachesTheInnermostColumnOfAWideGuide() {
    TypeCells center =
        bridge(
            "guides = [ { name = g across = 6 up = 3 wide = 2 join = steps part = g } ]"
                + points("g", "at = 0", "at = 1/2 across = 5"),
            4);
    TypeCells left =
        bridge(
            "guides = [ { name = g side = left across = 5 up = 3 wide = 2 join = steps"
                + " part = g } ]"
                + points("g", "at = 0 across = 3", "at = 1/2"),
            4);

    // Columns 6 and 7 and then 11 and 12, which the first of those takes back to 6.
    for (long across = 6; across <= 12; across++) {
      assertEquals("3 g", center.column(2, across), "offset " + across);
    }
    assertEquals("", center.column(1, 8));
    assertEquals("", center.column(3, 10));
    // On the left the columns are -10 and -9 and then -7 and -6: the first two are farther out.
    for (long across = -10; across <= -6; across++) {
      assertEquals("3 g", left.column(1, across), "offset " + across);
    }
    assertEquals("", left.column(2, -9));
    assertEquals("3 g", left.column(2, -7));
  }

  @Test
  void aChangeOfHeightAndAcrossAtOnceSharesAFace() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g across = 6 join = steps part = g } ]"
                + points("g", "at = 0", "at = 1/2 up = 5 across = 3"),
            4);

    assertEquals("0 g", cells.column(1, 6));
    assertEquals("", cells.column(1, 9));
    assertEquals("0..5 g", cells.column(2, 6));
    assertEquals("5 g", cells.column(2, 9));
  }

  @Test
  void aSmoothChangeAcrossIsRoundedOnceAndMirrored() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g side = both across = 1 up = 3 join = smooth part = g } ]"
                + points("g", "at = 0", "at = 1/2 across = 8", "at = 1"),
            16);

    // The shifts are 0 1 2 4 5 6 7 8 8, so station 4 covers offsets 2 + 1 + 4 and 5.
    assertEquals("", cells.column(4, 6));
    assertEquals("3 g", cells.column(4, 7));
    assertEquals("3 g", cells.column(4, 8));
    assertEquals("", cells.column(4, 9));
    for (int k = 0; k <= 16; k++) {
      for (int across = 3; across <= 12; across++) {
        assertEquals(cells.column(k, across), cells.column(k, -across), k + " " + across);
        assertEquals(cells.column(k, across), cells.column(16 - k, across), k + " " + across);
      }
    }
  }

  // What follows a guide

  @Test
  void aSupportUnderAGuideStandsWhereThePointsTakeIt() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g side = both across = 2 up = 5 join = steps part = g } ]"
                + points("g", "at = 0", "at = 1/2 across = 3")
                + " supports = ["
                + " { part = pier at = 1/2 to = g side = both across = 2 long = 1 wide = 1 },"
                + " { part = pier at = 1/4 to = g side = both across = 2 long = 1 wide = 1 },"
                + " { part = post at = 3/4 to = g across = 0 long = 1 wide = 1 } ]",
            16);

    assertEquals("-9..4 pier, 5 g", cells.column(8, 7));
    assertEquals("-9..4 pier, 5 g", cells.column(8, -7));
    assertEquals("-9..4 pier, 5 g", cells.column(4, 4));
    assertEquals("-9..4 pier, 5 g", cells.column(4, -4));
    // A support at the center is under neither side of the guide.
    assertEquals("-9..-1 post, 0 deck, 1..4 post", cells.column(12, 0));
  }

  @Test
  void aSupportOnAnotherSideThanItsGuideMovesTheSameWayAsTheGuide() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g side = right across = 2 up = 5 join = steps part = g } ]"
                + points("g", "at = 0", "at = 1/2 across = 3")
                + " supports = ["
                + " { part = pier at = 3/4 to = g side = left across = 4 long = 1 wide = 1 },"
                + " { part = post at = 1/4 to = g across = 9 long = 1 wide = 1 } ]",
            16);

    // The guide moves 3 to the right at station 8, so the left leg at -6 goes to -3.
    assertEquals("-9..4 pier", cells.column(12, -3));
    assertEquals("", cells.column(12, -6));
    // Before the step nothing moves.
    assertEquals("-9..4 post", cells.column(4, 9));
  }

  @Test
  void aBraceAndASectionTakeAGuidesAcrossAtTheirOwnStation() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g side = right across = 2 up = 6 join = steps },"
                + " { name = e side = right up = 6 } ]"
                + points("g", "at = 0", "at = 1/2 across = 3")
                + " sections = [ { section = hand follows = g } ]"
                + " braces = [ { brace = beam from = g to = e every = 4 } ]",
            16);

    // Before the step the at cell is at offset 4 and after it at 7.
    assertEquals("6 hand", cells.column(2, 4));
    assertEquals("6..7 hand", cells.column(2, 5));
    assertEquals("6 hand", cells.column(10, 7));
    assertEquals("", cells.column(10, 4));
    assertEquals("6 beam", cells.column(12, 5));
    assertEquals("6 beam", cells.column(4, 3));
    assertEquals("", cells.column(4, 5).replace("6..7 hand", ""));
  }

  @Test
  void aSlotOnABuiltGuideStandsOnItWhereverItGoes() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g side = both across = 2 up = 3 join = smooth part = g } ]"
                + points("g", "at = 0", "at = 1/2 across = 4", "at = 1")
                + " slots = [ { name = on follows = g up = 1 every = 4 } ]",
            16);

    List<List<SolvedSlotPoint>> slots = cells.layout.line().pointLists();
    assertEquals(
        List.of(-4L, -7L, -8L, -7L, -4L),
        slots.get(0).stream().map(point -> point.at().z()).toList());
    assertEquals(
        List.of(4L, 7L, 8L, 7L, 4L), slots.get(1).stream().map(point -> point.at().z()).toList());
  }

  @Test
  void aSlotBesideABuiltGuideKeepsItsDistanceFromIt() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g side = both across = 2 up = 3 part = g } ]"
                + points("g", "at = 0", "at = 1 across = 4")
                + " slots = [ { name = off follows = g across = 1 up = 1 every = 4 } ]",
            16);

    assertEquals(
        List.of(5L, 6L, 7L, 8L, 9L),
        cells.layout.line().pointLists().get(1).stream().map(point -> point.at().z()).toList());
    assertEquals(
        List.of(1L, 1L),
        cells.layout.line().sweep().slots().stream().map(slot -> Math.abs(slot.across())).toList());
  }

  @Test
  void aSlotThatOneDistanceCannotSayStopsWithItsRecord() {
    Refusal refused =
        assertThrows(
            Refusal.class,
            () ->
                bridge(
                    "guides = [ { name = g across = -2 up = 0 } ]"
                        + points("g", "at = 0", "at = 1 across = 4")
                        + " slots = [ { name = rail follows = g across = 3 up = 1 } ]",
                    16));

    assertTrue(refused.getMessage().contains("record 1 of slots"), refused.getMessage());
    assertTrue(refused.getMessage().contains("not at one distance"), refused.getMessage());
  }

  // Walls and tunnels

  @Test
  void aWallsGuideIsFilledAtTheOuterStationThoughItComesLowOverTheTop() {
    // Steps at station 4 from beside the wall, 1 over its top, to its middle column, 4 over. A wall
    // carries no road.
    TypeCells cells =
        TypeCells.of(
            WALL,
            "part = wall thick = 5 returns = 0 top = line"
                + " guides = [ { name = g side = left across = 1 up = 1 join = steps part = g } ]"
                + points("g", "at = 0", "at = 1/2 up = 3 across = -3"),
            8);

    assertEquals("-9..0 wall, 1 g", cells.column(3, -3));
    assertEquals("", cells.column(4, -5));
  }

  @Test
  void aWallsGuideChangesAcrossToo() {
    TypeCells cells =
        TypeCells.of(
            WALL,
            "part = wall returns = 0 top = line"
                + " guides = [ { name = g side = right across = 2 join = steps part = g } ]"
                + points("g", "at = 0", "at = 1/2 across = 2"),
            8);

    assertEquals("0 g", cells.column(3, 2));
    assertEquals("0 g", cells.column(4, 2));
    assertEquals("0 g", cells.column(4, 4));
    assertEquals("0 g", cells.column(5, 4));
    assertEquals("", cells.column(5, 2));
  }

  @Test
  void aTunnelsGuideThatSwingsIntoTheClearSpaceStops() {
    String members =
        "lining = [{ part = stone }] guides = [ { name = g side = right across = 0 up = 1"
            + " part = g } ]"
            + points("g", "at = 0 across = 1", "at = 1/2 across = -1", "at = 1 across = 1");

    Refusal refused =
        assertThrows(
            Refusal.class,
            () ->
                TypeCells.of(
                    TUNNEL,
                    members,
                    16,
                    TypeDeck.carried(5, 1),
                    TypeCells.BED,
                    TypeRequest.Choices.none()));

    assertTrue(refused.getMessage().contains("of the clear space"), refused.getMessage());
  }

  // Ground under a swung support

  /// Ground that bears 30 blocks below the line in the columns 7 to each side, and 10 below it
  /// elsewhere. The guide stands 4 out, and 7 out where the pier is.
  @Test
  void aSupportUnderASwungGuideReachesTheGroundOfItsColumns() {
    var ground =
        new TypeCells.Uneven(
            (_, z) -> TypeCells.LINE - (Math.abs(z) == 7 ? 30 : 10), TypeCells.LINE - 10, 0, false);
    TypeCells cells =
        TypeCells.of(
            BRIDGE,
            "abutment = abutment guides = [ { name = g side = both across = 2 up = 5"
                + " join = steps part = g } ]"
                + points("g", "at = 0", "at = 1/2 across = 3")
                + " supports = [ { part = pier at = 1/2 to = g side = both across = 2 long = 1"
                + " wide = 1 } ]",
            16,
            TypeDeck.section(new Name("deck_5")),
            ground,
            TypeRequest.Choices.none());

    assertEquals("-29..4 pier, 5 g", cells.column(8, 7));
    assertEquals("-29..4 pier, 5 g", cells.column(8, -7));
  }

  // Any points

  /// Random points of one guide on both sides, clear of the deck: its cells are one piece on each
  /// side, stay within the bounds of its points and are alike on the two sides.
  @Test
  void aGuideThroughRandomPointsIsOnePieceWithinItsBoundsAndMirrored() {
    var random = new Random(344);
    for (int round = 0; round < 60; round++) {
      String join = List.of("straight", "steps", "smooth").get(round % 3);
      int length = 8 + random.nextInt(40);
      int wide = 1 + random.nextInt(3);
      int count = 2 + random.nextInt(6);
      var places = new TreeSet<Integer>();
      while (places.size() < count) {
        places.add(1 + random.nextInt(96));
      }
      var written = new ArrayList<String>();
      var ups = new ArrayList<Integer>();
      var across = new ArrayList<Integer>();
      for (int place : places) {
        ups.add(random.nextInt(21) - 10);
        across.add(random.nextInt(25) - 12);
        written.add(
            "at = " + place + "/97 up = " + ups.getLast() + " across = " + across.getLast());
      }
      TypeCells cells =
          bridge(
              "guides = [ { name = g side = both across = 24 up = 30 wide = "
                  + wide
                  + " join = "
                  + join
                  + " part = g } ]"
                  + points("g", written.toArray(String[]::new)),
              length);
      String told = "round " + round + " " + join + " " + written;

      // A smooth guide passes its points by at most a third of their spread.
      int highest = 30 + over(join, ups) + ups.stream().mapToInt(up -> up).max().orElseThrow();
      int lowest = 30 - over(join, ups) + ups.stream().mapToInt(up -> up).min().orElseThrow();
      // A guide on a side is as wide inward from its offset.
      int near =
          27 - wide - over(join, across) + across.stream().mapToInt(a -> a).min().orElseThrow();
      int far = 26 + over(join, across) + across.stream().mapToInt(a -> a).max().orElseThrow();
      var right = new HashSet<Position>();
      for (int k = 0; k <= length; k++) {
        for (int offset = 3; offset <= 70; offset++) {
          for (int height = -10; height <= 64; height++) {
            String cell = cells.cell(k, height, offset);
            assertEquals(cell, cells.cell(k, height, -offset), told);
            if (cell != null && cell.endsWith(":g")) {
              right.add(new Position(k, height, offset));
              assertTrue(height >= lowest && height <= highest, told + " height " + height);
              assertTrue(offset >= near && offset <= far, told + " offset " + offset);
            }
          }
        }
      }
      for (int k = 0; k <= length; k++) {
        long station = k;
        assertTrue(right.stream().anyMatch(at -> at.x() == station), told + " station " + k);
      }
      assertEquals(right.size(), piece(right), told);
    }
  }

  private static int over(String join, List<Integer> values) {
    int spread =
        values.stream().mapToInt(value -> value).max().orElseThrow()
            - values.stream().mapToInt(value -> value).min().orElseThrow();
    return join.equals("smooth") ? spread / 3 + 1 : 0;
  }

  /// How many of the cells are joined face to face to the first.
  private static int piece(Set<Position> cells) {
    var reached = new HashSet<Position>();
    var next = new ArrayDeque<Position>(List.of(cells.iterator().next()));
    while (!next.isEmpty()) {
      Position at = next.pop();
      if (!cells.contains(at) || !reached.add(at)) {
        continue;
      }
      for (int step : new int[] {-1, 1}) {
        next.push(new Position(at.x() + step, at.y(), at.z()));
        next.push(new Position(at.x(), at.y() + step, at.z()));
        next.push(new Position(at.x(), at.y(), at.z() + step));
      }
    }
    return reached.size();
  }

  /// The pier at 1/2 is judged while the guide ends at station 16. The ground then moves the post
  /// at its end to station 10, so the guide is farther out at station 8, where nothing bears.
  @Test
  void aSupportWhoseGuideALaterSupportSwingsOntoBadGroundIsLeftOut() {
    var ground =
        new Ground() {
          @Override
          public OptionalLong bearing(long x, long z) {
            return z == 7 ? OptionalLong.empty() : OptionalLong.of(TypeCells.LINE - 10);
          }

          @Override
          public long surface(long x, long z) {
            return TypeCells.LINE - 10;
          }

          @Override
          public Stand stand(SupportPlace place) {
            return place.part().equals("post") ? Stand.moved(-6, "moved") : Stand.here();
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

    TypeCells cells =
        TypeCells.of(
            BRIDGE,
            "abutment = abutment guides = [ { name = g side = right across = 2 up = 5 part = g } ]"
                + points("g", "at = 0", "at = 1 across = 4")
                + " supports = ["
                + " { part = pier at = 1/2 to = g side = right across = 2 long = 1 wide = 1 },"
                + " { part = post at = 1 to = g side = right across = 3 long = 1 wide = 1"
                + " within = 8 } ]",
            16,
            TypeDeck.section(new Name("deck_5")),
            ground,
            TypeRequest.Choices.none());

    SolvedSupport pier = cells.layout.line().supports().getFirst();
    assertEquals(SolvedSupport.SKIPPED, pier.outcome());
    assertEquals("no_bearing", pier.reason());
    assertEquals("5 g", cells.column(8, 7));
  }
}
