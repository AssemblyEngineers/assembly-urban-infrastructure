package urban_infrastructure.authoring;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Position;

/// The columns of a headwall or collar as seen along the station's heading. A walked offset can
/// skip a row that its neighbor skips too. The sweep then leaves that row open all the way to the
/// hill, even where the lining and the wing both have a block beside it.
final class TunnelFace {
  /// A column's distance into the face and whether it is over the opening.
  private record Row(long depth, boolean over) {}

  private TunnelFace() {}

  /// The missing columns, at height zero. A gap between two rows of the lintel takes the lintel
  /// alone. Beside it the face goes down to the floor. Choose the deeper of the two fronts so the
  /// new column sits beside the inner row rather than jutting out in front of the wing.
  static Map<Position, Boolean> gaps(
      Supports.Walked walk, int station, int sign, long left, long right, long from, long to) {
    Position step = Walk.step(walk.facing(station));
    long dx = -sign * step.x();
    long dz = -sign * step.z();
    var rows = new TreeMap<Long, Row>();
    for (long across = from; across <= to; across++) {
      boolean over = across >= left && across <= right;
      for (Position block : walk.stretch(across, station)) {
        long row = block.z() * dx - block.x() * dz;
        long depth = block.x() * dx + block.z() * dz;
        rows.merge(
            row,
            new Row(depth, over),
            (a, b) -> new Row(Math.min(a.depth(), b.depth()), a.over() || b.over()));
      }
    }

    var gaps = new LinkedHashMap<Position, Boolean>();
    for (var entry : rows.entrySet()) {
      var next = rows.higherEntry(entry.getKey());
      if (next == null) {
        break;
      }
      Row a = entry.getValue();
      Row b = next.getValue();
      long depth = Math.max(a.depth(), b.depth());
      for (long row = entry.getKey() + 1; row < next.getKey(); row++) {
        gaps.put(
            new Position(depth * dx - row * dz, 0, depth * dz + row * dx), a.over() && b.over());
      }
    }
    return gaps;
  }
}
