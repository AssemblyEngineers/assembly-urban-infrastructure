package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.GroundHistory;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.zip.CRC32;
import org.assemblyengine.authoring.api.ElementArea;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StoreFile;
import org.assemblyengine.authoring.api.StoreName;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Setting;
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
  private final boolean damaged;
  private final List<String> replaceable;

  /// What answers about the ground before the bridge.
  private final GroundHistory history;

  /// What records this solve, which is `history` unless the bridge fells a tree where it builds.
  private GroundHistory writing;

  private BridgeRecord(Problem problem, boolean damaged, List<String> replaceable) {
    this.problem = problem;
    this.damaged = damaged;
    this.replaceable = replaceable;
    history = load(problem);
    writing = history;
  }

  /// Loads the record of the solve's target, or starts an empty one for a bridge never solved.
  ///
  /// @throws earthworks.authoring.Refusal when the solved file and the store are not a pair
  static BridgeRecord open(Problem problem) {
    Element structure = problem.element();
    var replaceable = new ArrayList<String>(SupportBlocks.WATER);
    replaceable.add(SupportBlocks.BEDROCK);
    replaceable.addAll(TALL);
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

  /// Records air, not the block that stands there, as what a cell held before the bridge. A plan
  /// that fells a tree and builds where it stood calls this first, so that nothing of the tree is
  /// given back. It comes before the first write.
  void fell(Set<Position> cells) {
    if (!cells.isEmpty()) {
      writing = load(new Cleared(problem, Set.copyOf(cells)));
    }
  }

  /// Records a block that the bridge writes.
  ///
  /// @throws earthworks.authoring.Refusal when the cell may not be written
  void write(Position at, BlockState state) {
    writing.write(at, state);
  }

  /// Tells the record that the plan clears a cell, which it does not give back.
  void remove(Position at) {
    writing.noteRemoval(at);
  }

  /// Ends the record of this solve, with what the plan has to give back.
  ///
  /// @throws earthworks.authoring.Refusal when a cell to give back changed since the last solve
  GroundHistory.Changes finish() {
    return writing.finish();
  }

  /// Claims every cell the record holds, for an earthwork that fits the bridge.
  void claim(Formation.Builder formation) {
    writing.addClaimsTo(formation);
  }

  /// The store file that goes with a solved file.
  StoreFile encode(ByteBuffer solved) {
    return writing.encode(solved);
  }

  /// A problem whose world shows air at the cells a tree is cleared from. It answers what a
  /// `GroundHistory` asks of a problem.
  private record Cleared(Problem of, Set<Position> cells) implements Problem {
    @Override
    public SnapshotWorld world() {
      SnapshotWorld captured = of.world();
      return new SnapshotWorld() {
        @Override
        public String block(int x, int y, int z) {
          return blockState(x, y, z).block();
        }

        @Override
        public BlockState blockState(int x, int y, int z) {
          BlockState state = captured.blockState(x, y, z);
          return cells.contains(new Position(x, y, z))
              ? new BlockState("minecraft:air", Map.of())
              : state;
        }

        @Override
        public boolean hasBlockEntity(int x, int y, int z) {
          return captured.hasBlockEntity(x, y, z);
        }

        @Override
        public String biome(int x, int y, int z) {
          return captured.biome(x, y, z);
        }
      };
    }

    @Override
    public Element element() {
      return of.element();
    }

    @Override
    public Element named(Name name) {
      return of.named(name);
    }

    @Override
    public Setting setting(Name component, Name name) {
      return of.setting(component, name);
    }

    @Override
    public Optional<BlockState> defaultBlockState(String block) {
      return of.defaultBlockState(block);
    }

    @Override
    public Box bounds() {
      return of.bounds();
    }

    @Override
    public List<Box> protections() {
      return of.protections();
    }

    @Override
    public List<ElementArea> otherAreas() {
      return of.otherAreas();
    }

    @Override
    public List<Position> stranded(List<Position> removed) {
      return of.stranded(removed);
    }

    @Override
    public List<StoreName> storeNames() {
      return of.storeNames();
    }

    @Override
    public Optional<ByteBuffer> storeFile(StoreName name) {
      return of.storeFile(name);
    }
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
