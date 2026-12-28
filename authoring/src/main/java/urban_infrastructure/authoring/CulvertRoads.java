package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.HashMap;
import java.util.Map;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Culvert;

/// The roads over a culvert. The culvert carries nothing: under a road that stands on the ground
/// the barrel needs ground over it, and under any other road its blocks stay below the deck.
final class CulvertRoads {
  /// What Earthworks leaves between a clear space and the surface over it.
  private static final long ROOF = 2;

  private CulvertRoads() {}

  /// The lowest deck of the given cells in each column.
  static Map<Position, Long> decks(Iterable<Position> cells) {
    var decks = new HashMap<Position, Long>();
    for (Position cell : cells) {
      decks.merge(new Position(cell.x(), 0, cell.z()), cell.y(), Math::min);
    }
    return decks;
  }

  static void require(CulvertDesign design, CulvertPlan plan) {
    var onGround = decks(design.onGround());
    for (CulvertColumn column : plan.columns().values()) {
      Long deck = onGround.get(column.at());
      long needed = plan.ceiling(column) + ROOF;
      if (deck != null && deck - 1 < needed) {
        throw refuse(
            design,
            "The road over "
                + design.name()
                + " is too low: at X "
                + column.at().x()
                + ", Z "
                + column.at().z()
                + " the ground under its deck reaches Y "
                + (deck - 1)
                + ", and the barrel needs it at Y "
                + needed
                + " or higher, which is "
                + (needed - deck + 1)
                + " more. Raise the road or deepen the channel.");
      }
    }
    for (Supports.Below road : design.roads()) {
      var decks = decks(road.cells());
      for (Position cell : plan.set().keySet()) {
        Long deck = decks.get(new Position(cell.x(), 0, cell.z()));
        if (deck != null && cell.y() >= deck) {
          throw refuse(
              design,
              "The culvert "
                  + design.name()
                  + " comes into the deck of "
                  + road.name().text()
                  + " at X "
                  + cell.x()
                  + ", Y "
                  + cell.y()
                  + ", Z "
                  + cell.z()
                  + ". Lengthen the path so that the headwalls stand clear of the road, or raise the"
                  + " road by "
                  + (cell.y() - deck + 1)
                  + " or more.");
        }
      }
    }
  }

  private static Refusal refuse(CulvertDesign design, String reason) {
    return design.refuse(Culvert.CROSSES.name(), reason);
  }
}
