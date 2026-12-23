package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedSlotPoint;

/// Lays types out whole, with the built-in types of `fixture/types.ae` and a type of each rule.
final class TypeLayoutTest {
  private static final long FLOOR = 40;

  private static Map<String, Element> builtIn() {
    try {
      return TypeText.read(Files.readString(Path.of("fixture/types.ae")));
    } catch (IOException unreadable) {
      throw new AssertionError(unreadable);
    }
  }

  private static StructureType.Kind kind(Element type) {
    try {
      type.has(new Name("max_span"));
      return StructureType.Kind.BRIDGE;
    } catch (IllegalArgumentException notABridge) {
      try {
        type.has(new Name("thick"));
        return StructureType.Kind.WALL;
      } catch (IllegalArgumentException notAWall) {
        return StructureType.Kind.TUNNEL;
      }
    }
  }

  private static TypeDeck deck(StructureType.Kind kind) {
    return switch (kind) {
      case BRIDGE -> TypeDeck.section(new Name("deck_5"));
      case WALL -> TypeDeck.none();
      case TUNNEL -> TypeDeck.carried(5, 1);
    };
  }

  /// A level bed. A wall also needs ground that stands higher beside it, or its crest is at the bed
  /// and there is no wall.
  private static Ground ground(StructureType.Kind kind) {
    return kind == StructureType.Kind.WALL
        ? new TypeCells.Uneven((_, _) -> FLOOR, TypeCells.LINE, 0, false)
        : Ground.level(FLOOR);
  }

  static TypeLayout lay(Map<String, Element> types, String name, StructureLine line) {
    Element element = types.get(name);
    StructureType.Kind kind = kind(element);
    StructureType type = StructureType.read(TypeSite.problem(types), new Name(name), kind);
    return TypeLayout.lay(
        type,
        new TypeRequest(
            line, TypeSite.engine(), TypeSite.kit(), ground(kind), TypeSite.ROLES, deck(kind)));
  }

  /// The length a type is tried at, within its `max_span`.
  private static long length(String type) {
    return switch (type) {
      case "std_beam" -> 14;
      case "covered_bridge" -> 28;
      default -> 64;
    };
  }

  /// A line of that length which turns once, to the right.
  private static StructureLine curved(long length) {
    long leg = length * 5 / 8;
    long radius = Math.min(16, leg - 2);
    return TypeSite.line(
        List.of(new Position(0, 64, 0), new Position(leg, 64, 0), new Position(leg, 64, leg)),
        List.of(0L, radius, 0L));
  }

  private static void assertSaved(TypeLayout layout) {
    var inputs = SolvedExample.inputs();
    ByteBuffer file = SolvedWriter.write(1, inputs, null, layout.line(), List.of());
    List<org.assemblyengine.extension.api.Role> roles =
        List.of(
            SolvedExample.ROLES.get(0),
            SolvedExample.ROLES.get(1),
            SolvedExample.ROLES.get(2),
            SolvedExample.ROLES.get(4));
    try {
      Solved solved = Solved.read(file, roles, inputs, null);
      assertEquals(layout.line().sweep(), solved.line().sweep());
    } catch (LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
  }

  @Test
  void everyBuiltInTypeLaysOutOnAStraightAndACurvedLine() {
    Map<String, Element> types = builtIn();
    assertEquals(16, types.size());

    for (String name : types.keySet()) {
      for (StructureLine line : List.of(TypeSite.straight(length(name)), curved(length(name)))) {
        TypeLayout layout;
        try {
          layout = lay(types, name, line);
        } catch (Refusal refused) {
          throw new AssertionError(name + ": " + refused.stopped().summary(), refused);
        }
        assertFalse(
            layout.line().sweep().keys().stream().allMatch(key -> key.sections().isEmpty()), name);
        assertSaved(layout);
      }
    }
  }

  private static String told(LaidCells.Line line, long fromX, long toX) {
    Position from = line.from();
    Position to = line.to();
    return fromX
        + " "
        + from.y()
        + " "
        + from.z()
        + " to "
        + toX
        + " "
        + to.y()
        + " "
        + to.z()
        + " "
        + line.block();
  }

  private static final String MIRRORED =
      """
      bridge_type mirrored {
        guides = [
          { name = rib side = both across = 1 up = -6 up_middle = 2 wide = 2 deep = 2 part = rib },
          { name = edge side = both across = 1 },
          { name = lamp up = 6 from = 1/4 to = 3/4 part = chord }
        ]
        supports = [
          { part = pier every = 7 footing = footing cap = cap }
        ]
        braces = [
          { brace = hanger from = rib to = edge every = 4 step = 1/2 },
          { brace = hanger from = rib to = edge every = 4 step = -1/2 },
          { brace = web from = rib to = edge every = 5 where = above }
        ]
        slots = [
          { name = parapet follows = edge up = 1 every = 1 }
        ]
      }
      """;

  /// Laid along a straight line, what stands at a station stands as many stations from the end. A
  /// brace is compared by its ends: where its line passes halfway between two blocks, the Engine
  /// takes the one toward +x on either half of the structure.
  @Test
  void aSymmetricTypeOnAnOddAndAnEvenSpanIsMirrored() {
    Map<String, Element> types = TypeText.read(MIRRORED);
    for (long length : new long[] {24, 25, 30, 31}) {
      TypeLayout layout = lay(types, "mirrored", TypeSite.straight(length));
      var sweep = layout.line().sweep();
      var sections =
          new Form.Sweep(
              sweep.path(),
              sweep.radii(),
              sweep.laying(),
              sweep.profile(),
              sweep.slots(),
              sweep.keys(),
              List.of());
      Map<Position, String> cells = LaidCells.of(sections, length + 1);
      var lines = new TreeSet<String>();
      var mirrored = new TreeSet<String>();
      for (LaidCells.Line line : LaidCells.lines(sweep, length + 1)) {
        lines.add(told(line, line.from().x(), line.to().x()));
        mirrored.add(told(line, length - line.from().x(), length - line.to().x()));
      }
      assertEquals(lines, mirrored, "length " + length);
      assertTrue(lines.stream().anyMatch(line -> line.endsWith("test:hanger")));

      var odd = new TreeMap<String, String>();
      cells.forEach((at, block) -> {
        String turned = cells.get(new Position(length - at.x(), at.y(), at.z()));
        if (!block.equals(turned)) {
          odd.put(at.x() + " " + at.y() + " " + at.z(), block + " against " + turned);
        }
      });
      assertEquals(Map.of(), odd, "length " + length);

      for (List<SolvedSlotPoint> points : layout.line().pointLists()) {
        var forward = new TreeMap<String, Integer>();
        var back = new TreeMap<String, Integer>();
        for (SolvedSlotPoint point : points) {
          Position at = point.at();
          forward.put(at.x() + " " + at.y() + " " + at.z(), 1);
          back.put((length - at.x()) + " " + at.y() + " " + at.z(), 1);
        }
        assertEquals(forward, back, "length " + length);
      }
    }
  }
}
