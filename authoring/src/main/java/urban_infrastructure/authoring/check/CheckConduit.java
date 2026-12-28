package urban_infrastructure.authoring.check;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;

/// What a conduit asks of its finished cells beside what a tunnel does.
///
/// @param clear its whole clear space, with the blocks that another conduit claims at a junction
/// @param peers the clear space of every other conduit
/// @param closed the blocks of the other conduits' clear space and lining, which close a face of
///   this one
/// @param thin the columns, at height 0, where less than the least cover is meant: under a shaft
///   and near an end that opens into the air
/// @param shafts the shafts that go up from it
/// @param drain the cells of its line, when it is a drain, and nothing when it is not
public record CheckConduit(
    Set<Position> clear,
    List<Set<Position>> peers,
    Set<Position> closed,
    Set<Position> thin,
    List<Shaft> shafts,
    List<Position> drain) {
  /// Copies the collections.
  public CheckConduit {
    clear = Collections.unmodifiableSet(new LinkedHashSet<>(clear));
    peers = List.copyOf(peers);
    closed = Collections.unmodifiableSet(new LinkedHashSet<>(closed));
    thin = Collections.unmodifiableSet(new LinkedHashSet<>(thin));
    shafts = List.copyOf(shafts);
    drain = List.copyOf(drain);
  }

  /// One shaft.
  ///
  /// @param clear its clear space that the conduit claims
  /// @param cover the blocks of its cover
  /// @param ladder the blocks of its ladder from the floor to the cover, from the lowest, none
  ///   where it holds none
  public record Shaft(List<Position> clear, List<Position> cover, List<Position> ladder) {
    /// Copies the lists.
    public Shaft {
      clear = List.copyOf(clear);
      cover = List.copyOf(cover);
      ladder = List.copyOf(ladder);
    }
  }
}
