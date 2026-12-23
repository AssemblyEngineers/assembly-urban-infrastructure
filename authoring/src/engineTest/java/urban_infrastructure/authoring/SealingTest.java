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
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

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
