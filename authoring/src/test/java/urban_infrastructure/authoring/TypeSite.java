package urban_infrastructure.authoring;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.LoweredSlot;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SlotPoint;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.kit.KitPainter;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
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
  private static final List<String> PORTALS =
      List.of(
          "gable",
          "inlay",
          "vent",
          "hood",
          "side_arch",
          "cornice",
          "fascia",
          "pair",
          "sunk",
          "apron",
          "split");

  private TypeSite() {}

  static Problem problem(Map<String, Element> types) {
    return problem(types, Map.of());
  }

  /// As [#problem(Map)], with the members of the structure that reads the types.
  static Problem problem(Map<String, Element> types, Map<String, Object> members) {
    Element structure = TestStructure.element(TestStructure.ARCH, members);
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

  private static Lowering lines(List<Form> forms) {
    var laid = new LinkedHashMap<Position, LoweredCell>();
    for (Form form : forms) {
      if (form instanceof Form.Cells cells) {
        cells
            .parts()
            .forEach(
                (at, part) -> laid.put(at, new LoweredCell(part.content(), Optional.of(part))));
        continue;
      }
      var sweep = (Form.Sweep) form;
      Position start = ((Anchor.At) sweep.path().getFirst()).position();
      Position end = ((Anchor.At) sweep.path().getLast()).position();
      long dx = Long.signum(end.x() - start.x());
      long dz = Long.signum(end.z() - start.z());
      for (Brace brace : sweep.braces()) {
        long along = brace.start() + brace.step();
        long across = brace.to().across();
        var from =
            new Position(start.x() + dx * brace.start(), start.y(), start.z() + dz * brace.start());
        var to =
            new Position(
                start.x() + dx * along - dz * across,
                start.y() + brace.to().up(),
                start.z() + dz * along + dx * across);
        var cell =
            new LoweredCell(
                new BlockState("test:laid", Map.of()), Optional.of(brace.parts().flat()));
        BraceLayout.segment(from, to).forEach(at -> laid.put(at, cell));
        brace
            .joints()
            .ifPresent(joints -> {
              var joint =
                  new LoweredCell(
                      new BlockState("test:laid", Map.of()), Optional.of(joints.flat()));
              BraceLayout.joints(from, to).forEach(at -> laid.putIfAbsent(at, joint));
            });
      }
    }
    return new Lowered(laid, Map.of());
  }

  /// Gives each station of each offset line its cell, as the Engine does: the cell nearest the
  /// station, the first of the nearest, from the cell of the station before it to the last cell of
  /// a corner at or before the station's own. For a sweep with a slot it gives the points at the
  /// stations that have the section the slot follows, and for one without it gives the cells of the
  /// sections over each station's stretch. It fills no hole. It lays braces only for sweeps of one
  /// leg each, as the solver lowers lines that it saves block by block.
  static Function<List<Form>, Lowering> engine() {
    return forms -> {
      var sweep = (Form.Sweep) forms.getFirst();
      if (!sweep.braces().isEmpty()) {
        return lines(forms);
      }
      List<Position> corners =
          sweep.path().stream().map(anchor -> ((Anchor.At) anchor).position()).toList();
      List<LineCell> centre = cells(corners, sweep.radii(), 0);
      var points = new ArrayList<SlotPoint>();
      var laid = new LinkedHashMap<Position, LoweredCell>();
      var lanes = new TreeMap<Long, Lane>();
      for (int station = 0; station < centre.size(); station++) {
        for (Section section : at(sweep, station)) {
          Lane lane =
              lanes.computeIfAbsent(
                  section.across(), across -> Lane.of(corners, sweep.radii(), centre, across));
          if (!sweep.slots().isEmpty()) {
            points.add(
                new SlotPoint(
                    lane.cells().get(lane.at()[station]).cell().at(),
                    centre.get(station).cell().facing()));
            continue;
          }
          for (Position at : lane.stretch(station)) {
            for (long up = section.up(); up <= section.toUp(); up++) {
              laid.put(
                  new Position(at.x(), at.y() + up, at.z()),
                  new LoweredCell(
                      new BlockState("test:laid", Map.of()), Optional.of(section.part())));
            }
          }
        }
      }
      if (sweep.slots().isEmpty()) {
        return new Lowered(laid, Map.of());
      }
      Name slot = sweep.slots().getFirst().name();
      return new Lowered(Map.of(), Map.of(slot, new LoweredSlot(false, points)));
    };
  }

  /// The sections of the last key at or before a station.
  private static List<Section> at(Form.Sweep sweep, int station) {
    List<Section> sections = List.of();
    for (Key key : sweep.keys()) {
      if (((Place.Station) key.at()).index() <= station) {
        sections = key.sections();
      }
    }
    return sections;
  }

  /// The line of one offset: its cells, and the index of each station's cell.
  private record Lane(List<LineCell> cells, int[] at) {
    static Lane of(List<Position> corners, List<Long> radii, List<LineCell> centre, long across) {
      List<LineCell> lane = TypeSite.cells(corners, radii, across);
      var at = new int[centre.size()];
      int here = 0;
      for (int station = 0; station < at.length; station++) {
        LineCell target = centre.get(station);
        for (int i = here + 1;
            station > 0 && i < lane.size() && lane.get(i).corner() <= target.corner();
            i++) {
          if (apart(lane.get(i), target) < apart(lane.get(here), target)) {
            here = i;
          }
        }
        at[station] = here;
      }
      return new Lane(lane, at);
    }

    List<Position> stretch(int station) {
      int from = at[station];
      int to = station == at.length - 1 ? cells.size() : Math.max(from + 1, at[station + 1]);
      return cells.subList(from, to).stream().map(cell -> cell.cell().at()).toList();
    }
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
                  case "roles" -> List.of();
                  case "hasRole", "hasBrace", "hasSection" ->
                      !left.contains(((Name) arguments[0]).text());
                  case "role" -> block((Name) arguments[0]);
                  case "brace" -> parts((Name) arguments[0], (KitPainter) arguments[1]);
                  case "hasPart" -> !left.contains(((Name) arguments[0]).text());
                  case "part" -> single((Name) arguments[0], (KitPainter) arguments[1]);
                  case "section" ->
                      switch (((Name) arguments[0]).text()) {
                        case "turned" -> turned(arguments, 0);
                        case "vane" -> turned(arguments, 6);
                        case "stuck" -> stuck(arguments);
                        case "broad" -> broad(arguments);
                        default -> section((Name) arguments[0], (KitPainter) arguments[4]);
                      };
                  default -> throw new AssertionError(method.getName());
                });
  }

  private static Section cell(long across, long up, long toUp, Part part) {
    return new Section(across, up, toUp, part, Optional.empty());
  }

  private static BlockState block(Name name) {
    Map<String, String> properties = name.text().equals("sill") ? Map.of("half", "top") : Map.of();
    return new BlockState("test:" + name.text(), properties);
  }

  private static Brace.Parts parts(Name brace, KitPainter painter) {
    return new Brace.Parts(painter.paint(brace, block(brace)).orElseThrow());
  }

  /// A part of one block, at its origin.
  private static Map<Position, Part> single(Name name, KitPainter painter) {
    return Map.of(new Position(0, 0, 0), painter.paint(name, block(name)).orElseThrow());
  }

  /// One block on the `at` cell, or `up` over it, named for the heading, rise and run it was asked
  /// for with.
  private static List<Section> turned(Object[] arguments, long up) {
    var heading = arguments[1].toString().toLowerCase(Locale.ROOT);
    long rise = (Long) arguments[2];
    var climb = rise < 0 ? "down" + -rise : "" + rise;
    var block = new Name("turned_" + heading + "_" + climb + "_" + arguments[3]);
    Part part = ((KitPainter) arguments[4]).paint((Name) arguments[0], block(block)).orElseThrow();
    return List.of(cell(0, up, up, part));
  }

  /// One block on the `at` cell, which cannot be turned from east.
  private static List<Section> stuck(Object[] arguments) throws LoweringRefusal {
    if (arguments[1] != Side.EAST) {
      var side = arguments[1].toString().toLowerCase(Locale.ROOT);
      throw new LoweringRefusal("cannot turn to " + side + " the block test:rail");
    }
    Part part =
        ((KitPainter) arguments[4])
            .paint((Name) arguments[0], block(new Name("rail")))
            .orElseThrow();
    return List.of(cell(0, 0, 0, part));
  }

  /// Five portals for a bore 3 wide and 3 high in one layer of lining. `gable` has a jamb 3 to each
  /// side down to a row under the floor, a block in that row under the line, a block in each wall,
  /// a row over the roof and a pinnacle on it. `inlay` has a block in the left wall, which is its
  /// lowest, a pinnacle and a block 4 to the right. `vent` has a block 4 to the right, air beside
  /// it and air under that. `hood` has jambs 3 to each side and a row on them that reaches 5 to
  /// each side. `side_arch` has jambs 3 to each side, a pier 6 to the right and a lintel from jamb
  /// to pier.
  private static List<Section> portal(Name name, KitPainter painter) {
    var block = painter.paint(name, block(name)).orElseThrow();
    if (List.of("cornice", "fascia", "pair", "sunk", "apron", "split").contains(name.text())) {
      return smallPortal(name, painter, block);
    }
    if (name.text().equals("gable")) {
      var gable = run(-2, 2, 5, block);
      gable.addAll(
          List.of(
              cell(-3, -1, 3, block),
              cell(3, -1, 3, block),
              cell(-2, 2, 2, block),
              cell(2, 2, 2, block),
              cell(0, -1, -1, block),
              cell(0, 6, 6, block)));
      return gable;
    }
    if (name.text().equals("inlay")) {
      return List.of(cell(-2, 1, 3, block), cell(0, 6, 6, block), cell(4, 3, 3, block));
    }
    if (name.text().equals("vent")) {
      var air = painter.paint(name, new BlockState("minecraft:air", Map.of())).orElseThrow();
      return List.of(cell(3, -2, -2, air), cell(3, 1, 1, air), cell(4, 1, 1, block));
    }
    if (name.text().equals("hood")) {
      var hood = run(-5, 5, 5, block);
      hood.addAll(List.of(cell(-3, 0, 4, block), cell(3, 0, 4, block)));
      return hood;
    }
    var arch = run(3, 6, 4, block);
    arch.addAll(List.of(cell(-3, 0, 3, block), cell(3, 0, 3, block), cell(6, 0, 3, block)));
    return arch;
  }

  /// A lining round a bore 3 wide and 3 high, its roof reaching `roof` to each side.
  private static List<Section> bore(long roof, Part block) {
    var bore = new ArrayList<Section>(List.of(cell(-2, 1, 3, block), cell(2, 1, 3, block)));
    for (long across = -2; across <= 2; across++) {
      bore.add(cell(across, 0, 0, block));
    }
    for (long across = -roof; across <= roof; across++) {
      bore.add(cell(across, 4, 4, block));
    }
    return bore;
  }

  /// `cornice` is a row over the roof that reaches 4 to each side. `fascia` is a row level with the
  /// roof from 3 to 5 right of the line. `apron` is a row level with the floor that reaches 4 to
  /// each side. `split` is a row over the roof with a gap, two blocks wide beyond it. `pair` has
  /// jambs two blocks wide, those on the right of `head`. `sunk` has a jamb 3 to each side with air
  /// under it, one block on the left and two on the right.
  private static List<Section> smallPortal(Name name, KitPainter painter, Part block) {
    if (name.text().equals("cornice")) {
      return run(-4, 4, 5, block);
    }
    if (name.text().equals("fascia")) {
      return run(3, 5, 4, block);
    }
    if (name.text().equals("apron")) {
      return run(-4, 4, 0, block);
    }
    if (name.text().equals("split")) {
      var split = run(-3, 1, 5, block);
      split.addAll(run(4, 5, 5, block));
      return split;
    }
    if (name.text().equals("pair")) {
      var head = painter.paint(new Name("head"), block(new Name("head"))).orElseThrow();
      return List.of(
          cell(-4, 0, 2, block), cell(-3, 0, 2, block), cell(3, 0, 2, head), cell(4, 0, 2, head));
    }
    var air = painter.paint(name, new BlockState("minecraft:air", Map.of())).orElseThrow();
    return List.of(
        cell(-3, -1, -1, air), cell(-3, 0, 2, block), cell(3, -2, -1, air), cell(3, 0, 2, block));
  }

  /// One block at a height in each column from `first` to `last`.
  private static ArrayList<Section> run(long first, long last, long up, Part part) {
    var run = new ArrayList<Section>();
    for (long across = first; across <= last; across++) {
      run.add(cell(across, up, up, part));
    }
    return run;
  }

  /// A bore 5 wide and 7 high whose walls reach 20 to each side.
  private static List<Section> broad(Object[] arguments) {
    Part block =
        ((KitPainter) arguments[4])
            .paint((Name) arguments[0], block((Name) arguments[0]))
            .orElseThrow();
    var cells = new ArrayList<Section>();
    for (long across = -20; across <= 20; across++) {
      cells.add(cell(across, 0, 0, block));
      cells.add(cell(across, 8, 8, block));
      if (Math.abs(across) > 2) {
        cells.add(cell(across, 1, 7, block));
      }
    }
    return cells;
  }

  /// The height of the row of a deck section: 1 under the `at` cell for a deep one.
  private static long lowest(Name name) {
    return name.text().startsWith("deep_") ? -1 : 0;
  }

  /// A deck section `deck_<width>`, one row of blocks centered on the `at` cell. `deep_<width>` is
  /// two rows, from the block under it. `full_<width>` adds a parapet on each edge and a girder
  /// under the middle. `hand` has a block on the `at` cell and two on one another to its right,
  /// `ring` goes round a bore 3 wide and 3 high and `eaves` the same with a roof a block wider,
  /// `lopsided` has a wall 3 to the left and 2 to the right and `far` is a block 5000 above the
  /// `at` cell. `room` is air 5 wide and 5 high, from the `at` cell up.
  private static List<Section> section(Name name, KitPainter painter) {
    var block = painter.paint(name, block(name)).orElseThrow();
    if (name.text().equals("room")) {
      var air = painter.paint(name, new BlockState("minecraft:air", Map.of())).orElseThrow();
      var room = new ArrayList<Section>();
      for (long across = -2; across <= 2; across++) {
        room.add(cell(across, 0, 4, air));
      }
      return room;
    }
    if (name.text().equals("far")) {
      return List.of(cell(0, 5000, 5000, block));
    }
    if (name.text().equals("hand")) {
      return List.of(cell(0, 0, 0, block), cell(1, 0, 1, block));
    }
    if (name.text().equals("lopsided")) {
      // The two under the floor stand closer than the walls and say no width.
      return List.of(
          cell(-1, 0, 0, block), cell(1, 0, 0, block), cell(-3, 1, 3, block), cell(2, 1, 3, block));
    }
    if (PORTALS.contains(name.text())) {
      return portal(name, painter);
    }
    if (name.text().equals("ring") || name.text().equals("eaves")) {
      return bore(name.text().equals("eaves") ? 3 : 2, block);
    }
    int width = Integer.parseInt(name.text().substring(name.text().lastIndexOf('_') + 1));
    var cells = new ArrayList<Section>();
    for (long across = -(width / 2); across <= width / 2; across++) {
      var part = painter.paint(new Name("deck"), block(new Name("deck"))).orElseThrow();
      cells.add(new Section(across, lowest(name), 0, part, Optional.empty()));
      if (name.text().startsWith("full_") && Math.abs(across) == width / 2) {
        cells.add(
            cell(
                across,
                1,
                1,
                painter.paint(new Name("rail"), block(new Name("rail"))).orElseThrow()));
      }
      if (name.text().startsWith("full_") && Math.abs(across) <= 1) {
        cells.add(
            cell(
                across,
                -1,
                -1,
                painter.paint(new Name("beam"), block(new Name("beam"))).orElseThrow()));
      }
    }
    return cells;
  }
}
