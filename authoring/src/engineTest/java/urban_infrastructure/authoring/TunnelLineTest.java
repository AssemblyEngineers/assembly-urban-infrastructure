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
import java.util.Optional;
import java.util.Set;
import java.util.function.LongBinaryOperator;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import urban_infrastructure.SolvedLine;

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

  @ParameterizedTest
  @CsvSource({"20, 5, 5", "48, 12, 12", "48, 6, 20", "40, 10, 40"})
  void everyLightAtFloorLevelBesideARoadThatClimbsIsBuilt(long x, long rise, long z) {
    StructureLine line = EngineSite.straight(x, rise, z);

    TypeLayout layout =
        EngineSite.lay(
            "tunnel_type t { clear_width = 5 clear_height = 5 portal_form = flush"
                + " lining = [ { part = one } ] guides = [ { name = g side = both across = 1 } ]"
                + " sections = [ { part = lamp follows = g every = 3 } ] }",
            TUNNEL,
            line,
            new TypeDeck.Carried(5, 1),
            LOW);

    Set<Position> lamps = named(blocks(layout), "test:lamp");
    Walk walk = walk(line);
    for (long station : Places.even(line.stations().size() - 1, 3, 1)) {
      long y = line.stations().get((int) station).y() + 1;
      for (long across : new long[] {-3, 3}) {
        List<Position> wall = walk.stretch(across, (int) station);
        assertTrue(
            lamps.stream()
                .anyMatch(lamp ->
                    lamp.y() == y
                        && wall.stream()
                            .anyMatch(cell ->
                                Math.abs(cell.x() - lamp.x()) + Math.abs(cell.z() - lamp.z())
                                    <= 1)),
            "station " + station + " offset " + across);
      }
    }
    Set<Position> taken = new HashSet<>(layout.clear());
    taken.addAll(EngineSite.hostDeck(line, 5, 1));
    lamps.forEach(lamp -> assertFalse(taken.contains(lamp), "on a block of another: " + lamp));
  }

  @Test
  void aLightThatARoadsDeckHasByItsOwnPlaceStaysTheDecks() {
    TypeLayout layout =
        EngineSite.lay(
            "tunnel_type t { clear_width = 5 clear_height = 5 portal_form = flush"
                + " lining = [ { part = one } ] guides = [ { name = g across = 1 up = -1 } ]"
                + " sections = [ { part = lamp follows = g every = 3 } ] }",
            TUNNEL,
            EngineSite.straight(24, 0, 0),
            new TypeDeck.Carried(5, 1),
            LOW);

    assertEquals(Set.of(), named(blocks(layout), "test:lamp"));
  }

  @ParameterizedTest
  @CsvSource({"headwall", "collar"})
  void aPortalClosesTheRowMissingBetweenItsWingAndTheLining(String form) {
    StructureLine line =
        EngineSite.part(
            List.of(at(6, 100, 384), at(88, 100, 412), at(130, 100, 392)),
            List.of(0L, 40L, 0L),
            39,
            115);
    String type =
        """
        tunnel_type t {
          clear_width = 7 clear_height = 7
          lining = [ { part = one }, { part = one where = roof } ]
          portal_form = %s portal = two
          rib = rib rib_every = 6
          guides = [ { name = roof base = crown up = 1 } ]
          sections = [ { part = lamp follows = roof every = 8 } ]
        }
        """
            .formatted(form);

    TypeLayout layout = builtAround(type, line, LOW);
    Map<Position, Part> cells = blocks(layout);
    var spec =
        StructureType.read(TypeSite.problem(TypeText.read(type)), new Name("t"), TUNNEL)
            .spec()
            .tunnel();
    var near =
        TunnelPortalCover.of(layout.mouths().getFirst(), spec, line, walk(line), Set.of(), 7);
    var far = TunnelPortalCover.of(layout.mouths().getLast(), spec, line, walk(line), Set.of(), 7);

    assertTrue(near.threshold().contains(at(37, 100, 392)));
    assertTrue(far.threshold().contains(at(96, 100, 410)));
    if (form.equals("headwall")) {
      assertTrue(
          near.wall().orElseThrow().stations().getFirst().columns().contains(at(37, 0, 390)));
    } else {
      assertTrue(near.wall().isEmpty());
    }

    for (long y = 100; y <= 108; y++) {
      assertEquals("test:two", cells.get(at(37, y, 390)).content().block());
    }
    for (long y = 91; y < 100; y++) {
      Position at = at(37, y, 390);
      if (form.equals("headwall")) {
        assertEquals("test:two", cells.get(at).content().block(), at.toString());
      } else {
        assertFalse(cells.containsKey(at), at.toString());
      }
    }
    for (Position p :
        List.of(at(35, 108, 394), at(95, 108, 408), at(38, 104, 391), at(37, 100, 392))) {
      assertTrue(cells.containsKey(p), p.toString());
      assertEquals("test:one", cells.get(p).content().block(), p.toString());
    }
    assertEquals("test:two", cells.get(at(96, 100, 410)).content().block());
    assertEquals("test:two", cells.get(at(96, 100, 411)).content().block());
    assertEquals("test:two", cells.get(at(35, 100, 392)).content().block());
    assertEquals("test:two", cells.get(at(33, 100, 398)).content().block());
    assertEquals("test:two", cells.get(at(33, 101, 398)).content().block());
    assertFalse(cells.containsKey(at(35, 109, 389)));
    assertEquals("test:two", cells.get(at(36, 109, 389)).content().block());
    for (long y : List.of(100L, 108L, 109L, 110L)) {
      assertTrue(cells.containsKey(at(34, y, 396)), "gap behind the front at height " + y);
    }
  }

  @Test
  void aSingleLayerCollarStaysInsideTheSiteAtTheFloor() {
    var line =
        EngineSite.part(
            List.of(at(6, 100, 384), at(88, 100, 412), at(130, 100, 392)),
            List.of(0L, 40L, 0L),
            39,
            115);
    var type =
        "tunnel_type t { clear_width = 7 clear_height = 7 portal = two "
            + "portal_form = collar lining = [{ part = one }] }";
    var bounds = new Box(at(-512, 100, -512), at(511, 319, 511));

    var layout = EngineSite.lay(type, TUNNEL, line, TypeDeck.none(), LOW);

    assertTrue(EngineLowering.lower(bounds, layout.forms()) instanceof Lowered);
    assertEquals("test:one", blocks(layout).get(at(34, 100, 396)).content().block());
    var deeper = type.replace("{ part = one }", "{ part = one }, { part = three where = floor }");
    var lined = EngineSite.lay(deeper, TUNNEL, line, TypeDeck.none(), LOW);
    assertEquals("test:three", blocks(lined).get(at(34, 99, 396)).content().block());
  }

  @ParameterizedTest
  @CsvSource({"headwall", "collar"})
  void bothMouthsMeetTheLiningBehindTheLastWalkedColumn(String form) {
    var line = EngineSite.part(List.of(at(0, 100, 0), at(-48, 100, 29)), List.of(0L, 0L), 11, 73);
    var type =
        """
        tunnel_type t {
          clear_width = 10 clear_height = 7 portal = two portal_form = %s
          lining = [{ part = one }, { part = three where = floor }]
        }
        """
            .formatted(form);

    var cells = blocks(EngineSite.lay(type, TUNNEL, line, TypeDeck.none(), LOW));

    for (Position column : List.of(at(-10, 100, 0), at(-43, 100, 31))) {
      assertEquals("test:one", cells.get(column).content().block());
      assertEquals("test:one", cells.get(at(column.x(), 108, column.z())).content().block());
    }
  }

  @Test
  void aStraightMouthLeavesTheSpaceUnderARiseEmpty() {
    var line =
        EngineSite.line(
            List.of(at(0, 100, 0), at(6, 101, 0), at(12, 100, 0), at(36, 100, 0)),
            List.of(0L, 0L, 0L, 0L));
    var type =
        EngineSite.builtIn("std_covered")
            .replace("clear_height = 7", "clear_height = 7 clear_width = 11");

    var cells =
        blocks(
            EngineSite.lay(
                type, TUNNEL, line, TypeDeck.none(), LOW, ShippedKitTest.shipped("plain_stone")));

    for (long z = -5; z <= 5; z++) {
      for (long x = 3; x <= 9; x++) {
        assertFalse(cells.containsKey(at(x, 99, z)));
        assertTrue(cells.containsKey(at(x, 100, z)));
      }
    }
  }

  @Test
  void theSillTakesOnlyTheFrontRowOfAnOwnFloor() {
    var line = EngineSite.straight(40, 0, 0);
    var type = "tunnel_type t { clear_width = 4 lining = [{ part = one }] portal = two }";

    var cells = blocks(EngineSite.lay(type, TUNNEL, line, TypeDeck.none(), LOW));

    for (long z = -1; z <= 2; z++) {
      for (long x : List.of(0L, 40L)) {
        assertEquals("test:two", cells.get(at(x, 100, z)).content().block());
        assertFalse(cells.containsKey(at(x, 101, z)));
      }
      for (long x : List.of(1L, 39L)) {
        assertEquals("test:one", cells.get(at(x, 100, z)).content().block());
      }
    }
  }

  @Test
  void aHeadwallNeedsRockUnderTheColumnBetweenOffsets() {
    StructureLine line =
        EngineSite.part(
            List.of(at(6, 100, 384), at(88, 100, 412), at(130, 100, 392)),
            List.of(0L, 40L, 0L),
            39,
            115);
    var ground = new TypeCells.Uneven((x, z) -> x == 37 && z == 390 ? 87 : 90, 90, 0, false);
    String type = "tunnel_type t { clear_width = 7 lining = [{ part = one }] portal = two }";

    Map<Position, Part> cells = blocks(builtAround(type, line, ground));

    assertEquals("test:two", cells.get(at(37, 88, 390)).content().block());
    assertFalse(cells.containsKey(at(37, 87, 390)));
  }

  @Test
  void aHeadwallNeedsRockUnderAColumnOfASquareFace() {
    StructureLine line =
        EngineSite.part(
            List.of(at(6, 100, 384), at(88, 100, 412), at(130, 100, 392)),
            List.of(0L, 40L, 0L),
            39,
            115);
    var ground = new TypeCells.Uneven((x, z) -> x == 33 && z == 388 ? 87 : 90, 90, 0, false);
    String type = "tunnel_type t { clear_width = 7 lining = [{ part = one }] portal = two }";

    TypeLayout layout = EngineSite.lay(type, TUNNEL, line, TypeDeck.none(), ground);
    Map<Position, Part> cells = blocks(layout);

    assertTrue(layout.mouths().getFirst().slant().orElseThrow().front().orElseThrow().square());
    assertEquals("test:two", cells.get(at(33, 88, 388)).content().block());
    assertFalse(cells.containsKey(at(33, 87, 388)));
  }

  @Test
  void onlyTheRibReplacesSweptLiningOnASlant() {
    TypeLayout layout =
        EngineSite.lay(
            "tunnel_type t { clear_width = 5 clear_height = 5 rib = rib rib_every = 4"
                + " lining = [ { part = one } ] }",
            TUNNEL,
            EngineSite.straight(48, 0, 12),
            TypeDeck.none(),
            LOW);

    var swept = EngineSite.lowered(List.of(layout.line().sweep())).cells();
    var finalCells = EngineSite.lowered(layout.forms()).cells();
    var saved = new HashSet<Position>();
    for (var cell : layout.cells()) {
      assertTrue(saved.add(cell.at()));
      if (swept.containsKey(cell.at())) {
        var original = swept.get(cell.at()).part().orElseThrow();
        assertEquals(TypeSite.ROLES.body(), original.role());
        assertEquals("test:one", original.content().block());
        assertEquals(TypeSite.ROLES.body(), cell.part().role());
        assertEquals(PartClasses.tag(PartClasses.RIB), cell.part().tag());
        assertEquals("test:rib", cell.part().content().block());
        assertEquals(cell.part().content(), finalCells.get(cell.at()).state());
      }
    }
    assertEquals(
        named(blocks(layout), "test:rib"),
        saved.stream()
            .filter(at -> finalCells.get(at).state().block().equals("test:rib"))
            .collect(Collectors.toSet()));
    swept.forEach((at, block) -> {
      if (!saved.contains(at)) {
        assertEquals(block.state(), finalCells.get(at).state());
      }
    });
  }

  static Stream<Arguments> walls() {
    String ribs = "rib = rib rib_every = 4 lining = [ { part = one } ]";
    String layers =
        "portal_form = headwall portal_up = 1 portal_out = 1 lining = [ { part = one }, { part = two } ]";
    return Stream.of(ribs, layers)
        .flatMap(members ->
            Stream.of(
                    Arguments.of(EngineSite.straight(25, 0, 19)),
                    Arguments.of(EngineSite.straight(48, 0, 12)),
                    Arguments.of(EngineSite.straight(46, 0, 12)),
                    Arguments.of(EngineSite.straight(40, 0, 40)),
                    Arguments.of(EngineSite.straight(48, 6, 12)),
                    Arguments.of(EngineSite.turn(12, 1)),
                    Arguments.of(EngineSite.turn(12, -1)))
                .map(line -> Arguments.of(members, line.get()[0])));
  }

  @ParameterizedTest
  @MethodSource("walls")
  void aLightChangesNoBlockButItsOwn(String members, StructureLine line) {
    String type =
        "tunnel_type t { clear_width = 5 clear_height = 5 "
            + members
            + " guides = [ { name = light side = both across = 1 up = 3 } ]";

    Map<Position, Part> without =
        blocks(EngineSite.lay(type + " }", TUNNEL, line, TypeDeck.none(), LOW));
    Map<Position, Part> with =
        blocks(
            EngineSite.lay(
                type + " sections = [ { part = lamp follows = light every = 8 } ] }",
                TUNNEL,
                line,
                TypeDeck.none(),
                LOW));

    Set<Position> lamps = named(with, "test:lamp");
    List<String> other =
        without.entrySet().stream()
            .filter(block -> !lamps.contains(block.getKey()))
            .filter(block ->
                !with.containsKey(block.getKey())
                    || !with.get(block.getKey()).content().equals(block.getValue().content()))
            .map(block -> block.getKey() + " was " + block.getValue().content().block())
            .toList();
    assertEquals(List.of(), other);
  }

  @Test
  void aSlotKeepsItsPlacesWhereALightStandsInItsWall() {
    String type =
        "tunnel_type t { clear_width = 5 clear_height = 5 portal_form = flush"
            + " lining = [ { part = one } ] guides = [ { name = wall side = both across = 1 up = 3 } ]"
            + " slots = [ { name = wall follows = wall across = -1 every = 4 } ]";
    StructureLine line = EngineSite.straight(48, 0, 12);

    var without = EngineSite.lay(type + " }", TUNNEL, line, TypeDeck.none(), LOW).line();
    var with =
        EngineSite.lay(
                type + " sections = [ { part = lamp follows = wall every = 8 } ] }",
                TUNNEL,
                line,
                TypeDeck.none(),
                LOW)
            .line();

    assertEquals(places(without), places(with));
  }

  private static List<List<String>> places(SolvedLine line) {
    return line.pointLists().stream()
        .map(points -> points.stream().map(point -> point.station() + " " + point.at()).toList())
        .toList();
  }

  @ParameterizedTest
  @CsvSource({"0", "2"})
  void aLightEndsInItsOwnWallWhereTheLineDoublesBack(long radius) {
    StructureLine line =
        EngineSite.line(
            List.of(at(0, 100, 0), at(14, 100, 8), at(-6, 100, -27)), List.of(0L, radius, 0L));

    Set<Position> lamps =
        named(
            blocks(
                tunnel(
                    "guides = [ { name = g side = both across = 1 up = 3 } ]"
                        + " sections = [ { part = lamp follows = g every = 8 } ]",
                    line,
                    LOW)),
            "test:lamp");

    // Every lit block is of the wall of a station that has a light, or the one outward of it.
    Walk walk = walk(line);
    var walls = new HashSet<Position>();
    for (long station : Places.even(line.stations().size() - 1, 8, 1)) {
      for (long across : new long[] {-3, 3}) {
        walk.stretch(across, (int) station).forEach(cell -> walls.add(at(cell.x(), 104, cell.z())));
      }
    }
    assertFalse(lamps.isEmpty());
    for (Position lamp : lamps) {
      assertTrue(
          walls.contains(lamp) || EngineSite.beside(lamp).stream().anyMatch(walls::contains),
          "out of its wall: " + lamp);
    }
  }

  @Test
  void aLightUnderTheFloorStaysUnderIt() {
    StructureLine line = EngineSite.straight(18, 4, 5);

    TypeLayout layout =
        tunnel(
            "guides = [ { name = g across = 2 up = -1 } ]"
                + " sections = [ { part = lamp follows = g every = 3 } ]",
            line,
            LOW);

    Set<Position> lamps = named(blocks(layout), "test:lamp");
    Walk walk = walk(line);
    for (long station : Places.even(line.stations().size() - 1, 3, 1)) {
      long y = line.stations().get((int) station).y();
      assertTrue(
          walk.stretch(2, (int) station).stream()
              .anyMatch(cell ->
                  lamps.contains(at(cell.x(), y, cell.z()))
                      || lamps.contains(at(cell.x(), y - 1, cell.z()))),
          "station " + station);
    }
    Set<Position> space = Set.copyOf(layout.clear());
    for (Position lamp : lamps) {
      assertFalse(
          space.stream()
              .anyMatch(
                  cell -> cell.x() == lamp.x() && cell.z() == lamp.z() && cell.y() < lamp.y()),
          "over the clear space: " + lamp);
    }
  }

  @Test
  void whereTwoLightsReachOneBlockTheOneWrittenFirstHasIt() {
    for (StructureLine line :
        List.of(EngineSite.straight(48, 0, 12), EngineSite.straight(40, 0, 40))) {
      TypeLayout layout =
          tunnel(
              "guides = [ { name = g side = both across = 1 up = 3 } ]"
                  + " sections = [ { part = lamp follows = g }, { part = glass follows = g } ]",
              line,
              LOW);

      assertEquals(Set.of(), named(blocks(layout), "test:glass"));
    }
  }

  @Test
  void aLightTakesNoCellOfABuiltGuideOutOfTheSweep() {
    String type =
        "tunnel_type t { clear_width = 5 clear_height = 5 portal_form = flush"
            + " lining = [ { part = one } ]"
            + " guides = [ { name = rail side = both across = 1 up = 3 part = rail },"
            + " { name = light side = both across = 1 up = 3 } ]";
    StructureLine line = EngineSite.straight(48, 0, 12);

    TypeLayout without = EngineSite.lay(type + " }", TUNNEL, line, TypeDeck.none(), LOW);
    TypeLayout with =
        EngineSite.lay(
            type + " sections = [ { part = lamp follows = light } ] }",
            TUNNEL,
            line,
            TypeDeck.none(),
            LOW);

    assertEquals(oneByOne(without, "test:rail"), oneByOne(with, "test:rail"));
  }

  /// The blocks of a name that a layout saves one by one, beside its sweep.
  private static Set<Position> oneByOne(TypeLayout layout, String name) {
    return layout.cells().stream()
        .filter(cell -> cell.part() != null && cell.part().content().block().equals(name))
        .map(cell -> cell.at())
        .collect(Collectors.toSet());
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

  /// Lays a tunnel with built blocks all round, so that neither shape of a front has room and both
  /// mouths keep the front that follows the stations.
  private static TypeLayout builtAround(String source, StructureLine line, Ground ground) {
    var types = TypeText.read(source);
    var name = new Name(types.keySet().iterator().next());
    var room =
        new TunnelRoom(
            Optional.empty(),
            List.of(),
            new TunnelNeighbors(List.of()),
            _ -> true,
            _ -> false,
            Set.of());
    TypeLayout layout =
        TypeLayout.lay(
            StructureType.read(TypeSite.problem(types), name, TUNNEL),
            new TypeRequest(
                line,
                forms -> EngineLowering.lower(EngineSite.BOX, forms),
                TypeSite.kit(),
                ground,
                TypeSite.ROLES,
                TypeDeck.none()),
            TunnelEnds.BOTH,
            room);
    for (TunnelMouth mouth : layout.mouths()) {
      assertEquals(Optional.empty(), mouth.slant().orElseThrow().front());
    }
    return layout;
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

  /// Every block that a layout sets, by its sweep or one by one, as the Engine gives them.
  private static Map<Position, Part> blocks(TypeLayout layout) {
    var blocks = new HashMap<Position, Part>();
    EngineSite.lowered(layout.forms())
        .cells()
        .forEach((block, cell) -> blocks.put(block, cell.part().orElseThrow()));
    return blocks;
  }

  private static Set<Position> named(Map<Position, Part> blocks, String name) {
    return blocks.entrySet().stream()
        .filter(block -> block.getValue().content().block().equals(name))
        .map(Map.Entry::getKey)
        .collect(Collectors.toSet());
  }
}
