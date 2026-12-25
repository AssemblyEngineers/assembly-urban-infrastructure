package urban_infrastructure.authoring;

import static urban_infrastructure.authoring.EngineSite.at;

import java.util.List;
import java.util.Map;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Gaps in the decks of lines with corners, over the Engine's own lowering, whose filling the
/// stand-in leaves out.
class CornerGapTest {
  @Test
  void leavesNoBlockInAGapBesideASharpCorner() {
    built(site("std_piers", 5, 34, 39, at(0, 64, 0), at(20, 64, 20), at(40, 64, 0)));
    built(site("std_piers", 5, 30, 33, at(0, 64, 0), at(30, 64, 0), at(8, 64, -24)));
    built(site("std_piers", 9, 30, 33, at(0, 64, 0), at(30, 64, 0), at(8, 64, -24)));
  }

  @Test
  void cutsAGapWhereTheLineCanBeLaidNoWiderThanTheDeck() {
    BridgeSite site = site("std_piers", 9, 8, 10, at(0, 64, 0), at(30, 64, 0), at(0, 64, 10));
    site.bridge.put("radius", List.of(1L));

    built(site);
  }

  @Test
  void keepsTheRestOfEachRunGivenUpForAGapAndFillsNoGapAgain() {
    // A gap just before a quarter turn, where runs of the arch and its parapet are given up.
    BridgeSite site = site("std_arch", 5, 21, 25, at(0, 64, 0), at(27, 64, 0), at(27, 64, 11));
    site.bridge.put("radius", List.of(2L));

    built(site);
  }

  /// A bridge on a path with one gap, over rock far below.
  private static BridgeSite site(String type, long width, long from, long to, Position... path) {
    BridgeSite site = BridgeSite.straight(type, 40);
    site.engine = forms -> EngineLowering.lower(EngineSite.BOX, forms);
    site.bridge.put("path", List.of(path));
    site.bridge.put("width", width);
    site.bridge.put("gaps", List.of(Map.of("from", from, "to", to)));
    return site;
  }

  private static void built(BridgeSite site) {
    site.build(site.accept(site.solved()));
  }
}
