package urban_infrastructure.authoring.copy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// The observed rows of one station, in the coordinates of the wall. A footing is counted from the
/// bottom of each column, while a course is measured from the top or the front foot.
final class WallProfile {
  private final Map<Integer, TreeMap<Integer, String>> columns = new TreeMap<>();
  private final int thick;
  private final int crown;

  WallProfile(int thick, int crown) {
    this.thick = thick;
    this.crown = crown;
  }

  void add(Position at, BlockState state) {
    columns
        .computeIfAbsent(Math.toIntExact(at.z()), key -> new TreeMap<>())
        .put(Math.toIntExact(at.y()), Turned.written(state));
  }

  @Nullable String at(int across, int y) {
    var column = columns.get(across);
    return column == null ? null : column.get(y);
  }

  int bottom(int across) {
    var column = columns.get(across);
    return column == null ? crown : column.firstKey();
  }

  int highest(int across) {
    var column = columns.get(across);
    return column == null ? -65 : column.lastKey();
  }

  /// A wall is solid through its thickness. A house can have a long roof over a hollow interior, so
  /// a tall outer column alone cannot establish a wall.
  boolean continuous() {
    for (int across = 1 - thick; across <= 0; across++) {
      var column = columns.get(across);
      if (column == null
          || column.size() < 3
          || column.lastKey() - column.firstKey() + 1 != column.size()) {
        return false;
      }
    }
    return true;
  }

  @Nullable String crown() {
    return at(0, crown);
  }

  int top(boolean coping) {
    return crown - (coping ? 1 : 0);
  }

  /// The overhang is the distance of the last block of the crown past the face of the wall.
  int overhang() {
    int out = 0;
    while (out < 8 && at(out + 1, crown) != null && at(-thick - out, crown) != null) {
      out++;
    }
    return out;
  }

  /// A footing widens both sides. The block under the front of the body is its material.
  @Nullable String footing() {
    int bottom = bottom(0);
    String block = at(0, bottom);
    if (block == null || at(1, bottom) == null || at(-thick, bottom) == null) {
      return null;
    }
    return block;
  }

  int depth(String footing, int top) {
    int deep = 0;
    int bottom = bottom(0);
    while (deep < 64 && bottom + deep < top && footing.equals(at(0, bottom + deep))) {
      deep++;
    }
    return Math.max(1, deep);
  }

  /// At a step of the batter the footing can run up to the next course. Use the outermost columns,
  /// where the footing has no body on it, to measure its depth.
  int outerDepth(String footing, int top) {
    int outside = 0;
    while (footing.equals(at(outside + 1, bottom(outside + 1)))) {
      outside++;
    }
    int bottom = bottom(outside);
    int deep = 0;
    while (deep < 64 && bottom + deep <= top && footing.equals(at(outside, bottom + deep))) {
      deep++;
    }
    return deep == 0 ? depth(footing, top) : deep;
  }

  /// Only the columns beyond the foot of the body are counted as the widening.
  int widening(String footing, int deep) {
    int front = width(footing, deep, 0, 1);
    int back = width(footing, deep, 1 - thick, -1);
    // A step of the batter can be buried by the footing. Use the narrower side when both
    // edges are exposed, since the footing itself has the same width past either face.
    if (front == 0 || back == 0) {
      return Math.max(1, Math.max(front, back));
    }
    return Math.min(front, back);
  }

  private int width(String footing, int deep, int edge, int sign) {
    int last = edge;
    while (footing.equals(at(last + sign, bottom(last + sign)))) {
      last += sign;
    }
    int width = 0;
    while (last != edge && highest(last) < bottom(last) + deep && width < 16) {
      last -= sign;
      width++;
    }
    return width;
  }

  /// Read how far the face goes at each depth above the footing. At a row buried in the ground we
  /// have no evidence of a step that would be outside the blocks of the wall.
  int reach(int sign, int y) {
    int edge = sign > 0 ? 0 : 1 - thick;
    int out = 0;
    while (at(edge + sign * (out + 1), y) != null) {
      out++;
    }
    return out;
  }

  /// The extra width of a return is measured at the top of the body, under the coping.
  int returns(int top) {
    return Math.max(0, reach(-1, top));
  }

  /// The rows of the body, including a band at the foot and excluding the footing.
  List<String> rows(int top, int deep) {
    var rows = new ArrayList<String>();
    for (int y = top; y >= bottom(0) + deep; y--) {
      var blocks = new ArrayList<String>();
      for (int across = 1 - thick; across <= 0; across++) {
        String block = at(across, y);
        if (block != null) {
          blocks.add(block);
        }
      }
      rows.add(Tally.mostOrNone(blocks));
    }
    return rows;
  }
}
