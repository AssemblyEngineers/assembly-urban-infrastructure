package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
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
/// may not be all that holds water.
///
/// It is where its own blocks take the place of the whole bank between water and a dry open cell
/// beyond. That is judged straight across it, along x or z: from water beside the wall through
/// cells of the wall alone to that cell, and down through those that were open before it, which is
/// where the water would run. Where some natural bank is left between, the bank holds the water,
/// and the water is not followed along the wall.
final class WallWater {
  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::y)
          .thenComparingLong(Position::x)
          .thenComparingLong(Position::z);

  /// The tag of a part of a wall's own body, on an even station or an odd one.
  private static final Pattern BODY = Pattern.compile("t" + PartClasses.WALL + "x?");

  /// The four ways across a level.
  private static final List<Position> WAYS =
      List.of(
          new Position(-1, 0, 0),
          new Position(1, 0, 0),
          new Position(0, 0, -1),
          new Position(0, 0, 1));

  private final WallDesign design;
  private final Lowered lowered;
  private final NaturalGround ground;

  /// The cells of the wall that were open before it.
  private final Set<Position> gaps = new HashSet<>();

  /// The cells of the wall.
  private final Set<Position> wall = new HashSet<>();

  private WallWater(WallDesign design, Lowered lowered) {
    this.design = design;
    this.lowered = lowered;
    this.ground = NaturalGround.read(design.problem());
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
  }

  /// Stops where the wall would be all that holds water.
  ///
  /// @param across the most blocks of the wall that the water may cross, which is as wide as the
  ///   wall is
  /// @throws Refusal with the water and the cell it would run to
  static void requireNoDam(WallDesign design, Lowered lowered, long across) {
    var water = new WallWater(design, lowered);
    for (Position start : water.wall.stream().sorted(ORDER).toList()) {
      for (Position way : WAYS) {
        water.cross(start, way, across);
      }
    }
  }

  private static boolean body(Part part) {
    return part.role().spatialClass() == SpatialClass.BODY && BODY.matcher(part.tag()).matches();
  }

  /// Stops where water stands beside a cell, against the way, and would cross the wall that way to
  /// a dry cell.
  private void cross(Position start, Position way, long across) {
    Position from = new Position(start.x() - way.x(), start.y(), start.z() - way.z());
    if (wall.contains(from) || finished(from).filter(SupportBlocks::holdsWater).isEmpty()) {
      return;
    }
    List<Position> through = new ArrayList<>(List.of(start));
    for (long crossed = 1; crossed <= across && !through.isEmpty(); crossed++) {
      sink(through);
      var next = new ArrayList<Position>();
      for (Position at : through) {
        var beyond = new Position(at.x() + way.x(), at.y(), at.z() + way.z());
        if (wall.contains(beyond)) {
          next.add(beyond);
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
        || ground.kindOf(state) == NaturalGround.Kind.VEGETATION && !SupportBlocks.tree(state);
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
            + design.problem().element().name().text()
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
