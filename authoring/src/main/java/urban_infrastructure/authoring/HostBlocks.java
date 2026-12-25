package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;

/// The blocks of a carried deck that are its host's, which the host says by claiming them as held
/// in its formation. Every kind of structure reads such a cell as the host's block and as no
/// ground: before the host is built, when rock that it cuts still stands there, and after, whatever
/// it lays there, natural stone too. So a structure solves over its host's deck the same before it
/// is built and after. Of a cell that the host does not hold, the world decides.
final class HostBlocks {
  /// What a held cell reads as: a whole block that no table of natural ground lists.
  private static final BlockState BUILT = new BlockState("minecraft:barrier", Map.of());

  private HostBlocks() {}

  /// The formation of the element that a structure carries. None where it carries nothing, or the
  /// element keeps no formation.
  static Optional<Formation.Decoded> formation(Problem problem) {
    Element structure = problem.element();
    Name carries = StructureMembers.CARRIES.name();
    if (!structure.has(carries)) {
      return Optional.empty();
    }
    Element host = problem.named(structure.element(carries));
    try {
      return Optional.of(Formation.decode(host.dataFile(StructureMembers.FORMATION.name())));
    } catch (IllegalArgumentException | IllegalStateException none) {
      // The element's kind declares no formation, or nothing is saved for it.
      return Optional.empty();
    }
  }

  /// The cells of a carried deck that the host holds. A cell where somebody had built when the host
  /// was solved is not claimed, so it is not among them.
  static Set<Position> held(Problem problem, Set<Position> deck) {
    Set<Position> held = claimed(problem);
    held.retainAll(deck);
    return held;
  }

  /// A world with the host's block in each cell of its deck that it holds, and itself everywhere
  /// else.
  ///
  /// @throws earthworks.authoring.Refusal when the line of the host cannot be read
  static SnapshotWorld over(Problem problem, SnapshotWorld world) {
    Set<Position> held = claimed(problem);
    if (held.isEmpty()) {
      return world;
    }
    held.retainAll(CarriedDeck.cells(problem, StructureLine.read(problem)).whole());
    return new Built(world, held);
  }

  /// Every cell that the host's formation claims as held, of its deck or not.
  private static Set<Position> claimed(Problem problem) {
    var cells = new HashSet<Position>();
    List<Formation.Claim> claims =
        formation(problem).map(Formation.Decoded::claims).orElse(List.of());
    for (Formation.Claim claim : claims) {
      if (claim.holding() != Formation.Holding.HELD) {
        continue;
      }
      for (long y = claim.fromY(); y <= claim.toY(); y++) {
        cells.add(new Position(claim.x(), y, claim.z()));
      }
    }
    return cells;
  }

  /// The world of [#over]. Each cell is read from the world under it first, so that a cell that was
  /// not captured fails as it does there, and the solve reads the same cells.
  private record Built(SnapshotWorld world, Set<Position> held) implements SnapshotWorld {
    @Override
    public String block(int x, int y, int z) {
      return blockState(x, y, z).block();
    }

    @Override
    public BlockState blockState(int x, int y, int z) {
      BlockState there = world.blockState(x, y, z);
      return held.contains(new Position(x, y, z)) ? BUILT : there;
    }

    @Override
    public boolean hasBlockEntity(int x, int y, int z) {
      return world.hasBlockEntity(x, y, z) && !held.contains(new Position(x, y, z));
    }

    @Override
    public String biome(int x, int y, int z) {
      return world.biome(x, y, z);
    }
  }
}
