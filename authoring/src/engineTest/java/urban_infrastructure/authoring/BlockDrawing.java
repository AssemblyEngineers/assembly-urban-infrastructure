package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.IntUnaryOperator;
import org.assemblyengine.extension.api.space.BlockState;
import urban_infrastructure.authoring.BlockLooks.Look;
import urban_infrastructure.authoring.BlockLooks.Shape;

/// Draws a grid of blocks as SVG the way Studio's preview of a bay shows one: from above and to the
/// right, looking along the path, with the front to scale and each block of depth half a block up
/// and to the right.
///
/// Cells are in blocks: x across to the right of the path, y up and z along the path. Shapes are in
/// game pixels, 16 to a block, and the drawing has two units for each, so that every point is a
/// whole number.
final class BlockDrawing {
  private static final int PIXELS = 16;
  private static final int MARGIN = 2;

  private BlockDrawing() {}

  /// One cell of the grid, none of its numbers below 0.
  record Cell(int x, int y, int z) {}

  /// A box in game pixels, from its lower left front corner to past its upper right back one.
  private record Box(int x0, int y0, int z0, int x1, int y1, int z1) {
    Box moved(Cell cell) {
      int x = cell.x() * PIXELS;
      int y = cell.y() * PIXELS;
      int z = cell.z() * PIXELS;
      return new Box(x0 + x, y0 + y, z0 + z, x1 + x, y1 + y, z1 + z);
    }
  }

  /// Back to front, then from the bottom, then from the left. In this view a block can only hide
  /// one that comes before it in this order.
  private static final Comparator<Cell> PAINT_ORDER =
      Comparator.comparingInt((Cell cell) -> -cell.z())
          .thenComparingInt(Cell::y)
          .thenComparingInt(Cell::x);

  /// The SVG of the cells.
  ///
  /// @param run whether the grid repeats along the path on both sides, so that walls, panes and
  ///   bars carry on into the next bay
  static String svg(String title, Map<Cell, BlockState> cells, boolean run) {
    var ordered = new TreeMap<Cell, BlockState>(PAINT_ORDER);
    ordered.putAll(cells);
    int width = 1 + ordered.keySet().stream().mapToInt(Cell::x).max().orElseThrow();
    int height = 1 + ordered.keySet().stream().mapToInt(Cell::y).max().orElseThrow();
    int depth = 1 + ordered.keySet().stream().mapToInt(Cell::z).max().orElseThrow();
    int across = (2 * width + depth) * PIXELS + 2 * MARGIN;
    int tall = (2 * height + depth) * PIXELS + 2 * MARGIN;

    var text = new StringBuilder();
    text.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"" + across + "\" height=\"")
        .append(tall + "\" viewBox=\"0 0 " + across + " " + tall + "\">\n")
        .append("<title>" + title + "</title>\n")
        .append("<g stroke-width=\"1\" stroke-linejoin=\"round\">\n");
    ordered.forEach((cell, block) -> {
      Look look = BlockLooks.of(block.block());
      for (Box box : boxes(cells, cell, run)) {
        faces(text, box.moved(cell), look.material().color(), tall - MARGIN);
      }
    });
    return text.append("</g>\n</svg>\n").toString();
  }

  /// The front, the top and the right side of a box, the three that this view shows.
  private static void faces(StringBuilder text, Box box, int color, int floor) {
    face(
        text,
        color,
        floor,
        new int[][] {
          {box.x0(), box.y0(), box.z0()},
          {box.x1(), box.y0(), box.z0()},
          {box.x1(), box.y1(), box.z0()},
          {box.x0(), box.y1(), box.z0()}
        });
    face(
        text,
        lighter(color),
        floor,
        new int[][] {
          {box.x0(), box.y1(), box.z0()},
          {box.x1(), box.y1(), box.z0()},
          {box.x1(), box.y1(), box.z1()},
          {box.x0(), box.y1(), box.z1()}
        });
    face(
        text,
        darker(color, 75),
        floor,
        new int[][] {
          {box.x1(), box.y0(), box.z0()},
          {box.x1(), box.y0(), box.z1()},
          {box.x1(), box.y1(), box.z1()},
          {box.x1(), box.y1(), box.z0()}
        });
  }

  private static void face(StringBuilder text, int fill, int floor, int[][] corners) {
    text.append("<polygon fill=\"" + hex(fill) + "\" stroke=\"" + hex(darker(fill, 60)) + "\"");
    text.append(" points=\"");
    for (int i = 0; i < corners.length; i++) {
      int[] corner = corners[i];
      int x = MARGIN + 2 * corner[0] + corner[2];
      int y = floor - 2 * corner[1] - corner[2];
      text.append(i == 0 ? "" : " ").append(x).append(',').append(y);
    }
    text.append("\"/>\n");
  }

  static String hex(int color) {
    String digits = Integer.toHexString(color | 0x1000000);
    return "#" + digits.substring(1);
  }

  private static int lighter(int color) {
    return channels(color, channel -> channel + (255 - channel) * 22 / 100);
  }

  private static int darker(int color, int percent) {
    return channels(color, channel -> channel * percent / 100);
  }

  private static int channels(int color, IntUnaryOperator change) {
    int red = change.applyAsInt(color >> 16 & 255);
    int green = change.applyAsInt(color >> 8 & 255);
    int blue = change.applyAsInt(color & 255);
    return red << 16 | green << 8 | blue;
  }

  /// The boxes of the block in a cell, within that cell, those that can be hidden first.
  private static List<Box> boxes(Map<Cell, BlockState> cells, Cell cell, boolean run) {
    BlockState block = cells.get(cell);
    Shape shape = BlockLooks.of(block.block()).shape();
    return switch (shape) {
      case CUBE -> List.of(new Box(0, 0, 0, 16, 16, 16));
      case SLAB -> slab(block);
      case STAIRS -> stairs(block);
      case CHAIN -> chain(block);
      case LANTERN -> lantern(block);
      case TRAPDOOR -> trapdoor(block);
      case LADDER -> ladder(block);
      case WALL, PANE, BARS, FENCE -> Connected.boxes(shape, new Sides(cells, cell, run));
    };
  }

  private static List<Box> trapdoor(BlockState block) {
    if ("true".equals(block.properties().get("open"))) {
      throw new AssertionError("the pictures draw only a closed trapdoor: " + block);
    }
    int bottom = "top".equals(block.properties().get("half")) ? 13 : 0;
    return List.of(new Box(0, bottom, 0, 16, bottom + 3, 16));
  }

  /// The one ladder the kits write: that of a shaft, on the wall to the right of the path.
  private static List<Box> ladder(BlockState block) {
    if (!"north".equals(block.properties().getOrDefault("facing", "north"))) {
      throw new AssertionError("the pictures draw no ladder turned like this: " + block);
    }
    var boxes = new ArrayList<Box>();
    boxes.add(new Box(14, 0, 2, 16, 16, 4));
    boxes.add(new Box(14, 0, 12, 16, 16, 14));
    for (int rung = 0; rung < 4; rung++) {
      boxes.add(new Box(14, rung * 4 + 1, 4, 16, rung * 4 + 2, 12));
    }
    return boxes;
  }

  private static List<Box> lantern(BlockState block) {
    if ("true".equals(block.properties().get("hanging"))) {
      throw new AssertionError("the pictures draw only a lantern that stands: " + block);
    }
    return List.of(new Box(5, 0, 5, 11, 7, 11), new Box(6, 7, 6, 10, 9, 10));
  }

  private static List<Box> slab(BlockState block) {
    if ("double".equals(block.properties().get("type"))) {
      throw new AssertionError("the pictures draw only a single slab: " + block);
    }
    int bottom = "top".equals(block.properties().get("type")) ? 8 : 0;
    return List.of(new Box(0, bottom, 0, 16, bottom + 8, 16));
  }

  /// The two stairs the kits write: that of a line, climbing east, which here is away along the
  /// path, on the floor, and that of a joint, upside down with its whole side to the west.
  private static List<Box> stairs(BlockState block) {
    String facing = block.properties().getOrDefault("facing", "north");
    boolean top = "top".equals(block.properties().get("half"));
    if (facing.equals("east") && !top) {
      return List.of(new Box(0, 0, 0, 16, 8, 16), new Box(0, 8, 8, 16, 16, 16));
    }
    if (facing.equals("west") && top) {
      return List.of(new Box(0, 0, 0, 16, 8, 8), new Box(0, 8, 0, 16, 16, 16));
    }
    throw new AssertionError("the pictures draw no stair turned like this: " + block);
  }

  /// Links turned by turns, upright or along the path.
  private static List<Box> chain(BlockState block) {
    String axis = block.properties().getOrDefault("axis", "y");
    if (!axis.equals("x") && !axis.equals("y")) {
      throw new AssertionError("the pictures draw no chain across the path: " + block);
    }
    var links = new ArrayList<Box>();
    for (int link = 0; link < 4; link++) {
      int wide = link % 2 == 0 ? 2 : 1;
      int narrow = 3 - wide;
      if (axis.equals("y")) {
        int from = link * 4;
        links.add(new Box(8 - wide, from, 8 - narrow, 8 + wide, from + 4, 8 + narrow));
      } else {
        int from = 12 - link * 4;
        links.add(new Box(8 - wide, 8 - narrow, from, 8 + wide, 8 + narrow, from + 4));
      }
    }
    return links;
  }

  /// Which neighbors a wall, pane, bars or fence joins.
  private record Sides(boolean left, boolean right, boolean back, boolean front) {
    Sides(Map<Cell, BlockState> cells, Cell cell, boolean run) {
      this(
          joins(cells, cell, new Cell(cell.x() - 1, cell.y(), cell.z())),
          joins(cells, cell, new Cell(cell.x() + 1, cell.y(), cell.z())),
          run || joins(cells, cell, new Cell(cell.x(), cell.y(), cell.z() + 1)),
          run || joins(cells, cell, new Cell(cell.x(), cell.y(), cell.z() - 1)));
    }

    /// A fence joins fences and whole blocks. A wall, a pane and bars join each other and whole
    /// blocks.
    private static boolean joins(Map<Cell, BlockState> cells, Cell from, Cell to) {
      BlockState neighbor = cells.get(to);
      if (neighbor == null) {
        return false;
      }
      Shape here = BlockLooks.of(cells.get(from).block()).shape();
      Shape there = BlockLooks.of(neighbor.block()).shape();
      if (there == Shape.CUBE) {
        return true;
      }
      return here == Shape.FENCE
          ? there == Shape.FENCE
          : there == Shape.WALL || there == Shape.PANE || there == Shape.BARS;
    }
  }

  /// The blocks whose shape follows their neighbors: a middle piece and an arm toward each.
  private static final class Connected {
    private static List<Box> boxes(Shape shape, Sides sides) {
      boolean alongThePath = sides.back() && sides.front() && !sides.left() && !sides.right();
      if (alongThePath && shape == Shape.WALL) {
        return List.of(new Box(5, 0, 0, 11, 14, 16));
      }
      if (alongThePath && shape == Shape.PANE) {
        return List.of(new Box(7, 0, 0, 9, 16, 16));
      }

      var boxes = new ArrayList<Box>();
      if (sides.back()) {
        boxes.addAll(arm(shape, false, true));
      }
      if (sides.left()) {
        boxes.addAll(arm(shape, true, false));
      }
      boxes.add(middle(shape));
      if (sides.right()) {
        boxes.addAll(arm(shape, true, true));
      }
      if (sides.front()) {
        boxes.addAll(arm(shape, false, false));
      }
      return boxes;
    }

    private static Box middle(Shape shape) {
      return switch (shape) {
        case WALL -> new Box(4, 0, 4, 12, 16, 12);
        case FENCE -> new Box(6, 0, 6, 10, 16, 10);
        default -> new Box(7, 0, 7, 9, 16, 9);
      };
    }

    /// An arm from the middle piece to the edge of the cell.
    ///
    /// @param across whether it lies across the path and not along it
    /// @param far whether it goes right or back, toward the higher numbers
    private static List<Box> arm(Shape shape, boolean across, boolean far) {
      int edge = shape == Shape.WALL ? 4 : shape == Shape.FENCE ? 6 : 7;
      int from = far ? 16 - edge : 0;
      int to = from + edge;
      return switch (shape) {
        case WALL -> List.of(along(across, from, to, 5, 0, 14));
        case PANE -> List.of(along(across, from, to, 7, 0, 16));
        case FENCE -> List.of(along(across, from, to, 7, 6, 9), along(across, from, to, 7, 12, 15));
        case BARS -> bars(across, far, from, to);
        default -> throw new AssertionError(shape.name());
      };
    }

    /// Two rails with an upright bar halfway along them.
    private static List<Box> bars(boolean across, boolean far, int from, int to) {
      int bar = far ? 12 : 2;
      List<Box> low = rails(across, from, bar);
      List<Box> high = rails(across, bar + 2, to);

      // Along the path the higher numbers are farther off, and across it the lower ones are.
      var boxes = new ArrayList<Box>(across ? low : high);
      boxes.add(along(across, bar, bar + 2, 7, 0, 16));
      boxes.addAll(across ? high : low);
      return boxes;
    }

    private static List<Box> rails(boolean across, int from, int to) {
      return List.of(along(across, from, to, 7, 2, 4), along(across, from, to, 7, 12, 14));
    }

    /// A box from one place to another along an arm, `side` pixels in from each side of it.
    private static Box along(boolean across, int from, int to, int side, int bottom, int top) {
      return across
          ? new Box(from, bottom, side, to, top, 16 - side)
          : new Box(side, bottom, from, 16 - side, top, to);
    }
  }
}
