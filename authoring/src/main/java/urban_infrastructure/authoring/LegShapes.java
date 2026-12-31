package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.function.ToLongFunction;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// The columns that the legs of a support and their footings stand in. The search, the layout, the
/// check's members and the drawing all take them from here.
///
/// A leg is a clean rectangle of `wide` offsets by `long` stations along x and z, turned as the
/// line faces at the middle station of its place, around the block of that station on its middle
/// offset. Where the line runs straight along x or z these are the walk's own stretches. Elsewhere
/// a leg that stands under the deck moves toward the line by the fewest blocks that bring it under.
///
/// The legs of a place all follow the line, one stretch for each offset and station, when the
/// rectangle of one of them cannot be had: when no move brings it under the deck, when it would
/// miss the guide the leg holds up, when a leg beside the deck would stand over the road where one
/// along the line does not, or when two of them would share a column. Those of a fixed support also
/// follow where a rectangle would take a column of another fixed support, which the search and the
/// layout ask with [#turned], [#columns] and [#reaches].
final class LegShapes {
  /// A leg or its footing at one offset and station: the blocks of the walk's stretch, or one block
  /// of its rectangle.
  ///
  /// @param across the offset
  /// @param station the station, counted from the structure's first
  /// @param columns its blocks, of which only x and z are read
  /// @param stem whether it is of the column of the leg, not of the footing alone
  record Piece(long across, int station, List<Position> columns, boolean stem) {}

  /// Where a rectangle lies.
  ///
  /// @param anchor the block of its middle station at the offset that its columns are counted from
  /// @param right one block along x or z, toward the right of the line at that station
  /// @param ahead the same along the line
  /// @param offset the offset of the column at `anchor`
  /// @param middle its middle station, counted from the structure's first
  record Turn(Position anchor, Position right, Position ahead, long offset, int middle) {
    /// Where the column of an offset and a station lies, in the rectangle or beside it. Only x and
    /// z are to be read.
    Position column(long across, int station) {
      long aside = across - offset;
      long along = station - middle;
      return new Position(
          anchor.x() + aside * right.x() + along * ahead.x(),
          anchor.y(),
          anchor.z() + aside * right.z() + along * ahead.z());
    }
  }

  /// One leg of a place.
  ///
  /// @param offsets the offsets its column covers, which a move toward the line shifts from those
  ///   that the type writes
  /// @param move how many blocks to the right it stands from those
  /// @param turn where its columns lie when they are not the walk's stretches, so that no sweep can
  ///   set them, or null
  /// @param rectangle whether its column is a rectangle of its size, as on a straight line, and not
  ///   what the walk's stretches give where no rectangle can be had
  /// @param pieces the leg and its footing, offset by offset from the left and each along the line
  record Shape(
      Supports.Across offsets,
      long move,
      @Nullable Turn turn,
      boolean rectangle,
      List<Piece> pieces) {
    /// Whether its pieces are set one by one, as those of no sweep.
    boolean oneByOne() {
      return turn != null;
    }

    /// The columns of the leg itself, each at height 0.
    Set<Position> stems() {
      var stems = new HashSet<Position>();
      for (Piece piece : pieces) {
        if (piece.stem()) {
          piece.columns().forEach(at -> stems.add(column(at)));
        }
      }
      return stems;
    }
  }

  /// One support at one place.
  ///
  /// @param from its first station, counted from the structure's first
  /// @param thick how many stations it covers
  /// @param out how far a footing reaches past a leg all round, 0 with none
  record Placed(int from, int thick, long out) {}

  /// What a block of a step beside a column is built as, by how many of the step's rims it is on.
  enum Look {
    PART,
    EDGE,
    CORNER
  }

  /// One block of a step beside the column of a leg, or the walk's stretch of one.
  ///
  /// @param piece where it is
  /// @param turns how many quarter turns bring the block that the kit writes, for the side toward
  ///   the end of a line running east, to the side that it is on. For a corner, the side whose
  ///   right-hand corner it is
  record Ringed(Piece piece, Look look, int turns) {}

  private final Supports.Walked walk;
  private final int first;
  private final int length;
  private final Supports.Deck deck;

  /// The lowest surface of the deck in each of its columns, by the column at height 0, once a
  /// rectangle asks.
  private @Nullable Map<Position, Long> road;

  /// @param first the structure's first station
  /// @param last the structure's last station
  LegShapes(Supports.Walked walk, int first, int last, Supports.Deck deck) {
    this.walk = walk;
    this.first = first;
    this.length = last - first;
    this.deck = deck;
  }

  /// The legs of one support where it stands.
  ///
  /// @param legs the offsets of each leg as the type writes them, the left one first
  /// @param holds for each leg the offset at which it holds up a guide, or nothing where the legs
  ///   hold up no guide
  /// @param top the world height of the highest block of the legs, asked only where a rectangle
  ///   would stand in a column of the deck
  List<Shape> of(List<Supports.Across> legs, List<Long> holds, Placed place, LongSupplier top) {
    var shapes = new ArrayList<Shape>(legs.size());
    for (int i = 0; i < legs.size(); i++) {
      Shape shape = rectangle(legs.get(i), place, top);
      boolean misses =
          shape != null
              && shape.oneByOne()
              && !holds.isEmpty()
              && !holds(shape, holds.get(i), place);
      if (shape == null || misses) {
        return along(legs, place);
      }
      shapes.add(shape);
    }
    return shared(legs, shapes) ? along(legs, place) : shapes;
  }

  /// The legs of one support as the walk's stretches give them, all following the line.
  List<Shape> along(List<Supports.Across> legs, Placed place) {
    var shapes = new ArrayList<Shape>(legs.size());
    for (Supports.Across leg : legs) {
      shapes.add(following(leg, place));
    }
    return shapes;
  }

  /// The blocks of the rectangle of a leg and its footing before any move toward the line, which
  /// only brings it nearer the line.
  List<Position> rectangleBlocks(Supports.Across leg, Placed place) {
    return square(leg, place, 0).pieces().stream()
        .flatMap(piece -> piece.columns().stream())
        .toList();
  }

  /// A leg as the walk's stretches give it.
  private Shape following(Supports.Across leg, Placed place) {
    var pieces = new ArrayList<Piece>();
    for (long across = leg.from() - place.out(); across <= leg.to() + place.out(); across++) {
      for (int k = start(place); k <= end(place); k++) {
        pieces.add(
            new Piece(across, k, walk.stretch(across, first + k), stem(leg, place, across, k)));
      }
    }
    return new Shape(leg, 0, null, false, pieces);
  }

  /// A leg as its rectangle, or null where it cannot stand so. Where the rectangle is what the walk
  /// gives, as on a straight line along x or z, this is the leg along the line.
  private @Nullable Shape rectangle(Supports.Across leg, Placed place, LongSupplier top) {
    Shape along = following(leg, place);
    Shape square = square(leg, place, 0);
    if (same(along, square)) {
      return new Shape(leg, 0, null, true, along.pieces());
    }
    if (under(leg)) {
      return broughtUnder(square, leg, place);
    }
    return overRoad(square, along, top) ? null : square;
  }

  /// The rectangle of a leg and its footing, its columns moved a number of blocks to the right.
  private Shape square(Supports.Across leg, Placed place, long move) {
    int middle = Places.middle(place.from(), place.thick(), length);
    long half = leg.from() + (leg.to() - leg.from()) / 2;
    Position anchor = walk.stretch(half, first + middle).getFirst();
    Position ahead = Walk.step(walk.facing(first + middle));
    var right = new Position(-ahead.z(), 0, ahead.x());
    var turn = new Turn(anchor, right, ahead, half, middle);

    var pieces = new ArrayList<Piece>();
    for (long across = leg.from() - place.out(); across <= leg.to() + place.out(); across++) {
      for (int k = start(place); k <= end(place); k++) {
        List<Position> at = List.of(turn.column(across + move, k));
        pieces.add(new Piece(across + move, k, at, stem(leg, place, across, k)));
      }
    }
    var offsets = new Supports.Across(leg.from() + move, leg.to() + move);
    return new Shape(offsets, move, turn, true, pieces);
  }

  private static boolean same(Shape along, Shape square) {
    for (int i = 0; i < along.pieces().size(); i++) {
      List<Position> stretch = along.pieces().get(i).columns();
      Position block = square.pieces().get(i).columns().getFirst();
      if (stretch.size() != 1 || !column(stretch.getFirst()).equals(column(block))) {
        return false;
      }
    }
    return true;
  }

  private int start(Placed place) {
    return (int) Math.max(0, place.from() - place.out());
  }

  private int end(Placed place) {
    return (int) Math.min(length, place.from() + place.thick() - 1 + place.out());
  }

  private static boolean stem(Supports.Across leg, Placed place, long across, int station) {
    return across >= leg.from()
        && across <= leg.to()
        && station >= place.from()
        && station < place.from() + place.thick();
  }

  /// Whether a leg stands wholly under the deck on a straight line.
  private boolean under(Supports.Across leg) {
    return leg.from() >= deck.columns().from() && leg.to() <= deck.columns().to();
  }

  /// The rectangle moved toward the line by the fewest blocks that bring the leg under the deck, or
  /// null where none does. A leg that stands on both sides of the line may move either way.
  private @Nullable Shape broughtUnder(Shape square, Supports.Across leg, Placed place) {
    Set<Position> columns = road().keySet();
    if (columns.containsAll(square.stems())) {
      return square;
    }
    long middle = leg.from() + leg.to();
    long toward = middle > 0 ? -1 : 1;
    boolean either = leg.from() <= 0 && leg.to() >= 0;
    long most = deck.columns().to() - deck.columns().from() + 1;
    for (long blocks = 1; blocks <= most; blocks++) {
      Shape moved = square(leg, place, toward * blocks);
      if (columns.containsAll(moved.stems())) {
        return moved;
      }
      Shape back = either ? square(leg, place, -toward * blocks) : moved;
      if (columns.containsAll(back.stems())) {
        return back;
      }
    }
    return null;
  }

  /// Whether a rectangle has a column of the deck, under the top of the leg, that the leg along the
  /// line does not.
  private boolean overRoad(Shape square, Shape along, LongSupplier top) {
    Set<Position> added = square.stems();
    added.removeAll(along.stems());
    added.retainAll(road().keySet());
    if (added.isEmpty()) {
      return false;
    }
    long reaches = top.getAsLong();
    return added.stream().anyMatch(column -> reaches > requireNonNull(road().get(column)));
  }

  /// The blocks that one step of a head takes beside the column of a leg: the leg's rectangle grown
  /// by the reach of the step and cut at the ends of the structure. A rim is what lies farthest on
  /// a side that the step reaches past. Beside the deck of a leg along the line, a step that stays
  /// under the road is left out before the line is walked there, since [#kept] would cut it off and
  /// the line may leave the site there.
  ///
  /// @param top the world height of the step's highest block
  List<Ringed> ring(Shape leg, Placed place, Supports.Step step, long top) {
    var ring = new ArrayList<Ringed>();
    long from = leg.offsets().from() - step.left();
    long to = leg.offsets().to() + step.right();
    long back = place.from() - step.along();
    long on = place.from() + place.thick() - 1 + step.along();
    for (long across = from; across <= to; across++) {
      int aside = step.left() > 0 && across == from ? -1 : 0;
      if (step.right() > 0 && across == to) {
        aside = 1;
      }
      for (int k = (int) Math.max(0, back); k <= Math.min(length, on); k++) {
        if (stem(leg.offsets(), place, across, k) || leg.turn() == null && cut(across, k, top)) {
          continue;
        }
        int ahead = step.along() > 0 && k == back ? -1 : 0;
        if (step.along() > 0 && k == on) {
          ahead = 1;
        }
        ring.add(ringed(leg, place, new Piece(across, k, List.of(), false), aside, ahead));
      }
    }
    return ring;
  }

  /// Whether an offset is beside the deck at a station and a height is under the road there.
  private boolean cut(long across, int k, long top) {
    Supports.Across columns = deck.columns();
    return (across < columns.from() || across > columns.to())
        && top <= deck.surface().applyAsLong(first + k);
  }

  /// A block of a step, turned by the way its leg faces.
  private Ringed ringed(Shape leg, Placed place, Piece at, int aside, int ahead) {
    Turn turn = leg.turn();
    List<Position> columns =
        turn == null
            ? walk.stretch(at.across(), first + at.station())
            : List.of(turn.column(at.across(), at.station()));
    int facing = turn == null ? at.station() : turn.middle();
    // The looks are in the order of the number of rims.
    Look look = Look.values()[Math.abs(aside) + Math.abs(ahead)];
    // The end is 0, the right 1, the start 2 and the left 3, as quarter turns clockwise.
    int side = aside == 0 ? 1 - ahead : 2 - aside;
    if (look == Look.CORNER) {
      side = ahead > 0 ? (aside > 0 ? 0 : 3) : (aside > 0 ? 1 : 2);
    }
    int turns = (side + Kit.turns(walk.facing(first + facing))) % 4;
    return new Ringed(new Piece(at.across(), at.station(), columns, false), look, turns);
  }

  /// The heights of a block of a step that the deck leaves. In a column of the deck it stays under
  /// the deck. Beside the deck's outermost columns it stays above the road, so that a step under
  /// the deck is cut off there.
  ///
  /// @param lowest the lowest block of the deck in a column of it, or `Long.MAX_VALUE`
  /// @param base the world height that the other heights count from
  /// @return the lowest and highest height, the lowest above the highest where nothing is left
  long[] kept(Piece piece, long bottom, long top, ToLongFunction<Position> lowest, long base) {
    Set<Position> columns = road().keySet();
    if (piece.columns().stream().allMatch(at -> columns.contains(column(at)))) {
      long under = top;
      for (Position at : piece.columns()) {
        under = Math.min(under, lowest.applyAsLong(column(at)) - 1);
      }
      return new long[] {bottom, under};
    }
    long surface = deck.surface().applyAsLong(first + piece.station()) - base;
    return new long[] {Math.max(bottom, surface + 1), top};
  }

  /// Whether a rectangle has the block of the middle station on the offset of the guide it holds
  /// up.
  private boolean holds(Shape shape, long offset, Placed place) {
    int middle = Places.middle(place.from(), place.thick(), length);
    return shape.stems().contains(column(walk.stretch(offset, first + middle).getFirst()));
  }

  /// Whether two legs whose offsets are apart would have a column of both.
  private static boolean shared(List<Supports.Across> legs, List<Shape> shapes) {
    for (int i = 0; i < shapes.size(); i++) {
      for (int j = i + 1; j < shapes.size(); j++) {
        boolean apart =
            legs.get(i).to() < legs.get(j).from() || legs.get(j).to() < legs.get(i).from();
        boolean turned = shapes.get(i).oneByOne() || shapes.get(j).oneByOne();
        Set<Position> common = shapes.get(i).stems();
        common.retainAll(shapes.get(j).stems());
        if (apart && turned && !common.isEmpty()) {
          return true;
        }
      }
    }
    return false;
  }

  /// Whether some leg of a support stands so that no sweep can set it.
  static boolean turned(List<Shape> legs) {
    return legs.stream().anyMatch(Shape::oneByOne);
  }

  /// The columns that the legs of a support and their footings stand in, each at height 0.
  static Set<Position> columns(List<Shape> legs) {
    var columns = new HashSet<Position>();
    for (Shape leg : legs) {
      for (Piece piece : leg.pieces()) {
        piece.columns().forEach(at -> columns.add(column(at)));
      }
    }
    return columns;
  }

  /// Whether a column of a leg of one support is one that the legs of another or their footings
  /// stand in. Footings alone may meet.
  static boolean reaches(List<Shape> one, List<Shape> other) {
    Set<Position> columns = columns(other);
    return one.stream().anyMatch(leg -> !Collections.disjoint(leg.stems(), columns));
  }

  /// The pieces that a cap covers beside the walk's stretches of its offsets: those of the column
  /// of each leg that stands as no sweep can set it, at an offset that the cap covers.
  static List<Piece> capped(List<Shape> legs, Supports.Across cap) {
    return legs.stream()
        .filter(Shape::oneByOne)
        .flatMap(leg -> leg.pieces().stream())
        .filter(piece -> piece.stem() && piece.across() >= cap.from() && piece.across() <= cap.to())
        .toList();
  }

  private Map<Position, Long> road() {
    if (road == null) {
      road = new HashMap<>();
      for (long across = deck.columns().from(); across <= deck.columns().to(); across++) {
        for (int station = first; station <= first + length; station++) {
          long surface = deck.surface().applyAsLong(station);
          for (Position at : walk.stretch(across, station)) {
            road.merge(column(at), surface, Math::min);
          }
        }
      }
    }
    return road;
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }
}
