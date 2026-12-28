package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Conduit;
import urban_infrastructure.authoring.check.CheckBore;

/// The ground that a conduit's survey reads where other conduits have built and keep nothing now.
/// Where one moves away, is taken out or gives up a shaft, what it built still stands when its
/// neighbor is solved, and the ground comes back once that is built. The air and the ladder that it
/// leaves would else count as a void under the neighbor, or end its cover.
final class ConduitLeft {
  private ConduitLeft() {}

  /// The context with such cells read as what stood there before the design built, where the
  /// Engine's receipts tell it. They are looked for in the columns of the conduit, from the block
  /// under its lowest cell up to the first run of solid blocks that gives it the least cover.
  ///
  /// @param own the cells that the conduit sets or keeps empty
  /// @param kept the cells that other conduits keep clear now, which stay as they read
  static StructureContext read(
      StructureContext context,
      StructureRecord record,
      List<Position> own,
      Set<Position> kept,
      long minCover) {
    List<Position> open =
        notSolid(context, own, minCover).stream()
            .filter(at -> !kept.contains(at) && !record.owns(at))
            .toList();
    if (open.isEmpty()) {
      return context;
    }
    Problem problem = context.problem();
    Set<Name> peers = new LinkedHashSet<>();
    for (Element peer : problem.peers(Conduit.KIND)) {
      peers.add(peer.name());
    }
    var built = new ArrayList<Position>();
    for (Map.Entry<Position, Builder> cell : problem.builders(open).entrySet()) {
      if (peers.contains(cell.getValue().element())) {
        built.add(cell.getKey());
      }
    }
    if (built.isEmpty()) {
      return context;
    }
    return new StructureContext(
        problem,
        new Stood(context.before(), problem.firstBlocks(built)),
        context.ground(),
        context.design(),
        context.deck());
  }

  private static List<Position> notSolid(
      StructureContext context, List<Position> own, long minCover) {
    var spans = new TreeMap<Position, long[]>(ConduitShape.ORDER);
    for (Position at : own) {
      long[] span =
          spans.computeIfAbsent(
              new Position(at.x(), 0, at.z()), _ -> new long[] {at.y(), at.y()});
      span[0] = Math.min(span[0], at.y());
      span[1] = Math.max(span[1], at.y());
    }

    var open = new ArrayList<Position>();
    long top = context.problem().bounds().max().y();
    spans.forEach((column, span) -> {
      long solid = 0;
      for (long y = span[0] - 1; y <= top && (y <= span[1] || solid < minCover); y++) {
        var at = new Position(column.x(), y, column.z());
        Optional<BlockState> there = context.block(at);
        if (there.filter(CheckBore::covers).isPresent()) {
          solid = y > span[1] ? solid + 1 : 0;
        } else if (there.isPresent()) {
          solid = 0;
          open.add(at);
        }
      }
    });
    return open;
  }

  /// A world with some cells read as other blocks. Each cell is read from the world under it first,
  /// so that a cell that was not captured fails as it does there, and the solve reads the same
  /// cells.
  private record Stood(SnapshotWorld world, Map<Position, BlockState> stood)
      implements SnapshotWorld {
    @Override
    public String block(int x, int y, int z) {
      return blockState(x, y, z).block();
    }

    @Override
    public BlockState blockState(int x, int y, int z) {
      BlockState there = world.blockState(x, y, z);
      return stood.getOrDefault(new Position(x, y, z), there);
    }

    @Override
    public boolean hasBlockEntity(int x, int y, int z) {
      return world.hasBlockEntity(x, y, z) && !stood.containsKey(new Position(x, y, z));
    }

    @Override
    public String biome(int x, int y, int z) {
      return world.biome(x, y, z);
    }
  }
}
