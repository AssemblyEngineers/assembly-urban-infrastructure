package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// The world as a culvert reads it. Water that is there is read as it is. Any other block that
/// another element of the design built is read as what stood there before the design's first write,
/// so that a road's embankment over the channel hides neither the water nor the ground.
final class CulvertWorld implements SnapshotWorld {
  private final Problem problem;
  private final SnapshotWorld world;
  private final Map<Position, Map<Position, BlockState>> columns = new HashMap<>();

  private CulvertWorld(Problem problem, SnapshotWorld world) {
    this.problem = problem;
    this.world = world;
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

  /// What stood first in the cells of a column that another element built.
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
    Name own = problem.element().name();
    List<Position> others =
        problem.builders(cells).entrySet().stream()
            .filter(built -> !built.getValue().element().equals(own))
            .map(Map.Entry::getKey)
            .toList();
    return others.isEmpty() ? Map.of() : problem.firstBlocks(others);
  }
}
