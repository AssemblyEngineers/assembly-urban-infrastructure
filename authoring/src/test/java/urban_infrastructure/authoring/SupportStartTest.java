package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.stream.LongStream;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import urban_infrastructure.SolvedSupport;

/// Supports with `spacing = fixed`: the first at `start` and each next one exactly `every` further,
/// wherever the whole support lies on the line.
final class SupportStartTest {
  private static final Map<String, StructureLine> LINES =
      Map.of(
          "straight",
          TypeSite.straight(48),
          "slanted",
          TypeSite.line(List.of(new Position(0, 64, 0), new Position(24, 64, 24)), List.of(0L, 0L)),
          "curved",
          TypeSite.line(
              List.of(new Position(0, 64, 0), new Position(24, 64, 0), new Position(24, 64, 24)),
              List.of(0L, 8L, 0L)));

  private static Supports.Every fixed(long every, long start) {
    return new Supports.Every(every, (every + 1) / 2, OptionalLong.of(start));
  }

  /// A deck 5 wide over flat ground, with a pier at its middle that is `thick` stations long.
  private static SupportAsk ask(StructureLine line, int thick, long start) {
    var ask = new SupportAsk(line, 64, 5, SupportTerrain.flat(40));
    ask.rows.add(
        new Supports.Row(
            List.of(new Supports.Across(0, 1)),
            1,
            1,
            thick,
            fixed(12, start),
            _ -> 63,
            Optional.empty()));
    return ask;
  }

  private static SupportAsk straight(long start) {
    return ask(TypeSite.straight(48), 1, start);
  }

  private static List<Integer> every12From(int start, int last) {
    return LongStream.iterate(start, station -> station <= last, station -> station + 12)
        .mapToInt(Math::toIntExact)
        .boxed()
        .toList();
  }

  @Test
  void standsTheSupportsExactlyEveryApartFromTheirStartOnAnyLine() {
    for (var line : LINES.entrySet()) {
      for (int start : new int[] {0, 5}) {
        var placed = ask(line.getValue(), 1, start).placed();

        assertEquals(
            every12From(start, line.getValue().last()),
            SupportAsk.stations(placed),
            line.getKey() + " from " + start);
        assertTrue(placed.places().stream().allMatch(place -> place.move() == 0), line.getKey());
      }
    }
  }

  @Test
  void givesOneSupportWhereTheLineHasRoomForOneAndNoneBeyondIt() {
    assertEquals(List.of(40), SupportAsk.stations(straight(40).placed()));
    assertEquals(List.of(48), SupportAsk.stations(straight(48).placed()));
    assertEquals(List.of(), straight(49).placed().places());

    SupportAsk spanned = straight(49);
    spanned.maxSpan = OptionalLong.of(16);
    assertEquals("max_span", spanned.refused().reason());
  }

  @Test
  void countsAnEvenLengthFromTheEarlierOfItsTwoMiddleStations() {
    assertEquals(List.of(5L, 17L, 29L, 41L), Places.fixed(48, 12, 5, 1));
    assertEquals(List.of(5L, 17L, 29L, 41L), Places.fixed(48, 12, 5, 2));
    assertEquals(List.of(4L, 16L, 28L, 40L), Places.fixed(48, 12, 5, 3));
    assertEquals(List.of(4L, 16L, 28L, 40L), Places.fixed(48, 12, 5, 4));
    // The review names each by its middle station, of an even one the one nearer the middle.
    assertEquals(
        List.of(6, 18, 29, 41), SupportAsk.stations(ask(LINES.get("straight"), 2, 5).placed()));
  }

  @Test
  void dropsAPlaceThatTheWholeSupportDoesNotFitAndMovesNoneIn() {
    assertEquals(List.of(0L, 12L, 24L, 36L, 48L), Places.fixed(48, 12, 0, 1));
    assertEquals(List.of(0L, 12L, 24L, 36L), Places.fixed(48, 12, 0, 2));
    assertEquals(List.of(11L, 23L, 35L), Places.fixed(48, 12, 0, 3));
    assertEquals(List.of(11L, 23L, 35L), Places.fixed(48, 12, 0, 4));
    assertEquals(List.of(45L), Places.fixed(48, 12, 46, 4));
    assertEquals(List.of(), Places.fixed(48, 12, 47, 4));
  }

  @Test
  @Timeout(10)
  void takesASpacingFarPastTheLineForOnePlace() {
    assertEquals(List.of(5L), Places.fixed(48, Long.MAX_VALUE, 5, 1));
    assertEquals(List.of(), Places.fixed(48, Long.MAX_VALUE, 0, 3));
    // One station longer than the line: there is no second place, not even at the last station.
    assertEquals(List.of(0L), Places.fixed(48, 49, 0, 1));
  }

  @Test
  void movesTheSupportThatARoadIsUnderAndNoOther() {
    var placed = straight(5).road(SupportAsk.surface(16, 18, 40, -4, 4)).placed();

    assertEquals(List.of(5, 19, 29, 41), SupportAsk.stations(placed));
    Supports.Place moved = placed.places().get(1);
    assertEquals(17, moved.wanted());
    assertEquals(2, moved.move());
    assertEquals("over_road", moved.reason());
  }

  @Test
  void leavesOutASupportThatARoadKeepsFromItsWholeReach() {
    // Its reach is 6 each way, from station 11 to 23.
    var placed = straight(5).road(SupportAsk.surface(10, 24, 40, -4, 4)).placed();

    assertEquals(List.of(5, 29, 41), SupportAsk.stations(placed));
    Supports.Place left = placed.places().get(1);
    assertTrue(left.leftOut());
    assertEquals(17, left.wanted());
    assertEquals("over_road", left.reason());
  }

  @Test
  void takesItsSpacingFromSpanAndKeepsItsStart() {
    SupportAsk ask = straight(5);
    ask.span = OptionalLong.of(10);

    assertEquals(List.of(5, 15, 25, 35, 45), SupportAsk.stations(ask.placed()));
  }

  @Test
  void refusesAStartBelowTheLine() {
    assertThrows(IllegalArgumentException.class, () -> fixed(12, -1));
  }

  /// A bridge of 48 stations whose piers, 4 long, are wanted over the stations 4 to 7, 16 to 19, 28
  /// to 31 and 40 to 43.
  private static BridgeSite piers() {
    BridgeSite site = BridgeSite.straight("fixed_piers", 48).valley(48);
    site.types =
        TypeSources.library()
            + """
            bridge_type fixed_piers {
              supports = [{ part = pier every = 12 spacing = fixed start = 5 long = 4 }]
            }
            """;
    return site;
  }

  private static List<List<Integer>> covered(BridgeSite site, Solution solution) {
    return site.accept(solution).line().supports().stream()
        .filter(support -> support.outcome() != SolvedSupport.SKIPPED)
        .map(support -> List.of(support.firstStation(), support.lastStation()))
        .toList();
  }

  @Test
  void buildsTheSupportsWhereTheSolveHasThem() {
    BridgeSite site = piers();

    assertEquals(
        List.of(List.of(4, 7), List.of(16, 19), List.of(28, 31), List.of(40, 43)),
        covered(site, site.solved()));
  }

  @Test
  void buildsThemSpanApartFromTheSameStart() {
    BridgeSite site = piers();
    site.bridge.put("span", 10L);

    assertEquals(
        List.of(List.of(4, 7), List.of(14, 17), List.of(24, 27), List.of(34, 37), List.of(44, 47)),
        covered(site, site.solved()));
  }

  @Test
  void saysWhereASupportThatMovedWasWanted() {
    BridgeSite site = piers();
    site.bridge.put("keep", List.of(new Box(new Position(16, 0, -9), new Position(16, 63, 9))));

    Solution solution = site.solved();

    assertTrue(
        solution
            .summary()
            .contains(
                "The support wanted at station 18 stands at station 19: a keep box is in the"
                    + " way."),
        solution.summary());
    assertEquals(List.of(17, 20), covered(site, solution).get(1));
  }

  /// The stations that each pier covers once a bridge of a type with this record of `supports` is
  /// solved.
  private static List<List<Integer>> solved(BridgeSite site, String record) {
    site.types =
        TypeSources.library() + "bridge_type plain { supports = [{ part = pier " + record + " }] }";
    return covered(site, site.solved());
  }

  private static List<List<Integer>> solved(String record) {
    return solved(BridgeSite.straight("plain", 48), record);
  }

  @Test
  void countsFromTheFirstStationWhereATypeLeavesStartOut() {
    assertEquals(
        List.of(List.of(0, 1), List.of(12, 13), List.of(24, 25), List.of(36, 37)),
        solved("every = 12 spacing = fixed"));
  }

  @Test
  void spreadsEvenSpacingThatATypeWritesOutAsItDoesWithout() {
    var without = solved("every = 12");

    assertEquals(List.of(List.of(16, 17), List.of(31, 32)), without);
    assertEquals(without, solved("every = 12 spacing = even"));
  }

  @Test
  void countsFromTheFirstStationOfTheStructureOnAStretchOfACarriedRoad() {
    BridgeSite site = BridgeSite.straight("plain", 40);
    // The stretch starts 20 stations along the road, and a saved station counts from the road's
    // start.
    site.road.put("line", List.of(new Position(-20, 64, 0), new Position(60, 64, 0)));
    site.road.put("width", 3L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    site.bridge.put("from", 20L);
    site.bridge.put("to", 60L);

    assertEquals(
        List.of(List.of(25, 26), List.of(37, 38), List.of(49, 50)),
        solved(site, "every = 12 spacing = fixed start = 5"));
  }

  /// The first and last station of each support of a wall along a straight line.
  private static List<List<Integer>> buttresses(long length, String spacing) {
    Map<String, Element> types =
        TypeText.read(
            "wall_type w { part = wall supports = [{ part = pier every = 12 side = right across = 2 "
                + spacing
                + " }] }");
    return TypeLayoutTest.lay(types, "w", TypeSite.straight(length)).line().supports().stream()
        .map(support -> List.of(support.firstStation(), support.lastStation()))
        .toList();
  }

  @Test
  void standsAWallsSupportsFromTheirStartAndNoneInTheMiddleOfAShortWall() {
    assertEquals(
        List.of(List.of(5, 6), List.of(17, 18), List.of(29, 30)),
        buttresses(36, "spacing = fixed start = 5"));
    assertEquals(List.of(List.of(1, 2)), buttresses(4, ""));
    assertEquals(List.of(), buttresses(4, "spacing = fixed start = 5"));
  }
}
