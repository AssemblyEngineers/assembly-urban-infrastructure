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
import java.util.Set;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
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
    var types = TypeText.read("bridge_type t {\n" + members + "\n}");
    StructureType read = StructureType.read(TypeSite.problem(types), new Name("t"), BRIDGE);
    var request =
        new TypeRequest(
            TypeSite.line(corners, radii),
            forms -> EngineLowering.lower(EngineSite.BOX, forms),
            TypeSite.kit(),
            ground,
            TypeSite.ROLES,
            TypeDeck.section(new Name("deck_" + width)));
    return TypeLayout.lay(read, request);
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
    assertEquals(Optional.of(new CheckMembers.Size(wide, thick)), leg.size(), leg.at().toString());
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
        .forEach(leg -> assertEquals(Optional.empty(), leg.size(), leg.part()));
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
        .forEach(leg -> assertEquals(Optional.empty(), leg.size(), leg.part()));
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
