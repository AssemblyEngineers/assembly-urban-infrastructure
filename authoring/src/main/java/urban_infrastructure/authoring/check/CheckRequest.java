package urban_infrastructure.authoring.check;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.KeepOut;

/// Everything the rows need to know, which the caller of [StructureCheck#run] builds after it has
/// lowered its forms.
///
/// ```java
/// var request =
///     new CheckRequest(
///         CheckKind.STRUCTURE,
///         KeepOut.read(problem),
///         lowered.cells(),
///         removed,
///         box,
///         new CheckWorld(problem.world(), natural, bears, -64),
///         roads,
///         water,
///         stations,
///         hostDeck,
///         hostDeckOfTheStretch,
///         recorded,
///         cleared,
///         flooded);
/// ```
///
/// @param kind the kind of structure, which picks the rows
/// @param keepOut the structure's name, its keep boxes and the site's protections
/// @param cells what `Problem.lower` gives for the forms of the solved file, with the part of each
///   cell. A cell without a part is one that is cleared
/// @param removed the cells the solved file clears, which no form sets
/// @param declared the box the solver says it stays inside
/// @param world the snapshot and what its blocks are
/// @param roads each roadway under the structure
/// @param water each water under the structure
/// @param deckColumns the columns the deck has to cover, one for each station of the structure's
///   stretch, which a kind that has to build a deck cannot leave empty. Only the x and z of each
///   say which column it is. The y is where a report puts a column without deck
/// @param carried the blocks of the whole deck of the element the structure carries, or none. They
///   stay that element's, and a column, a cap and the floating search go through them as through
///   the structure's own
/// @param carriedStretch those of `carried` along the structure's own stretch, or none.
///   `deck_is_continuous` reads them, and only they are tried for lying on natural ground, so that
///   the ground under the rest of the carried deck is not read. A stretch that passes over itself
///   at another height fails `deck_is_continuous`, which reads the highest block of a column
/// @param own the cells the structure has recorded as its own, which it may replace and remove. The
///   solvers here count with them the snow and plants that go with what a plan writes, which it
///   removes as it does its own
/// @param cleared those of `removed` that the plan clears beside the structure: trees, plants and
///   what would be left on nothing. Each may lie outside the declared box, since a tree is felled
///   whole
/// @param flooded those of `removed` that the plan leaves water in, in place of half a plant
/// @param left the cells whose water is not the plan's doing: parts of fixtures that keep the water
///   they stand with, and cells the game fills once they are cleared. None of them is a new source
/// @param gapColumns the columns that a gap takes, where no deck may be, none for a structure
///   without gaps. Only the x and z of each say which column it is
/// @param bore what a tunnel asks of its clear space and its cover, empty for any other kind
/// @param carriedGrounded those of `carried` that the element it carries stands on the ground, as
///   its formation says, or none. The floating search takes them as held
/// @param conduit what a conduit asks beside its clear space, empty for any other kind
public record CheckRequest(
    CheckKind kind,
    KeepOut keepOut,
    Map<Position, LoweredCell> cells,
    Set<Position> removed,
    Box declared,
    CheckWorld world,
    List<CheckClearance> roads,
    List<CheckClearance> water,
    Set<Position> deckColumns,
    Set<Position> carried,
    Set<Position> carriedStretch,
    Set<Position> own,
    Set<Position> cleared,
    Set<Position> flooded,
    Set<Position> left,
    Set<Position> gapColumns,
    Optional<CheckBore> bore,
    Set<Position> carriedGrounded,
    Optional<CheckConduit> conduit) {
  /// A request of a structure that is no conduit.
  public CheckRequest(
      CheckKind kind,
      KeepOut keepOut,
      Map<Position, LoweredCell> cells,
      Set<Position> removed,
      Box declared,
      CheckWorld world,
      List<CheckClearance> roads,
      List<CheckClearance> water,
      Set<Position> deckColumns,
      Set<Position> carried,
      Set<Position> carriedStretch,
      Set<Position> own,
      Set<Position> cleared,
      Set<Position> flooded,
      Set<Position> left,
      Set<Position> gapColumns,
      Optional<CheckBore> bore,
      Set<Position> carriedGrounded) {
    this(
        kind,
        keepOut,
        cells,
        removed,
        declared,
        world,
        roads,
        water,
        deckColumns,
        carried,
        carriedStretch,
        own,
        cleared,
        flooded,
        left,
        gapColumns,
        bore,
        carriedGrounded,
        Optional.empty());
  }

  /// A request of a structure that has no clear space, and that names no block of the carried deck
  /// as standing on the ground.
  public CheckRequest(
      CheckKind kind,
      KeepOut keepOut,
      Map<Position, LoweredCell> cells,
      Set<Position> removed,
      Box declared,
      CheckWorld world,
      List<CheckClearance> roads,
      List<CheckClearance> water,
      Set<Position> deckColumns,
      Set<Position> carried,
      Set<Position> carriedStretch,
      Set<Position> own,
      Set<Position> cleared,
      Set<Position> flooded,
      Set<Position> left,
      Set<Position> gapColumns) {
    this(
        kind,
        keepOut,
        cells,
        removed,
        declared,
        world,
        roads,
        water,
        deckColumns,
        carried,
        carriedStretch,
        own,
        cleared,
        flooded,
        left,
        gapColumns,
        Optional.empty(),
        Set.of());
  }

  /// A request of a structure without gaps.
  public CheckRequest(
      CheckKind kind,
      KeepOut keepOut,
      Map<Position, LoweredCell> cells,
      Set<Position> removed,
      Box declared,
      CheckWorld world,
      List<CheckClearance> roads,
      List<CheckClearance> water,
      Set<Position> deckColumns,
      Set<Position> carried,
      Set<Position> carriedStretch,
      Set<Position> own,
      Set<Position> cleared,
      Set<Position> flooded,
      Set<Position> left) {
    this(
        kind,
        keepOut,
        cells,
        removed,
        declared,
        world,
        roads,
        water,
        deckColumns,
        carried,
        carriedStretch,
        own,
        cleared,
        flooded,
        left,
        Set.of());
  }

  /// A request whose every source is the plan's doing.
  public CheckRequest(
      CheckKind kind,
      KeepOut keepOut,
      Map<Position, LoweredCell> cells,
      Set<Position> removed,
      Box declared,
      CheckWorld world,
      List<CheckClearance> roads,
      List<CheckClearance> water,
      Set<Position> deckColumns,
      Set<Position> carried,
      Set<Position> carriedStretch,
      Set<Position> own,
      Set<Position> cleared,
      Set<Position> flooded) {
    this(
        kind,
        keepOut,
        cells,
        removed,
        declared,
        world,
        roads,
        water,
        deckColumns,
        carried,
        carriedStretch,
        own,
        cleared,
        flooded,
        Set.of());
  }

  /// Copies the collections.
  ///
  /// @throws IllegalArgumentException when a kind that has to build a deck gives no column for it,
  ///   or a block of the stretch's deck is none of the whole deck, which are faults of the caller
  public CheckRequest {
    Objects.requireNonNull(kind, "a check needs the kind of structure");
    Objects.requireNonNull(keepOut, "a check needs the boxes to keep out of");
    Objects.requireNonNull(declared, "a check needs the box the solver declared");
    Objects.requireNonNull(world, "a check needs the world");
    cells = Collections.unmodifiableMap(new TreeMap<>(cells));
    removed = Collections.unmodifiableSet(new TreeSet<>(removed));
    roads = List.copyOf(roads);
    water = List.copyOf(water);
    deckColumns = Collections.unmodifiableSet(new TreeSet<>(deckColumns));
    if (kind.needsDeck() && deckColumns.isEmpty()) {
      throw new IllegalArgumentException("a check of this kind needs the columns of its deck");
    }
    carried = Collections.unmodifiableSet(new TreeSet<>(carried));
    carriedStretch = Collections.unmodifiableSet(new TreeSet<>(carriedStretch));
    if (!carried.containsAll(carriedStretch)) {
      throw new IllegalArgumentException(
          "the deck of the stretch is not part of the whole carried deck");
    }
    own = Collections.unmodifiableSet(new TreeSet<>(own));
    cleared = Collections.unmodifiableSet(new TreeSet<>(cleared));
    flooded = Collections.unmodifiableSet(new TreeSet<>(flooded));
    left = Collections.unmodifiableSet(new TreeSet<>(left));
    gapColumns = Collections.unmodifiableSet(new TreeSet<>(gapColumns));
    carriedGrounded = Collections.unmodifiableSet(new TreeSet<>(carriedGrounded));
    Objects.requireNonNull(bore, "a check needs the clear space, which may be none");
    if (kind.needsBore() && bore.isEmpty()) {
      throw new IllegalArgumentException("a check of this kind needs its clear space");
    }
    Objects.requireNonNull(conduit, "a check needs what a conduit asks, which may be nothing");
    if (kind == CheckKind.CONDUIT && conduit.isEmpty()) {
      throw new IllegalArgumentException("a check of this kind needs what its conduit asks");
    }
  }
}
