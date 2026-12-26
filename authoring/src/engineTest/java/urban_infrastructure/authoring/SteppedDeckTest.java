package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static urban_infrastructure.authoring.EngineSite.at;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import earthworks.authoring.Refusal;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.authoring.check.CheckKind;
import urban_infrastructure.authoring.check.CheckReport;
import urban_infrastructure.authoring.check.CheckRequest;
import urban_infrastructure.authoring.check.CheckWorld;
import urban_infrastructure.authoring.check.StructureCheck;

/// Bridges with decks of their own that climb and fall round curves and sharp corners, over the
/// Engine's own lowering. Each line gets its steps placed and is then either stopped for a step or
/// built with no step of two blocks and no gap, which the independent check agrees with.
final class SteppedDeckTest {
  private static final long BED = 20;

  private static final long[] WIDTHS = {1, 5, 9, 15, 25, 33};

  private static final long[] RADII = {0, 1, 6, 16, 32};

  /// The station count of a block of climb.
  private static final long[] GRADES = {6, 2};

  private static final Ground GROUND = Ground.level(BED);

  private record Hole(long width, List<Position> corners, List<Long> radii) {}

  private static final List<Hole> HOLES =
      List.of(
          new Hole(23, List.of(at(0, 100, 0), at(45, 106, 0), at(3, 94, -39)), List.of(0L, 9L, 0L)),
          new Hole(
              7,
              List.of(
                  at(0, 100, 0), at(30, 93, 17), at(72, 93, 54), at(89, 89, 74), at(73, 87, 65)),
              List.of(0L, 0L, 0L, 0L, 0L)),
          new Hole(
              21,
              List.of(at(0, 100, 0), at(-35, 99, 0), at(-65, 84, 70), at(4, 69, 35)),
              List.of(0L, 1L, 7L, 0L)),
          new Hole(
              21,
              List.of(at(0, 100, 0), at(0, 92, 58), at(60, 85, 82), at(53, 85, 53)),
              List.of(0L, 0L, 0L, 0L)),
          new Hole(
              27,
              List.of(at(0, 100, 0), at(0, 99, -34), at(-64, 94, -44), at(-48, 94, -10)),
              List.of(0L, 1L, 7L, 0L)));

  /// A line that turns a quarter once, or once and then back again, with its corners at the heights
  /// of an even grade along its stations.
  private static StructureLine line(long radius, int turn, boolean back, long per, int way) {
    long leg = Math.max(40, radius + 20);
    var corners = new ArrayList<>(List.of(at(0, 0, 0), at(leg, 0, 0), at(leg, 0, turn * leg)));
    var radii = new ArrayList<>(List.of(0L, radius, 0L));
    if (back) {
      corners.set(2, at(leg, 0, turn * 2 * leg));
      corners.add(at(2 * leg, 0, turn * 2 * leg));
      radii.add(2, radius);
    }

    // The same corners level say which station each of them has.
    var legs = LaidLine.of(corners, radii).legs();
    long start = way > 0 ? 80 : 220;
    corners.set(0, at(0, start, 0));
    for (LaidLine.Run run : legs) {
      Position corner = corners.get(run.corner());
      corners.set(run.corner(), at(corner.x(), start + way * (run.end() / per), corner.z()));
    }
    return EngineSite.line(corners, radii);
  }

  /// The blocks of the deck's columns that lie between the lowest and the highest of one column and
  /// are not set.
  private static int gaps(List<Position> deck) {
    var columns = new TreeMap<String, TreeSet<Long>>();
    for (Position block : deck) {
      columns.computeIfAbsent(block.x() + "," + block.z(), _ -> new TreeSet<>()).add(block.y());
    }
    return columns.values().stream()
        .mapToInt(heights -> (int) (heights.last() - heights.first() + 1) - heights.size())
        .sum();
  }

  /// The places of the parapet's slot that have left the deck. A place lies no lower than the top
  /// of the deck in its column, and at most one block over the highest block there: in a wall where
  /// the deck has one, and in the deck where a higher station of an inner turn lies over the column
  /// of a lower one.
  private static List<Position> astray(
      List<Position> deck, Set<Position> built, TypeLayout layout) {
    Map<Position, Long> floors = highest(deck);
    Map<Position, Long> tops = highest(built);
    return layout.line().pointLists().stream()
        .flatMap(List::stream)
        .map(SolvedSlotPoint::at)
        .filter(at -> {
          var column = new Position(at.x(), 0, at.z());
          return !floors.containsKey(column)
              || at.y() < floors.get(column)
              || at.y() > tops.get(column) + 1;
        })
        .toList();
  }

  private static Map<Position, Long> highest(Iterable<Position> blocks) {
    var tops = new HashMap<Position, Long>();
    for (Position block : blocks) {
      tops.merge(new Position(block.x(), 0, block.z()), block.y(), Math::max);
    }
    return tops;
  }

  private static CheckReport check(StructureLine line, TypeLayout layout, Lowered lowered) {
    SnapshotWorld rock =
        (SnapshotWorld)
            Proxy.newProxyInstance(
                SnapshotWorld.class.getClassLoader(),
                new Class<?>[] {SnapshotWorld.class},
                (_, _, arguments) ->
                    new BlockState(
                        (int) arguments[1] <= BED ? "minecraft:stone" : "minecraft:air", Map.of()));
    var request =
        new CheckRequest(
            CheckKind.BRIDGE,
            new KeepOut(TestStructure.ARCH, List.of(), List.of()),
            lowered.cells(),
            Set.of(),
            EngineSite.BOX,
            new CheckWorld(rock, "minecraft:stone"::equals, "minecraft:stone"::equals, -64),
            List.of(),
            List.of(),
            Set.copyOf(line.stations()),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of(),
            Set.of());
    return StructureCheck.run(request, layout.members());
  }

  /// The line as a bridge with this deck lays it, with its steps placed.
  private static StructureLine stepped(StructureLine drawn, TypeDeck deck, Kit kit) {
    var types = TypeText.read(EngineSite.builtIn("std_piers"));
    var name = new Name("std_piers");
    var type = StructureType.read(TypeSite.problem(types), name, BRIDGE);
    var request =
        new TypeRequest(
            drawn,
            forms -> EngineLowering.lower(EngineSite.BOX, forms),
            kit,
            GROUND,
            TypeSite.ROLES,
            deck);
    return DeckLayout.stepped(type.spec(), request);
  }

  /// Why a bare deck of a line is not as it should be, or nothing. A stop for a step is added to
  /// `stopped`.
  private static String fault(String name, StructureLine drawn, long width, List<String> stopped) {
    TypeDeck deck = TypeDeck.section(new Name("deck_" + width));
    return fault(name, drawn, width, deck, TypeSite.kit(), stopped);
  }

  private static String fault(
      String name, StructureLine drawn, long width, TypeDeck deck, Kit kit, List<String> stopped) {
    long half = width / 2;
    StructureLine line = stepped(drawn, deck, kit);
    try {
      line.requireSteps(-half, half);
      TypeLayout layout =
          EngineSite.lay(EngineSite.builtIn("std_piers"), BRIDGE, line, deck, GROUND, kit);
      Lowered lowered = EngineSite.lowered(layout.forms());
      line.requireDeckSteps(layout.deck(lowered));

      int gaps = gaps(layout.deck(lowered));
      if (gaps > 0) {
        return name + " leaves " + gaps + " gaps";
      }
      List<Position> astray = astray(layout.deck(lowered), lowered.cells().keySet(), layout);
      if (!astray.isEmpty()) {
        return name + " has slot places off its deck: " + astray;
      }
      CheckReport report = check(line, layout, lowered);
      return report
          .stopped()
          .map(failed -> name + ": " + failed.stops().getFirst().reason())
          .orElse(null);
    } catch (Refusal refused) {
      stopped.add(name + ": " + refused.getMessage());
      return null;
    }
  }

  @Test
  void everyDeckThatClimbsRoundATurnIsSteppedOrStops() {
    var faults = new ArrayList<String>();
    var stopped = new ArrayList<String>();
    for (long per : GRADES) {
      for (long width : WIDTHS) {
        for (long radius : RADII) {
          for (int shape = 0; shape < 8; shape++) {
            int turn = (shape & 1) == 0 ? 1 : -1;
            int way = (shape & 2) == 0 ? 1 : -1;
            boolean back = (shape & 4) != 0;
            String name =
                "1 in " + per + ", " + width + " wide, radius " + radius + ", shape " + shape;
            try {
              String fault = fault(name, line(radius, turn, back, per, way), width, stopped);
              if (fault != null) {
                faults.add(fault);
              }
            } catch (LaidLine.Unlayable unlayable) {
              stopped.add(name + ": " + unlayable.getMessage());
            }
          }
        }
      }
    }

    assertEquals(List.of(), faults);
    // No deck at the default grade is stopped for a step.
    assertEquals(
        List.of(),
        stopped.stream()
            .filter(stop -> stop.startsWith("1 in 6,") && stop.contains(" blocks at station "))
            .toList());
  }

  /// Heights keep both decks, though the columns inside the sharp turn take stations more than
  /// twice the width apart, and beside the curve the Engine fills a column that no line passes.
  @Test
  void stepsTheColumnsInsideASharpTurnAndThoseFilledBesideABend() {
    var sharp = List.of(at(10, 68, 8), at(50, 72, 8), at(26, 76, 40));
    var curved = List.of(at(10, 68, 8), at(40, 73, 8), at(17, 83, 47));
    var stopped = new ArrayList<String>();

    assertNull(fault("sharp", EngineSite.line(sharp, List.of(0L, 0L, 0L)), 9, stopped));
    assertNull(fault("curved", EngineSite.line(curved, List.of(0L, 3L, 0L)), 7, stopped));
    assertEquals(List.of(), stopped);
  }

  /// A wall over an edge takes the block where the deck of a higher station would lie, so the deck
  /// stays low there and the steps have to be placed for the heights it has.
  @Test
  void stepsADeckWithAWallOverEachEdgeByTheHeightsItHas() {
    var falls = List.of(at(10, 84, 8), at(58, 77, 8), at(58, 69, 56));
    var climbs = List.of(at(10, 68, 8), at(40, 73, 8), at(17, 83, 47));
    var stopped = new ArrayList<String>();

    for (long radius : new long[] {2, 3, 4}) {
      for (String kit : new String[] {"plain_stone", "modern_concrete"}) {
        StructureLine drawn = EngineSite.line(falls, List.of(0L, radius, 0L));
        assertNull(
            fault(
                kit + " radius " + radius,
                drawn,
                9,
                TypeDeck.section(new Name("deck_9")),
                ShippedKitTest.shipped(kit),
                stopped));
      }
    }
    StructureLine drawn = EngineSite.line(climbs, List.of(0L, 3L, 0L));
    assertNull(
        fault("walls", drawn, 7, TypeDeck.section(new Name("full_7")), TypeSite.kit(), stopped));
    assertEquals(List.of(), stopped);
  }

  /// Each of these has columns that no walked line passes and that the steps need: beside a slant
  /// or a bend the Engine fills groups of them, some more than one column wide, from several
  /// stations.
  @Test
  void stepsTheColumnsOfAHoleByEveryStationBesideIt() {
    var stopped = new ArrayList<String>();
    for (Hole hole : HOLES) {
      assertNull(
          fault(
              hole.toString(),
              EngineSite.line(hole.corners(), hole.radii()),
              hole.width(),
              stopped));
    }
    assertEquals(List.of(), stopped);
  }

  /// A column far from its neighbor on the line is held only where heights allow, and the ones near
  /// it have to be held all the same when none do.
  @Test
  void holdsNearColumnsWhereNoHeightsHoldTheFarOnesToo() {
    var corners = List.of(at(0, 100, 0), at(0, 93, -51), at(-34, 81, -2), at(7, 75, 29));
    var stopped = new ArrayList<String>();

    assertNull(fault("far", EngineSite.line(corners, List.of(0L, 4L, 1L, 0L)), 15, stopped));
    assertEquals(List.of(), stopped);
  }
}
