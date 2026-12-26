package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import urban_infrastructure.Fixtures;
import urban_infrastructure.HostSlots;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.authoring.check.CheckMembers;

/// Legs laid where the line bends or slants: what the layout tells the check of them has the size
/// of its type in every layer, and what else is set around them.
final class LegLayoutTest {
  /// The corners of an S curve on a level line, and its radii.
  private static final List<Position> S_CURVE =
      List.of(
          new Position(8, 64, -24),
          new Position(70, 64, -24),
          new Position(70, 64, 16),
          new Position(162, 64, 16));

  private static final List<Long> S_RADII = List.of(0L, 16L, 16L, 0L);

  /// A line at 45 degrees to the blocks.
  private static final List<Position> DIAGONAL =
      List.of(new Position(0, 64, 0), new Position(40, 64, 40));

  /// A bridge type of these members, laid on a deck of a width.
  private static TypeLayout lay(
      String members, long width, List<Position> corners, List<Long> radii, Ground ground) {
    TypeDeck deck = TypeDeck.section(new Name("deck_" + width));
    return lay(members, corners, radii, ground, deck, List.of());
  }

  private static TypeLayout lay(
      String members,
      List<Position> corners,
      List<Long> radii,
      Ground ground,
      TypeDeck deck,
      List<TypeRequest.Gap> gaps) {
    var types = TypeText.read("bridge_type t {\n" + members + "\n}");
    StructureType read = StructureType.read(TypeSite.problem(types), new Name("t"), BRIDGE);
    var request =
        new TypeRequest(
            TypeSite.line(corners, radii),
            forms -> EngineLowering.lower(EngineSite.BOX, forms),
            TypeSite.kit(),
            ground,
            TypeSite.ROLES,
            deck,
            gaps(gaps));
    return TypeLayout.lay(read, request);
  }

  /// Level ground at 40 that bears nothing in some columns, each at height 0.
  private static Ground holed(Set<Position> holes) {
    Ground level = Ground.level(40);
    return new Ground() {
      @Override
      public OptionalLong bearing(long x, long z) {
        return holes.contains(new Position(x, 0, z)) ? OptionalLong.empty() : level.bearing(x, z);
      }

      @Override
      public long surface(long x, long z) {
        return level.surface(x, z);
      }

      @Override
      public Ground.Stand stand(Ground.SupportPlace place) {
        return level.stand(place);
      }

      @Override
      public int abutment(boolean atStart) {
        return level.abutment(atStart);
      }

      @Override
      public boolean fallsAway(long x, long z, long top) {
        return level.fallsAway(x, z, top);
      }
    };
  }

  private static TypeRequest.Choices gaps(List<TypeRequest.Gap> gaps) {
    TypeRequest.Choices none = TypeRequest.Choices.none();
    return new TypeRequest.Choices(
        none.span(),
        none.top(),
        none.topUp(),
        none.topHeight(),
        none.returns(),
        none.lining(),
        none.maxStep(),
        gaps);
  }

  private static TypeLayout lay(String members, List<Position> corners) {
    return lay(members, 5, corners, List.of(0L, 0L), Ground.level(40));
  }

  /// The block of each cell that a layout sets.
  private static Map<Position, String> blocks(TypeLayout layout) {
    var lowered = (Lowered) EngineLowering.lower(EngineSite.BOX, layout.forms());
    var blocks = new HashMap<Position, String>();
    lowered.cells().forEach((at, cell) -> blocks.put(at, cell.state().block()));
    return blocks;
  }

  /// The highest block of each column of a leg.
  private static List<Position> heads(CheckMembers.Support leg) {
    var heads = new HashMap<Position, Position>();
    for (Position at : leg.column()) {
      heads.merge(new Position(at.x(), 0, at.z()), at, (old, now) -> old.y() > now.y() ? old : now);
    }
    return List.copyOf(heads.values());
  }

  /// The legs that set blocks, of the support of an entry.
  private static List<CheckMembers.Support> legs(TypeLayout layout, int entry) {
    return layout.members().supports().stream()
        .filter(leg -> leg.entry() == entry && !leg.column().isEmpty())
        .toList();
  }

  private static List<CheckMembers.Support> legs(
      String type, long width, List<Position> corners, List<Long> radii) {
    StructureType read =
        StructureType.read(TypeSite.problem(TypeLayoutTest.builtIn()), new Name(type), BRIDGE);
    var request =
        new TypeRequest(
            TypeSite.line(corners, radii),
            forms -> EngineLowering.lower(EngineSite.BOX, forms),
            ShippedKitTest.shipped("plain_stone"),
            Ground.level(40),
            TypeSite.ROLES,
            TypeDeck.section(new Name("deck_" + width)));
    return TypeLayout.lay(read, request).members().supports().stream()
        .filter(leg -> !leg.column().isEmpty())
        .toList();
  }

  /// Every layer of a leg is one rectangle of `wide` by `thick` blocks, either way round.
  private static void assertSized(CheckMembers.Support leg, int wide, int thick) {
    CheckMembers.Rectangle rectangle = leg.rectangle().orElseThrow();
    assertEquals(
        List.of(wide, thick), List.of(rectangle.wide(), rectangle.thick()), leg.at().toString());
    var layers = new HashMap<Long, Set<Position>>();
    for (Position at : leg.column()) {
      layers.computeIfAbsent(at.y(), _ -> new HashSet<>()).add(new Position(at.x(), 0, at.z()));
    }
    for (Map.Entry<Long, Set<Position>> layer : layers.entrySet()) {
      var x = layer.getValue().stream().mapToLong(Position::x).summaryStatistics();
      var z = layer.getValue().stream().mapToLong(Position::z).summaryStatistics();
      var sides =
          List.of(x.getMax() - x.getMin() + 1, z.getMax() - z.getMin() + 1).stream()
              .sorted()
              .toList();
      String told = leg.at() + " at " + layer.getKey() + " " + layer.getValue();
      assertEquals(
          List.of((long) Math.min(wide, thick), (long) Math.max(wide, thick)), sides, told);
      assertEquals(wide * thick, layer.getValue().size(), told);
    }
    long top =
        Stream.concat(leg.column().stream(), leg.heads().stream())
            .mapToLong(Position::y)
            .max()
            .orElseThrow();
    assertEquals(top, rectangle.top(), leg.at().toString());
  }

  @Test
  void keepsEachLegOfTheBentsTwoByTwoThroughTheBendsOfAnSCurve() {
    var corners =
        List.of(
            new Position(8, 64, -24),
            new Position(70, 74, -24),
            new Position(70, 80, 16),
            new Position(162, 95, 16));

    var legs = legs("std_bents", 9, corners, List.of(0L, 16L, 16L, 0L));

    assertFalse(legs.isEmpty());
    legs.forEach(leg -> assertSized(leg, 2, 2));
  }

  @Test
  void keepsTheTowersOfASuspensionBridgeOnASlant() {
    var corners = List.of(new Position(0, 80, 0), new Position(64, 80, 64));

    var legs = legs("std_suspension", 5, corners, List.of(0L, 0L));

    var towers = legs.stream().filter(leg -> leg.entry() < 2).toList();
    assertEquals(4, towers.size());
    towers.forEach(leg -> assertSized(leg, 3, 5));
  }

  @Test
  void coversEveryColumnOfATurnedLegWithTheCap() {
    TypeLayout layout =
        lay(
            "supports = [ { part = leg every = 12 side = both cap = cap cap_deep = 2 } ]",
            9,
            S_CURVE,
            S_RADII,
            Ground.level(40));

    Map<Position, String> blocks = blocks(layout);
    var legs = legs(layout, 0);
    assertFalse(legs.isEmpty());
    for (CheckMembers.Support leg : legs) {
      for (Position head : heads(leg)) {
        var over = new Position(head.x(), head.y() + 1, head.z());
        assertEquals("test:cap", blocks.get(over), leg.at() + " under " + over);
      }
    }
  }

  @Test
  void notesTheGroundThatReachesTheTopOfACapOverATurnedLeg() {
    String members =
        "supports = [ { part = leg every = 12 side = both wide = 2 long = 6 cap = cap"
            + " cap_deep = 2 } ]";
    var slant = List.of(new Position(0, 64, 0), new Position(40, 64, 17));
    var radii = List.of(0L, 0L);
    TypeLayout level = lay(members, 9, slant, radii, Ground.level(40));
    var walk = Supports.walked(TypeSite.line(slant, radii), TypeSite.engine(), TypeSite.ROLES);
    // What the stretches of the line at the stations of the supports cover.
    var stretches = new HashSet<Position>();
    for (CheckMembers.Support leg : legs(level, 0)) {
      for (int station = leg.firstStation(); station <= leg.lastStation(); station++) {
        for (long across = -4; across <= 4; across++) {
          walk.stretch(across, station).forEach(at -> stretches.add(column(at)));
        }
      }
    }
    Map<Position, String> blocks = blocks(level);
    // The highest block of the cap in a column that only a turned leg has it in.
    Position added =
        blocks.entrySet().stream()
            .filter(set -> "test:cap".equals(set.getValue()))
            .map(Map.Entry::getKey)
            .filter(at -> !stretches.contains(column(at)))
            .filter(at -> !"test:cap".equals(blocks.get(new Position(at.x(), at.y() + 1, at.z()))))
            .sorted()
            .findFirst()
            .orElseThrow();
    Ground ground =
        new TypeCells.Uneven(
            (x, z) -> x == added.x() && z == added.z() ? added.y() : 40, 64, 0, false);

    TypeLayout layout = lay(members, 9, slant, radii, ground);

    assertTrue(layout.grounded().contains(added), added + " in " + layout.grounded());
  }

  @Test
  void keepsWhatTheCapAddsForATurnedLegUnderTheDeckOfAClimbingLine() {
    var corners = List.of(new Position(0, 64, 0), new Position(40, 104, 40));

    TypeLayout layout =
        lay(
            "supports = [ { part = leg every = 12 side = both wide = 2 long = 6 cap = cap"
                + " cap_deep = 2 } ]",
            9,
            corners,
            List.of(0L, 0L),
            Ground.level(40));

    Map<Position, String> blocks = blocks(layout);
    var deck = new HashMap<Position, Long>();
    blocks.forEach((at, block) -> {
      if (!"test:leg".equals(block) && !"test:cap".equals(block)) {
        deck.merge(column(at), at.y(), Math::min);
      }
    });
    // What the stretches of the line cover, the cap set as it did before.
    var walk =
        Supports.walked(TypeSite.line(corners, List.of(0L, 0L)), TypeSite.engine(), TypeSite.ROLES);
    var stretches = new HashSet<Position>();
    for (CheckMembers.Support leg : legs(layout, 0)) {
      for (int k = leg.firstStation(); k <= leg.lastStation(); k++) {
        for (long across = -4; across <= 4; across++) {
          walk.stretch(across, k).forEach(at -> stretches.add(column(at)));
        }
      }
    }
    var added =
        blocks.keySet().stream()
            .filter(at -> "test:cap".equals(blocks.get(at)) && !stretches.contains(column(at)))
            .toList();
    assertFalse(added.isEmpty());
    for (Position at : added) {
      long floor = deck.getOrDefault(column(at), Long.MAX_VALUE);
      assertTrue(at.y() < floor, at + " is over the deck at " + floor);
    }
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  @Test
  void letsTheLegsOfFixedSupportsFollowTheLineWhereTheirRectanglesWouldMeet() {
    // Two parts beside the deck, two stations apart, whose rectangles cross.
    String outer = "{ part = leg at = 1/2 side = both across = 6 wide = 2 long = 10 rise = -8 }";
    String inner = "{ part = pier at = 9/20 side = both across = 9 wide = 2 long = 10 rise = -8 }";
    var first = legs(lay("supports = [ " + outer + " ]", DIAGONAL), 0);
    var second = legs(lay("supports = [ " + inner + " ]", DIAGONAL), 0);
    Stream.concat(first.stream(), second.stream()).forEach(leg -> assertSized(leg, 2, 10));
    assertTrue(meet(first, second), "by themselves their rectangles cross");

    TypeLayout layout = lay("supports = [ " + outer + ",\n" + inner + " ]", DIAGONAL);

    assertFalse(meet(legs(layout, 0), legs(layout, 1)));
    Stream.concat(legs(layout, 0).stream(), legs(layout, 1).stream())
        .forEach(leg -> assertEquals(Optional.empty(), leg.rectangle(), leg.part()));
  }

  @Test
  void letsBothOfTwoRectanglesThatMeetFollowTheLine() {
    // The pier meets the rectangle of the legs, but not the legs once they follow the line.
    TypeLayout layout =
        lay(
            "supports = [ { part = leg at = 1/2 side = both across = 6 wide = 2 long = 10"
                + " rise = -8 },\n{ part = pier at = 17/40 side = both across = 9 wide = 2"
                + " long = 2 rise = -8 } ]",
            DIAGONAL);

    assertFalse(meet(legs(layout, 0), legs(layout, 1)));
    Stream.concat(legs(layout, 0).stream(), legs(layout, 1).stream())
        .forEach(leg -> assertEquals(Optional.empty(), leg.rectangle(), leg.part()));
  }

  @Test
  void leavesTheRectanglesOfASupportWhoseLegsWouldFindNoBearingAlongTheLine() {
    String leg = "{ part = leg at = 1/2 side = both across = 6 wide = 2 long = 10 rise = -8 }";
    String pier = "{ part = pier at = 17/40 side = both across = 9 wide = 2 long = 2 rise = -8 }";
    TypeLayout alone = lay("supports = [ " + leg + " ]", DIAGONAL);
    TypeLayout both = lay("supports = [ " + leg + ",\n" + pier + " ]", DIAGONAL);
    // The columns that one leg takes once it follows the line, and not as it is drawn: with no
    // bearing there, it cannot follow.
    var hole = new HashSet<Position>();
    legs(both, 0).getFirst().column().forEach(at -> hole.add(column(at)));
    legs(alone, 0).getFirst().column().forEach(at -> hole.remove(column(at)));
    assertFalse(hole.isEmpty());
    Ground ground = holed(hole);

    TypeLayout layout =
        lay("supports = [ " + leg + ",\n" + pier + " ]", 5, DIAGONAL, List.of(0L, 0L), ground);

    assertEquals(2, legs(layout, 0).size());
    legs(layout, 0)
        .forEach(stands -> assertTrue(stands.rectangle().isPresent(), stands.at().toString()));
  }

  @Test
  void followsTheLineUntilNoRectangleTakesAColumnOfAnotherFixedSupport() {
    // Four fixed supports close together: what one of them follows the line for takes the column
    // of the next, so it goes round more than once.
    TypeLayout layout =
        lay(
            """
            supports = [
              { part = leg at = 1/20 side = left wide = 2 long = 5 within = 0 },
              { part = leg at = 1/10 side = center wide = 2 long = 4 within = 0 rise = 3 },
              { part = leg at = 3/20 side = both across = 2 wide = 4 long = 3 within = 4 },
              { part = leg at = 7/20 side = both wide = 4 long = 2 within = 2 }
            ]
            """,
            3,
            List.of(new Position(-20, 64, -20), new Position(20, 64, 20)),
            List.of(0L, 0L),
            Ground.level(48));

    var all = layout.members().supports();
    for (CheckMembers.Support stands : all) {
      var others = all.stream().filter(other -> other.entry() != stands.entry()).toList();
      assertTrue(
          stands.rectangle().isEmpty() || !meet(List.of(stands), others), stands.at().toString());
    }
  }

  @Test
  void keepsTheRectanglesOfFixedSupportsWhoseFootingsAloneMeet() {
    TypeLayout layout =
        lay(
            """
            supports = [
              { part = leg at = 2/5 side = both across = 6 wide = 2 long = 2 rise = -8
                footing = footing footing_out = 5 },
              { part = pier at = 3/5 side = both across = 6 wide = 2 long = 2 rise = -8
                footing = footing footing_out = 5 }
            ]
            """,
            DIAGONAL);

    var first = legs(layout, 0);
    var second = legs(layout, 1);
    Stream.concat(first.stream(), second.stream()).forEach(leg -> assertSized(leg, 2, 2));
    assertFalse(
        Collections.disjoint(first.getLast().cells(), second.getLast().cells()),
        "their footings meet");
  }

  @Test
  void givesNoBlockOfATurnedLegToASupportOfALowerRank() {
    String piers =
        "{ part = pier every = 4 long = 4 side = both cap = cap cap_out = 8 cap_deep = 2 }";

    TypeLayout layout =
        lay(
            "supports = [ { part = leg at = 1/2 side = both across = 8 wide = 2 long = 2 rise = 2 },\n"
                + piers
                + " ]",
            DIAGONAL);

    Map<Position, String> blocks = blocks(layout);
    Map<Position, String> alone = blocks(lay("supports = [ " + piers + " ]", DIAGONAL));
    var legs = legs(layout, 0);
    assertEquals(2, legs.size());
    for (CheckMembers.Support leg : legs) {
      assertSized(leg, 2, 2);
      leg.column().forEach(at -> assertEquals("test:leg", blocks.get(at), at.toString()));
    }
    assertTrue(
        legs.stream()
            .flatMap(leg -> leg.column().stream())
            .anyMatch(at -> "test:cap".equals(alone.get(at))),
        "the cap of the later support reaches the legs");
  }

  @Test
  void letsTheColumnOfALegStandWhereTheFootingOfTheOtherReachesItLater() {
    // Higher ground under a corner of the right footing alone, which so comes up beside the left
    // column.
    Ground ground = new TypeCells.Uneven((x, _) -> x <= 15 ? 50 : 40, 64, 0, false);

    TypeLayout layout =
        lay(
            "supports = [ { part = leg at = 1/2 side = both across = 2 wide = 2 long = 2"
                + " footing = footing footing_out = 5 footing_deep = 2 } ]",
            5,
            DIAGONAL,
            List.of(0L, 0L),
            ground);

    Map<Position, String> blocks = blocks(layout);
    CheckMembers.Support left = legs(layout, 0).getFirst();
    CheckMembers.Support right = legs(layout, 0).getLast();
    assertFalse(
        Collections.disjoint(right.cells(), left.column()), "the footing reaches the column");
    left.column().forEach(at -> assertEquals("test:leg", blocks.get(at), at.toString()));
  }

  @Test
  void placesTheSlotsOfATurnedLegOverIt() {
    TypeLayout layout =
        lay(
            """
            supports = [ { name = leg part = leg every = 12 side = both cap = cap } ]
            slots = [ { name = lamp follows = leg up = 3 } ]
            """,
            9,
            S_CURVE,
            S_RADII,
            Ground.level(40));

    var legs = legs(layout, 0);
    var points = layout.line().pointLists().stream().flatMap(List::stream).toList();
    int stations = legs.stream().mapToInt(leg -> leg.lastStation() - leg.firstStation() + 1).sum();
    assertEquals(stations, points.size());
    for (SolvedSlotPoint point : points) {
      Position at = point.at();
      var under = new Position(at.x(), at.y() - 3, at.z());
      assertTrue(legs.stream().anyMatch(leg -> heads(leg).contains(under)), at.toString());
    }
  }

  private static final String TOWERS =
      """
      guides = [ { name = edge side = both } ]
      supports = [
        { name = leg part = leg every = 12 side = both across = 3 wide = 2 long = 2 rise = 3 }
      ]
      slots = [ { name = lamp follows = leg up = 1 } ]
      """;

  private static Stream<Arguments> slantedDecks() {
    // Nothing of a carried deck is in the sweep, so a slot over turned legs alone has no column to
    // be placed from.
    return Stream.of(
        Arguments.of(TypeDeck.carried(5, 1), List.of()),
        Arguments.of(TypeDeck.section(new Name("deck_5")), List.of(new TypeRequest.Gap(4, 32))));
  }

  @ParameterizedTest
  @MethodSource("slantedDecks")
  void keepsEveryPlaceOfASlotOnTurnedLegs(TypeDeck deck, List<TypeRequest.Gap> gaps) {
    TypeLayout layout = lay(TOWERS, DIAGONAL, List.of(0L, 0L), Ground.level(40), deck, gaps);

    var legs = legs(layout, 0);
    var points = layout.line().pointLists().stream().flatMap(List::stream).toList();
    int stations = legs.stream().mapToInt(leg -> leg.lastStation() - leg.firstStation() + 1).sum();
    assertTrue(stations > 0);
    assertEquals(stations, points.size());
    for (SolvedSlotPoint point : points) {
      var under = new Position(point.at().x(), point.at().y() - 1, point.at().z());
      assertTrue(legs.stream().anyMatch(leg -> heads(leg).contains(under)), point.at().toString());
    }
  }

  @ParameterizedTest
  @MethodSource("slantedDecks")
  void givesTheEngineOnlyPlacesOfTheFileOnTurnedLegs(TypeDeck deck, List<TypeRequest.Gap> gaps) {
    assertGivenByTheEngine(lay(TOWERS, DIAGONAL, List.of(0L, 0L), Ground.level(40), deck, gaps));
  }

  @Test
  void placesTheSlotOfATurnedLegAsFarAcrossAndUpAsItSays() {
    TypeDeck deck = TypeDeck.carried(5, 1);
    TypeLayout over = lay(TOWERS, DIAGONAL, List.of(0L, 0L), Ground.level(40), deck, List.of());
    TypeLayout beside =
        lay(
            TOWERS.replace("up = 1", "up = 3 across = 2"),
            DIAGONAL,
            List.of(0L, 0L),
            Ground.level(40),
            deck,
            List.of());

    var from = over.line().pointLists().stream().flatMap(List::stream).toList();
    var to = beside.line().pointLists().stream().flatMap(List::stream).toList();
    assertEquals(from.size(), to.size());
    for (int i = 0; i < from.size(); i++) {
      Position one = from.get(i).at();
      Position other = to.get(i).at();
      String moved = one + " to " + other;
      assertEquals(2, other.y() - one.y(), moved);
      assertEquals(2, Math.abs(other.x() - one.x()) + Math.abs(other.z() - one.z()), moved);
      assertTrue(other.x() == one.x() || other.z() == one.z(), moved);
      // Outward, away from a line along x = z.
      assertTrue(Math.abs(other.x() - other.z()) > Math.abs(one.x() - one.z()), moved);
    }
    assertGivenByTheEngine(beside);
  }

  @Test
  void looksForTheCellOfASlotOnlyWhereALineCanBeLaid() {
    // A bend of radius 6 near the end of the road: no line can be laid far to the left of it.
    TypeLayout layout =
        lay(
            "abutments = none\n" + TOWERS.replace("every = 12", "every = 9"),
            List.of(new Position(-24, 64, -24), new Position(0, 64, 0), new Position(6, 64, -6)),
            List.of(0L, 6L, 0L),
            Ground.level(48),
            TypeDeck.carried(5, 1),
            List.of());

    assertGivenByTheEngine(layout);
  }

  @Test
  void givesAGuideSlotNoPlaceWhereNoTurnedLegTookItsColumn() {
    // The rail is the carried road's own blocks, so the sweep has no column but those of legs.
    TypeLayout layout =
        lay(
            """
            abutments = none
            guides = [ { name = rail side = both part = parapet } ]
            supports = [
              { name = leg part = leg every = 12 side = center wide = 3 long = 2 footing = footing }
            ]
            slots = [ { name = lamp follows = rail up = 1 } ]
            """,
            DIAGONAL,
            List.of(0L, 0L),
            Ground.level(40),
            TypeDeck.carried(5, 1),
            List.of());

    // The footing reaches a station past the leg at each end.
    var expected = new TreeSet<Integer>();
    legs(layout, 0)
        .forEach(leg ->
            IntStream.rangeClosed(leg.firstStation() - 1, leg.lastStation() + 1)
                .forEach(expected::add));
    var stations =
        layout.line().pointLists().stream()
            .flatMap(List::stream)
            .map(SolvedSlotPoint::station)
            .collect(Collectors.toCollection(TreeSet::new));
    assertEquals(expected, stations);
    assertGivenByTheEngine(layout);
  }

  /// Each slot of a layout has places in the Engine's own slot, more than the one it is laid from,
  /// and every one of them a place of the solved file.
  private static void assertGivenByTheEngine(TypeLayout layout) {
    var lowered = (Lowered) EngineLowering.lower(EngineSite.BOX, layout.forms());
    var slots = layout.line().sweep().slots();
    assertFalse(slots.isEmpty());
    for (int i = 0; i < slots.size(); i++) {
      String name = slots.get(i).name().text();
      var file = layout.line().pointLists().get(i).stream().map(SolvedSlotPoint::at).toList();
      var engine = lowered.slots().get(slots.get(i).name()).points();
      assertTrue(engine.size() > 1, name + " " + engine);
      engine.forEach(point -> assertTrue(file.contains(point.at()), name + " " + point.at()));
    }
  }

  @Test
  void placesTheSlotOfALegMovedUnderTheDeckOverItWhereItNowStands() {
    // A leg as wide as the deck, whose rectangle reaches out from under it until it is moved.
    TypeLayout layout =
        lay(
            """
            supports = [ { name = leg part = leg at = 23/47 side = center wide = 5 long = 2 } ]
            slots = [ { name = lamp follows = leg up = 1 } ]
            """,
            List.of(new Position(0, 64, 0), new Position(40, 64, 7)));

    var heads = legs(layout, 0).stream().flatMap(leg -> heads(leg).stream()).toList();
    var points = layout.line().pointLists().stream().flatMap(List::stream).toList();
    assertEquals(2, points.size());
    for (SolvedSlotPoint point : points) {
      // The line runs more east than south, so the leg is 5 wide along z, and its slot is on the
      // middle one of them.
      var across =
          heads.stream()
              .filter(head -> head.x() == point.at().x())
              .mapToLong(Position::z)
              .summaryStatistics();
      assertEquals(5, across.getCount(), point.at().toString());
      assertEquals((across.getMin() + across.getMax()) / 2, point.at().z(), point.at().toString());
    }
  }

  @Test
  void keepsTheRectanglesOfTheButtressesOfAWallOnASlantThatRisePastIt() {
    TypeCells wall =
        TypeCells.on(
            TypeSite.line(DIAGONAL, List.of(0L, 0L)),
            StructureType.Kind.WALL,
            "part = wall supports = [ { part = leg every = 12 side = right across = 1 wide = 2"
                + " long = 4 rise = 30 } ]",
            TypeDeck.none(),
            Ground.level(40),
            TypeRequest.Choices.none());

    var legs = legs(wall.layout, 0);
    assertFalse(legs.isEmpty());
    legs.forEach(leg -> assertTrue(leg.rectangle().isPresent(), leg.at().toString()));
  }

  @Test
  void savesABraceBlockByBlockWhereTheSweepWouldPutItsEndAwayFromTheTurnedLeg() {
    var bridge = BridgeSite.straight("braced", 40);
    bridge.types +=
        """
        bridge_type braced {
          supports = [
            { name = post part = pier at = 1/20 side = both within = 0 },
            { name = bent part = bent at = 1/5 wide = 3 long = 3 side = both across = 3 within = 4 }
          ]
          braces = [ { brace = crossbeam from = bent to = bent to_side = opposite } ]
        }
        """;
    bridge.bridge.put("path", List.of(new Position(-30, 64, -12), new Position(30, 64, 12)));
    bridge.ground = (_, _) -> 54;
    bridge.bounds = new Box(new Position(-48, 0, -32), new Position(47, 127, 31));
    bridge.engine = forms -> EngineLowering.lower(bridge.bounds, forms);

    bridge.solved();
  }

  @Test
  void declaresTheBoxThatALongTurnedLegAtAnEndOfTheLineReaches() {
    var bridge = BridgeSite.straight("anchored", 40);
    bridge.types +=
        """
        bridge_type anchored {
          supports = [
            { part = anchorage at = 0 wide = 1 long = 10 side = both across = 1 rise = -1 },
            { part = pier every = 9 }
          ]
        }
        """;
    bridge.bridge.put("path", List.of(new Position(-20, 64, -20), new Position(20, 64, 20)));
    bridge.bridge.put("width", 3L);
    bridge.ground = (_, _) -> 48;

    bridge.solved();
  }

  /// Two towers beside a deck on a slant, turned, over flat stone to 40.
  private static BridgeSite slanted() {
    var bridge = BridgeSite.straight("towered", 40);
    bridge.types +=
        """
        bridge_type towered {
          supports = [ { part = pier at = 1/2 within = 0 side = both across = 3 wide = 2 long = 2 rise = 2 } ]
        }
        """;
    bridge.bridge.put("path", List.of(new Position(-20, 64, -20), new Position(20, 64, 20)));
    bridge.bounds = new Box(new Position(-48, 0, -48), new Position(47, 127, 47));
    bridge.engine = forms -> EngineLowering.lower(bridge.bounds, forms);
    return bridge;
  }

  @Test
  void judgesATurnedLegByTheColumnsItIsBuiltIn() {
    BridgeSite bare = slanted();
    bare.build(bare.accept(bare.solved()));
    Set<Position> columns =
        bare.changes().keySet().stream()
            .filter(at -> at.y() == 41 && Math.abs(at.x()) < 12 && Math.abs(at.z()) < 12)
            .map(at -> new Position(at.x(), 0, at.z()))
            .collect(Collectors.toCollection(TreeSet::new));
    assertEquals(8, columns.size(), columns.toString());

    var beside = new TreeSet<Position>();
    for (Position column : columns) {
      // Somebody's cellar under the leg is in its way, under its block of ground too.
      BridgeSite over = slanted();
      over.blocks.put(new Position(column.x(), 39, column.z()), "minecraft:cobblestone");
      String stopped = over.stopped().summary();
      assertTrue(
          stopped.contains("the minecraft:cobblestone at [" + column.x() + ", 39, " + column.z()),
          stopped);
      beside.add(new Position(column.x() - 1, 0, column.z()));
      beside.add(new Position(column.x() + 1, 0, column.z()));
      beside.add(new Position(column.x(), 0, column.z() - 1));
      beside.add(new Position(column.x(), 0, column.z() + 1));
    }

    beside.removeAll(columns);
    BridgeSite clear = slanted();
    beside.forEach(column ->
        clear.blocks.put(new Position(column.x(), 39, column.z()), "minecraft:cobblestone"));
    clear.build(clear.accept(clear.solved()));
    assertEquals(bare.changes().keySet(), clear.changes().keySet());
  }

  @Test
  void standsLampsOnTheLegsOfABentBridgeThatItsSlotsFollow() throws LoweringRefusal {
    var bridge = BridgeSite.straight("lit", 40);
    bridge.types +=
        """
        bridge_type lit {
          supports = [ { name = leg part = leg every = 12 side = both across = 5 wide = 2 rise = 2 } ]
          slots = [ { name = lamp follows = leg up = 1 } ]
        }
        """;
    bridge.bridge.put(
        "path", List.of(new Position(0, 64, 0), new Position(32, 64, 0), new Position(32, 64, 32)));
    bridge.bridge.put("radius", List.of(16L));
    ByteBuffer file = bridge.solved().data();
    HostSlots slots = HostSlots.read(file.duplicate());
    var lamps = FixtureSlotTest.lamps(file, "lamp");

    var set = FixtureSite.set(lamps.read(lamps.solved()), Fixtures.PART_TAG);

    var lowered = (Lowered) EngineLowering.lower(EngineSite.BOX, slots.forms());
    var points = slots.points(0).size() + slots.points(1).size();
    assertEquals(points, set.size());
    for (Position lamp : set) {
      for (long y = 41; y < lamp.y(); y++) {
        var under = new Position(lamp.x(), y, lamp.z());
        assertTrue(lowered.cells().containsKey(under), lamp + " has nothing at " + under);
      }
    }
  }

  /// Whether a column of one of some legs is in a column of one of others.
  private static boolean meet(List<CheckMembers.Support> one, List<CheckMembers.Support> other) {
    return one.stream()
        .anyMatch(first ->
            other.stream()
                .anyMatch(second -> !Collections.disjoint(first.column(), second.column())));
  }
}
