package urban_infrastructure.authoring.check;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// What the rows of a lock are told: where its water is meant to be, and which blocks hold it.
/// Columns are positions at height 0.
///
/// @param columns every column of the lock
/// @param chamber the columns of the chamber
/// @param gates the columns of the two gates
/// @param upperOpening each cell of the upper gate over its sill, up to the top of the walls
/// @param lowerOpening the same of the lower gate
/// @param open whether the gates are left out
/// @param floor the y of the chamber's floor
/// @param level the y of the highest water that the walls hold, the upper water's
/// @param upstream the cells of the upper water just past the upper gate and its head wall
/// @param downstream the columns just past the lower gate and its head wall
/// @param around the columns that the upper water is followed through
/// @param water the cells that hold water once the lock is built, those it writes or finds there
/// @param planned whether a water_body is going to put water into a cell
/// @param seals whether a block of the lock holds water back for as long as it stands
/// @param tight whether water gets no further at a cell past the lock's blocks
public record CheckLock(
    Set<Position> columns,
    Set<Position> chamber,
    Set<Position> gates,
    Set<Position> upperOpening,
    Set<Position> lowerOpening,
    boolean open,
    long floor,
    long level,
    Set<Position> upstream,
    Set<Position> downstream,
    Set<Position> around,
    Set<Position> water,
    Predicate<Position> planned,
    Predicate<BlockState> seals,
    Tight tight) {
  /// Copies the sets.
  public CheckLock {
    columns = ordered(columns);
    chamber = ordered(chamber);
    gates = ordered(gates);
    upperOpening = ordered(upperOpening);
    lowerOpening = ordered(lowerOpening);
    upstream = ordered(upstream);
    downstream = ordered(downstream);
    around = ordered(around);
    water = ordered(water);
    Objects.requireNonNull(planned, "a lock needs the planned water");
    Objects.requireNonNull(seals, "a lock needs the blocks that hold water");
    Objects.requireNonNull(tight, "a lock needs the ground that holds water");
  }

  private static Set<Position> ordered(Set<Position> cells) {
    return Collections.unmodifiableSet(new TreeSet<>(cells));
  }
}
