package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.EngineSite.at;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;
import static urban_infrastructure.authoring.StructureType.Kind.TUNNEL;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedCell;

/// What keeps a tunnel closed and an edge beam whole where lanes share blocks, over the Engine's
/// lowering of all of a layout's forms together.
final class SealingTest {
  private static final String ONE_LAYER =
      "tunnel_type t { clear_width = 5 clear_height = 4 portal_form = flush"
          + " lining = [{ part = one }] }";
  private static final String TWO_LAYERS =
      "tunnel_type t { clear_width = 5 clear_height = 4 portal_form = flush"
          + " lining = [{ part = one }, { part = two where = roof }, { part = two where = floor },"
          + " { part = two where = walls }] }";
  private static final Ground HILL = Ground.level(200);

  /// Straight slants of many slopes, in several directions, level and climbing, turns of several
  /// radii and lines that turn sharply.
  private static List<StructureLine> lines() {
    var lines = new ArrayList<StructureLine>();
    for (long side = 0; side <= 48; side += 3) {
      lines.add(EngineSite.straight(48, 0, side));
      lines.add(EngineSite.straight(side, 0, -48));
      lines.add(EngineSite.straight(-48, 0, -side));
      lines.add(EngineSite.straight(40, 3, side * 3 / 4));
    }
    for (long radius : new long[] {8, 12, 20, 40}) {
      lines.add(EngineSite.turn(radius, 1));
      lines.add(EngineSite.turn(radius, -1));
    }
    for (long side : new long[] {10, 25, 33}) {
      lines.add(
          EngineSite.line(
              List.of(at(0, 100, 0), at(30, 100, 0), at(52, 100, side)), List.of(0L, 0L, 0L)));
      lines.add(
          EngineSite.line(
              List.of(at(0, 100, 0), at(30, 101, 0), at(52, 102, side)), List.of(0L, 0L, 0L)));
    }
    return lines;
  }

  /// Every face of the clear space, apart from the two mouths, is on clear space, the host's deck
  /// or a block of the tunnel, and no block of the tunnel is in the first two.
  private static void assertClosed(StructureLine line, TypeLayout layout, Set<Position> host) {
    Set<Position> built = EngineSite.lowered(layout.forms()).cells().keySet();
    var clear = new HashSet<>(layout.clear());
    var open = new ArrayList<Position>();
    for (Position block : clear) {
      if (atMouth(line, block)) {
        continue;
      }
      for (Position next : EngineSite.beside(block)) {
        if (!built.contains(next) && !clear.contains(next) && !host.contains(next)) {
          open.add(next);
        }
      }
    }
    assertEquals(List.of(), open.stream().limit(4).toList(), () -> line.corners().toString());
    assertTrue(built.stream().noneMatch(host::contains), () -> line.corners().toString());
    assertTrue(built.stream().noneMatch(clear::contains), () -> line.corners().toString());
  }

  private static boolean atMouth(StructureLine line, Position block) {
    for (Position end : List.of(line.stations().getFirst(), line.stations().getLast())) {
      if (Math.max(Math.abs(block.x() - end.x()), Math.abs(block.z() - end.z())) <= 5) {
        return true;
      }
    }
    return false;
  }

  private static void closed(String type) {
    for (StructureLine line : lines()) {
      TypeLayout own = EngineSite.lay(type, TUNNEL, line, TypeDeck.none(), HILL);
      assertClosed(line, own, Set.of());
      TypeLayout carried = EngineSite.lay(type, TUNNEL, line, TypeDeck.carried(5, 1), HILL);
      assertClosed(line, carried, EngineSite.hostDeck(line, 5, 1));
    }
  }

  @Test
  void aLiningOfOneLayerIsClosedOnSlantsAndBends() {
    closed(ONE_LAYER);
  }

  @Test
  void aLiningOfTwoLayersIsClosedOnSlantsAndBends() {
    closed(TWO_LAYERS);
  }

  @Test
  void aCarriedDeckNarrowerThanTheClearSpaceLeavesNoGap() {
    String wide = ONE_LAYER.replace("clear_width = 5", "clear_width = 9");
    for (StructureLine line :
        List.of(EngineSite.straight(40, 0, 0), EngineSite.straight(40, 3, 13))) {
      TypeLayout layout = EngineSite.lay(wide, TUNNEL, line, TypeDeck.carried(5, 1), HILL);
      assertClosed(line, layout, EngineSite.hostDeck(line, 5, 1));
    }
  }

  /// Level turns of 30 to 150 degrees, to both sides, from a leg along an axis and from one on a
  /// slant, with a radius or without.
  private static List<StructureLine> turns(long radius) {
    var lines = new ArrayList<StructureLine>();
    for (long[] first : new long[][] {{36, 0}, {33, 14}}) {
      double heading = StrictMath.atan2(first[1], first[0]);
      for (int turn = -150; turn <= 150; turn += 30) {
        if (turn != 0) {
          double out = heading + StrictMath.toRadians(turn);
          var last =
              at(
                  first[0] + StrictMath.round(36 * StrictMath.cos(out)),
                  100,
                  first[1] + StrictMath.round(36 * StrictMath.sin(out)));
          try {
            lines.add(
                EngineSite.line(
                    List.of(at(0, 100, 0), at(first[0], 100, first[1]), last),
                    List.of(0L, radius, 0L)));
          } catch (LaidLine.Unlayable folded) {
            // A turn that the radius cannot make is no line to try.
          }
        }
      }
    }
    return lines;
  }

  /// The blocks left open beside the clear space, and the single cells that stand right in front of
  /// a mouth. A step out of a mouth is what `docs/types.md` says: past an end along the line,
  /// within the clear width and one block of it, and further that way.
  private static List<Position> wrong(
      StructureLine line, TypeLayout layout, Set<Position> host, long width) {
    Set<Position> built = EngineSite.lowered(layout.forms()).cells().keySet();
    var clear = new HashSet<>(layout.clear());
    List<Position> corners = line.corners();
    var ends =
        List.of(
            End.of(line.stations().getFirst(), corners.get(1), corners.getFirst()),
            End.of(line.stations().getLast(), corners.get(corners.size() - 2), corners.getLast()));
    var wrong = new ArrayList<Position>();
    for (Position block : clear) {
      for (Position next : EngineSite.beside(block)) {
        boolean closed = built.contains(next) || clear.contains(next) || host.contains(next);
        if (!closed && ends.stream().noneMatch(end -> past(end, block, next, width))) {
          wrong.add(next);
        }
      }
    }
    layout.cells().stream()
        .map(SolvedCell::at)
        .filter(at -> ends.stream().anyMatch(end -> inFront(end, at, width)))
        .forEach(wrong::add);
    return wrong;
  }

  /// Whether a block is a block or more past an end along its leg and no further to the side than
  /// the clear space reaches.
  private static boolean inFront(End end, Position at, long width) {
    long x = at.x() - end.station().x();
    long z = at.z() - end.station().z();
    double leg = StrictMath.sqrt((double) end.dx() * end.dx() + (double) end.dz() * end.dz());
    return Math.max(Math.abs(x), Math.abs(z)) <= width + 1
        && x * end.dx() + z * end.dz() >= leg
        && Math.abs(x * end.dz() - z * end.dx()) <= (width - 1) / 2 * leg;
  }

  /// Whether a step goes out of the mouth at an end.
  private static boolean past(End end, Position block, Position next, long width) {
    long x = next.x() - end.station().x();
    long z = next.z() - end.station().z();
    return Math.max(Math.abs(x), Math.abs(z)) <= width + 1
        && x * end.dx() + z * end.dz() > 0
        && (next.x() - block.x()) * end.dx() + (next.z() - block.z()) * end.dz() > 0;
  }

  /// An end station and the way out of the line there, along its end leg.
  private record End(Position station, long dx, long dz) {
    static End of(Position station, Position inner, Position corner) {
      return new End(station, corner.x() - inner.x(), corner.z() - inner.z());
    }
  }

  /// A sharp bend leaves blocks beside the clear space that no offset of the lining reaches.
  @Test
  void aSharpBendLeavesNoPillarOfGroundBesideTheClearSpace() {
    var lines = new ArrayList<StructureLine>();
    lines.add(
        EngineSite.line(
            List.of(at(0, 100, 0), at(40, 100, 40), at(68, 100, 12)), List.of(0L, 0L, 0L)));
    lines.addAll(turns(0));
    lines.addAll(turns(4));
    lines.addAll(turns(8));
    assertTrue(lines.size() > 50, () -> lines.size() + " lines");
    for (StructureLine line : lines) {
      for (long width = 3; width <= 9; width += 2) {
        for (String layers : List.of(ONE_LAYER, TWO_LAYERS)) {
          String type = layers.replace("clear_width = 5", "clear_width = " + width);
          assertFilled(line, type, width, TypeDeck.none());
          assertFilled(line, type, width, TypeDeck.carried(width, 1));
        }
      }
    }
  }

  private static void assertFilled(StructureLine line, String type, long width, TypeDeck deck) {
    Set<Position> host =
        deck instanceof TypeDeck.Carried ? EngineSite.hostDeck(line, width, 1) : Set.of();
    TypeLayout layout = EngineSite.lay(type, TUNNEL, line, deck, HILL);
    Supplier<String> told = () -> line.corners() + " width " + width + " " + deck;
    assertEquals(List.of(), wrong(line, layout, host, width).stream().limit(4).toList(), told);
    assertTrue(
        layout.cells().stream()
            .noneMatch(c -> host.contains(c.at()) || layout.clear().contains(c.at())),
        told);
  }

  /// On a slant the walk of an end is a staircase, which must not be taken for blocks to close.
  @Test
  void theMouthsOfAWideTunnelStayOpenOnShortSlants() {
    String type = ONE_LAYER.replace("clear_width = 5", "clear_width = 7");
    for (int degrees = 0; degrees < 360; degrees += 10) {
      double heading = StrictMath.toRadians(degrees);
      StructureLine line =
          EngineSite.straight(
              StrictMath.round(6 * StrictMath.cos(heading)),
              0,
              StrictMath.round(6 * StrictMath.sin(heading)));
      TypeLayout layout = EngineSite.lay(type, TUNNEL, line, TypeDeck.none(), HILL);
      assertEquals(
          List.of(),
          wrong(line, layout, Set.of(), 7).stream().limit(4).toList(),
          () -> line.corners().toString());
    }
  }

  /// A single lining cell takes the innermost layer on its side, here the wall beside the pillar.
  @Test
  void aBlockClosedBesideTheClearSpaceTakesTheInnermostLayer() {
    TypeLayout layout =
        EngineSite.lay(
            TWO_LAYERS,
            TUNNEL,
            EngineSite.line(
                List.of(at(0, 100, 0), at(40, 100, 40), at(68, 100, 12)), List.of(0L, 0L, 0L)),
            TypeDeck.none(),
            HILL);

    var pillar =
        layout.cells().stream()
            .filter(cell -> cell.at().equals(at(40, 102, 36)))
            .map(cell -> cell.part().content().block())
            .toList();
    assertEquals(List.of("test:one"), pillar);
  }

  /// A through arch of the test's own, with ribs 4 deep. The blocks of the case below were found on
  /// it.
  private static final String SLIM_ARCH =
      """
      bridge_type slim_arch {
        max_span = 4096
        guides = [
          { name = rib side = both across = 2 up = -9 up_middle = 3 share_middle = 1/8 wide = 2 deep = 4 part = rib },
          { name = edge side = both across = 1 },
          { name = under side = both across = 1 base = soffit up = -1 },
          { name = rail side = both }
        ]
        supports = [
          { part = springing at = 0 to = rib side = both across = 2 long = 3 footing = footing },
          { part = springing at = 1 to = rib side = both across = 2 long = 3 footing = footing }
        ]
        braces = [
          { brace = hanger from = rib from_across = -1 to = edge where = above every = 6 },
          { brace = post from = rib from_across = -1 to = edge where = below every = 6 },
          { brace = crossbeam joint = crossbeam_joint from = under to = under to_side = opposite every = 6 }
        ]
        slots = [
          { name = parapet follows = rail up = 1 }
        ]
      }
      """;

  /// The Engine fills a block beside a bend only while the stretches of both its offsets are in the
  /// sweep. One that goes with a stretch given up for the host's deck is saved by itself.
  @Test
  void aBlockOnlyTheFillGaveStaysWhenAStretchBesideItIsGivenUp() {
    var deck = TypeDeck.carried(3, 2);
    String outer =
        "tunnel_type x_two { clear_height = 4 portal_form = flush lining = [{ part = one },"
            + " { part = two where = roof }, { part = two where = floor },"
            + " { part = two where = walls }] }";
    assertHas(
        outer,
        TUNNEL,
        EngineSite.part(
            List.of(at(18, 100, -10), at(2, 100, -26), at(26, 100, 22)),
            List.of(0L, 0L, 0L),
            16,
            61),
        deck,
        at(12, 99, -12),
        at(13, 99, -11));
    assertHas(
        SLIM_ARCH,
        BRIDGE,
        EngineSite.line(
            List.of(
                at(18, 100, -17),
                at(29, 99, -6),
                at(55, 95, -32),
                at(72, 94, -32),
                at(113, 90, -73)),
            List.of(0L, 0L, 0L, 0L, 0L)),
        deck,
        at(29, 98, -10),
        at(29, 99, -10));
  }

  private static void assertHas(
      String type, StructureType.Kind kind, StructureLine line, TypeDeck deck, Position... blocks) {
    Ground ground = kind == TUNNEL ? HILL : Ground.level(70);
    var built =
        EngineSite.lowered(EngineSite.lay(type, kind, line, deck, ground).forms()).cells().keySet();
    for (Position block : blocks) {
      assertTrue(built.contains(block), () -> block + " beside " + line.corners());
    }
  }

  /// The Engine fills holes between offsets beside a bend, which the clear space has too.
  @Test
  void theClearSpaceHasTheBlocksTheEngineFillsBesideABend() {
    var part = Part.of(TypeSite.ROLES.body(), "a", new BlockState("test:x", java.util.Map.of()));
    var across = new ArrayList<Section>();
    for (long offset = -3; offset <= 3; offset++) {
      across.add(new Section(offset, 1, 1, part, Optional.empty()));
    }
    String type = ONE_LAYER.replace("clear_width = 5", "clear_width = 7");
    var keys = List.of(new Key(new Place.Station(0), across));
    var tried = new ArrayList<>(lines());
    // A turn back on itself, beside which the Engine fills blocks between offsets.
    tried.add(
        EngineSite.line(
            List.of(at(0, 100, 0), at(30, 100, 0), at(10, 100, 25)), List.of(0L, 0L, 0L)));
    for (StructureLine line : tried) {
      if (line.corners().stream().anyMatch(corner -> corner.y() != 100)) {
        continue;
      }
      TypeLayout layout = EngineSite.lay(type, TUNNEL, line, TypeDeck.none(), HILL);
      Form.Sweep laid = layout.line().sweep();
      var bore =
          new Form.Sweep(
              laid.path(), laid.radii(), laid.laying(), List.of(), List.of(), keys, List.of());
      var floor = new HashSet<Position>();
      layout.clear().stream().filter(p -> p.y() == 101).forEach(floor::add);
      assertEquals(
          EngineSite.lowered(List.of(bore)).cells().keySet(),
          floor,
          () -> line.corners().toString());
    }
  }

  /// A carried deck is as wide as the bridge's own would be, so its edge beams lie where those of a
  /// deck of its own do. They lose the blocks of the host's deck and no other.
  @Test
  void anEdgeBeamBesideACarriedDeckLosesTheHostsBlocksOnly() {
    String type =
        "bridge_type t { abutment = abutment"
            + " guides = [{ name = edge side = both across = 1 part = beam }] }";
    var deck = TypeDeck.section(new Name("deck_5"));
    for (StructureLine line : lines()) {
      if (line.corners().stream().anyMatch(corner -> corner.y() != 100)) {
        continue;
      }
      TypeLayout own = EngineSite.lay(type, BRIDGE, line, deck, Ground.level(70));
      TypeLayout carried =
          EngineSite.lay(type, BRIDGE, line, TypeDeck.carried(5, 1), Ground.level(70));
      Set<Position> expected = beams(own);
      expected.removeAll(EngineSite.hostDeck(line, 5, 1));
      assertEquals(expected, beams(carried), () -> line.corners().toString());
    }
  }

  private static Set<Position> beams(TypeLayout layout) {
    var beams = new HashSet<Position>();
    EngineSite.lowered(layout.forms())
        .cells()
        .forEach((block, cell) -> {
          if (cell.state().block().equals("test:beam")) {
            beams.add(block);
          }
        });
    return beams;
  }
}
