package urban_infrastructure.authoring.check;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.Position;

/// What the rows of a culvert are told: where its barrel is and where its water runs.
///
/// @param clear the clear space of the barrel
/// @param wet the cells of the clear space under the water's level
/// @param floor the cell of the floor under each column of the clear space
/// @param stations the cell of the floor at each station of the path, from the first to the last
/// @param start the clear cells at the first station
/// @param end the clear cells at the last station
/// @param beyond the cells past either end of the path, where the channel goes on
/// @param planned whether a water_body is going to put water into a cell
public record CheckCulvert(
    Set<Position> clear,
    Set<Position> wet,
    Set<Position> floor,
    List<Position> stations,
    Set<Position> start,
    Set<Position> end,
    Set<Position> beyond,
    Predicate<Position> planned) {
  /// Copies the sets and the list.
  public CheckCulvert {
    clear = ordered(clear);
    wet = ordered(wet);
    floor = ordered(floor);
    stations = List.copyOf(stations);
    start = ordered(start);
    end = ordered(end);
    beyond = ordered(beyond);
    Objects.requireNonNull(planned, "a culvert needs the planned water");
  }

  private static Set<Position> ordered(Set<Position> cells) {
    return Collections.unmodifiableSet(new TreeSet<>(cells));
  }
}
