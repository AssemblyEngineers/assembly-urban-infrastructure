package urban_infrastructure.authoring;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.DesignLink;
import org.assemblyengine.authoring.api.DesignRow;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.ElementArea;
import org.assemblyengine.authoring.api.ElementAreaPath;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StoreName;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Setting;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// A problem whose captured world shows these blocks at these cells, and is the same in all else.
/// Earthworks' history reads the world only through its problem, so this is what tells it to take a
/// block for the one it recorded.
record Reread(Problem problem, Map<Position, BlockState> shown, SnapshotWorld base)
    implements Problem {
  Reread(Problem problem, Map<Position, BlockState> shown) {
    this(problem, shown, problem.world());
  }

  /// The problem with no water running in its world, to read a history whose cells water has run
  /// into since.
  static Reread drained(Problem problem) {
    return new Reread(problem, Map.of(), new Drained(problem.world()));
  }

  /// The world as it was captured, for a message that names what stands in a cell which the solve
  /// reads as something else.
  static SnapshotWorld captured(Problem problem) {
    return problem instanceof Reread reread ? captured(reread.problem()) : problem.world();
  }

  @Override
  public SnapshotWorld world() {
    return new Shown(base, shown);
  }

  @Override
  public Element element() {
    return problem.element();
  }

  @Override
  public ByteBuffer digestWith(List<Edit> edits) {
    return problem.digestWith(edits);
  }

  @Override
  public Element named(Name name) {
    return problem.named(name);
  }

  @Override
  public Setting setting(Name element, Name member) {
    return problem.setting(element, member);
  }

  @Override
  public Optional<BlockState> defaultBlockState(String block) {
    return problem.defaultBlockState(block);
  }

  @Override
  public Lowering lower(List<Form> forms) {
    return problem.lower(forms);
  }

  @Override
  public Map<Position, Builder> builders(List<Position> positions) {
    return problem.builders(positions);
  }

  @Override
  public Set<Position> ownBlocks(List<Position> positions) {
    return problem.ownBlocks(positions);
  }

  @Override
  public Map<Position, BlockState> firstBlocks(List<Position> positions) {
    return problem.firstBlocks(positions);
  }

  @Override
  public Map<Position, BlockState> originalBlocks(List<Position> positions) {
    return problem.originalBlocks(positions);
  }

  @Override
  public List<Name> peerNames(Name kind) {
    return problem.peerNames(kind);
  }

  @Override
  public List<Element> peers(Name kind) {
    return problem.peers(kind);
  }

  @Override
  public List<Name> namedBy(Name member) {
    return problem.namedBy(member);
  }

  @Override
  public List<DesignRow> outgoing(DesignLink link) {
    return problem.outgoing(link);
  }

  @Override
  public List<ElementArea> otherAreas() {
    return problem.otherAreas();
  }

  @Override
  public List<ElementAreaPath> otherAreaPaths() {
    return problem.otherAreaPaths();
  }

  @Override
  public List<ElementAreaPath> intersectingAreaPaths(List<Box> boxes) {
    return problem.intersectingAreaPaths(boxes);
  }

  @Override
  public Box bounds() {
    return problem.bounds();
  }

  @Override
  public List<Box> protections() {
    return problem.protections();
  }

  @Override
  public List<Position> stranded(List<Position> gone) {
    return problem.stranded(gone);
  }

  @Override
  public List<Position> stranded(List<Position> gone, Map<Position, BlockState> put) {
    return problem.stranded(gone, put);
  }

  @Override
  public List<StoreName> storeNames() {
    return problem.storeNames();
  }

  @Override
  public Optional<ByteBuffer> storeFile(StoreName name) {
    return problem.storeFile(name);
  }

  /// A world with air wherever the captured one has water that flows.
  record Drained(SnapshotWorld now) implements SnapshotWorld {
    @Override
    public String block(int x, int y, int z) {
      return blockState(x, y, z).block();
    }

    @Override
    public BlockState blockState(int x, int y, int z) {
      BlockState there = now.blockState(x, y, z);
      return StructureRecord.flows(there) ? StructureRecord.AIR : there;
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

  /// A world with the supplied blocks in place of the captured ones.
  record Shown(SnapshotWorld now, Map<Position, BlockState> shown) implements SnapshotWorld {
    @Override
    public String block(int x, int y, int z) {
      BlockState other = shown.get(new Position(x, y, z));
      return other == null ? now.block(x, y, z) : other.block();
    }

    @Override
    public BlockState blockState(int x, int y, int z) {
      BlockState other = shown.get(new Position(x, y, z));
      return other == null ? now.blockState(x, y, z) : other;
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
