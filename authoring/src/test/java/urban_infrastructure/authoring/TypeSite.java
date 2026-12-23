package urban_infrastructure.authoring;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredSlot;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SlotPoint;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.kit.KitPainter;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.lines.CurvedLine;
import org.assemblyengine.extension.api.space.lines.LineCell;

/// What a type is read and laid out with in a test: a problem that holds type elements, a kit that
/// has every name it is asked for except those left out, and the Engine's part in placing stations.
final class TypeSite {
  static final Box BOUNDS = new Box(new Position(-512, 0, -512), new Position(511, 255, 511));
  static final TypeRoles ROLES =
      new TypeRoles(
          SolvedExample.ROLES.get(0),
          SolvedExample.ROLES.get(1),
          SolvedExample.ROLES.get(2),
          SolvedExample.ROLES.get(4));

  private TypeSite() {}

  static Problem problem(Map<String, Element> types) {
    Element structure = TestStructure.element(TestStructure.ARCH, Map.of());
    return (Problem)
        Proxy.newProxyInstance(
            Problem.class.getClassLoader(),
            new Class<?>[] {Problem.class},
            (_, method, arguments) ->
                switch (method.getName()) {
                  case "element" -> structure;
                  case "bounds" -> BOUNDS;
                  case "named" -> types.get(((Name) arguments[0]).text());
                  default -> throw new AssertionError(method.getName());
                });
  }

  /// A line along the given corners, whole.
  static StructureLine line(List<Position> corners, List<Long> radii) {
    LaidLine laid = LaidLine.of(corners, radii);
    return new StructureLine(
        corners,
        radii,
        laid.line(),
        laid.stations(),
        0,
        laid.stations().size() - 1,
        TestStructure.subject("path"));
  }

  /// The part of a straight line from one station to another, as a carried structure takes it.
  static StructureLine stretch(long length, int first, int last) {
    StructureLine whole = straight(length);
    return new StructureLine(
        whole.corners(),
        whole.radii(),
        whole.line(),
        whole.stations(),
        first,
        last,
        TestStructure.subject("path"));
  }

  /// A level line of a number of stations past its first, toward +x.
  static StructureLine straight(long length) {
    return line(List.of(new Position(0, 64, 0), new Position(length, 64, 0)), List.of(0L, 0L));
  }

  /// Gives each station of each offset line its cell, as the Engine does: the cell nearest the
  /// station, the first of the nearest, from the cell of the station before it to the last cell of
  /// a corner at or before the station's own.
  static Function<List<Form>, Lowering> engine() {
    return forms -> {
      var sweep = (Form.Sweep) forms.getFirst();
      Section section = sweep.keys().getFirst().sections().getFirst();
      List<Position> corners =
          sweep.path().stream()
              .map(anchor ->
                  ((org.assemblyengine.extension.api.lowering.Anchor.At) anchor).position())
              .toList();
      List<LineCell> centre = cells(corners, sweep.radii(), 0);
      List<LineCell> lane = cells(corners, sweep.radii(), section.across());
      var points = new ArrayList<SlotPoint>();
      int here = 0;
      for (int station = 0; station < centre.size(); station++) {
        LineCell target = centre.get(station);
        for (int i = here + 1;
            station > 0 && i < lane.size() && lane.get(i).corner() <= target.corner();
            i++) {
          if (apart(lane.get(i), target) < apart(lane.get(here), target)) {
            here = i;
          }
        }
        points.add(new SlotPoint(lane.get(here).cell().at(), target.cell().facing()));
      }
      Name slot = sweep.slots().getFirst().name();
      return new Lowered(Map.of(), Map.of(slot, new LoweredSlot(false, points)));
    };
  }

  private static List<LineCell> cells(List<Position> corners, List<Long> radii, long across) {
    var cells = new ArrayList<LineCell>();
    CurvedLine.cursor(corners, radii, across).forEachRemaining(cells::add);
    return cells;
  }

  private static long apart(LineCell cell, LineCell station) {
    long dx = cell.cell().at().x() - station.cell().at().x();
    long dz = cell.cell().at().z() - station.cell().at().z();
    return dx * dx + dz * dz;
  }

  /// A kit with every role and brace, each role a block of its name, and deck sections. It lacks
  /// only the names in `lacking`.
  static Kit kit(String... lacking) {
    List<String> left = List.of(lacking);
    return (Kit)
        Proxy.newProxyInstance(
            Kit.class.getClassLoader(),
            new Class<?>[] {Kit.class},
            (_, method, arguments) ->
                switch (method.getName()) {
                  case "name" -> new Name("test");
                  case "hasRole", "hasBrace", "hasSection" ->
                      !left.contains(((Name) arguments[0]).text());
                  case "role" -> block((Name) arguments[0]);
                  case "brace" -> parts((Name) arguments[0], (KitPainter) arguments[1]);
                  case "section" -> section((Name) arguments[0], (KitPainter) arguments[4]);
                  default -> throw new AssertionError(method.getName());
                });
  }

  private static Section cell(long across, long up, long toUp, Part part) {
    return new Section(across, up, toUp, part, Optional.empty());
  }

  private static BlockState block(Name name) {
    return new BlockState("test:" + name.text(), Map.of());
  }

  private static Brace.Parts parts(Name brace, KitPainter painter) {
    return new Brace.Parts(painter.paint(brace, block(brace)).orElseThrow());
  }

  /// A deck section `deck_<width>`, one row of blocks centered on the `at` cell. `hand` has a block
  /// on the `at` cell and two on one another to its right, and `ring` goes round a bore 3 wide and
  /// 3 high.
  private static List<Section> section(Name name, KitPainter painter) {
    var block = painter.paint(name, block(name)).orElseThrow();
    if (name.text().equals("hand")) {
      return List.of(cell(0, 0, 0, block), cell(1, 0, 1, block));
    }
    if (name.text().equals("ring")) {
      var ring = new ArrayList<Section>(List.of(cell(-2, 1, 3, block), cell(2, 1, 3, block)));
      for (long across = -2; across <= 2; across++) {
        ring.add(cell(across, 0, 0, block));
        ring.add(cell(across, 4, 4, block));
      }
      return ring;
    }
    int width = Integer.parseInt(name.text().substring(name.text().lastIndexOf('_') + 1));
    var cells = new ArrayList<Section>();
    for (long across = -(width / 2); across <= width / 2; across++) {
      var part = painter.paint(new Name("deck"), block(new Name("deck"))).orElseThrow();
      cells.add(new Section(across, 0, 0, part, Optional.empty()));
    }
    return cells;
  }
}
