package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// The world as a culvert reads it. Water that is there is read as it is. Any other block that an
/// element of the design built is read as what stood there before the design's first write, so that
/// a road's embankment over the channel hides neither the water nor the ground. That holds for a
/// cell that the culvert holds too: one that it took from an earthwork reads the same before and
/// after. A cell that the culvert has given back is read as it is, since the first block there may
/// be the air that the culvert itself had cleared.
final class CulvertWorld implements SnapshotWorld {
  private final Problem problem;
  private final SnapshotWorld world;
  private final SnapshotWorld captured;
  private final Map<Position, Map<Position, BlockState>> columns = new HashMap<>();

  private CulvertWorld(Problem problem, SnapshotWorld world) {
    this.problem = problem;
    this.world = world;
    this.captured = Reread.captured(problem);
  }

  static SnapshotWorld of(Problem problem, SnapshotWorld world) {
    return new CulvertWorld(problem, world);
  }

  @Override
  public String block(int x, int y, int z) {
    return blockState(x, y, z).block();
  }

  @Override
  public BlockState blockState(int x, int y, int z) {
    BlockState there = world.blockState(x, y, z);
    if (SupportBlocks.WATER.contains(there.block())) {
      return there;
    }
    BlockState first = column(x, z).get(new Position(x, y, z));
    return first == null ? there : first;
  }

  @Override
  public boolean hasBlockEntity(int x, int y, int z) {
    return world.hasBlockEntity(x, y, z);
  }

  @Override
  public String biome(int x, int y, int z) {
    return world.biome(x, y, z);
  }

  /// What stood first in the cells of a column that the design built.
  private Map<Position, BlockState> column(int x, int z) {
    return columns.computeIfAbsent(new Position(x, 0, z), this::read);
  }

  private Map<Position, BlockState> read(Position column) {
    Box site = problem.bounds();
    var cells = new ArrayList<Position>();
    if (column.x() >= site.min().x()
        && column.x() <= site.max().x()
        && column.z() >= site.min().z()
        && column.z() <= site.max().z()) {
      for (long y = site.min().y(); y <= site.max().y(); y++) {
        cells.add(new Position(column.x(), y, column.z()));
      }
    }
    var others = problem.builders(cells).keySet();
    List<Position> built =
        cells.stream().filter(cell -> others.contains(cell) || holds(cell)).toList();
    return built.isEmpty() ? Map.of() : problem.firstBlocks(built);
  }

  /// Whether a block of the culvert's own stands at a cell. The world is given as it was before the
  /// culvert, so only there does it differ from the captured one.
  private boolean holds(Position at) {
    return !world
        .blockState((int) at.x(), (int) at.y(), (int) at.z())
        .equals(captured.blockState((int) at.x(), (int) at.y(), (int) at.z()));
  }
}
