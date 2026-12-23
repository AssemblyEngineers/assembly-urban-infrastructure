package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/// The strokes of one picture, in half blocks from its bottom left corner, so that every point is a
/// whole number and the text is the same on each machine.
final class PictureCanvas {
  /// The host's drawing color, which the file writes as `-`.
  static final String INK = "-";

  /// The Studio color of what stands around a structure or behind its front.
  static final String MUTED = "text-muted";

  private final int width;
  private final int height;
  private final List<String> strokes = new ArrayList<>();

  /// @param width the canvas's width in half blocks
  /// @param height its height in half blocks
  PictureCanvas(int width, int height) {
    this.width = width;
    this.height = height;
  }

  /// One half block square by its lower left corner.
  record Dot(int x, int y) {}

  /// A filled rectangle, from its lower left corner to past its upper right one.
  private record Block(int left, int bottom, int right, int top) {}

  /// An open line through the points, given as x and y by turns.
  void line(int... points) {
    strokes.add("line " + MUTED + text(points));
  }

  /// A filled shape with the corners given as x and y by turns.
  void shape(String color, int... points) {
    strokes.add("fill " + color + text(points));
  }

  /// Fills the squares with as few rectangles as a simple search finds. The rectangles overlap, so
  /// that no seam shows between two that would only touch.
  void fill(String color, Set<Dot> squares) {
    var order = new TreeSet<Dot>(Comparator.comparingInt(Dot::y).thenComparingInt(Dot::x));
    order.addAll(squares);
    var covered = new TreeSet<Dot>(order.comparator());
    for (Dot dot : order) {
      if (covered.contains(dot)) {
        continue;
      }
      Block wide = grow(squares, dot, true);
      Block tall = grow(squares, dot, false);
      Block best = gain(wide, covered) >= gain(tall, covered) ? wide : tall;
      for (int x = best.left(); x < best.right(); x++) {
        for (int y = best.bottom(); y < best.top(); y++) {
          covered.add(new Dot(x, y));
        }
      }
      shape(
          color,
          best.left(),
          best.bottom(),
          best.right(),
          best.bottom(),
          best.right(),
          best.top(),
          best.left(),
          best.top());
    }
  }

  /// The picture's heading and strokes, in paint order.
  String text(String name) {
    var text = new StringBuilder("picture " + name + " " + width + " " + height + "\n");
    for (String stroke : strokes) {
      text.append(stroke).append('\n');
    }
    return text.toString();
  }

  private static String text(int[] points) {
    var text = new StringBuilder();
    for (int i = 0; i < points.length; i += 2) {
      text.append(' ').append(points[i]).append(',').append(points[i + 1]);
    }
    return text.toString();
  }

  /// The largest rectangle of squares around one that grows along x first, or along y first.
  private static Block grow(Set<Dot> squares, Dot from, boolean alongFirst) {
    var block = new Block(from.x(), from.y(), from.x() + 1, from.y() + 1);
    return alongFirst
        ? growUp(squares, growAlong(squares, block))
        : growAlong(squares, growUp(squares, block));
  }

  private static Block growAlong(Set<Dot> squares, Block block) {
    int left = block.left();
    int right = block.right();
    while (column(squares, right, block)) {
      right++;
    }
    while (column(squares, left - 1, block)) {
      left--;
    }
    return new Block(left, block.bottom(), right, block.top());
  }

  private static Block growUp(Set<Dot> squares, Block block) {
    int bottom = block.bottom();
    int top = block.top();
    while (row(squares, top, block)) {
      top++;
    }
    while (row(squares, bottom - 1, block)) {
      bottom--;
    }
    return new Block(block.left(), bottom, block.right(), top);
  }

  private static boolean column(Set<Dot> squares, int x, Block block) {
    for (int y = block.bottom(); y < block.top(); y++) {
      if (!squares.contains(new Dot(x, y))) {
        return false;
      }
    }
    return true;
  }

  private static boolean row(Set<Dot> squares, int y, Block block) {
    for (int x = block.left(); x < block.right(); x++) {
      if (!squares.contains(new Dot(x, y))) {
        return false;
      }
    }
    return true;
  }

  private static int gain(Block block, Set<Dot> covered) {
    int gain = 0;
    for (int x = block.left(); x < block.right(); x++) {
      for (int y = block.bottom(); y < block.top(); y++) {
        gain += covered.contains(new Dot(x, y)) ? 0 : 1;
      }
    }
    return gain;
  }
}
