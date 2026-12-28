package urban_infrastructure.authoring.check;

import java.util.List;
import java.util.stream.Stream;

/// A kind of structure whose cells are checked, which picks the rows that run: those that hold for
/// each structure, and the kind's own. A slice that adds a kind writes its rows in a list of their
/// own and names that list here.
public enum CheckKind {
  /// A deck on supports, held to its layout and to the clear height under it.
  BRIDGE(BridgeRows.ROWS, List.of()),
  /// A wall that holds no water.
  WALL(WallRows.ROWS, List.of()),
  /// A wall that holds water.
  HOLDING_WALL(WallSealRows.ROWS, List.of()),
  /// Parts placed one by one, with the runs between them.
  FIXTURES(List.of(), FixtureRows.ROWS),
  /// A structure with no deck of a bridge, held to the size of its legs and to the rows that hold
  /// for each one.
  STRUCTURE(List.of(CheckSupports.KEPT_SIZE), List.of()),
  /// A lined bore, held to its clear space, its cover and what may get into it.
  TUNNEL(List.of(), TunnelRows.ROWS),
  /// A culvert, held to the clear space of its barrel and to the water that runs through it.
  CULVERT(List.of(), CulvertRows.ROWS),
  /// A lock, whose own rows stand in place of the one that no water changes, one of them under its
  /// name.
  LOCK(List.of(), LockRows.ROWS),
  /// A weir, whose own rows stand in place of that one too.
  WEIR(List.of(), WeirRows.ROWS),
  /// Small lined passages under the ground, which meet each other.
  CONDUIT(List.of(), ConduitRows.ROWS);

  private final List<CheckRow> rows;

  CheckKind(List<CheckRow> before, List<CheckRow> after) {
    rows = Stream.of(before, CheckRows.EACH, after).flatMap(List::stream).toList();
  }

  /// The rows that run for a request of this kind, in the order a report lists them.
  List<CheckRow> rows(CheckRequest request) {
    boolean guarded = request.bore().flatMap(CheckBore::guard).isPresent();
    return rows.stream()
        .filter(row -> guarded || !row.name().equals(TunnelRows.GUARD_ROW))
        .filter(row -> this != LOCK && this != WEIR || supersedes(row))
        .toList();
  }

  /// Whether a lock or a weir runs a row: of the two of one name a lock runs its own, and a weir
  /// has none.
  private static boolean supersedes(CheckRow row) {
    return !row.name().equals("water_unchanged") || LockRows.ROWS.contains(row);
  }

  /// Whether a request of this kind has to give what a tunnel asks of its clear space.
  boolean needsBore() {
    return this == TUNNEL || this == CONDUIT;
  }

  /// Whether the structure's own blocks and clear space may take the place of water, as a tunnel
  /// through a flooded cave does.
  boolean displacesWater() {
    return this == TUNNEL || this == CONDUIT;
  }

  /// Whether a request of this kind has to give the columns of a deck.
  boolean needsDeck() {
    return this == BRIDGE;
  }
}
