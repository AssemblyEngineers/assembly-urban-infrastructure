package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.EngineSite.at;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;
import static urban_infrastructure.authoring.StructureType.Kind.TUNNEL;
import static urban_infrastructure.authoring.StructureType.Kind.WALL;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongBinaryOperator;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/// Single blocks of `sections` and drawn portals on lines that are not straight along an axis,
/// where two offsets can share a block and the Engine says which part has it. Lines start at the
/// origin at height 100.
final class TunnelLineTest {
  private static final Ground LOW = Ground.level(90);
  private static final Set<String> KEPT =
      Set.of(PartClasses.tag(PartClasses.DECK), PartClasses.tag(PartClasses.GUIDE));

  @ParameterizedTest
  @CsvSource({"48, 0", "48, 16", "48, 48"})
  void aSingleBlockTakesNoBlockOfTheDeckOrAGuide(long x, long z) {
    String members =
        """
        supports = [ { part = pier every = 8 } ]
        guides = [
          { name = rail side = both across = 2 up = 1 part = rail },
          { name = low side = both across = 1 },
          { name = high side = both across = 1 up = 1 }
        ]
        """;

    assertKept(
        "bridge_type",
        BRIDGE,
        members,
        "{ part = lamp follows = low }, " + "{ part = lamp follows = high }",
        EngineSite.straight(x, 0, z),
        TypeDeck.section(new Name("full_7")));
  }

  @ParameterizedTest
  @CsvSource({"48, 0", "48, 16", "48, 48"})
  void aSingleBlockTakesNoBlockOfAWallsFace(long x, long z) {
    String members =
        """
        part = stone top_height = 4
        guides = [ { name = g side = right across = 1 up = -1 } ]
        """;

    assertKept(
        "wall_type",
        WALL,
        members,
        "{ part = lamp follows = g }, { part = lamp follows = g up = -1 }",
        EngineSite.straight(x, 0, z),
        TypeDeck.none());
  }

  static Stream<Arguments> bent() {
    return Stream.of(
        Arguments.of("to 48, 3", EngineSite.straight(48, 0, 3)),
        Arguments.of("to 48, 12", EngineSite.straight(48, 0, 12)),
        Arguments.of("to 46, 12", EngineSite.straight(46, 0, 12)),
        Arguments.of("to 48, 30", EngineSite.straight(48, 0, 30)),
        Arguments.of("to 48, 24", EngineSite.straight(48, 0, 24)),
        Arguments.of("to 40, 40", EngineSite.straight(40, 0, 40)),
        Arguments.of("right, radius 12", EngineSite.turn(12, 1)),
        Arguments.of("left, radius 12", EngineSite.turn(12, -1)),
        Arguments.of("right, radius 40", EngineSite.turn(40, 1)),
        Arguments.of("left, radius 40", EngineSite.turn(40, -1)),
        Arguments.of("climbing slant", EngineSite.straight(48, 6, 12)));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("bent")
  void everyLightOfALitWallIsBuiltInTheWall(String name, StructureLine line) {
    for (String height : List.of("", "clear_height = 5")) {
      TypeLayout layout =
          tunnel(
              height
                  + " guides = [ { name = light side = both across = 1 up = 3 } ]"
                  + " sections = [ { part = lamp follows = light every = 8 } ]",
              line,
              LOW);
      Set<Position> lamps = named(blocks(layout), "test:lamp");
      Set<Position> space = Set.copyOf(layout.clear());
      Walk walk = walk(line);
      int want = 0;
      for (long station : Places.even(line.stations().size() - 1, 8, 1)) {
        long y = line.stations().get((int) station).y() + 4;
        for (int side : new int[] {-1, 1}) {
          List<Position> wall = walk.stretch(3L * side, (int) station);
          // A light has what is free of its own stretch, and only without any takes other blocks.
          long free =
              wall.stream().filter(cell -> !space.contains(at(cell.x(), y, cell.z()))).count();
          want += free == 0 ? wall.size() : (int) free;
          boolean lit =
              lamps.stream()
                  .anyMatch(lamp ->
                      lamp.y() == y
                          && wall.stream()
                              .anyMatch(cell ->
                                  Math.abs(cell.x() - lamp.x()) + Math.abs(cell.z() - lamp.z())
                                      <= 2));
          assertTrue(lit, height + " station " + station + " side " + side);
        }
      }
      int most = want;
      assertTrue(lamps.size() <= most, () -> lamps.size() + " lit blocks, at most " + most);
      Set<Position> innermost = innermost(line, walk);
      for (Position lamp : lamps) {
        assertFalse(space.contains(lamp), "in the clear space: " + lamp);
        assertTrue(
            EngineSite.beside(lamp).stream().anyMatch(space::contains) || innermost.contains(lamp),
            "out of the wall: " + lamp);
      }
    }
  }

  @ParameterizedTest
  @CsvSource({
    "48, 6, 0",
    "48, 16, 0",
    "48, 6, 20",
    "48, 6, 12",
    "48, 24, 24",
    "48, 30, 12",
    "40, 20, 40"
  })
  void everyLightOfALitRoofIsBuiltOnAClimb(long x, long rise, long z) {
    StructureLine line = EngineSite.straight(x, rise, z);

    TypeLayout layout =
        tunnel(
            "clear_height = 5 guides = [ { name = roof base = crown up = 1 } ]"
                + " sections = [ { part = lamp follows = roof } ]",
            line,
            LOW);

    Set<Position> lamps = named(blocks(layout), "test:lamp");
    Walk walk = walk(line);
    for (int station = 0; station < line.stations().size(); station++) {
      long roof = line.stations().get(station).y() + 6;
      boolean lit =
          walk.stretch(0, station).stream()
              .anyMatch(cell ->
                  lamps.contains(at(cell.x(), roof, cell.z()))
                      || lamps.contains(at(cell.x(), roof + 1, cell.z())));
      assertTrue(lit, "station " + station);
    }
    Set<Position> space = Set.copyOf(layout.clear());
    lamps.forEach(lamp -> assertFalse(space.contains(lamp), "in the clear space: " + lamp));
  }

  @Test
  void theFeetOfAPortalOnAClimbStartAtTheHeightOfTheirStation() {
    StructureLine line = EngineSite.straight(48, 8, 0);

    Map<Position, Part> blocks = blocks(tunnel("portal_section = gable", line, LOW));

    for (long x : new long[] {0, 48}) {
      long top = line.stations().get((int) x).y() + 3;
      for (long y = 91; y <= top; y++) {
        assertTrue(blocks.containsKey(at(x, y, 3)), "station " + x + " height " + y);
      }
      assertFalse(blocks.containsKey(at(x, 90, 3)), "station " + x);
    }
  }

  @Test
  void aCorniceOnAClimbIsCarriedByTheLiningAtBothMouths() {
    StructureLine line = EngineSite.straight(48, 8, 0);

    Map<Position, Part> blocks = blocks(tunnel("portal_section = cornice", line, LOW));

    for (long x : new long[] {0, 48}) {
      long row = line.stations().get((int) x).y() + 5;
      List<Long> heights =
          LongStream.rangeClosed(80, 130)
              .filter(y -> blocks.containsKey(at(x, y, 4)))
              .boxed()
              .toList();
      assertEquals(List.of(row), heights, "station " + x);
    }
  }

  @Test
  void aFootOnASlantGoesDownToTheBearingUnderEveryBlockOfItsStretch() {
    StructureLine line = EngineSite.straight(48, 0, 12);
    LongBinaryOperator bed = (x, z) -> 90 - 2 * Math.floorMod(x + z, 3);
    var uneven = new TypeCells.Uneven(bed, 90, 0, false);

    Map<Position, Part> blocks =
        blocks(tunnel("portal_section = gable portal_long = 31", line, uneven));

    Walk walk = walk(line);
    boolean long_ = false;
    for (int station = 0; station < line.stations().size(); station++) {
      for (long across : new long[] {-3, 3}) {
        List<Position> stretch = walk.stretch(across, station);
        long_ |= stretch.size() > 1;
        for (Position cell : stretch) {
          long foot = bed.applyAsLong(cell.x(), cell.z()) + 1;
          assertTrue(
              blocks.containsKey(at(cell.x(), foot, cell.z())),
              "station " + station + " offset " + across + " at " + cell.x() + ", " + cell.z());
        }
      }
    }
    assertTrue(long_, "no stretch of more than one block");
  }

  @Test
  void eachMouthOfALineThatTurnsDrawsItsPortalTheWayTheLineRunsThere() {
    StructureLine line = EngineSite.turn(12, 1);

    Map<Position, Part> blocks = blocks(tunnel("portal_section = vane", line, LOW));

    Position near = line.stations().getFirst();
    Position far = line.stations().getLast();
    assertEquals("test:turned_east_0_1", blocks.get(at(near.x(), 106, near.z())).content().block());
    assertEquals("test:turned_south_0_1", blocks.get(at(far.x(), 106, far.z())).content().block());
  }

  /// Lays a type without its `sections` and with them, and holds every block of a deck or a guide,
  /// which come before a section, to what it was. A wall's own rank is that of a deck.
  private static void assertKept(
      String word,
      StructureType.Kind kind,
      String members,
      String records,
      StructureLine line,
      TypeDeck deck) {
    Map<Position, Part> without =
        blocks(EngineSite.lay(word + " t {\n" + members + "}", kind, line, deck, LOW));
    Map<Position, Part> with =
        blocks(
            EngineSite.lay(
                word + " t {\n" + members + "sections = [ " + records + " ] }",
                kind,
                line,
                deck,
                LOW));

    List<Position> taken =
        without.entrySet().stream()
            .filter(block -> KEPT.contains(block.getValue().tag()))
            .map(Map.Entry::getKey)
            .filter(block -> !without.get(block).equals(with.get(block)))
            .toList();
    assertEquals(0, taken.size(), () -> "blocks taken, such as " + taken.getFirst());
    assertFalse(named(with, "test:lamp").isEmpty());
  }

  private static TypeLayout tunnel(String members, StructureLine line, Ground ground) {
    return EngineSite.lay(
        "tunnel_type t { clear_width = %d lining = [ { part = one } ] %s %s }"
            .formatted(
                members.contains("portal_section") ? 3 : 5,
                members.contains("portal_section") ? "clear_height = 3" : "portal_form = flush",
                members),
        TUNNEL,
        line,
        TypeDeck.none(),
        ground);
  }

  /// The blocks of the lining's columns beside a clear space 5 wide, at the lights' height.
  private static Set<Position> innermost(StructureLine line, Walk walk) {
    var blocks = new HashSet<Position>();
    for (int station = 0; station < line.stations().size(); station++) {
      long y = line.stations().get(station).y() + 4;
      for (long across : new long[] {-3, 3}) {
        walk.stretch(across, station).forEach(cell -> blocks.add(at(cell.x(), y, cell.z())));
      }
    }
    return blocks;
  }

  private static Walk walk(StructureLine line) {
    return Walk.of(line, forms -> EngineLowering.lower(EngineSite.BOX, forms), TypeSite.ROLES);
  }

  /// Every block that a layout sets, by its sweep or one by one.
  private static Map<Position, Part> blocks(TypeLayout layout) {
    var blocks = new HashMap<Position, Part>();
    EngineSite.lowered(layout.forms())
        .cells()
        .forEach((block, cell) -> blocks.put(block, cell.part().orElseThrow()));
    layout.cells().stream()
        .filter(cell -> cell.part() != null)
        .forEach(cell -> blocks.put(cell.at(), cell.part()));
    return blocks;
  }

  private static Set<Position> named(Map<Position, Part> blocks, String name) {
    return blocks.entrySet().stream()
        .filter(block -> block.getValue().content().block().equals(name))
        .map(Map.Entry::getKey)
        .collect(Collectors.toSet());
  }
}
