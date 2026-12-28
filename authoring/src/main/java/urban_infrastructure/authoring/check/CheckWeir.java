package urban_infrastructure.authoring.check;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// What the rows of a weir are told: where its water may be, and what holds it. Columns are
/// positions at height 0.
///
/// @param path the cells that water may be in once the weir is built, the crest's among them
/// @param crest the cells over the sill, which are the one way out for the upper water
/// @param forward the way the water goes, along x or z
/// @param walls the run of blocks in each column of the weir's walls, sill and floor
/// @param upstream the cells of the upper water just above the weir
/// @param around the columns that the upper water is followed through
/// @param downstream those of them that lie past the crest
/// @param depth the y below which no water is followed
/// @param dam whether a dam that the weir is the spillway of fills a cell
/// @param upper whether the upper water is in a cell, or its body is going to put it there
/// @param lower the same for the lower water
/// @param seals whether a block that the weir sets is a whole block that holds water
/// @param tight whether water gets no further at a cell that the weir leaves as it is
public record CheckWeir(
    Set<Position> path,
    Set<Position> crest,
    Side forward,
    Map<Position, Run> walls,
    Set<Position> upstream,
    Set<Position> around,
    Set<Position> downstream,
    long depth,
    Predicate<Position> dam,
    Predicate<Position> upper,
    Predicate<Position> lower,
    Predicate<BlockState> seals,
    Tight tight) {
  /// The blocks of a column from `bottom` to `top`.
  public record Run(long bottom, long top) {}

  /// Copies the sets and the map.
  public CheckWeir {
    path = ordered(path);
    crest = ordered(crest);
    walls = Collections.unmodifiableMap(new LinkedHashMap<>(walls));
    upstream = ordered(upstream);
    around = ordered(around);
    downstream = ordered(downstream);
    Objects.requireNonNull(forward, "a weir runs some way");
    Objects.requireNonNull(dam, "a weir needs what a dam fills");
    Objects.requireNonNull(upper, "a weir needs the upper water");
    Objects.requireNonNull(lower, "a weir needs the lower water");
    Objects.requireNonNull(seals, "a weir needs the blocks that hold water");
    Objects.requireNonNull(tight, "a weir needs what is tight");
  }

  private static Set<Position> ordered(Set<Position> cells) {
    return Collections.unmodifiableSet(new TreeSet<>(cells));
  }
}
