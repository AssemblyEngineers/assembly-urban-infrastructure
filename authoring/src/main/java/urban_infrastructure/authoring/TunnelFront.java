package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.Position;

/// Where a headwall or a collar stands at a mouth on a slant, and the columns behind it, back to
/// the lining that the walked stations lay. Columns are at height 0.
///
/// The front is a square face, flat across the axis nearer to the line, or a frame of even width,
/// which follows the plane square to the line. Either stands where it touches the frontmost column
/// of the walked lining, so that the walked lining is behind it everywhere. The sweep cannot lay
/// what lies between the two, since no station of a line reaches ahead of its end, so those columns
/// are set one by one.
///
/// @param shape the way out of the mouth
/// @param square whether the front is a square face
/// @param shift how far into the tunnel the front stands, in blocks along the nearer axis, from
///   coordinate 0 for a square face and from the station's cell for a frame
/// @param face the columns of the front, each with whether it is over the opening
/// @param behind the columns within the lining that are ahead of the walked lining, those of the
///   front among them, each with its offset from the line
/// @param portal the further columns that are the portal's and need no cover: those of a portal of
///   the line's own shape, and those behind the front that are past the mouth station and no
///   further to a side than such a portal, which that one would leave to its way in. The lining
///   that is walked may be all that stands in them
record TunnelFront(
    TunnelPortalShape shape,
    boolean square,
    long shift,
    Map<Position, Boolean> face,
    Map<Position, Long> behind,
    Set<Position> portal) {

  private static final List<Position> SIDES =
      List.of(
          new Position(-1, 0, 0),
          new Position(1, 0, 0),
          new Position(0, 0, -1),
          new Position(0, 0, 1));

  /// The offsets of the lining, the portal and the opening, and the stations that are walked.
  ///
  /// @param station the station of the mouth
  /// @param inner the station furthest into the tunnel whose lining can reach the front
  record Reach(
      int station,
      int inner,
      TunnelPortalShape.Offsets lining,
      TunnelPortalShape.Offsets portal,
      TunnelPortalShape.Offsets open) {
    /// How many blocks the front can be from the walked lining, and more.
    private long depth() {
      return 2 * Math.max(-portal.left(), portal.right()) + 2;
    }
  }

  /// The stations of a mouth whose lining the front is measured against, away from the mouth.
  static int inner(int station, int sign, long width, int first, int last) {
    return Math.toIntExact(Math.clamp(station - sign * (width + 2), first, last));
  }

  /// The way out of a mouth, where the line leaves it at a slant. That is the way the line runs
  /// right at the mouth, which on an arc is not the way of either of its legs.
  static Optional<TunnelPortalShape> slant(StructureLine line, int station, int sign) {
    Closing.End end = Closing.end(line, station, sign);
    var shape =
        Headings.alongArc(line.corners(), line.radii(), end.at())
            .map(way -> new TunnelPortalShape(end.at(), sign * way.x(), sign * way.z(), sign))
            .orElseGet(() -> new TunnelPortalShape(end.at(), end.dx(), end.dz(), sign));
    return shape.slanted() ? Optional.of(shape) : Optional.empty();
  }

  /// Whether every station from the mouth to `inner` passes the test.
  static boolean stays(StructureLine line, int station, int inner, Predicate<Position> test) {
    return line.stations().subList(Math.min(station, inner), Math.max(station, inner) + 1).stream()
        .allMatch(test);
  }

  /// The front of one shape.
  ///
  /// @param theirs the columns that belong to a structure this one meets, which the front leaves
  static TunnelFront of(
      TunnelPortalShape shape,
      boolean square,
      Supports.Walked walk,
      Reach reach,
      Predicate<Position> theirs) {
    Set<Position> walked = walked(walk, reach);
    long shift = walked.stream().mapToLong(column -> depth(shape, square, column)).min().orElse(0);
    var nearest = new HashMap<Long, Long>();
    for (Position column : walked) {
      nearest.merge(shape.row(column), depth(shape, square, column) - shift, Math::min);
    }
    var face =
        new LinkedHashMap<>(
            square
                ? shape.squareFace(
                    shape.inward() * shift,
                    reach.portal().left(),
                    reach.portal().right(),
                    reach.open())
                : shape.evenFrame(
                    shift, reach.portal().left(), reach.portal().right(), reach.open()));
    var portal =
        new LinkedHashSet<>(
            TunnelFace.columns(
                    walk,
                    reach.station(),
                    shape.sign(),
                    reach.open().left(),
                    reach.open().right(),
                    reach.portal().left(),
                    reach.portal().right())
                .keySet());
    var front = new TunnelFront(shape, square, shift, face, new LinkedHashMap<>(), portal);
    if (!square) {
      front.joinCorners(reach);
    }
    front.reachBack(reach, walked, nearest);
    front.takePast(reach);
    face.keySet().removeIf(theirs);
    front.behind().keySet().removeIf(theirs);
    walked.removeIf(theirs);
    front.dropCutOff(walked);
    return front;
  }

  /// Where a structure beside takes columns, what is left of the front past them may hang on
  /// nothing, and goes too.
  private void dropCutOff(Set<Position> walked) {
    var left = new LinkedHashSet<>(face.keySet());
    left.addAll(behind.keySet());
    left.removeAll(walked);
    var reached = new ArrayList<>(walked);
    for (int i = 0; i < reached.size(); i++) {
      Position at = reached.get(i);
      for (Position step : SIDES) {
        var next = new Position(at.x() + step.x(), 0, at.z() + step.z());
        if (left.remove(next)) {
          reached.add(next);
        }
      }
    }
    face.keySet().removeAll(left);
    behind.keySet().removeAll(left);
  }

  private static Set<Position> walked(Supports.Walked walk, Reach reach) {
    var walked = new LinkedHashSet<Position>();
    int first = Math.min(reach.station(), reach.inner());
    int last = Math.max(reach.station(), reach.inner());
    for (int station = first; station <= last; station++) {
      for (long across = reach.lining().left(); across <= reach.lining().right(); across++) {
        for (Position at : walk.stretch(across, station)) {
          walked.add(new Position(at.x(), 0, at.z()));
        }
      }
    }
    return walked;
  }

  /// How far into the tunnel a column is from a front that has no shift.
  private static long depth(TunnelPortalShape shape, boolean square, Position column) {
    long base = square ? 0 : shape.square(shape.row(column));
    return shape.inward() * (shape.along(column) - base);
  }

  /// Whether a column is ahead of the front, in the open.
  boolean ahead(Position column) {
    return depth(shape, square, column) < shift;
  }

  /// The columns of the front itself beside its opening, without those that only join two rows.
  Set<Position> jambs() {
    var jambs = new LinkedHashSet<Position>();
    face.forEach((column, over) -> {
      if (!over && depth(shape, square, column) == shift) {
        jambs.add(column);
      }
    });
    return jambs;
  }

  /// Whether a column of a road that runs on past the mouth is a side of the tunnel all the same:
  /// it is behind the front and beside the clear width, and the road's station nearest to it is
  /// still on the line that leaves the mouth. A road that turns there keeps its way.
  boolean side(Position column, Position station, TunnelPortalShape.Offsets open) {
    return !ahead(column) && !shape.within(column, open.left(), open.right()) && shape.on(station);
  }

  /// The column of a row some blocks behind the front.
  private Position column(long row, long back) {
    long base = square ? 0 : shape.square(row);
    return shape.column(base + shape.inward() * (shift + back), row);
  }

  /// Where the frame steps back from one row to the next, its two columns touch at a corner alone.
  /// A column behind the forward one joins them.
  private void joinCorners(Reach reach) {
    var rows = new HashMap<Long, Position>();
    face.keySet().forEach(column -> rows.put(shape.row(column), column));
    for (var entry : rows.entrySet()) {
      Position next = rows.get(entry.getKey() + 1);
      if (next == null || shape.along(next) == shape.along(entry.getValue())) {
        continue;
      }
      boolean first = shape.inward() * (shape.along(next) - shape.along(entry.getValue())) > 0;
      long row = first ? entry.getKey() : entry.getKey() + 1;
      Position joint = column(row, 1);
      if (shape.within(joint, reach.portal().left(), reach.portal().right())) {
        face.put(joint, shape.within(joint, reach.open().left(), reach.open().right()));
      }
    }
  }

  /// The lining between the front and the stations behind it, and what closes the bore where the
  /// way takes a strayed column. A line that shifts by two blocks can have a station in the front's
  /// own row and skip the column right behind it, so a column that no station lays is laid here
  /// also where its row has one nearer to the front.
  private void reachBack(Reach reach, Set<Position> walked, Map<Long, Long> nearest) {
    long rows = reach.depth() + 2 * Math.abs(square ? 0 : shift);
    long middle = shape.row(shape.at());
    for (long row = middle - rows; row <= middle + rows; row++) {
      long stop = Math.min(reach.depth(), nearest.getOrDefault(row, reach.depth()));
      for (long back = 0; back < reach.depth(); back++) {
        Position column = column(row, back);
        if (shape.within(column, reach.lining().left(), reach.lining().right())
            && ((back < stop || !walked.contains(column)) && shape.unreached(column)
                || standsFor(column, row, reach.open(), walked))) {
          behind.put(column, shape.offset(column));
        }
      }
    }
  }

  /// A column past the mouth station that the line's own portal would be wide enough for is the
  /// portal's, also where the sweep alone fills it, between two offsets on a slant.
  private void takePast(Reach reach) {
    long rows = reach.depth() + 2 * Math.abs(square ? 0 : shift);
    long middle = shape.row(shape.at());
    for (long row = middle - rows; row <= middle + rows; row++) {
      for (long back = 0; back < reach.depth(); back++) {
        Position column = column(row, back);
        if (shape.past(column)
            && shape.within(column, reach.portal().left(), reach.portal().right())) {
          portal.add(column);
        }
      }
    }
  }

  /// Where the walked lining strays into the clear width, the way in from past the end may take it,
  /// and the column beside it has to close the bore in its place.
  private boolean standsFor(
      Position column, long row, TunnelPortalShape.Offsets open, Set<Position> walked) {
    if (!shape.taken(column)
        || walked.contains(column)
        || shape.within(column, open.left(), open.right())) {
      return false;
    }
    for (long beside = row - 1; beside <= row + 1; beside += 2) {
      Position next = shape.column(shape.along(column), beside);
      if (walked.contains(next) && shape.within(next, open.left(), open.right())) {
        return true;
      }
    }
    return false;
  }
}
