package urban_infrastructure.authoring;

import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// The plan of a lock in its own two directions. `u` runs from the upper gate at 0 to the lower one
/// at `length`, along the longer of x and z of the path, and `v` to the right of that. A path on a
/// slant keeps its gates square to that longer direction, and its chamber steps to one side as it
/// goes.
///
/// @param origin the column of the path's upper point, at height 0
/// @param forward the direction of `u`
/// @param length the `u` of the lower point
/// @param aside the `v` of the lower point
/// @param width the clear width
/// @param thick how thick the walls are
/// @param gate how thick the gates are
record LockShape(
    Position origin, Side forward, long length, long aside, long width, long thick, long gate) {
  /// The shape of a lock from one point of its path to the other.
  static LockShape between(Position upper, Position lower, long width, long thick, long gate) {
    long dx = lower.x() - upper.x();
    long dz = lower.z() - upper.z();
    Side forward;
    if (Math.abs(dx) >= Math.abs(dz)) {
      forward = dx >= 0 ? Side.EAST : Side.WEST;
    } else {
      forward = dz >= 0 ? Side.SOUTH : Side.NORTH;
    }
    Position origin = new Position(upper.x(), 0, upper.z());
    var shape = new LockShape(origin, forward, 0, 0, width, thick, gate);
    return new LockShape(
        origin,
        forward,
        dx * shape.alongX() + dz * shape.alongZ(),
        dx * shape.rightX() + dz * shape.rightZ(),
        width,
        thick,
        gate);
  }

  private long alongX() {
    return switch (forward) {
      case EAST -> 1;
      case WEST -> -1;
      default -> 0;
    };
  }

  private long alongZ() {
    return switch (forward) {
      case SOUTH -> 1;
      case NORTH -> -1;
      default -> 0;
    };
  }

  private long rightX() {
    return -alongZ();
  }

  private long rightZ() {
    return alongX();
  }

  /// The `u` of the row that a column is in.
  long along(Position column) {
    return (column.x() - origin.x()) * alongX() + (column.z() - origin.z()) * alongZ();
  }

  /// The column at `u` and `v`, at height 0.
  Position column(long u, long v) {
    return new Position(
        origin.x() + u * alongX() + v * rightX(), 0, origin.z() + u * alongZ() + v * rightZ());
  }

  /// The `v` of the path at `u`, to the nearest block.
  long middle(long u) {
    long held = Math.max(0, Math.min(length, u));
    return length == 0 ? 0 : Math.floorDiv(2 * held * aside + length, 2 * length);
  }

  /// The leftmost `v` of the water at `u`, where an even width has its odd column on the right. A
  /// lock one block wide takes the step of a slant in both places, so that its water stays
  /// connected.
  long left(long u) {
    long here = middle(u) - (width - 1) / 2;
    return width == 1 ? Math.min(here, middle(u - 1)) : here;
  }

  /// The rightmost `v` of the water at `u`.
  long right(long u) {
    long here = middle(u) + width / 2;
    return width == 1 ? Math.max(here, middle(u - 1)) : here;
  }

  /// The leftmost `v` of a chamber wall at `u`: walls go `thick` out from the water, the step of a
  /// slant included.
  long wallLeft(long u) {
    long least = left(u);
    for (long near = Math.max(0, u - thick); near <= Math.min(length, u + thick); near++) {
      least = Math.min(least, left(near));
    }
    return least - thick;
  }

  /// The rightmost `v` of a chamber wall at `u`.
  long wallRight(long u) {
    long most = right(u);
    for (long near = Math.max(0, u - thick); near <= Math.min(length, u + thick); near++) {
      most = Math.max(most, right(near));
    }
    return most + thick;
  }

  /// The blocks of water from the one gate to the other.
  long chamberLength() {
    return length + 1 - 2 * gate;
  }

  /// Whether `u` is a row of a gate: of the upper one, or of the lower one.
  boolean gateRow(long u) {
    return u < gate || u > length - gate;
  }

  /// The rows from a gate plane in which a head wall runs.
  long headRows() {
    return Math.min(thick, length + 1);
  }
}
