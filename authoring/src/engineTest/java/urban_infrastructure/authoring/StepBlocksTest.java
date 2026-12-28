package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.EngineSite.at;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import earthworks.authoring.Refusal;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.LoweringRefused;
import org.assemblyengine.engine.core.Outcome;
import org.assemblyengine.engine.kit.KitReader;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.engine.plan.lower.KitView;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/// What stands at the edge of a step of a bridge's own deck, read from the blocks that the Engine
/// lowers.
final class StepBlocksTest {
  private static final Ground GROUND = Ground.level(20);

  private static final Map<String, String> CURBS =
      Map.of(
          "plain_stone", "minecraft:polished_andesite_slab",
          "modern_concrete", "minecraft:smooth_stone_slab");

  private static final Map<String, String> STEPS =
      Map.of(
          "plain_stone", "minecraft:polished_andesite",
          "modern_concrete", "minecraft:smooth_stone_slab");

  /// A line of each way a deck can step.
  private static Map<String, StructureLine> climbing() {
    var lines = new TreeMap<String, StructureLine>();
    lines.put("up", EngineSite.straight(30, 5, 0));
    lines.put("down", EngineSite.straight(30, -5, 0));
    lines.put("slant", EngineSite.straight(30, 5, 17));
    lines.put("diagonal", EngineSite.straight(24, 5, 24));
    lines.put("hump", path(List.of(at(0, 100, 0), at(18, 103, 0), at(36, 100, 0)), 0));
    lines.put("dip", path(List.of(at(0, 103, 0), at(18, 100, 0), at(36, 103, 0)), 0));
    lines.put("bend", path(List.of(at(0, 100, 0), at(30, 105, 0), at(30, 110, 30)), 8));
    lines.put("tight", path(List.of(at(0, 100, 0), at(24, 104, 0), at(24, 108, -24)), 1));
    lines.put("sharp", path(List.of(at(0, 100, 0), at(30, 105, 0), at(30, 110, 30)), 0));
    return lines;
  }

  private static StructureLine path(List<Position> corners, long radius) {
    var radii = new ArrayList<Long>();
    for (int i = 0; i < corners.size(); i++) {
      radii.add(i > 0 && i < corners.size() - 1 ? radius : 0L);
    }
    return EngineSite.line(corners, radii);
  }

  @ParameterizedTest
  @ValueSource(strings = {"plain_stone", "modern_concrete"})
  void noEdgeColumnOfAStepIsOpenUnderItself(String name) {
    var faults = new ArrayList<String>();
    climbing()
        .forEach((which, line) -> {
          for (long width : new long[] {5, 9}) {
            Built built = build(line, width, ShippedKitTest.shipped(name), 1);
            List<Position> open = built.open(CURBS.get(name), "top");
            if (!open.isEmpty()) {
              faults.add(which + " " + width + " wide: open at " + open);
            }
            if (built.stepColumns() == 0) {
              faults.add(which + " " + width + " wide has no step");
            }
          }
        });
    assertEquals(List.of(), faults);
  }

  @ParameterizedTest
  @ValueSource(strings = {"plain_stone", "modern_concrete"})
  void onlyCurbsOnTheUpperSideOfAStepChange(String name) {
    Kit without = variant(name, "curb_step", null);
    climbing()
        .forEach((which, line) -> {
          Built before = build(line, 7, without, 1);
          Built after = build(line, 7, ShippedKitTest.shipped(name), 1);

          assertEquals(before.cells.keySet(), after.cells.keySet(), which);
          var changed = new ArrayList<Position>();
          after.cells.forEach((where, cell) -> {
            if (!cell.state().equals(before.cells.get(where).state())) {
              assertTrue(before.is(where, CURBS.get(name), "top"), which + " " + where);
              assertEquals(STEPS.get(name), cell.state().block(), which + " " + where);
              assertTrue(before.overStep(where), which + " " + where);
              changed.add(where);
            }
          });
          assertFalse(changed.isEmpty(), which);
        });
  }

  @Test
  void onlyTopSlabsDirectlyOverLegsDoubleAndLoseTheirWater() {
    String type = EngineSite.builtIn("std_bents").replace(" cap = cap cap_deep = 2", "");
    Kit kit =
        variant(
            "plain_stone",
            "curb",
            "curb = \"minecraft:smooth_stone_slab[type=top,waterlogged=true]\"");
    Built built = build(type, EngineSite.straight(30, 0, 0), 5, kit, 1);

    int contacts = 0;
    for (var entry : built.cells.entrySet()) {
      var state = entry.getValue().state();
      if (!state.block().equals("minecraft:smooth_stone_slab")) {
        continue;
      }
      Position at = entry.getKey();
      LoweredCell below = built.cells.get(new Position(at.x(), at.y() - 1, at.z()));
      if (below == null) {
        assertEquals("top", state.properties().get("type"), at.toString());
        assertEquals("true", state.properties().get("waterlogged"), at.toString());
      } else {
        assertEquals("minecraft:stone_bricks", below.state().block(), at.toString());
        assertEquals("double", state.properties().get("type"), at.toString());
        assertEquals("false", state.properties().get("waterlogged"), at.toString());
        contacts++;
      }
    }
    assertTrue(contacts > 0);
  }

  @Test
  void aBlockWithoutADoubleFormStaysAsItWas() {
    var types = TypeText.read(EngineSite.builtIn("std_bents"));
    var type = StructureType.read(TypeSite.problem(types), new Name("std_bents"), BRIDGE);
    Kit kit = ShippedKitTest.shipped("plain_stone");
    var request =
        new TypeRequest(
            EngineSite.straight(30, 0, 0),
            forms -> {
              if (forms.size() == 1
                  && forms.getFirst() instanceof Form.Cells cells
                  && cells.parts().values().stream()
                      .anyMatch(part -> part.content().property("type", "").equals("double"))) {
                return new LoweringRefused(List.of("invalid state"));
              }
              return EngineLowering.lower(EngineSite.BOX, forms);
            },
            kit,
            GROUND,
            TypeSite.ROLES,
            TypeDeck.section(new Name("deck_5")));

    var layout = TypeLayout.lay(type, request);

    var cells = EngineSite.lowered(layout.forms()).cells();
    assertTrue(
        cells.values().stream()
            .filter(cell -> cell.state().block().equals(CURBS.get("plain_stone")))
            .allMatch(cell -> cell.state().property("type", "").equals("top")));
  }

  @Test
  void bottomSlabsAndStairsOverCapsStayAsWritten() {
    for (String block :
        List.of(
            "minecraft:smooth_stone_slab[type=bottom]",
            "minecraft:stone_brick_stairs[half=top,facing=east]")) {
      Kit kit = variant("plain_stone", "curb", "curb = \"" + block + "\"");
      Built built =
          build(EngineSite.builtIn("std_bents"), EngineSite.straight(30, 0, 0), 5, kit, 1);

      assertTrue(
          built.cells.entrySet().stream()
              .filter(entry -> Math.abs(entry.getKey().z()) == 2 && entry.getKey().y() == 100)
              .allMatch(entry -> entry.getValue().state().equals(kit.role(new Name("curb")))),
          block);
    }
  }

  @Test
  void aLevelDeckAndAKitWithoutAStepRoleAreLaidAsBefore() {
    Kit without = variant("plain_stone", "curb_step", null);
    StructureLine level = EngineSite.straight(30, 0, 17);

    Built flat = build(level, 7, ShippedKitTest.shipped("plain_stone"), 1);
    Built climbs = build(EngineSite.straight(30, 5, 0), 7, without, 1);

    assertEquals(build(level, 7, without, 1).saved(), flat.saved());
    assertTrue(
        climbs.cells.values().stream()
            .noneMatch(cell -> cell.state().block().equals(STEPS.get("plain_stone"))));
    assertFalse(climbs.open(CURBS.get("plain_stone"), "top").isEmpty());
  }

  /// Over a step of two blocks the joining cell above the lower curb is open under itself as well,
  /// and the one level with it is not.
  @Test
  void aTallerStepChangesEveryCurbAboveTheLowerOne() {
    StructureLine steep = EngineSite.straight(8, 12, 0);

    Built built = build(steep, 7, ShippedKitTest.shipped("plain_stone"), 2);

    assertEquals(List.of(), built.open(CURBS.get("plain_stone"), "top"));
    var levels = new ArrayList<Long>();
    built.cells.forEach((where, cell) -> {
      if (cell.state().block().equals(STEPS.get("plain_stone"))
          && where.x() == 3
          && where.z() == 3) {
        levels.add(built.surface(where) - where.y());
      }
    });
    levels.sort(null);
    assertEquals(List.of(0L, 1L), levels, "the own cell and the joining cell over the lower curb");
  }

  @Test
  void anyRoleOfTheDeckCanHaveOne() {
    String rail = "minecraft:stone_bricks";
    Kit kit = variant("plain_stone", "curb_step", "parapet_step = \"" + rail + "\"");
    StructureLine line = EngineSite.straight(30, 5, 0);

    Built built = build(line, 7, kit, 1);

    var rails = new ArrayList<Position>();
    built.cells.forEach((where, cell) -> {
      boolean over = built.surface(where) + 1 == where.y();
      if (over && Math.abs(where.z()) == 3) {
        boolean stepped = built.lowerBeside(where).isPresent();
        assertEquals(
            stepped ? rail : "minecraft:stone_brick_wall", cell.state().block(), where.toString());
        if (stepped) {
          rails.add(where);
        }
      }
    });
    assertEquals(2 * 5, rails.size());
  }

  /// Two roles of one block are told apart by the cells of the section, not by their state. A
  /// parapet two blocks high changes in both rows over a step, and in neither where the deck is
  /// level.
  @Test
  void aRoleInSeveralRowsChangesOnlyInTheColumnsOfAStep() {
    String rail = "minecraft:glowstone";
    String drawn = "at = [3, 1]\n  rows = [\n    \"p.....p\",\n    \"cdddddc\"";
    Kit kit =
        read(
            text("plain_stone")
                .replace("curb_step = ", "parapet_step = \"" + rail + "\"\n    curb_step = ")
                .replace(drawn, drawn.replace("1]", "2]").replace("[\n", "[\n    \"p.....p\",\n")));

    Built built = build(EngineSite.straight(30, 5, 0), 7, kit, 1);

    var rails =
        built.cells.entrySet().stream()
            .filter(cell -> Math.abs(cell.getKey().z()) == 3)
            .filter(cell -> cell.getValue().state().block().equals(rail))
            .map(Map.Entry::getKey)
            .toList();
    assertEquals(4 * 5, rails.size());
    assertTrue(rails.stream().allMatch(at -> built.lowerBeside(at).isPresent()), rails.toString());
  }

  @Test
  void aStepRoleOfARoleWhoseBlockAnotherHasChangesOnlyItsOwnCells() {
    Kit kit = variant("plain_stone", "curb", "curb = \"minecraft:stone_bricks\"");
    StructureLine line = EngineSite.straight(30, 5, 0);

    Built built = build(line, 7, kit, 1);

    var changed = new ArrayList<Position>();
    built.cells.forEach((where, cell) -> {
      if (cell.state().block().equals(STEPS.get("plain_stone"))) {
        assertEquals(3, Math.abs(where.z()), where.toString());
        assertTrue(built.lowerBeside(where).isPresent(), where.toString());
        changed.add(where);
      }
    });
    assertEquals(2 * 5, changed.size());
  }

  /// A tight, steep turn where a step may be of two blocks leaves a column beside the joining cells
  /// with a surface block over and under them and none level with them. That column's deck is the
  /// higher block, so no step is there.
  @Test
  void aColumnIsReadAtTheHighestBlockOfItsDeck() {
    StructureLine winding =
        EngineSite.line(
            List.of(at(0, 100, 0), at(0, 128, -26), at(35, 121, -9), at(45, 132, 12)),
            List.of(0L, 12L, 1L, 0L));

    Built built = build(winding, 5, ShippedKitTest.shipped("modern_concrete"), 2);
    Built plain = build(winding, 5, variant("modern_concrete", "curb_step", null), 2);

    var stepped =
        built.cells.entrySet().stream()
            .filter(cell -> "double".equals(cell.getValue().state().properties().get("type")))
            .map(Map.Entry::getKey)
            .filter(at -> plain.is(at, CURBS.get("modern_concrete"), "top"))
            .toList();
    assertFalse(stepped.isEmpty());
    assertEquals(List.of(), stepped.stream().filter(at -> !plain.overStep(at)).toList());
  }

  @ParameterizedTest
  @ValueSource(strings = {"plain_stone", "modern_concrete"})
  void aStraightSlantKeepsItsOriginalCurbs(String name) {
    var line = path(List.of(at(52, 100, 18), at(88, 104, 36)), 0);
    Built built = build(line, 5, ShippedKitTest.shipped(name), 1);

    assertTrue(built.is(at(66, 102, 27), CURBS.get(name), "top"));
    assertTrue(built.is(at(84, 104, 36), CURBS.get(name), "top"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"plain_stone", "modern_concrete"})
  void closesOnlyTheUpperCurbWhereTwoStationsShareAColumn(String name) {
    var line =
        path(List.of(at(8, 108, 216), at(70, 118, 216), at(70, 124, 256), at(162, 139, 256)), 16);
    Built plain = build(line, 9, variant(name, "curb_step", null), 1);
    Built stepped = build(line, 9, ShippedKitTest.shipped(name), 1);
    List<Position> contacts =
        List.of(
            at(58, 117, 221),
            at(59, 117, 221),
            at(62, 117, 213),
            at(65, 120, 229),
            at(73, 120, 225),
            at(73, 120, 226),
            at(79, 126, 259),
            at(80, 126, 259),
            at(83, 126, 251));

    for (Position upper : contacts) {
      Position lower = new Position(upper.x(), upper.y() - 1, upper.z());
      assertTrue(plain.is(upper, CURBS.get(name), "top"), upper.toString());
      assertTrue(stepped.is(lower, CURBS.get(name), "top"), lower.toString());
      assertStep(stepped, upper, name);
    }
  }

  /// The modern concrete curb and its step share a block ID. Only the step is double.
  private static void assertStep(Built stepped, Position upper, String name) {
    assertEquals(STEPS.get(name), stepped.cells.get(upper).state().block(), upper.toString());
    if (name.equals("modern_concrete")) {
      assertTrue(stepped.is(upper, STEPS.get(name), "double"), upper.toString());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"plain_stone", "modern_concrete"})
  void aClimbingUTurnClosesSharedColumnsButKeepsItsSecondCourse(String name) {
    var line = path(List.of(at(0, 100, 0), at(32, 105, 0), at(32, 109, 24), at(0, 114, 24)), 8);
    Built plain = build(line, 5, variant(name, "curb_step", null), 1);
    Built stepped = build(line, 5, ShippedKitTest.shipped(name), 1);
    String thick = text(name).replace("\"cdddc\"", "\"cdddc\",\n    \"cdddc\"");
    Built twoRows = build(line, 5, read(thick), 1);

    var shared =
        plain.cells.keySet().stream()
            .filter(at -> plain.is(at, CURBS.get(name), "top"))
            .filter(at -> plain.lowerBeside(at).isEmpty() && plain.surfaceBelow(at))
            .toList();
    assertFalse(shared.isEmpty());
    for (Position upper : shared) {
      assertStep(stepped, upper, name);
    }
    // Both courses are top slabs on the level stretch after the first rise.
    assertTrue(twoRows.is(at(8, 101, 2), CURBS.get(name), "top"));
    assertTrue(twoRows.is(at(8, 100, 2), CURBS.get(name), "top"));
  }

  /// A fascia and a body are courses under the surface, so the deck that a block of them belongs to
  /// lies over it. A top slab of the fascia beside a lower deck would leave half a block of air.
  @Test
  void aCourseUnderTheSurfaceChangesInTheColumnsOfAStep() {
    Kit kit = read(thick(text("plain_stone")));
    var lines =
        List.of(
            path(List.of(at(0, 100, 0), at(36, 106, 0)), 0),
            path(List.of(at(0, 100, 0), at(24, 104, 0), at(24, 110, 32)), 6));

    for (StructureLine line : lines) {
      Built built = build(line, 5, kit, 1);

      var changed = new TreeSet<String>();
      built.cells.forEach((where, cell) -> {
        String block = cell.state().block();
        if (block.equals("minecraft:smooth_stone") || block.equals("minecraft:glowstone")) {
          assertTrue(built.lowerBeside(where).isPresent(), where.toString());
          changed.add(block);
        } else if (built.is(where, "minecraft:smooth_stone_slab", "top")) {
          OptionalLong lower = built.lowerBeside(where);
          assertTrue(lower.isEmpty() || where.y() < lower.getAsLong(), where.toString());
        }
      });
      assertEquals(Set.of("minecraft:smooth_stone", "minecraft:glowstone"), changed);
    }
  }

  /// With steps of two blocks the cells that join a fascia hang two rows under their deck, and the
  /// lowest of them stands over the fascia of the lower column.
  @Test
  void aCellThatJoinsACourseUnderATallerStepChangesToo() {
    Built built = build(EngineSite.straight(16, 32, 0), 5, read(thick(text("plain_stone"))), 2);

    assertTrue(built.stepColumns() > 0);
    assertEquals(List.of(), built.slabsOverALowerDeck("minecraft:smooth_stone_slab"));
  }

  /// A curb drawn on the deck and again under it. Its lowest row says which surface the lower one
  /// belongs to, the one over it.
  @Test
  void aRoleDrawnInTwoRowsIsReadFromItsLowestOne() {
    String deck = "\"p...p\",\n    \"cdddc\"";
    Kit kit = read(text("plain_stone").replace(deck, "\"c...c\",\n    \"ddddd\",\n    \"c...c\""));

    Built built = build(EngineSite.straight(30, 5, 0), 5, kit, 1);

    assertEquals(List.of(), built.slabsOverALowerDeck("minecraft:polished_andesite_slab"));
  }

  /// The blocks of a deck with a gap are those of the deck without it. Each of these put a step
  /// block where the other deck has none while the step blocks were placed on the cut deck.
  @Test
  void aGapPutsNoStepBlockWhereTheDeckWithoutItHasNone() {
    String truss = EngineSite.builtIn("std_truss");
    var wide =
        EngineSite.line(
            List.of(at(10, 100, 60), at(37, 108, 46), at(52, 111, 36), at(60, 114, 19)),
            List.of(0L, 3L, 3L, 0L));
    String plain = text("plain_stone");

    assertStepsOfTheDeckWithoutTheGap(
        truss,
        EngineSite.line(
            List.of(at(20, 100, 40), at(45, 105, 29), at(52, 103, 45)), List.of(0L, 3L, 0L)),
        5,
        text("modern_concrete"),
        1,
        new TypeRequest.Gap(13, 14));
    var sixteen = new TypeRequest.Gap(16, 19);
    assertStepsOfTheDeckWithoutTheGap(truss, wide, 9, plain, 1, sixteen);
    // The curb of the block of the deck, so that only the role tells the two apart.
    String alike = plain.replaceFirst("(?m)^ *curb = .*", "    curb = \"minecraft:stone_bricks\"");
    assertStepsOfTheDeckWithoutTheGap(truss, wide, 9, alike, 1, sixteen);
    assertStepsOfTheDeckWithoutTheGap(
        EngineSite.builtIn("std_piers"),
        EngineSite.line(
            List.of(at(60, 110, 30), at(49, 104, 50), at(27, 109, 38), at(14, 102, 23)),
            List.of(0L, 3L, 0L, 0L)),
        5,
        thick(plain),
        1,
        new TypeRequest.Gap(8, 9));
    assertStepsOfTheDeckWithoutTheGap(
        EngineSite.builtIn("std_arch"),
        EngineSite.line(
            List.of(at(0, 100, 0), at(13, 121, 28), at(-3, 100, 35), at(-20, 110, 29)),
            List.of(0L, 3L, 6L, 0L)),
        5,
        tall(plain),
        2,
        new TypeRequest.Gap(16, 18));
  }

  /// Where two stations share a block, the deck with a gap can have it of the other one, and the
  /// Engine takes the higher of the two tags over a cell saved there.
  @Test
  void aGapKeepsAStepBlockThatTwoStationsShare() {
    assertStepsOfTheDeckWithoutTheGap(
        EngineSite.builtIn("std_piers"),
        EngineSite.line(List.of(at(0, 100, 0), at(-19, 106, 15)), List.of(0L, 0L)),
        5,
        text("plain_stone"),
        1,
        new TypeRequest.Gap(18, 19));
  }

  /// Holds that the step roles of a kit change no block of a deck with a gap that they do not
  /// change so in the deck without it, among the blocks that are alike in both without step roles.
  private static void assertStepsOfTheDeckWithoutTheGap(
      String source,
      StructureLine line,
      long width,
      String text,
      long maxStep,
      TypeRequest.Gap gap) {
    Kit kit = read(text);
    Kit without = read(text.replaceAll("(?m)^ *[a-z]+_step = .*\n", ""));
    Built whole = build(source, line, width, kit, maxStep);
    Built bare = build(source, line, width, without, maxStep);
    Built gapped = build(source, line, width, kit, maxStep, List.of(gap));
    Built gappedBare = build(source, line, width, without, maxStep, List.of(gap));

    var unlike = new ArrayList<Position>();
    var stepped = new ArrayList<Position>();
    gappedBare.cells.forEach((where, cell) -> {
      LoweredCell other = bare.cells.get(where);
      if (DeckGaps.deck(cell) && other != null && other.state().equals(cell.state())) {
        var placed = gapped.cells.get(where).state();
        if (!placed.equals(whole.cells.get(where).state())) {
          unlike.add(where);
        }
        if (!placed.equals(cell.state())) {
          stepped.add(where);
        }
      }
    });
    assertEquals(List.of(), unlike, source);
    assertFalse(stepped.isEmpty(), source);
  }

  /// A level leg, a climb and a level leg that passes over the first one, as many blocks up as
  /// `max_step` allows a step to be. Both decks are level about the crossing, and each is a pass of
  /// the line and not a step of the other. Where the passes are fewer blocks apart than the deck is
  /// half as wide, the station nearest a column of the lower deck in a straight line is one of the
  /// upper pass.
  @ParameterizedTest
  @CsvSource({"8, 5", "3, 9"})
  void aDeckOfAnotherPassIsNoStep(long apart, long width) {
    String text = text("plain_stone");
    if (width == 5) {
      text = thick(text);
    }
    Kit kit = read(text);
    Kit without = read(text.replaceAll("(?m)^ *[a-z]+_step = .*\n", ""));
    StructureLine over =
        path(
            List.of(
                at(0, 100, 0),
                at(40, 100, 0),
                at(40, 100 + apart, 35),
                at(20, 100 + apart, 35),
                at(20, 100 + apart, -30)),
            0);

    Built before = build(over, width, without, apart);
    Built after = build(over, width, kit, apart);

    var changed =
        after.cells.entrySet().stream()
            .filter(
                cell -> !cell.getValue().state().equals(before.cells.get(cell.getKey()).state()))
            .map(Map.Entry::getKey)
            .toList();
    assertFalse(changed.isEmpty());
    assertEquals(
        List.of(),
        changed.stream()
            .filter(at -> Math.abs(at.x() - 20) <= 8 && Math.abs(at.z()) <= 8)
            .toList());
  }

  /// A climb with a level leg passing over it. A column beside the lower pass can hold the upper
  /// one too, and the step below is read from the deck of the lower pass.
  @Test
  void aStepUnderAPassOfTheLineIsStillAStep() {
    Kit kit = ShippedKitTest.shipped("plain_stone");
    StructureLine under =
        EngineSite.line(
            List.of(
                EngineSite.at(0, 100, 0),
                EngineSite.at(40, 108, 0),
                EngineSite.at(40, 118, 40),
                EngineSite.at(20, 118, 40),
                EngineSite.at(20, 118, -20)),
            List.of(0L, 0L, 0L, 0L, 0L));

    Built alone = build(EngineSite.straight(40, 8, 0), 5, kit, 1);
    Built passed = build(under, 5, kit, 1);

    var expected = stepsBeneath(alone);
    assertFalse(expected.isEmpty());
    assertEquals(expected, stepsBeneath(passed));
  }

  /// The step blocks of the lower pass about the place where the other one crosses it.
  private static List<String> stepsBeneath(Built built) {
    return built.cells.entrySet().stream()
        .filter(cell -> cell.getValue().state().block().equals(STEPS.get("plain_stone")))
        .map(Map.Entry::getKey)
        .filter(at -> at.x() >= 14 && at.x() <= 26 && Math.abs(at.z()) <= 2 && at.y() <= 110)
        .map(Position::toString)
        .sorted()
        .toList();
  }

  /// A gap just past a step takes away the lower column beside it and changes no block that stays.
  @Test
  void aGapChangesNoBlockThatStays() {
    Kit kit = ShippedKitTest.shipped("plain_stone");
    StructureLine line = EngineSite.straight(30, 5, 0);
    Built whole = build(line, 7, kit, 1);

    for (int from = 8; from <= 12; from++) {
      Built gapped =
          build(
              EngineSite.builtIn("std_piers"),
              line,
              7,
              kit,
              1,
              List.of(new TypeRequest.Gap(from, from + 1)));
      gapped.cells.forEach((where, cell) -> {
        if (where.z() == 3 || where.z() == -3) {
          assertEquals(whole.cells.get(where).state(), cell.state(), where.toString());
        }
      });
    }
  }

  @Test
  void aStepRoleThatNothingWouldDrawStopsTheSolve() {
    Kit kit = variant("plain_stone", "curb_step", "crub_step = \"minecraft:stone_bricks\"");

    Refusal refused =
        assertThrows(Refusal.class, () -> build(EngineSite.straight(30, 0, 0), 7, kit, 1));

    String reason = refused.getMessage();
    assertTrue(reason.contains("no section of it draws a role crub,"), reason);
    assertTrue(reason.contains("the type of this bridge does not name crub_step."), reason);
    assertEquals(
        Optional.of(TestStructure.subject("kit")), refused.stopped().stops().getFirst().subject());
  }

  /// A carried deck is the host's, so nothing of a kit is drawn at its steps.
  @Test
  void aCarriedDeckAsksForNoStepRole() {
    Kit kit = variant("plain_stone", "curb_step", "crub_step = \"minecraft:stone_bricks\"");

    TypeLayout layout =
        EngineSite.lay(
            EngineSite.builtIn("std_piers"),
            BRIDGE,
            EngineSite.straight(30, 5, 0),
            TypeDeck.carried(5, 1),
            GROUND,
            kit);

    assertFalse(layout.forms().isEmpty());
  }

  /// A step role whose role no section draws stops nothing where a part of the kit paints it or the
  /// type names it, since it is drawn then as a role of its own.
  @Test
  void aStepRoleThatAPartOrATypeDrawsStopsNothing() {
    String head = "{ at = [0, 4, 1] role = lamp_head }";
    Kit part =
        read(
            text("plain_stone")
                .replace("lamp_head = ", "lamp_step = \"minecraft:glowstone\"\n    lamp_head = ")
                .replace(head, head.replace("lamp_head", "lamp_step")));
    Kit typed =
        read(
            text("plain_stone")
                .replace("lamp_head = ", "toe_step = \"minecraft:glowstone\"\n    lamp_head = "));
    String naming =
        EngineSite.builtIn("std_piers").replace("footing = footing", "footing = toe_step");

    assertFalse(build(EngineSite.straight(30, 5, 0), 5, part, 1).cells.isEmpty());
    assertFalse(build(naming, EngineSite.straight(30, 5, 0), 5, typed, 1).cells.isEmpty());
  }

  /// A section may lack the role that another section of the kit draws, and a role whose own name
  /// ends in `_step` is drawn as any other.
  @Test
  void aStepRoleThatTheKitCanDrawStopsNothing() {
    Kit narrow =
        read(
            text("plain_stone")
                .replace("\"cdddc\"", "\"ddddd\"")
                .replace("lamp_head = ", "tread_step = \"minecraft:glowstone\"\n    lamp_head = ")
                .replace("d = deck\n", "d = deck\n    t = tread_step\n")
                .replace("\"p.......p\",\n    \"cdddddddc\"", "\"p.......p\",\n    \"ctttttttc\""));

    Built without = build(EngineSite.straight(30, 5, 0), 5, narrow, 1);
    Built treads = build(EngineSite.straight(30, 5, 0), 9, narrow, 1);

    assertTrue(
        without.cells.values().stream()
            .noneMatch(cell -> cell.state().block().equals("minecraft:glowstone")));
    assertTrue(
        treads.cells.values().stream()
            .anyMatch(cell -> cell.state().block().equals("minecraft:glowstone")));
  }

  /// A column of blocks by its x and z.
  private record Column(long x, long z) {
    static Column of(Position at) {
      return new Column(at.x(), at.z());
    }
  }

  /// A bridge as built: its blocks, and the height of its deck's surface by column.
  private record Built(
      TypeLayout layout, Map<Position, LoweredCell> cells, Map<Column, Long> tops) {
    static Built of(TypeLayout layout) {
      var lowered = EngineSite.lowered(layout.forms());
      var tops = new HashMap<Column, Long>();
      for (Position block : layout.deck(lowered)) {
        tops.merge(Column.of(block), block.y(), Math::max);
      }
      return new Built(layout, lowered.cells(), tops);
    }

    /// The height of the highest block of the deck's surface in a block's column.
    long surface(Position where) {
      return tops.get(Column.of(where));
    }

    OptionalLong lowerBeside(Position where) {
      return lowerBeside(Column.of(where));
    }

    boolean overStep(Position at) {
      return lowerBeside(at).isPresent() || surfaceBelow(at);
    }

    /// A second surface under the block, apart from the rows that the section draws underneath.
    boolean surfaceBelow(Position at) {
      LoweredCell below = cells.get(new Position(at.x(), at.y() - 1, at.z()));
      return below != null
          && below.part().orElseThrow().role().spatialClass() == SpatialClass.SURFACE;
    }

    private OptionalLong lowerBeside(Column column) {
      long own = tops.get(column);
      return Stream.of(
              new Column(column.x() + 1, column.z()),
              new Column(column.x() - 1, column.z()),
              new Column(column.x(), column.z() + 1),
              new Column(column.x(), column.z() - 1))
          .map(tops::get)
          .filter(beside -> beside != null && beside < own)
          .mapToLong(Long::longValue)
          .min();
    }

    boolean is(Position where, String block, String half) {
      LoweredCell cell = cells.get(where);
      return cell != null
          && cell.state().block().equals(block)
          && half.equals(cell.state().properties().get("type"));
    }

    /// The top slabs of a block that stand beside a lower deck, at its height or over it.
    List<Position> slabsOverALowerDeck(String block) {
      return cells.keySet().stream()
          .filter(where -> is(where, block, "top"))
          .filter(where -> {
            OptionalLong lower = lowerBeside(where);
            return lower.isPresent() && where.y() >= lower.getAsLong();
          })
          .toList();
    }

    long stepColumns() {
      return tops.keySet().stream().filter(column -> lowerBeside(column).isPresent()).count();
    }

    /// The places of an edge column of a step that are left open over the lower curb: empty, or a
    /// top slab, which has air under itself.
    List<Position> open(String curb, String half) {
      var open = new ArrayList<Position>();
      tops.forEach((column, top) -> {
        var highest = new Position(column.x(), top, column.z());
        String material = curb.replace("_slab", "");
        OptionalLong lower = lowerBeside(column);
        if (!cells.get(highest).state().block().startsWith(material) || lower.isEmpty()) {
          return;
        }
        for (long y = lower.getAsLong() + 1; y <= top; y++) {
          var where = new Position(column.x(), y, column.z());
          if (!cells.containsKey(where) || is(where, curb, half)) {
            open.add(where);
          }
        }
      });
      return open;
    }

    /// The cells that the layout saves, which are compared by what they say.
    List<String> saved() {
      return layout.cells().stream().map(cell -> cell.at() + " " + cell.part()).sorted().toList();
    }
  }

  /// A std_piers bridge with its steps placed, its cells as the Engine lowers its forms.
  private static Built build(StructureLine drawn, long width, Kit kit, long maxStep) {
    return build(EngineSite.builtIn("std_piers"), drawn, width, kit, maxStep);
  }

  private static Built build(
      String source, StructureLine drawn, long width, Kit kit, long maxStep) {
    return build(source, drawn, width, kit, maxStep, List.of());
  }

  private static Built build(
      String source,
      StructureLine drawn,
      long width,
      Kit kit,
      long maxStep,
      List<TypeRequest.Gap> gaps) {
    var types = TypeText.read(source);
    var name = new Name(types.keySet().iterator().next());
    var type = StructureType.read(TypeSite.problem(types), name, BRIDGE);
    var choices =
        new TypeRequest.Choices(
            OptionalLong.empty(),
            Optional.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            Optional.empty(),
            maxStep,
            gaps);
    var request =
        new TypeRequest(
            drawn,
            forms -> EngineLowering.lower(EngineSite.BOX, forms),
            kit,
            GROUND,
            TypeSite.ROLES,
            TypeDeck.section(new Name("deck_" + width)),
            choices);
    TypeLayout layout =
        TypeLayout.lay(type, request.along(DeckLayout.stepped(type.spec(), request)));
    return Built.of(layout);
  }

  /// A kit with a course under the deck of 5 wide, a fascia at its edges and a body between them,
  /// each with its step role.
  private static String thick(String kit) {
    String deck = "\"p...p\",\n    \"cdddc\"";
    return kit.replace(deck, deck + ",\n    \"xyyyx\"")
        .replace("d = deck\n", "d = deck\n    x = fascia\n    y = body\n")
        .replace(
            "lamp_head = ",
            """
            fascia = "minecraft:smooth_stone_slab[type=top]"
                fascia_step = "minecraft:smooth_stone"
                body = "minecraft:cobblestone"
                body_step = "minecraft:glowstone"
                lamp_head = \
            """);
  }

  /// A kit whose deck of 5 wide is three rows high, with its curb and fascia of the deck's block.
  private static String tall(String kit) {
    String deck = "\"p...p\",\n    \"cdddc\"";
    return kit.replace(deck, "\"p...p\",\n    \"x...x\",\n    \"cdddc\"")
        .replace("d = deck\n", "d = deck\n    x = fascia\n")
        .replaceFirst("(?m)^ *curb = .*", "    curb = \"minecraft:stone_bricks\"")
        .replace(
            "lamp_head = ",
            """
            fascia = "minecraft:stone_bricks"
                fascia_step = "minecraft:smooth_stone"
                deck_step = "minecraft:glowstone"
                lamp_head = \
            """);
  }

  private static String text(String name) {
    try {
      return Files.readString(Path.of("library/data/kits", name + ".aekit"));
    } catch (IOException unreadable) {
      throw new UncheckedIOException(unreadable);
    }
  }

  /// A shipped kit with the line of a role replaced, or taken out for null.
  private static Kit variant(String name, String role, String instead) {
    String replaced = instead == null ? "" : "    " + instead + "\n";
    String text = text(name);
    String changed = text.replaceFirst("(?m)^ *" + role + " = .*\n", replaced);
    assertFalse(changed.equals(text), role);
    return read(changed);
  }

  private static Kit read(String text) {
    var read =
        KitReader.read(
            "kits/test.aekit",
            text.getBytes(StandardCharsets.UTF_8),
            ShippedKitTest.registry(),
            null);
    if (read instanceof Outcome.Done<org.assemblyengine.engine.kit.Kit> done) {
      return new KitView(done.value(), ShippedKitTest.registry(), _ -> {});
    }
    throw new AssertionError(read.toString());
  }
}
