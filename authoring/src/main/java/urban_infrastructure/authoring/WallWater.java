package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// A wall's rule on water beyond the shared one: an ordinary wall is not built to be tight, so it
/// may not be all that holds water. A wall that holds water is held to [WallSeal] instead.
///
/// It is where its own blocks take the place of the whole bank between water and a dry open cell
/// beyond. That is judged straight across a piece of it, the body or a return, square to that
/// piece's own line along x or z: from water beside the wall through cells of the wall alone to
/// that cell, and down through those that were open before it, which is where the water would run.
/// Where some natural bank is left between, the bank holds the water. The water is not followed
/// along a piece, so what only an end of a return holds is no crossing, and where one would go on
/// along a piece with natural ground beside it, the bank stays there.
final class WallWater {
  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::y)
          .thenComparingLong(Position::x)
          .thenComparingLong(Position::z);

  /// How many stations to each side give the way a line runs at one of them, past the steps that a
  /// slant takes on the grid.
  private static final int BEARINGS = 4;

  /// The tag of a part of a wall's own body, on an even station or an odd one.
  private static final Pattern BODY = Pattern.compile("t" + PartClasses.WALL + "x?");

  /// The four ways across a level.
  private static final List<Position> WAYS =
      List.of(
          new Position(-1, 0, 0),
          new Position(1, 0, 0),
          new Position(0, 0, -1),
          new Position(0, 0, 1));

  private final WallSite design;
  private final Lowered lowered;
  private final java.util.function.Function<BlockState, NaturalGround.Kind> ground;

  /// The cells of the wall that were open before it.
  private final Set<Position> gaps = new HashSet<>();

  /// The cells of the wall.
  private final Set<Position> wall = new HashSet<>();

  /// The ways that go square to the piece of the wall that each of its columns is in, by the column
  /// at height 0.
  private final Map<Position, Set<Position>> square = new HashMap<>();

  private WallWater(WallSite design, List<Position> returns, Lowered lowered) {
    this.design = design;
    this.lowered = lowered;
    this.ground = design.natural();
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().filter(WallWater::body).isPresent()) {
            wall.add(at);
            if (StructureBlocks.block(design.world(), at).filter(this::open).isPresent()) {
              gaps.add(at);
            }
          }
        });
    pieces(returns);
  }

  /// Stops where the wall would be all that holds water.
  ///
  /// @param returns the columns of the wall's returns, each at height 0
  /// @param across the most blocks of the wall that the water may cross, which is as wide as the
  ///   wall is
  /// @throws Refusal with the water and the cell it would run to
  static void requireNoDam(WallSite design, List<Position> returns, Lowered lowered, long across) {
    var water = new WallWater(design, returns, lowered);
    for (Position start : water.wall.stream().sorted(ORDER).toList()) {
      for (Position way : WAYS) {
        water.cross(start, way, across);
      }
    }
  }

  /// Whether a part is one of a wall's own body.
  static boolean body(Part part) {
    return part.role().spatialClass() == SpatialClass.BODY && BODY.matcher(part.tag()).matches();
  }

  /// Finds the ways that are square to each column of the wall. The body is square to the line at
  /// the station nearest the column. A return runs across the body, so it is square the other way.
  private void pieces(List<Position> returns) {
    var turned = new HashSet<>(returns);
    for (Position at : wall) {
      var column = new Position(at.x(), 0, at.z());
      if (!square.containsKey(column)) {
        square.put(column, ways(column, turned.contains(column)));
      }
    }
  }

  /// The ways that are square to the line at the station nearest a column, or along it where the
  /// column is of a return. All four, where the line runs nearly halfway between x and z.
  private Set<Position> ways(Position column, boolean turned) {
    StructureLine line = design.line();
    List<Position> stations = line.stations();
    int nearest = line.first();
    for (int station = line.first() + 1; station <= line.last(); station++) {
      if (apart(stations.get(station), column) < apart(stations.get(nearest), column)) {
        nearest = station;
      }
    }
    Position back = stations.get(Math.max(line.first(), nearest - BEARINGS));
    Position on = stations.get(Math.min(line.last(), nearest + BEARINGS));
    long x = Math.abs(on.x() - back.x());
    long z = Math.abs(on.z() - back.z());
    // Within three in four of each other, both count: a crossing of a slant steps along both.
    boolean alongX = 4 * x >= 3 * z;
    boolean alongZ = 4 * z >= 3 * x;
    var ways = new HashSet<Position>();
    for (Position way : WAYS) {
      // Whether the line runs the way, and whether it runs across it.
      boolean with = way.x() != 0 ? alongX : alongZ;
      boolean across = way.x() != 0 ? alongZ : alongX;
      if (turned ? with : across) {
        ways.add(way);
      }
    }
    return ways;
  }

  private static long apart(Position station, Position column) {
    long x = station.x() - column.x();
    long z = station.z() - column.z();
    return x * x + z * z;
  }

  private boolean square(Position at, Position way) {
    // Asked of blocks of the wall alone, each column of which has its ways.
    return requireNonNull(square.get(new Position(at.x(), 0, at.z()))).contains(way);
  }

  /// Whether the bank stays beside a cell of the wall: natural ground, or another block that is no
  /// wall and that water does not run into, to one side of a way across it.
  private boolean banked(Position cell, Position way, long across) {
    for (Position side : WAYS) {
      if (side.x() * way.x() + side.z() * way.z() != 0) {
        continue;
      }
      Position beside = cell;
      for (long reached = 0; reached <= across && wall.contains(beside); reached++) {
        beside = new Position(beside.x() + side.x(), beside.y(), beside.z() + side.z());
      }
      if (!wall.contains(beside) && finished(beside).filter(state -> !open(state)).isPresent()) {
        return true;
      }
    }
    return false;
  }

  /// Stops where water stands beside a cell, against a way that is square to its piece, and would
  /// cross the wall that way to a dry cell.
  private void cross(Position start, Position way, long across) {
    Position from = new Position(start.x() - way.x(), start.y(), start.z() - way.z());
    if (!square(start, way)
        || wall.contains(from)
        || finished(from).filter(SupportBlocks::holdsWater).isEmpty()) {
      return;
    }
    List<Position> through = new ArrayList<>(List.of(start));
    for (long crossed = 1; crossed <= across && !through.isEmpty(); crossed++) {
      sink(through);
      var next = new ArrayList<Position>();
      for (Position at : through) {
        var beyond = new Position(at.x() + way.x(), at.y(), at.z() + way.z());
        if (wall.contains(beyond)) {
          // Into a piece that the way runs along, only where no bank stays beside it.
          if (square(beyond, way) || !banked(beyond, way, across)) {
            next.add(beyond);
          }
        } else if (dry(beyond)) {
          throw stop(from, beyond);
        }
      }
      through = next;
    }
  }

  /// Adds the open cells of the wall under some of its cells, which water in those runs down to.
  private void sink(List<Position> through) {
    var taken = new HashSet<Position>(through);
    for (int i = 0; i < through.size(); i++) {
      Position at = through.get(i);
      var under = new Position(at.x(), at.y() - 1, at.z());
      if (gaps.contains(under) && taken.add(under)) {
        through.add(under);
      }
    }
  }

  /// The block at a cell once the wall is built.
  private Optional<BlockState> finished(Position at) {
    LoweredCell cell = lowered.cells().get(at);
    return cell == null ? StructureBlocks.block(design.world(), at) : Optional.of(cell.state());
  }

  /// Whether water runs into a block: water itself, air or a plant that is no tree.
  private boolean open(BlockState state) {
    return SupportBlocks.holdsWater(state)
        || SupportBlocks.AIR.contains(state.block())
        || ground.apply(state) == NaturalGround.Kind.VEGETATION && !SupportBlocks.tree(state);
  }

  /// Whether a cell is one that water runs into and that no water reaches now: open, with no water
  /// in it, over it or beside it.
  private boolean dry(Position at) {
    Optional<BlockState> held = finished(at);
    if (held.filter(state -> open(state) && !SupportBlocks.holdsWater(state)).isEmpty()) {
      return false;
    }
    var around = new ArrayList<Position>();
    WAYS.forEach(way -> around.add(new Position(at.x() + way.x(), at.y(), at.z() + way.z())));
    around.add(new Position(at.x(), at.y() + 1, at.z()));
    return around.stream()
        .noneMatch(next ->
            !lowered.cells().containsKey(next)
                && finished(next).filter(SupportBlocks::holdsWater).isPresent());
  }

  private Refusal stop(Position water, Position dry) {
    String reason =
        "The wall "
            + design.name().text()
            + " would hold the water at "
            + StructureBlocks.told(water)
            + " back from "
            + StructureBlocks.told(dry)
            + " by itself, and an ordinary wall is not built to be tight. Holding water takes a type"
            + " with holds = water. Or move the wall so that some of the bank stays.";
    return new Refusal(reason, StructureBlocks.around(List.of(water, dry)))
        .at(design.line().source());
  }
}
