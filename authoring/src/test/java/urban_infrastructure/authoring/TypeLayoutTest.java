package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Refusal;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedSlotPoint;

/// Lays types out whole, with the built-in types of the library, the three of
/// `fixture/bay/types.ae` and a type of each rule.
final class TypeLayoutTest {
  private static final long FLOOR = 40;

  /// The built-in types that lay a structure out and the three of the fixture, by name. A lock, a
  /// culvert and a weir lay their own cells, and their tests solve `std_lock`, `std_culvert` and
  /// `std_weir`.
  static Map<String, Element> builtIn() {
    var types = new LinkedHashMap<>(TypeText.read(TypeSources.all()));
    types.remove("std_culvert");
    types.remove("std_lock");
    types.remove("std_weir");
    return types;
  }

  static StructureType.Kind kind(Element type) {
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

  /// A wall needs a top above the ground it stands in, which on a level bed it has only as a height
  /// of its own.
  static TypeRequest.Choices choices(StructureType.Kind kind) {
    return kind == StructureType.Kind.WALL
        ? new TypeRequest.Choices(
            OptionalLong.empty(),
            Optional.empty(),
            OptionalLong.empty(),
            OptionalLong.of(4),
            OptionalLong.empty(),
            Optional.empty())
        : TypeRequest.Choices.none();
  }

  static TypeLayout lay(Map<String, Element> types, String name, StructureLine line) {
    return lay(types, name, line, deck(kind(types.get(name))));
  }

  private static TypeLayout lay(
      Map<String, Element> types, String name, StructureLine line, TypeDeck deck) {
    StructureType.Kind kind = kind(types.get(name));
    StructureType type = StructureType.read(TypeSite.problem(types), new Name(name), kind);
    return TypeLayout.lay(
        type,
        new TypeRequest(
            line,
            TypeSite.engine(),
            TypeSite.kit(),
            Ground.level(FLOOR),
            TypeSite.ROLES,
            deck,
            choices(kind)));
  }

  /// The length a type is tried at, within its `max_span`.
  static long length(String type) {
    return switch (type) {
      case "std_beam" -> 14;
      case "covered_bridge" -> 28;
      default -> 64;
    };
  }

  /// A line of that length which turns once, to the right.
  static StructureLine curved(long length) {
    long leg = length * 5 / 8;
    long radius = Math.min(16, leg - 2);
    return TypeSite.line(
        List.of(new Position(0, 64, 0), new Position(leg, 64, 0), new Position(leg, 64, leg)),
        List.of(0L, radius, 0L));
  }

  /// Straight lines that do not run along an axis, about as long as the straight one.
  static List<StructureLine> slants(long length) {
    var lines = new ArrayList<StructureLine>();
    for (long[] end : new long[][] {{3, 1}, {2, 2}, {-1, -3}}) {
      var to = new Position(end[0] * length / 4, 64, end[1] * length / 4);
      lines.add(TypeSite.line(List.of(new Position(0, 64, 0), to), List.of(0L, 0L)));
    }
    return lines;
  }

  private static void assertSaved(TypeLayout layout) {
    var inputs = SolvedExample.inputs();
    ByteBuffer file =
        SolvedWriter.write(1, inputs, null, layout.line(), layout.cells(), layout.carried());
    List<org.assemblyengine.extension.api.Role> roles =
        List.of(
            SolvedExample.ROLES.get(0),
            SolvedExample.ROLES.get(1),
            SolvedExample.ROLES.get(2),
            SolvedExample.ROLES.get(4));
    try {
      Solved solved = Solved.read(file, roles, inputs, null);
      assertEquals(layout.line().sweep(), solved.line().sweep());
      assertEquals(told(layout.cells()), told(solved.cells()));
    } catch (LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
  }

  /// The decks a type is tried with: a bridge's own and a carried one, a tunnel's carried one, and
  /// none for a wall. A type for a conduit is narrower than a road and is tried at its own width.
  private static List<TypeDeck> decks(Element type) {
    StructureType.Kind kind = kind(type);
    Name width = new Name("clear_width");
    return switch (kind) {
      case BRIDGE -> List.of(deck(kind), TypeDeck.carried(5, 1));
      case TUNNEL ->
          List.of(type.has(width) ? TypeDeck.carried(type.integer(width), 1) : deck(kind));
      case WALL -> List.of(deck(kind));
    };
  }

  private static void assertLaysOut(
      Map<String, Element> types, String name, StructureLine line, TypeDeck deck) {
    String told = name + " " + line.corners() + " " + deck;
    TypeLayout layout;
    try {
      layout = lay(types, name, line, deck);
    } catch (Refusal refused) {
      throw new AssertionError(told + ": " + refused.stopped().summary(), refused);
    }
    assertFalse(
        layout.line().sweep().keys().stream().allMatch(key -> key.sections().isEmpty()), told);
    assertSaved(layout);
  }

  private static Set<String> told(List<SolvedCell> cells) {
    return cells.stream()
        .map(cell -> cell.at() + " " + cell.expected() + " " + cell.part())
        .collect(Collectors.toSet());
  }

  /// No layout the tests make is near the limit, so only this notices a change of it.
  @Test
  void aSuspensionBridgeSpansAtMost512Stations() {
    assertEquals(512, builtIn().get("std_suspension").integer(new Name("max_span")));
  }

  @Test
  void everyBuiltInTypeLaysOutOnAStraightAndACurvedLine() {
    Map<String, Element> types = builtIn();
    assertEquals(19, types.size());

    for (String name : types.keySet()) {
      var lines = new ArrayList<>(slants(length(name)));
      lines.add(TypeSite.straight(length(name)));
      lines.add(curved(length(name)));
      for (StructureLine line : lines) {
        for (TypeDeck deck : decks(types.get(name))) {
          assertLaysOut(types, name, line, deck);
        }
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
