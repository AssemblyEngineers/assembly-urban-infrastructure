package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.Refusal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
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
    if (problem instanceof TunnelProblem trial) {
      var held = new HashSet<>(deck);
      held.retainAll(trial.held());
      return held;
    }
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
  /// from the laid section, so an upper storey of the road or a block past a mouth stays out. A
  /// side that a front has beside the road past the last station takes in the host's blocks too.
  static Set<Position> above(StructureContext context, TypeLayout layout) {
    if (layout.clear().isEmpty() || context.carried().isEmpty()) {
      return Set.of();
    }
    boolean trial = context.problem() instanceof TunnelProblem;
    List<Formation.Claim> claims = trial ? List.of() : holding(formation(context.problem()));
    if (!trial && claims.isEmpty()) {
      return Set.of();
    }
    var floors = new HashMap<Position, Long>();
    // At a slanted or curved mouth the nearest station can be past the end of the stretch.
    for (Position at : context.deck().whole()) {
      floors.merge(new Position(at.x(), 0, at.z()), at.y(), Math::min);
    }
    var space = new HashSet<>(layout.clear());
    // A portal can clear the way in just outside the opening, under its overhang.
    var way = new HashSet<Position>();
    layout.mouths().forEach(mouth -> way.addAll(mouth.way()));
    var blocks = raised(context, claims, floors);
    Set<Position> sides = layout.sides();
    blocks.removeIf(at ->
        context.carried().contains(at)
            || !space.contains(at)
                && !way.contains(at)
                && !sides.contains(new Position(at.x(), 0, at.z())));
    requireHeadroom(context.problem(), space, blocks);
    return blocks;
  }

  /// A held cell must lie above the deck in one of its columns, whether given by the caller or read
  /// from a formation. Only the part of a claim within the site can be held.
  private static Set<Position> raised(
      StructureContext context, List<Formation.Claim> claims, Map<Position, Long> floors) {
    var blocks = new HashSet<Position>();
    if (context.problem() instanceof TunnelProblem proposed) {
      for (Position at : proposed.held()) {
        Long floor = floors.get(new Position(at.x(), 0, at.z()));
        if (floor != null && at.y() > floor) {
          blocks.add(at);
        }
      }
    }
    for (Formation.Claim claim : claims) {
      Long floor = floors.get(new Position(claim.x(), 0, claim.z()));
      if (floor == null || !holdsBlock(claim)) {
        continue;
      }
      // A claim may run to the top of the world. Only the part within the opening matters.
      long top = Math.min(claim.toY(), context.problem().bounds().max().y());
      for (long y = Math.max(floor + 1, claim.fromY()); y <= top; y++) {
        var at = new Position(claim.x(), y, claim.z());
        blocks.add(at);
      }
    }
    return blocks;
  }

  private static boolean holdsBlock(Formation.Claim claim) {
    return !claim.cleared() && !claim.keptOpen() && !claim.spill();
  }

  /// The roof and ribs follow one section across the road. Keep that section and measure the room
  /// above the highest block of the host in each column.
  private static void requireHeadroom(Problem problem, Set<Position> space, Set<Position> blocks) {
    var highest = new TreeMap<Position, Position>();
    for (Position at : blocks) {
      if (!space.contains(at)) {
        continue;
      }
      highest.merge(new Position(at.x(), 0, at.z()), at, (a, b) -> a.y() > b.y() ? a : b);
    }
    for (Position at : highest.values()) {
      var next = new Position(at.x(), at.y() + 1, at.z());
      var top = new Position(at.x(), at.y() + 2, at.z());
      if (!space.contains(next) || !space.contains(top)) {
        String reason =
            "The road holds blocks up to "
                + StructureBlocks.told(at)
                + ". The tunnel needs two clear blocks above it. Raise clear_height or lower the "
                + "road's block. If the road only clears these cells, solve it again with a version "
                + "of its extension that marks cleared cells.";
        throw new Refusal(reason, new Box(at, top))
            .at(new StopSubject(problem.element().name(), StructureMembers.TYPE.name()));
      }
    }
  }

  /// Every cell over a carried deck that the host holds, whether or not an opening takes it in.
  static Set<Position> overDeck(StructureContext context) {
    boolean trial = context.problem() instanceof TunnelProblem;
    var floors = new HashMap<Position, Long>();
    for (Position at : context.deck().whole()) {
      floors.merge(new Position(at.x(), 0, at.z()), at.y(), Math::min);
    }
    return raised(context, trial ? List.of() : holding(formation(context.problem())), floors);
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
