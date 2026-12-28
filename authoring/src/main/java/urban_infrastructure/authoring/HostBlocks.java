package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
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
    return formation(problem.named(structure.element(carries)));
  }

  /// The formation that a host keeps. None where it keeps none.
  private static Optional<Formation.Decoded> formation(Element host) {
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
    return among(deck, holding(formation(problem)));
  }

  /// The cells of a host's deck that it holds, whether or not the solve's target carries it.
  static Set<Position> held(Element host, Set<Position> deck) {
    return among(deck, holding(formation(host)));
  }

  /// A world with the host's block in each cell of its deck that it holds, and itself everywhere
  /// else.
  ///
  /// @throws earthworks.authoring.Refusal when the line of the host cannot be read
  static SnapshotWorld over(Problem problem, SnapshotWorld world) {
    List<Formation.Claim> claims = holding(formation(problem));
    if (claims.isEmpty()) {
      return world;
    }
    Set<Position> deck = CarriedDeck.cells(problem, StructureLine.read(problem)).whole();
    return new Built(world, among(deck, claims));
  }

  /// The blocks that the host holds above its deck inside a tunnel's opening. The opening comes
  /// from the laid section, so an upper storey of the road or a block past a mouth stays out.
  static Set<Position> above(StructureContext context, List<Position> opening) {
    if (opening.isEmpty() || context.carried().isEmpty()) {
      return Set.of();
    }
    List<Formation.Claim> claims = holding(formation(context.problem()));
    if (claims.isEmpty()) {
      return Set.of();
    }
    // A canonical formation is version 4 exactly when it has at least one of these marks.
    boolean marked = claims.stream().anyMatch(claim -> claim.cleared() || claim.keptOpen());
    var floors = new HashMap<Position, Long>();
    for (Position at : context.deck().stretch()) {
      floors.put(new Position(at.x(), 0, at.z()), at.y());
    }
    var space = new HashSet<>(opening);
    var blocks = new HashSet<Position>();
    for (Formation.Claim claim : claims) {
      Long floor = floors.get(new Position(claim.x(), 0, claim.z()));
      if (floor == null || !holdsBlock(claim)) {
        continue;
      }
      // A claim may run to the top of the world. Only the part within the opening matters.
      long top = Math.min(claim.toY(), context.problem().bounds().max().y());
      for (long y = Math.max(floor + 1, claim.fromY()); y <= top; y++) {
        var at = new Position(claim.x(), y, claim.z());
        if (!space.contains(at) || context.carried().contains(at)) {
          continue;
        }
        if (!marked && !claim.sealing() && natural(context.ground(), claim.original())) {
          throw ambiguous(context.problem(), at);
        }
        blocks.add(at);
      }
    }
    requireHeadroom(context.problem(), space, blocks);
    return blocks;
  }

  private static boolean holdsBlock(Formation.Claim claim) {
    return !claim.cleared() && !claim.keptOpen() && !claim.spill();
  }

  private static boolean natural(NaturalGround ground, BlockState original) {
    var kind = ground.kindOf(original);
    return kind == NaturalGround.Kind.ROCK || kind == NaturalGround.Kind.SOIL;
  }

  /// An older formation gives a block and a clearing of the same ground the same claim.
  private static Refusal ambiguous(Problem problem, Position at) {
    Name road = problem.element().element(StructureMembers.CARRIES.name());
    String reason =
        "The formation of "
            + road.text()
            + " does not say whether it clears ground "
            + "or lays a block at "
            + StructureBlocks.told(at)
            + ". Solve "
            + road.text()
            + " again first.";
    return new Refusal(reason, new Box(at, at))
        .at(new StopSubject(problem.element().name(), StructureMembers.CARRIES.name()));
  }

  /// The roof and ribs follow one section across the road. Keep that section and measure the room
  /// above the highest block of the host in each column.
  private static void requireHeadroom(Problem problem, Set<Position> space, Set<Position> blocks) {
    for (Position at : blocks.stream().sorted().toList()) {
      var next = new Position(at.x(), at.y() + 1, at.z());
      if (blocks.contains(next)) {
        continue;
      }
      var top = new Position(at.x(), at.y() + 2, at.z());
      if (!space.contains(next) || !space.contains(top) || blocks.contains(top)) {
        String reason =
            "The tunnel needs two clear blocks above the carried road at "
                + StructureBlocks.told(at)
                + ". Raise clear_height or lower the road's block.";
        throw new Refusal(reason, new Box(at, top))
            .at(new StopSubject(problem.element().name(), StructureMembers.TYPE.name()));
      }
    }
  }

  /// Reads the blocks of the host that stand inside the opening as the deck's own blocks.
  static SnapshotWorld over(SnapshotWorld world, Set<Position> above) {
    return new Built(world, above);
  }

  /// The claims of the host's formation that hold their cells, of its deck or not.
  private static List<Formation.Claim> holding(Optional<Formation.Decoded> formation) {
    return formation.map(Formation.Decoded::claims).orElse(List.of()).stream()
        .filter(claim -> claim.holding() == Formation.Holding.HELD)
        .toList();
  }

  /// The cells of a deck that the claims take in. A claim may run far deeper than the deck, so a
  /// cell is kept only where the deck has it.
  private static Set<Position> among(Set<Position> deck, List<Formation.Claim> claims) {
    var cells = new HashSet<Position>();
    for (Formation.Claim claim : claims) {
      for (long y = claim.fromY(); y <= claim.toY(); y++) {
        var at = new Position(claim.x(), y, claim.z());
        if (deck.contains(at)) {
          cells.add(at);
        }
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
