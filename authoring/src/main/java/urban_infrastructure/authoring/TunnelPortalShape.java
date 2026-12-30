package urban_infrastructure.authoring;

import java.util.LinkedHashMap;
import java.util.Map;
import org.assemblyengine.extension.api.space.Position;

/// The columns of a headwall or collar where the line leaves its mouth at a slant, at height 0,
/// each with whether it is over the opening.
///
/// The way out of a mouth is a vector `(dx, dz)` of whole blocks. Its longer component names the
/// axis nearer to the line, x where the two are equal, and the slant is the shorter over the
/// longer. A square face, for a slant of up to 3 in 8, is one column thick across that axis. An
/// even frame, for a steeper one, takes in each row across that axis the column nearest to the
/// plane square to the line.
///
/// Both measure the width square to the line, through the station's cell, so that the two sides of
/// the line get the same. An offset `n` to one side ends half a block past `n`. All of it is in
/// whole numbers: a column is `c / |d|` blocks to the right of the line, where `c = sign * (dx * z
/// - dz * x)` from the station's cell and `sign` is 1 at the far end of the line and -1 at the near
///   end.
///
/// @param at the cell of the mouth's station on the line
/// @param dx the way out of the mouth along x
/// @param dz the way out of the mouth along z
/// @param sign 1 at the far end of the line, -1 at the near end
record TunnelPortalShape(Position at, long dx, long dz, int sign) {
  /// The steepest slant at a mouth that takes a square face is this much to the side in the next
  /// much along.
  private static final long SQUARE_ASIDE = 3;

  private static final long SQUARE_ALONG = 8;

  /// Whether the line leaves the mouth at a slant. Along x or z there is neither shape.
  boolean slanted() {
    return dx != 0 && dz != 0;
  }

  /// Whether the slant of a slanted mouth is slight enough for a square face.
  boolean square() {
    long major = Math.max(Math.abs(dx), Math.abs(dz));
    long minor = Math.min(Math.abs(dx), Math.abs(dz));
    return slanted() && minor * SQUARE_ALONG <= major * SQUARE_ASIDE;
  }

  /// The columns of a square face.
  ///
  /// @param front the coordinate of the face on the axis nearer to the line
  /// @param left the outermost offset of the portal to the left, negative
  /// @param right the outermost offset of the portal to the right
  /// @param open the offsets of the opening, from the left to the right
  Map<Position, Boolean> squareFace(long front, long left, long right, Offsets open) {
    var face = new LinkedHashMap<Position, Boolean>();
    // Where the line meets the face, and past it every row that half a diagonal can reach.
    long middle = middle(front);
    long reach = 2 * Math.max(-left, right) + 2;
    for (long row = middle - reach; row <= middle + reach; row++) {
      add(face, column(front, row), left, right, open);
    }
    return face;
  }

  /// The columns of an even frame, with the parameters of [#squareFace] other than the front.
  ///
  /// @param shift how far into the tunnel from the station's cell the frame stands, in blocks along
  ///   the nearer axis
  Map<Position, Boolean> evenFrame(long shift, long left, long right, Offsets open) {
    var face = new LinkedHashMap<Position, Boolean>();
    long reach = 2 * (Math.max(-left, right) + Math.abs(shift)) + 2;
    long origin = row(at);
    for (long row = origin - reach; row <= origin + reach; row++) {
      add(face, column(square(row) + inward() * shift, row), left, right, open);
    }
    return face;
  }

  /// The offsets of the opening.
  record Offsets(long left, long right) {}

  private void add(
      Map<Position, Boolean> face, Position column, long left, long right, Offsets open) {
    if (within(column, left, right)) {
      face.put(column, within(column, open.left(), open.right()));
    }
  }

  /// Whether a column is no further to a side than half a block past the outermost offset there.
  boolean within(Position column, long left, long right) {
    long across = 2 * sign * (dx * (column.z() - at.z()) - dz * (column.x() - at.x()));
    long half = across < 0 ? 1 - 2 * left : 2 * right + 1;
    return across * across <= half * half * (dx * dx + dz * dz);
  }

  /// Whether a column is no further into the tunnel than the edge of what the station lays: the
  /// lining of a station reaches square to the line, and jagged by up to the diagonal of a block.
  boolean unreached(Position column) {
    long ahead = dx * (column.x() - at.x()) + dz * (column.z() - at.z());
    return ahead >= 0 || ahead * ahead <= 2 * (dx * dx + dz * dz);
  }

  /// Whether a column is further out than the mouth station.
  boolean past(Position column) {
    return dx * (column.x() - at.x()) + dz * (column.z() - at.z()) > 0;
  }

  /// Whether the way in from past the end can still take a column: it reaches no more than two
  /// blocks into the tunnel.
  boolean taken(Position column) {
    long ahead = dx * (column.x() - at.x()) + dz * (column.z() - at.z());
    return ahead >= 0 || ahead * ahead <= 4 * (dx * dx + dz * dz);
  }

  /// Whether a cell is on the line that leaves the mouth, as far as a walked line strays from its
  /// own direction, which is up to the diagonal of a block.
  boolean on(Position cell) {
    long aside = dx * (cell.z() - at.z()) - dz * (cell.x() - at.x());
    return aside * aside <= 2 * (dx * dx + dz * dz);
  }

  /// Whether a cell is within 3 blocks of the line that leaves the mouth. A line that bends no more
  /// than that where the mouth is still runs through a square face.
  boolean near(Position cell) {
    long aside = dx * (cell.z() - at.z()) - dz * (cell.x() - at.x());
    return aside * aside <= 9 * (dx * dx + dz * dz);
  }

  private boolean alongX() {
    return Math.abs(dx) >= Math.abs(dz);
  }

  Position column(long along, long row) {
    return alongX() ? new Position(along, 0, row) : new Position(row, 0, along);
  }

  /// The coordinate of a column on the nearer axis.
  long along(Position column) {
    return alongX() ? column.x() : column.z();
  }

  /// The row of a column, which is its coordinate on the other axis.
  long row(Position column) {
    return alongX() ? column.z() : column.x();
  }

  /// 1 where the tunnel goes on from the mouth toward higher coordinates of the nearer axis.
  long inward() {
    return -Long.signum(alongX() ? dx : dz);
  }

  /// A step from the mouth into the open, along the nearer axis.
  Position out() {
    return column(-inward(), 0);
  }

  /// The offset nearest to the line that a column is within, negative to the left.
  long offset(Position column) {
    long reach = 0;
    while (!within(column, -reach, reach)) {
      reach++;
    }
    return within(column, 0, reach) ? reach : -reach;
  }

  /// The row where the line crosses a face at a coordinate on its nearer axis.
  private long middle(long front) {
    return alongX()
        ? at.z() + nearest((front - at.x()) * dz, dx)
        : at.x() + nearest((front - at.z()) * dx, dz);
  }

  /// The coordinate, on the nearer axis, of the plane square to the line in one row.
  long square(long row) {
    return alongX()
        ? at.x() - nearest((row - at.z()) * dz, dx)
        : at.z() - nearest((row - at.x()) * dx, dz);
  }

  /// The whole number nearest to a quotient, a half going away from zero, so that the two sides of
  /// the line round as mirror images.
  private static long nearest(long over, long under) {
    long whole = (2 * Math.abs(over) + Math.abs(under)) / (2 * Math.abs(under));
    return Long.signum(over) * Long.signum(under) * whole;
  }
}
