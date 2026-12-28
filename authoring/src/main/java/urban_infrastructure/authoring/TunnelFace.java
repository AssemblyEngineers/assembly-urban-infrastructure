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

  /// The columns of a formed portal, including the intervals between two blocks of a row. Bring a
  /// single projecting or recessed column within one block of its nearer neighbor.
  static Map<Position, Boolean> columns(
      Supports.Walked walk, int station, int sign, long left, long right, long from, long to) {
    var face = new LinkedHashMap<Position, Boolean>();
    for (long across = from; across <= to; across++) {
      boolean over = across >= left && across <= right;
      for (Position at : walk.stretch(across, station)) {
        face.merge(new Position(at.x(), 0, at.z()), over, Boolean::logicalOr);
      }
    }
    face.putAll(gaps(walk, station, sign, left, right, from, to));
    Position step = Walk.step(walk.facing(station));
    long dx = -sign * step.x();
    long dz = -sign * step.z();
    var rows = new TreeMap<Long, TreeMap<Long, Boolean>>();
    face.forEach((at, over) -> {
      long row = at.z() * dx - at.x() * dz;
      long depth = at.x() * dx + at.z() * dz;
      rows.computeIfAbsent(row, _ -> new TreeMap<>()).put(depth, over);
    });

    var result = new LinkedHashMap<Position, Boolean>();
    for (var entry : rows.entrySet()) {
      long row = entry.getKey();
      var cells = entry.getValue();
      long front = cells.firstKey();
      var before = rows.get(row - 1);
      var after = rows.get(row + 1);
      if (before != null && after != null) {
        long low = Math.min(before.firstKey(), after.firstKey());
        long high = Math.max(before.firstKey(), after.firstKey());
        front = Math.clamp(front, low - 1, high + 1);
      }
      for (long depth = front; depth <= Math.max(front, cells.lastKey()); depth++) {
        var column = new Position(depth * dx - row * dz, 0, depth * dz + row * dx);
        var next = cells.ceilingEntry(depth);
        result.put(column, next == null ? cells.lastEntry().getValue() : next.getValue());
      }
    }
    return result;
  }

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
