package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedCell;

/// A bridge of a library type that meets another structure after or before station `LOW`, judged by
/// the columns that it keeps.
final class JoinedBridgeTest {
  private static final int LOW = 24;

  private record Side(BridgeDesign design, TypeRequest request) {
    TypeLayout lay() {
      return TypeLayout.lay(design.type(), request);
    }
  }

  /// The bridge on a road from (0, 0) to (length, turn). It is the first of the two structures when
  /// `lower`, and else the second, from station `from` on.
  private static Side side(
      String type, long length, long turn, boolean lower, boolean tunnel, long from) {
    List<Position> corners = List.of(new Position(0, 64, 0), new Position(length, 64, turn));
    int last = TypeSite.line(corners, List.of(0L, 0L)).stations().size() - 1;
    BridgeSite site = BridgeSite.straight(type, length);
    site.road.put("line", corners);
    site.road.put("width", 5L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    site.bridge.put("from", lower ? 0L : from);
    site.bridge.put("to", lower ? (long) LOW : (long) last);
    BridgeDesign design = site.design();
    var joint = new TypeRequest.Joint(0, LOW, last, lower, tunnel, false, "bridge other");
    return new Side(design, design.over(Ground.level(40)).beside(List.of(joint)));
  }

  private static Side side(String type, long turn, boolean lower, boolean tunnel) {
    return side(type, 50, turn, lower, tunnel, LOW + 1);
  }

  /// Guides, braces, supports and slots: none of them lies in a column of the neighbor.
  @Test
  void aBridgeLaysNothingInTheColumnsOfTheStructureThatItMeets() {
    int solved = 0;
    for (String type : List.of("std_truss", "std_arch")) {
      for (long turn = 0; turn <= 20; turn++) {
        for (boolean lower : new boolean[] {true, false}) {
          for (boolean tunnel : new boolean[] {true, false}) {
            Side side = side(type, turn, lower, tunnel);
            TypeLayout layout;
            try {
              layout = side.lay();
            } catch (Refusal | ClassCastException unlaid) {
              // The site's stand-in for the Engine lowers no brace line saved block by block.
              continue;
            }
            solved++;
            var laid = new ArrayList<>(JoinedEndsTest.section(side.request(), layout));
            layout.cells().stream().map(SolvedCell::at).forEach(laid::add);
            layout.line().pointLists().forEach(list -> list.forEach(one -> laid.add(one.at())));
            for (BraceLine brace : layout.braceLines()) {
              laid.addAll(brace.blocks());
              laid.addAll(brace.jointBlocks());
            }
            var joined = new JoinedEnds(side.request());

            assertEquals(
                List.of(),
                laid.stream().filter(joined::theirs).limit(5).toList(),
                type + " " + turn + " " + lower + " " + tunnel);
          }
        }
      }
    }
    assertTrue(solved > 120, "solved " + solved);
  }

  @Test
  void aGuidePieceThatTheNeighborsColumnsCutOffIsLeftOut() {
    TypeLayout layout = side("std_truss", 13, true, true).lay();

    List<Position> laid = layout.cells().stream().map(SolvedCell::at).toList();
    assertFalse(laid.contains(new Position(18, 64, 9)), "a block of the lower chord");
    assertFalse(laid.contains(new Position(18, 71, 9)), "a block of the upper chord");
  }

  /// With the places of a slot that lie in the neighbor's columns, the rest of the slot has no one
  /// distance to be placed from, and the solve stops.
  @Test
  void aPlaceOfASlotInTheNeighborsColumnsIsLeftOut() {
    Side side = side("std_truss", 1, true, false);

    assertDoesNotThrow(side::lay);
  }

  @Test
  void aBridgeStopsWhereASupportKeepsUnderHalfOfItsColumns() {
    Side side = side("std_truss", 1, false, true);

    Refusal refused = assertThrows(Refusal.class, side::lay);

    assertTrue(
        refused.getMessage().contains("only 2 of its 8 columns stand clear"), refused.getMessage());
  }

  /// The library's bents with a longest span.
  private static StructureType spanned() {
    String text =
        """
        bridge_type spanned {
          max_span = 30
          guides = [ { name = edge side = both } ]
          supports = [
            { part = leg every = 12 side = both cap = cap cap_deep = 2 footing = footing }
          ]
        }
        """;
    return StructureType.read(
        TypeSite.problem(TypeText.read(TypeSources.library() + text)),
        new Name("spanned"),
        StructureType.Kind.BRIDGE);
  }

  /// The bridge here starts before the joint, so that its first supports have no column left. They
  /// fall away. The neighbor holds the deck up to where this bridge starts, and the next support
  /// has to stand within `max_span` of that.
  @Test
  void aSupportWithNoColumnLeftFallsAwayWhereTheNextOneStillCarries() {
    var type = spanned();
    boolean fell = false;
    var stops = new ArrayList<String>();
    for (long overlap = 1; overlap <= 24; overlap++) {
      Side side = side("std_bents", 80, 0, false, false, LOW + 1 - overlap);
      try {
        TypeLayout layout = TypeLayout.lay(type, side.request());
        fell |= layout.line().supports().stream().anyMatch(one -> one.reason().equals("joint"));
      } catch (Refusal refused) {
        stops.add(refused.getMessage());
      }
    }

    assertTrue(fell, stops.toString());
    assertTrue(
        stops.stream().anyMatch(stop -> stop.contains("the span from station")), stops.toString());
  }
}
