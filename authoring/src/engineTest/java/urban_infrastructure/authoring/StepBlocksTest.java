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
import java.util.OptionalLong;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.engine.core.Outcome;
import org.assemblyengine.engine.kit.KitReader;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.engine.plan.lower.KitView;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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
              assertTrue(before.lowerBeside(where).isPresent(), which + " " + where);
              changed.add(where);
            }
          });
          assertFalse(changed.isEmpty(), which);
        });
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

  /// A level leg, a climb and a level leg that passes over the first one. The level deck beside the
  /// lower pass is a pass of the line further down and not a step.
  @Test
  void aDeckFurtherDownThanAStepIsNoStep() {
    StructureLine over =
        EngineSite.line(
            List.of(
                EngineSite.at(0, 100, 0),
                EngineSite.at(40, 100, 0),
                EngineSite.at(40, 110, 40),
                EngineSite.at(20, 110, 40),
                EngineSite.at(20, 110, -20)),
            List.of(0L, 0L, 0L, 0L, 0L));

    Built built = build(over, 5, ShippedKitTest.shipped("plain_stone"), 1);

    var stepped =
        built.cells.entrySet().stream()
            .filter(cell -> cell.getValue().state().block().equals(STEPS.get("plain_stone")))
            .map(Map.Entry::getKey)
            .toList();
    assertFalse(stepped.isEmpty());
    assertEquals(
        List.of(),
        stepped.stream()
            .filter(at -> Math.abs(at.x() - 20) <= 10 && Math.abs(at.z()) <= 10)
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
    assertTrue(reason.contains("crub_step") && reason.contains("a role crub,"), reason);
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
                .replace("d = deck ", "d = deck t = tread_step ")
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
    var type = StructureType.read(TypeSite.problem(types), new Name("std_piers"), BRIDGE);
    var choices =
        new TypeRequest.Choices(
            OptionalLong.empty(),
            java.util.Optional.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            java.util.Optional.empty(),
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
