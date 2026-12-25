package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.GroundHistory;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.zip.CRC32;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StoreFile;
import org.assemblyengine.authoring.api.StoreName;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.StructureMembers;

/// The ground that a bridge has built over, kept in this component's store with Earthworks'
/// `GroundHistory`, and the world as it was before the bridge.
///
/// Every read of the solver goes through [#before], so a bridge that is built solves to the same
/// layout as before it was, and a pier may stand where its own old pier stands.
final class BridgeRecord {
  private static final String FILE = "ground.aeground";

  private final Problem problem;
  private final boolean damaged;
  private final List<String> replaceable;

  private final GroundHistory history;

  /// The cells that the last solve wrote, where the plan of that solve is built: one of them at
  /// least shows a block that is not the first one, and none of them still shows the air that was
  /// there. A solve that was never built, over a bridge that is or not, leaves this empty.
  private final Set<Position> standing;

  /// The block that was at a cell before the bridge, with its states, at each cell that the last
  /// solve's formation claims. The history gives only the name of such a block.
  private final Map<Position, BlockState> originals = new HashMap<>();

  /// The cells that this solve leaves empty though their block is still owed to them.
  private final Map<Position, BlockState> owed = new HashMap<>();

  private BridgeRecord(Problem problem, boolean damaged, List<String> replaceable) {
    this.problem = problem;
    this.damaged = damaged;
    this.replaceable = replaceable;
    history = load(problem);
    Set<Position> written = claimed(problem);
    boolean built =
        written.stream().anyMatch(this::changed) && written.stream().noneMatch(this::stillAir);
    standing = built ? written : Set.of();
  }

  /// Loads the record of the solve's target, or starts an empty one for a bridge never solved.
  ///
  /// @throws earthworks.authoring.Refusal when the solved file and the store are not a pair
  static BridgeRecord open(Problem problem) {
    Element structure = problem.element();
    var replaceable = new ArrayList<String>(SupportBlocks.WATER);
    replaceable.add(SupportBlocks.BEDROCK);
    replaceable.addAll(TwoBlockPlants.DRY);
    var solved = StructureMembers.SOLVED.name();
    boolean damaged = structure.has(solved) && !whole(structure.dataFile(solved));
    return new BridgeRecord(problem, damaged, List.copyOf(replaceable));
  }

  private GroundHistory load(Problem of) {
    var solved = StructureMembers.SOLVED.name();
    var store = new StoreName(Optional.of(of.element().name()), FILE);
    return damaged
        ? GroundHistory.openWithoutDigestCheck(of, solved, store, replaceable)
        : GroundHistory.open(of, solved, store, replaceable);
  }

  /// Reads the claims of the last solve's formation: keeps the block that each claimed cell had
  /// before the bridge, and gives the cells that the solve wrote, which are those held. None where
  /// there is no formation that reads.
  private Set<Position> claimed(Problem of) {
    Element structure = of.element();
    var member = Bridge.FORMATION.name();
    if (!structure.has(member)) {
      return Set.of();
    }
    Formation.Decoded last;
    try {
      last = Formation.decode(structure.dataFile(member));
    } catch (IllegalArgumentException damaged) {
      return Set.of();
    }
    var cells = new HashSet<Position>();
    for (Formation.Claim claim : last.claims()) {
      for (long y = claim.fromY(); y <= claim.toY(); y++) {
        var at = new Position(claim.x(), y, claim.z());
        originals.put(at, claim.original());
        if (claim.holding() == Formation.Holding.HELD) {
          cells.add(at);
        }
      }
    }
    return cells;
  }

  /// Whether a solved file ends with the checksum of what is before it, as `SolvedWriter` ends it.
  private static boolean whole(ByteBuffer file) {
    ByteBuffer content = file.slice();
    if (content.remaining() < Integer.BYTES) {
      return false;
    }
    int end = content.limit() - Integer.BYTES;
    var checksum = new CRC32();
    checksum.update(content.slice(0, end));
    return content.getInt(end) == (int) checksum.getValue();
  }

  /// The world as it was before the bridge: the recorded block where the bridge has built, and the
  /// captured one everywhere else. A recorded block has its states where the last formation claims
  /// its cell, and is its name alone where not.
  SnapshotWorld before() {
    return new Before(problem.world(), history, problem.bounds(), originals);
  }

  /// The states of the block that was at a cell before the bridge, empty where only its name is
  /// known.
  Optional<BlockState> original(Position at) {
    return Optional.ofNullable(originals.get(at))
        .filter(state -> state.block().equals(history.originalBlock(at)));
  }

  /// Whether the block at a captured cell is the bridge's: one that was not there before the
  /// bridge, or part of a tree in a cell that the bridge wrote and has built. A log of a kit, where
  /// a log of its kind was felled, reads as the first block.
  boolean owns(Position at) {
    if (changed(at)) {
      return true;
    }
    return standing.contains(at)
        && BridgeCheck.block(problem.world(), at).filter(SupportBlocks::tree).isPresent();
  }

  /// Whether the last solve wrote a cell of a bridge that is built.
  boolean built(Position at) {
    return standing.contains(at);
  }

  /// The cells where the bridge built a block of a tree as a log of its kit, where one of that kind
  /// was felled, and that it no longer sets. They show what was there before, so the history lets
  /// them go and gives nothing back there.
  List<Position> leftOfItsOwn(Set<Position> set) {
    return standing.stream().filter(at -> !set.contains(at) && owns(at) && !changed(at)).toList();
  }

  /// Whether a cell still shows the air that was there before the bridge.
  private boolean stillAir(Position at) {
    return BridgeCheck.block(problem.world(), at)
            .filter(there -> SupportBlocks.AIR.contains(there.block()))
            .isPresent()
        && !changed(at);
  }

  /// Whether the block at a captured cell is not the one that was there before the bridge.
  private boolean changed(Position at) {
    String now =
        problem
            .world()
            .block(Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z()));
    return !now.equals(history.originalBlock(at));
  }

  /// Records a block that the bridge writes.
  ///
  /// @throws earthworks.authoring.Refusal when the cell may not be written
  void write(Position at, BlockState state) {
    history.write(at, state);
  }

  /// Tells the record that the plan clears a cell, which it does not give back.
  void remove(Position at) {
    history.noteRemoval(at);
  }

  /// Tells the record that the plan leaves a cell empty though the block that was there is still
  /// owed to it, as with a cell of a felled tree.
  void owe(Position at, BlockState original) {
    owed.put(at, original);
  }

  /// Ends the record of this solve, with what the plan has to give back.
  ///
  /// @throws earthworks.authoring.Refusal when a cell to give back changed since the last solve
  GroundHistory.Changes finish() {
    return history.finish();
  }

  /// Claims every cell the record holds, for an earthwork that fits the bridge.
  void claim(Formation.Builder formation) {
    history.addClaimsTo(formation);
    // Owing a cell counts over giving it back, so an earthwork that saved the block puts it back
    // itself instead of leaving it to the bridge.
    owed.forEach((at, original) -> {
      int y = Math.toIntExact(at.y());
      formation.owe(Math.toIntExact(at.x()), Math.toIntExact(at.z()), y, y, original);
    });
  }

  /// The store file that goes with a solved file.
  StoreFile encode(ByteBuffer solved) {
    return history.encode(solved);
  }

  /// The world of [#before].
  private record Before(
      SnapshotWorld now, GroundHistory history, Box site, Map<Position, BlockState> originals)
      implements SnapshotWorld {
    @Override
    public String block(int x, int y, int z) {
      return blockState(x, y, z).block();
    }

    @Override
    public BlockState blockState(int x, int y, int z) {
      // Read first, so that a cell that was not captured fails as it does without a record.
      BlockState captured = now.blockState(x, y, z);
      if (y < site.min().y() || y > site.max().y()) {
        return captured;
      }
      var at = new Position(x, y, z);
      String original = history.originalBlock(at);
      if (original.equals(captured.block())) {
        return captured;
      }
      BlockState recorded = originals.get(at);
      return recorded != null && recorded.block().equals(original)
          ? recorded
          : new BlockState(original, Map.of());
    }

    @Override
    public boolean hasBlockEntity(int x, int y, int z) {
      return now.hasBlockEntity(x, y, z);
    }

    @Override
    public String biome(int x, int y, int z) {
      return now.biome(x, y, z);
    }
  }
}
