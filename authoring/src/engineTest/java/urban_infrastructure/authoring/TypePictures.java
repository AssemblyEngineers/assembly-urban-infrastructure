package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.PictureCanvas.Dot;

/// Draws the picture of each built-in type for Studio's picker, from the cells that its solve with
/// the plain stone kit gives along a reference line over level ground. `writeTypePictures` writes
/// [#FILE] and `TypePicturesTest` fails when the file is out of date.
///
/// Studio paints a picture about 56 pixels high with lines 2 pixels wide, so each type has the view
/// that tells it apart at that size. What a type builds is drawn in the host's color from the
/// solve. The ground, the water, the passage through a head wall and the ground over a tunnel are
/// drawn around it to say what it is for, and no solve gives them.
final class TypePictures {
  /// The resource of the Studio module that holds the pictures.
  static final Path FILE =
      Path.of("studio/src/main/resources/urban_infrastructure/studio/type_pictures.txt");

  private static final String HEADING =
      """
      # The picture of each built-in type, drawn from its solved cells. Written by
      # ./gradlew writeTypePictures, so do not edit it by hand.
      #
      # "picture <type> <width> <height>" starts a picture. Each line after it is one stroke in paint
      # order: "line" or "fill", the Studio color token or "-" for the host's drawing color, and the
      # points as x,y from the bottom left.
      """;

  /// The stations of the reference line, or a type's `max_span` where that is less.
  private static final long REFERENCE = 48;

  /// The ground's highest block, and the height of a bridge's deck and of a tunnel's floor line.
  private static final long BED = 88;

  private static final long DECK = 100;

  /// How far a wall's line, or the ground it holds, is above the ground in front of it.
  private static final long WALL_HEIGHT = 16;

  /// How a type is shown.
  private enum View {
    /// Repeated supports, seen from the side and a little above, so that two legs show as two.
    VIADUCT,
    /// One span, seen from the side.
    SPAN,
    /// A wall cut across, with the ground it holds behind it.
    HELD_WALL,
    /// A held wall cut across, with water in front of it.
    QUAY_WALL,
    /// A wall cut across, with water behind it.
    DAM_WALL,
    /// A wall cut across, with level ground on both sides.
    FREE_WALL,
    /// A wall seen from the front, with the passage it closes the ground around.
    HEAD_WALL,
    /// A tunnel cut across, with its ground as its method leaves it.
    TUNNEL,
    /// A lock cut along, with the upper water on the left. No solve gives its cells, which follow a
    /// world's water, so they are drawn from the type's margin and gate.
    LOCK,
    /// A culvert cut along, with its water running through and the bank over it, drawn from the
    /// type's clear height as a lock is.
    CULVERT,
    /// A weir cut along, with the upper water on the left, drawn from the type's crest and margin
    /// as a lock is.
    WEIR
  }

  private static final Map<String, View> VIEWS = views();

  private final Map<String, Element> types = TypeText.read(TypeSources.library());
  private final Kit kit = ShippedKitTest.shipped("plain_stone");

  private TypePictures() {}

  /// Writes [#FILE] from the checkout's root.
  public static void main(String[] args) throws IOException {
    Files.createDirectories(FILE.getParent());
    Files.writeString(FILE, draw());
  }

  /// The names of the types that have a view, in the order they are drawn.
  static List<String> names() {
    return List.copyOf(VIEWS.keySet());
  }

  /// The text of [#FILE].
  static String draw() {
    var pictures = new TypePictures();
    return HEADING
        + VIEWS.entrySet().stream()
            .map(entry -> pictures.picture(entry.getKey(), entry.getValue()))
            .collect(Collectors.joining());
  }

  private static Map<String, View> views() {
    var views = new LinkedHashMap<String, View>();
    views.put("std_piers", View.VIADUCT);
    views.put("std_bents", View.VIADUCT);
    views.put("std_flared", View.VIADUCT);
    views.put("std_beam", View.SPAN);
    views.put("std_arch", View.SPAN);
    views.put("std_truss", View.SPAN);
    views.put("std_suspension", View.SPAN);
    views.put("std_retaining", View.HELD_WALL);
    views.put("std_headwall", View.HEAD_WALL);
    views.put("std_quay", View.QUAY_WALL);
    views.put("std_dam", View.DAM_WALL);
    views.put("std_barrier", View.FREE_WALL);
    views.put("std_bored", View.TUNNEL);
    views.put("std_covered", View.TUNNEL);
    views.put("std_lock", View.LOCK);
    views.put("std_culvert", View.CULVERT);
    views.put("std_weir", View.WEIR);
    views.put("std_sewer", View.TUNNEL);
    views.put("std_drain", View.TUNNEL);
    return views;
  }

  private String picture(String name, View view) {
    PictureCanvas canvas =
        switch (view) {
          case VIADUCT -> bridge(name, 1);
          case SPAN -> bridge(name, 0);
          case HELD_WALL, QUAY_WALL, DAM_WALL, FREE_WALL -> wall(name, view);
          case HEAD_WALL -> face(name);
          case TUNNEL -> tunnel(name);
          case LOCK -> lock(name);
          case CULVERT -> culvert(name);
          case WEIR -> weir(name);
        };
    return canvas.text(name);
  }

  /// A bridge on its own deck of 5. With `depth` 1 each block further back stands a block to the
  /// right and half a block up, and what only the far half shows is muted.
  private PictureCanvas bridge(String name, int depth) {
    Element type = types.get(name);
    Name span = new Name("max_span");
    long length = type.has(span) ? Math.min(REFERENCE, type.integer(span)) : REFERENCE;
    TypeDeck deck = TypeDeck.section(new Name("deck_5"));
    var cells = solve(name, StructureType.Kind.BRIDGE, length, DECK, deck, Ground.level(BED));

    int front = cells.keySet().stream().mapToInt(at -> (int) at.z()).max().orElseThrow();
    var all = new HashSet<Dot>();
    var near = new HashSet<Dot>();
    for (Position at : cells.keySet()) {
      int back = depth * (front - (int) at.z());
      List<Dot> square = square((int) at.x() * 2 + back * 2, (int) at.y() * 2 + back);
      all.addAll(square);
      if (depth == 0 || at.z() >= 0) {
        near.addAll(square);
      }
    }
    int left = all.stream().mapToInt(Dot::x).min().orElseThrow();
    int bottom = all.stream().mapToInt(Dot::y).min().orElseThrow();
    int width = all.stream().mapToInt(Dot::x).max().orElseThrow() + 1 - left;
    int height = all.stream().mapToInt(Dot::y).max().orElseThrow() + 1 - bottom;
    all.removeAll(near);

    var canvas = new PictureCanvas(width, height);
    int ground = (int) (BED + 1) * 2 - bottom;
    canvas.line(0, ground, width, ground);
    canvas.fill(PictureCanvas.MUTED, moved(all, -left, -bottom));
    canvas.fill(PictureCanvas.INK, moved(near, -left, -bottom));
    return canvas;
  }

  /// A wall cut across at its middle, its front to the right.
  private PictureCanvas wall(String name, View view) {
    Element type = types.get(name);
    long thick = type.has(new Name("thick")) ? type.integer(new Name("thick")) : 2;
    boolean held = view == View.HELD_WALL || view == View.QUAY_WALL;
    var cut = cutAcross(solveWall(name, held ? thick : 0), 8);

    boolean free = view == View.FREE_WALL;
    int columns = free ? 17 : 33;
    int low = (int) BED - 1;
    int high = cut.keySet().stream().mapToInt(at -> (int) at.y()).max().orElseThrow() + 1;
    int rows = Math.max(high, (int) BED + (free ? 10 : 18)) - low;
    int left = cut.keySet().stream().mapToInt(at -> (int) at.z()).min().orElseThrow();
    int right = cut.keySet().stream().mapToInt(at -> (int) at.z()).max().orElseThrow() + 1;
    int offset = (columns - (right - left)) / 2 - left;

    var canvas = new PictureCanvas(columns * 2, rows * 2);
    int ground = ((int) BED + 1 - low) * 2;
    int behind = held ? ground + (int) WALL_HEIGHT * 2 : ground;
    // The ground meets the wall itself, not the footing that reaches out under it.
    var body = cut.keySet().stream().filter(at -> at.y() > BED + 1).toList();
    int back = body.stream().mapToInt(at -> (int) at.z()).min().orElseThrow() + offset;
    int face = right + offset;
    canvas.line(0, behind, back * 2 - 1, behind);
    canvas.line(face * 2 + 1, ground, columns * 2, ground);
    if (view == View.QUAY_WALL) {
      water(canvas, face * 2 + 1, columns * 2, ground + 12);
    } else if (view == View.DAM_WALL) {
      water(canvas, 0, (left + offset) * 2 - 1, ground + 22);
    }

    BlockState main = kit.role(new Name("wall"));
    var plain = new HashSet<Dot>();
    var other = new HashSet<Dot>();
    cut.forEach((at, block) ->
        (block.equals(main) ? plain : other)
            .addAll(square(((int) at.z() + offset) * 2, ((int) at.y() - low) * 2)));
    canvas.fill(PictureCanvas.INK, plain);
    canvas.fill(PictureCanvas.MUTED, other);
    return canvas;
  }

  /// A wall from the front, showing the frontmost block of each column, with a passage through it.
  private PictureCanvas face(String name) {
    long length = 16;
    Name thick = new Name("thick");
    Element type = types.get(name);
    var cells = solveWall(name, type.has(thick) ? type.integer(thick) : 2);
    var front = new LinkedHashMap<Position, Position>();
    for (Position at : cells.keySet()) {
      var column = new Position(at.x(), at.y(), 0);
      Position found = front.get(column);
      if (found == null || at.z() > found.z()) {
        front.put(column, at);
      }
    }

    int columns = (int) length + 9;
    int low = (int) BED - 1;
    int rows = front.keySet().stream().mapToInt(at -> (int) at.y()).max().orElseThrow() + 2 - low;
    var canvas = new PictureCanvas(columns * 2, rows * 2);
    int ground = ((int) BED + 1 - low) * 2;
    canvas.line(0, ground, 7, ground);
    canvas.line(columns * 2 - 7, ground, columns * 2, ground);

    BlockState main = kit.role(new Name("wall"));
    var plain = new HashSet<Dot>();
    var other = new HashSet<Dot>();
    front.forEach((column, at) ->
        (cells.get(at).equals(main) ? plain : other)
            .addAll(square(((int) column.x() + 4) * 2, ((int) column.y() - low) * 2)));
    canvas.fill(PictureCanvas.INK, plain);
    canvas.fill(PictureCanvas.MUTED, other);
    canvas.shape(
        PictureCanvas.MUTED,
        columns - 7,
        ground,
        columns - 7,
        ground + 12,
        columns - 4,
        ground + 16,
        columns + 4,
        ground + 16,
        columns + 7,
        ground + 12,
        columns + 7,
        ground);
    return canvas;
  }

  /// A tunnel cut across at a lamp, halfway along. A bored one has a hill over it and a covered one
  /// flat ground, with the sides of the cut it was built in.
  private PictureCanvas tunnel(String name) {
    // A conduit's type gives its width, which is less than a road's.
    Name clear = new Name("clear_width");
    Element given = types.get(name);
    TypeDeck deck = TypeDeck.carried(given.has(clear) ? given.integer(clear) : 5, 1);
    var cells = solve(name, StructureType.Kind.TUNNEL, 32, DECK, deck, Ground.level(BED));
    var cut = cutAcross(cells, 16);

    int columns = 25;
    int low = cut.keySet().stream().mapToInt(at -> (int) at.y()).min().orElseThrow() - 1;
    int top = cut.keySet().stream().mapToInt(at -> (int) at.y()).max().orElseThrow() + 1 - low;
    int left = cut.keySet().stream().mapToInt(at -> (int) at.z()).min().orElseThrow();
    int right = cut.keySet().stream().mapToInt(at -> (int) at.z()).max().orElseThrow() + 1;
    int offset = (columns - (right - left)) / 2 - left;

    var canvas = new PictureCanvas(columns * 2, (top + 5) * 2);
    StructureType type =
        StructureType.read(TypeSite.problem(types), new Name(name), StructureType.Kind.TUNNEL);
    if (type.method().equals("covered")) {
      openCut(canvas, (left + offset) * 2, (right + offset) * 2, columns * 2, (top + 3) * 2);
    } else {
      hill(canvas, (left + offset) * 2, (right + offset) * 2, columns * 2, top);
    }

    BlockState lamp = kit.role(new Name("lamp_light"));
    var lining = new HashSet<Dot>();
    var lamps = new HashSet<Dot>();
    cut.forEach((at, block) ->
        (block.equals(lamp) ? lamps : lining)
            .addAll(square(((int) at.z() + offset) * 2, ((int) at.y() - low) * 2)));
    canvas.fill(PictureCanvas.INK, lining);
    canvas.fill(PictureCanvas.MUTED, lamps);
    return canvas;
  }

  /// A lock cut along: two gates, the chamber at the lower water and the upper water above it.
  private PictureCanvas lock(String name) {
    Element type = types.get(name);
    int gate = (int) (type.has(new Name("gate_thick")) ? type.integer(new Name("gate_thick")) : 1);
    int margin = (int) (type.has(new Name("margin")) ? type.integer(new Name("margin")) : 1);
    // In blocks: the water past each gate, the chamber, the water's depth and the fall.
    int past = 7;
    int chamber = 9;
    int depth = 3;
    int fall = 6;
    int columns = past * 2 + chamber + gate * 2;
    int top = 1 + depth + fall + margin;

    var canvas = new PictureCanvas(columns * 2, (top + 1) * 2);
    var gates = new HashSet<Dot>();
    var bed = new HashSet<Dot>();
    for (int x = 0; x < columns; x++) {
      int u = x - past;
      boolean gated = u >= 0 && u < gate || u >= gate + chamber && u < gate * 2 + chamber;
      if (gated) {
        for (int y = 0; y < top; y++) {
          gates.addAll(square(x * 2, y * 2));
        }
      } else {
        int floor = u < 0 ? fall : 0;
        for (int y = 0; y <= floor; y++) {
          bed.addAll(square(x * 2, y * 2));
        }
      }
    }
    canvas.fill(PictureCanvas.MUTED, bed);
    canvas.fill(PictureCanvas.INK, gates);
    int low = (1 + depth) * 2;
    water(canvas, 0, past * 2 - 1, low + fall * 2);
    water(canvas, (past + gate) * 2 + 1, (past + gate + chamber) * 2 - 1, low);
    water(canvas, (past + gate * 2 + chamber) * 2 + 1, columns * 2, low);
    return canvas;
  }

  /// A culvert cut along: the floor, the roof and the two headwalls, the bank between them and the
  /// water from one side to the other.
  private PictureCanvas culvert(String name) {
    int clear = (int) types.get(name).integer(new Name("clear_height"));
    // In blocks: the channel past each headwall, the barrel, and the headwalls over its roof.
    int past = 5;
    int barrel = 14;
    int over = 2;
    int columns = past * 2 + barrel;
    int roof = 1 + clear;
    int bank = 5;

    var canvas = new PictureCanvas(columns * 2, (roof + bank + 1) * 2);
    var lining = new HashSet<Dot>();
    var bed = new HashSet<Dot>();
    for (int x = 0; x < columns; x++) {
      int u = x - past;
      boolean inside = u >= 0 && u < barrel;
      (inside ? lining : bed).addAll(square(x * 2, 0));
      if (inside) {
        int top = u == 0 || u == barrel - 1 ? roof + over : roof;
        for (int y = roof; y <= top; y++) {
          lining.addAll(square(x * 2, y * 2));
        }
      }
    }
    canvas.fill(PictureCanvas.MUTED, bed);
    canvas.fill(PictureCanvas.INK, lining);
    int left = (past + 1) * 2;
    int right = (past + barrel - 1) * 2;
    int foot = (roof + over) * 2;
    int crown = (roof + bank) * 2;
    canvas.line(left, foot, left + 6, crown, right - 6, crown, right, foot);
    water(canvas, 0, columns * 2, clear * 2);
    return canvas;
  }

  /// A weir cut along: the upper water, the sill of its crest, the fall and the lower water, with
  /// the top of the wall behind them.
  private PictureCanvas weir(String name) {
    Element type = types.get(name);
    int crest = (int) (type.has(new Name("crest")) ? type.integer(new Name("crest")) : 1);
    int margin = (int) (type.has(new Name("margin")) ? type.integer(new Name("margin")) : 1);
    // In blocks: the water at each side of the crest, its depth and the fall.
    int past = 8;
    int depth = 2;
    int fall = 6;
    int columns = past * 2 + crest;
    int top = 1 + depth + fall + margin;

    var canvas = new PictureCanvas(columns * 2, (top + 1) * 2);
    var sill = new HashSet<Dot>();
    var bed = new HashSet<Dot>();
    for (int x = 0; x < columns; x++) {
      int u = x - past;
      if (u >= 0 && u < crest) {
        for (int y = 0; y < depth + fall; y++) {
          sill.addAll(square(x * 2, y * 2));
        }
      } else {
        for (int y = 0; y <= (u < 0 ? fall : 0); y++) {
          bed.addAll(square(x * 2, y * 2));
        }
      }
    }
    canvas.fill(PictureCanvas.MUTED, bed);
    canvas.fill(PictureCanvas.INK, sill);
    int low = (1 + depth) * 2;
    int high = low + fall * 2;
    int foot = (past + crest) * 2 + 1;
    water(canvas, 0, foot - 1, high);
    canvas.line(foot - 1, high, foot, high - 2, foot, low);
    water(canvas, foot, columns * 2, low);
    canvas.line(past * 2, top * 2, columns * 2, top * 2);
    return canvas;
  }

  /// The skyline over a bored tunnel. `top` is in blocks and the rest in half blocks.
  private static void hill(PictureCanvas canvas, int left, int right, int width, int top) {
    int middle = width / 2;
    canvas.line(
        0,
        top * 9 / 10,
        left - 6,
        top * 8 / 5,
        left,
        top * 2 + 4,
        middle - 4,
        top * 2 + 9,
        middle + 2,
        top * 2 + 7,
        right,
        top * 2 + 6,
        right + 6,
        top * 3 / 2,
        width,
        top);
  }

  /// The ground put back over a covered tunnel, and the sides of its cut as four dashes each.
  private static void openCut(PictureCanvas canvas, int left, int right, int width, int ground) {
    canvas.line(0, ground, width, ground);
    for (int[] side : new int[][] {{left - 2, -10}, {right + 2, 10}}) {
      for (int dash = 0; dash < 4; dash++) {
        int from = dash * 20;
        int to = from + 11;
        canvas.line(
            side[0] + side[1] * from / 80,
            2 + (ground - 2) * from / 80,
            side[0] + side[1] * to / 80,
            2 + (ground - 2) * to / 80);
      }
    }
  }

  /// A zigzag for water from one x to another at a height.
  private static void water(PictureCanvas canvas, int from, int to, int height) {
    var points = new int[((to - from) / 2 + 1) * 2];
    for (int i = 0; i < points.length / 2; i++) {
      points[i * 2] = from + i * 2;
      points[i * 2 + 1] = height + (i % 2 == 0 ? -1 : 1);
    }
    canvas.line(points);
  }

  private Map<Position, BlockState> solveWall(String name, long held) {
    Ground ground = new WallGround(held);
    long line = BED + WALL_HEIGHT;
    return solve(name, StructureType.Kind.WALL, 16, line, TypeDeck.none(), ground);
  }

  /// The block of each cell that the type's solve gives along a straight line toward +x.
  private Map<Position, BlockState> solve(
      String name,
      StructureType.Kind kind,
      long length,
      long height,
      TypeDeck deck,
      Ground ground) {
    StructureType type = StructureType.read(TypeSite.problem(types), new Name(name), kind);
    var corners = List.of(new Position(0, height, 0), new Position(length, height, 0));
    var line = TypeSite.line(corners, List.of(0L, 0L));
    var request =
        new TypeRequest(
            line,
            forms -> EngineLowering.lower(EngineSite.BOX, forms),
            kit,
            ground,
            TypeSite.ROLES,
            deck);
    TypeLayout layout = TypeLayout.lay(type, request);
    var lowered =
        assertInstanceOf(Lowered.class, EngineLowering.lower(EngineSite.BOX, layout.forms()));

    var cells = new LinkedHashMap<Position, BlockState>();
    lowered.cells().forEach((at, cell) -> cells.put(at, cell.state()));
    return cells;
  }

  private static Map<Position, BlockState> cutAcross(Map<Position, BlockState> cells, long x) {
    var cut = new LinkedHashMap<Position, BlockState>();
    cells.forEach((at, block) -> {
      if (at.x() == x) {
        cut.put(at, block);
      }
    });
    return cut;
  }

  /// The four half blocks of a block whose lower left one is given.
  private static List<Dot> square(int x, int y) {
    return List.of(new Dot(x, y), new Dot(x + 1, y), new Dot(x, y + 1), new Dot(x + 1, y + 1));
  }

  private static Set<Dot> moved(Set<Dot> squares, int x, int y) {
    return squares.stream()
        .map(dot -> new Dot(dot.x() + x, dot.y() + y))
        .collect(Collectors.toSet());
  }

  /// Level ground at the bed, raised by the wall's height behind a wall that holds it.
  ///
  /// @param thick how thick the wall that holds the ground is, 0 for a wall that holds none
  private record WallGround(long thick) implements Ground {
    @Override
    public OptionalLong bearing(long x, long z) {
      return OptionalLong.of(BED);
    }

    @Override
    public long surface(long x, long z) {
      return thick > 0 && z <= -thick ? BED + WALL_HEIGHT : BED;
    }

    @Override
    public Stand stand(SupportPlace place) {
      return Stand.here();
    }

    @Override
    public int abutment(boolean atStart) {
      return 1;
    }

    @Override
    public boolean fallsAway(long x, long z, long top) {
      return false;
    }
  }
}
