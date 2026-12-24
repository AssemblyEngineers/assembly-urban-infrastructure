package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.EngineSite.at;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedCell;

/// The joints that the library works out, against those that the pinned Engine lays.
final class JointCellsTest {
  private static final Name FROM = new Name("from");
  private static final Name TO = new Name("to");

  private static Part part(String block, String tag) {
    return Part.of(TypeSite.ROLES.body(), tag, new BlockState(block, Map.of()));
  }

  /// The cells of one brace with joints as the Engine lowers it, on a path that runs east.
  private static Map<Position, LoweredCell> laid(Position from, Position to) {
    long along = to.x() - from.x();
    long back = Math.min(0, along);
    long length = Math.max(1, Math.abs(along));
    int first = Math.toIntExact(-back);
    int second = Math.toIntExact(along - back);
    // Air, so that a joint in the block of an end's section is laid too.
    var anchor = part("minecraft:air", "a");
    var keys = new ArrayList<Key>();
    for (int station = 0; station <= length; station++) {
      var sections = new ArrayList<Section>();
      if (station == first) {
        sections.add(new Section(0, 0, 0, anchor, Optional.of(FROM)));
      }
      if (station == second) {
        sections.add(new Section(0, 0, 0, anchor, Optional.of(TO)));
      }
      keys.add(new Key(new Place.Station(station), sections));
    }
    var brace =
        new Brace(
            new Brace.End(FROM),
            new Brace.End(TO, to.z() - from.z(), to.y() - from.y()),
            second - first,
            length + 1,
            first,
            new Brace.Parts(part("test:line", "t400")),
            Optional.of(new Brace.Parts(part("test:joint", "t999"))));
    var start = at(from.x() + back, from.y(), from.z());
    var sweep =
        new Form.Sweep(
            List.of(
                new Anchor.At(start), new Anchor.At(at(start.x() + length, from.y(), from.z()))),
            List.of(0L, 0L),
            Path.Laying.WALKED,
            List.of(),
            List.of(),
            keys,
            List.of(brace));
    return EngineSite.lowered(List.of(sweep)).cells();
  }

  private static Set<Position> of(Map<Position, LoweredCell> cells, String block) {
    var found = new HashSet<Position>();
    cells.forEach((position, cell) -> {
      if (cell.part().filter(part -> part.content().block().equals(block)).isPresent()) {
        found.add(position);
      }
    });
    return found;
  }

  /// Whether every block can be reached from one of them through faces.
  private static boolean joined(Set<Position> blocks) {
    var left = new HashSet<>(blocks);
    var reached = new ArrayDeque<Position>();
    Position any = left.iterator().next();
    left.remove(any);
    reached.push(any);
    while (!reached.isEmpty()) {
      for (Position next : EngineSite.beside(reached.pop())) {
        if (left.remove(next)) {
          reached.push(next);
        }
      }
    }
    return left.isEmpty();
  }

  /// Every run and climb between two blocks up to 7 apart level and 15 in height, which has lines
  /// of each slope band in each direction, level diagonals among them.
  @Test
  void theJointsOfALineOfAnySlopeAreTheEngines() {
    Position from = at(0, 100, 0);
    for (long x = -7; x <= 7; x++) {
      for (long z = -7; z <= 7; z++) {
        for (long up = -15; up <= 15; up++) {
          Position to = at(x, 100 + up, z);
          if (to.equals(from)) {
            continue;
          }
          Map<Position, LoweredCell> cells = laid(from, to);
          var line = new HashSet<>(BraceLayout.segment(from, to));
          var joints = new HashSet<>(BraceLayout.joints(from, to));
          Supplier<String> told = () -> "a line to " + to;
          assertEquals(line, of(cells, "test:line"), told);
          assertEquals(joints, of(cells, "test:joint"), told);
          line.addAll(joints);
          assertTrue(joined(line), told);
        }
      }
    }
  }

  private static List<StructureLine> lines() {
    var lines = new ArrayList<>(BraceEndTest.slants());
    lines.addAll(BraceEndTest.bends());
    for (int grade : new int[] {24, 12, 8, 6}) {
      lines.addAll(BraceEndTest.climbs(grade));
    }
    // One of the arch's crossbeams has a joint at a block that another line saves.
    lines.add(EngineSite.straight(-41, 3, 14));
    return lines;
  }

  /// The sweep without its braces.
  private static Map<Position, LoweredCell> swept(TypeLayout layout) {
    Form.Sweep sweep = layout.line().sweep();
    var bare =
        new Form.Sweep(
            sweep.path(),
            sweep.radii(),
            sweep.laying(),
            sweep.profile(),
            List.of(),
            sweep.keys(),
            List.of());
    return EngineSite.lowered(List.of(bare)).cells();
  }

  /// A section that clears the space of a truss has to rank below the joints, which the Engine
  /// ranks against air by their tags.
  @Test
  void aJointRanksAboveEverySection() {
    for (String name : List.of("std_arch", "std_truss", "cable_stayed_fan")) {
      TypeLayout layout =
          EngineSite.lay(
              BraceEndTest.type(name),
              BRIDGE,
              EngineSite.straight(48, 0, 0),
              TypeDeck.section(new Name("deck_5")),
              Ground.level(70));
      Form.Sweep sweep = layout.line().sweep();
      String highest =
          sweep.keys().stream()
              .flatMap(key -> key.sections().stream())
              .map(section -> section.part().tag())
              .max(String::compareTo)
              .orElseThrow();
      var tags = new ArrayList<String>();
      for (Brace brace : sweep.braces()) {
        brace.joints().ifPresent(joints -> tags.add(joints.flat().tag()));
      }
      assertFalse(tags.isEmpty(), name);
      for (String tag : tags) {
        assertTrue(tag.compareTo(highest) > 0, name + " " + tag + " " + highest);
      }
    }
  }

  /// A saved line is lowered on a path with a section at the station of each end, beside the joint
  /// of a line that runs a single station along it.
  @Test
  void aSavedLineOneStationLongKeepsItsJoint() {
    var types = TypeText.read("bridge_type t {\n abutment = abutment\n}");
    var type = StructureType.read(TypeSite.problem(types), new Name("t"), BRIDGE);
    var frame =
        new Frame(
            type.spec(),
            new TypeRequest(
                EngineSite.straight(16, 0, 0),
                forms -> EngineLowering.lower(EngineSite.BOX, forms),
                TypeSite.kit(),
                Ground.level(70),
                TypeSite.ROLES,
                TypeDeck.carried(5, 1)));
    Part joint = part("test:joint", "t999");
    var line =
        new BraceLine(
            0,
            new Brace.Parts(part("test:line", "t400")),
            Optional.of(new Brace.Parts(joint)),
            new BraceLine.End(at(4, 102, 3), 4, 3, 3, false),
            new BraceLine.End(at(5, 103, 3), 5, 3, 3, false),
            true);

    Map<Position, Part> joints = LineBlocks.joints(frame, List.of(line));

    assertEquals(joint, joints.get(at(5, 102, 3)));
  }

  /// What the plan has at a saved cell: its part, or that of a block of the sweep that ranks above.
  private static Part planned(SolvedCell cell, Map<Position, LoweredCell> swept) {
    return Optional.ofNullable(swept.get(cell.at()))
        .flatMap(LoweredCell::part)
        .filter(part -> !part.content().block().equals("minecraft:air"))
        .filter(part -> part.tag().compareTo(cell.part().tag()) > 0)
        .orElse(cell.part());
  }

  /// The plan lowers the saved cells and the sweep together, where the Engine gives a block that
  /// both set to the part that ranks higher, and a joint ranks above every saved part.
  @Test
  void noJointTakesASavedCellOrABlockOfTheHostsDeck() {
    for (String name : List.of("std_arch", "std_truss", "covered_bridge", "cable_stayed_fan")) {
      for (StructureLine line : lines()) {
        TypeLayout layout =
            EngineSite.lay(
                BraceEndTest.type(name), BRIDGE, line, TypeDeck.carried(5, 1), Ground.level(70));
        Map<Position, LoweredCell> cells = EngineSite.lowered(layout.forms()).cells();
        Set<Position> host = EngineSite.hostDeck(line, 5, 1);
        Supplier<String> told = () -> name + " " + line.corners();

        Map<Position, LoweredCell> swept = swept(layout);
        for (SolvedCell cell : layout.cells()) {
          if (cell.part() != null) {
            assertEquals(
                Optional.of(planned(cell, swept)),
                cells.get(cell.at()).part(),
                () -> told.get() + " at " + cell.at());
          }
        }
        var joints = new HashSet<Position>();
        var lined = new HashSet<Position>();
        layout.braceLines().forEach(brace -> joints.addAll(brace.jointBlocks()));
        layout.braceLines().forEach(brace -> lined.addAll(brace.blocks()));
        // A saved joint gives way to the lines and to the rest of the sweep, as the Engine's does.
        for (SolvedCell cell : layout.cells()) {
          if (cell.part() != null && cell.part().content().block().endsWith("_joint")) {
            assertFalse(lined.contains(cell.at()), () -> told.get() + " on a line " + cell.at());
            assertFalse(
                swept.containsKey(cell.at()), () -> told.get() + " in the sweep " + cell.at());
          }
        }
        cells.forEach((position, cell) -> {
          assertFalse(host.contains(position), () -> told.get() + " in the deck at " + position);
          if (cell.part().filter(part -> part.content().block().endsWith("_joint")).isPresent()) {
            assertTrue(joints.contains(position), () -> told.get() + " a joint at " + position);
          }
        });
        for (Position joint : joints) {
          assertTrue(
              host.contains(joint) || cells.containsKey(joint),
              () -> told.get() + " no joint at " + joint);
        }
      }
    }
  }
}
