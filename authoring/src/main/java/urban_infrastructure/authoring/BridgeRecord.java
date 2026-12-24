package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.GroundHistory;
import java.nio.ByteBuffer;
import java.util.ArrayList;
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
import urban_infrastructure.StructureMembers;

/// The ground that a bridge has built over, kept in this component's store with Earthworks'
/// `GroundHistory`, and the world as it was before the bridge.
///
/// Every read of the solver goes through [#before], so a bridge that is built solves to the same
/// layout as before it was, and a pier may stand where its own old pier stands.
final class BridgeRecord {
  private static final String FILE = "ground.aeground";

  /// The plants of two blocks that stand on dry ground. A bridge may cover one block of such a
  /// plant, and then has to write air at the other, which Earthworks allows for a block it is told
  /// the bridge replaces.
  private static final Set<String> TALL =
      Set.of(
          "minecraft:tall_grass",
          "minecraft:large_fern",
          "minecraft:sunflower",
          "minecraft:lilac",
          "minecraft:rose_bush",
          "minecraft:peony",
          "minecraft:pitcher_plant",
          "minecraft:small_dripleaf");

  private final Problem problem;
  private final GroundHistory history;

  private BridgeRecord(Problem problem, GroundHistory history) {
    this.problem = problem;
    this.history = history;
  }

  /// Loads the record of the solve's target, or starts an empty one for a bridge never solved.
  ///
  /// @throws earthworks.authoring.Refusal when the solved file and the store are not a pair
  static BridgeRecord open(Problem problem) {
    Element structure = problem.element();
    var store = new StoreName(Optional.of(structure.name()), FILE);
    var replaceable = new ArrayList<String>(SupportBlocks.WATER);
    replaceable.add(SupportBlocks.BEDROCK);
    replaceable.addAll(TALL);
    var solved = StructureMembers.SOLVED.name();
    boolean damaged = structure.has(solved) && !whole(structure.dataFile(solved));
    GroundHistory history =
        damaged
            ? GroundHistory.openWithoutDigestCheck(problem, solved, store, replaceable)
            : GroundHistory.open(problem, solved, store, replaceable);
    return new BridgeRecord(problem, history);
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
  /// captured one everywhere else.
  SnapshotWorld before() {
    return new Before(problem.world(), history, problem.bounds());
  }

  /// Whether the block at a captured cell is not the one that was there before the bridge.
  boolean owns(Position at) {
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

  /// Ends the record of this solve, with what the plan has to give back.
  ///
  /// @throws earthworks.authoring.Refusal when a cell to give back changed since the last solve
  GroundHistory.Changes finish() {
    return history.finish();
  }

  /// Claims every cell the record holds, for an earthwork that fits the bridge.
  void claim(Formation.Builder formation) {
    history.addClaimsTo(formation);
  }

  /// The store file that goes with a solved file.
  StoreFile encode(ByteBuffer solved) {
    return history.encode(solved);
  }

  /// The world of [#before].
  private record Before(SnapshotWorld now, GroundHistory history, Box site)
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
      String original = history.originalBlock(new Position(x, y, z));
      return original.equals(captured.block()) ? captured : new BlockState(original, Map.of());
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
