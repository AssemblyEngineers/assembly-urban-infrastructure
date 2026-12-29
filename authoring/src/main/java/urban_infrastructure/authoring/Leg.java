package urban_infrastructure.authoring;

import java.util.List;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// One leg of a support that has cells, as braces, slots and the check see it.
///
/// @param place where it stands
/// @param sign the side it is on
/// @param column the offset that `across` names: its outermost column at a side. A leg that was
///   brought under the deck in a bend has moved toward the line from it
/// @param top the height of the highest cell of its column
/// @param blocks the blocks of its column and footing
/// @param inRock where the top of a column would be that sets nothing because rock reaches it
/// @param columns the columns of the leg itself, its footing apart, of which only x and z are read
/// @param turn where its rectangle lies, or null where its columns are the walk's own
record Leg(
    Placement place,
    int sign,
    long column,
    long top,
    Set<Position> blocks,
    List<Position> inRock,
    List<Position> columns,
    LegShapes.@Nullable Turn turn) {
  boolean runsAt(int structureStation) {
    return structureStation >= place.from() && structureStation <= place.to();
  }
}
