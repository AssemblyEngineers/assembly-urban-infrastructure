package urban_infrastructure.authoring;

import java.util.List;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;

/// One leg of a support that has cells, as braces, slots and the check see it.
///
/// @param place where it stands
/// @param sign the side it is on
/// @param column the offset that `across` names: its outermost column at a side
/// @param top the height of the highest cell of its column
/// @param blocks the blocks of its column and footing
/// @param inRock where the top of a column would be that sets nothing because rock reaches it
record Leg(
    Placement place, int sign, long column, long top, Set<Position> blocks, List<Position> inRock) {
  boolean runsAt(int structureStation) {
    return structureStation >= place.from() && structureStation <= place.to();
  }
}
