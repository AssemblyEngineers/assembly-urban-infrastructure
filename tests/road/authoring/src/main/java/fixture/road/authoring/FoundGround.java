package fixture.road.authoring;

import java.nio.ByteBuffer;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.TreeMap;
import java.util.function.Supplier;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StoreFile;
import org.assemblyengine.authoring.api.StoreName;
import org.assemblyengine.extension.api.space.Position;

/// The top of the ground that the road found under each station, which it keeps in its store beside
/// its history. A column that the road held at its last accepted solve keeps what was found there
/// first: what an earthwork has filled there since, or what a structure's abutment took, says
/// nothing about whether the road stands. A column that is new to the road is read from the world.
///
/// The file is the number of columns and, for each, x, z and the top, each a signed integer of four
/// bytes. A column with no ground in it has the least integer for its top.
final class FoundGround {
  private static final String FILE = "stations.tops";

  private static final int COLUMN_BYTES = 12;

  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x).thenComparingLong(Position::z);

  private final StoreName name;
  private final Map<Position, OptionalLong> held;
  private final Map<Position, OptionalLong> found = new TreeMap<>(ORDER);

  private FoundGround(StoreName name, Map<Position, OptionalLong> held) {
    this.name = name;
    this.held = held;
  }

  /// What the road's last accepted solve found. A file that does not read gives nothing.
  static FoundGround of(Problem problem) {
    var name = new StoreName(Optional.of(problem.element().name()), FILE);
    var held = new HashMap<Position, OptionalLong>();
    ByteBuffer saved = problem.storeFile(name).orElse(null);
    if (saved != null && saved.remaining() >= 4) {
      int columns = saved.getInt();
      if (columns >= 0 && (long) columns * COLUMN_BYTES == saved.remaining()) {
        for (int i = 0; i < columns; i++) {
          var column = new Position(saved.getInt(), 0, saved.getInt());
          int top = saved.getInt();
          held.put(column, top == Integer.MIN_VALUE ? OptionalLong.empty() : OptionalLong.of(top));
        }
      }
    }
    return new FoundGround(name, held);
  }

  /// The top of the ground in a column: what was found there first, else what `read` gives.
  OptionalLong top(long x, long z, Supplier<OptionalLong> read) {
    var column = new Position(x, 0, z);
    OptionalLong top = held.containsKey(column) ? held.get(column) : read.get();
    found.put(column, top);
    return top;
  }

  /// The columns this solve asked about, to replace what the last one held.
  StoreFile file() {
    ByteBuffer bytes = ByteBuffer.allocate(4 + found.size() * COLUMN_BYTES).putInt(found.size());
    found.forEach((column, top) ->
        bytes
            .putInt(Math.toIntExact(column.x()))
            .putInt(Math.toIntExact(column.z()))
            .putInt(Math.toIntExact(top.orElse(Integer.MIN_VALUE))));
    return new StoreFile(name, bytes.flip());
  }
}
