package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.LoweredSlot;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Bridge;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.SolvedSupport;
import urban_infrastructure.SteppedHeights;
import urban_infrastructure.StructureForms;
import urban_infrastructure.StructureRoles;

final class BridgeSolverTest {
  private static Solved read(BridgeSite site, Solution solution) {
    try {
      return Solved.read(
          solution.data(),
          StructureRoles.ALL,
          Bridge.inputs(site.problem().element()),
          solution.others().getFirst().data());
    } catch (org.assemblyengine.extension.api.lowering.LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
  }

  @Test
  void solvesAPathOverAValleyWithEachOfTheThreeTypes() {
    for (var sized : List.of("std_piers 40", "std_bents 40", "std_beam 14")) {
      String type = sized.split(" ")[0];
      long length = Long.parseLong(sized.split(" ")[1]);
      BridgeSite site = BridgeSite.straight(type, length).valley(length);

      Solution solution = site.solved();

      assertTrue(solution.summary().contains(" span"), solution.summary());
      assertTrue(solution.summary().contains("supports_reach_bearing"), solution.summary());
      assertEquals(length, read(site, solution).line().last(), type);
      assertEquals(solution.data(), site.solved().data(), type);
    }
  }

  @Test
  void solvesALineOfTwoStationsWhichItsAbutmentsCover() {
    Solution solution = BridgeSite.straight("std_piers", 1).solved();

    assertEquals("No span.", layout(solution));
  }

  @Test
  void stopsWhereNothingBears() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    // Soil bears nothing, and it goes down past the bottom of the site.
    site.rock = "minecraft:dirt";

    Stopped stopped = site.stopped();

    assertTrue(
        stopped.summary().contains("the assembly ends before any rock bears the bridge"),
        stopped.summary());
  }

  @Test
  void asksForNoGroundUnderABridgeThatNothingBearsFrom() {
    BridgeSite bare = BridgeSite.straight("plank", 40);
    bare.types = bare.types + "bridge_type plank { abutments = none floating = yes }\n";
    BridgeSite hung = BridgeSite.straight("std_piers", 40);
    hung.types =
        hung.types
            .replace(
                "bridge_type std_piers {",
                "bridge_type std_piers {\n  abutments = none floating = yes")
            .replace("part = pier every", "bearing = none down = 4 part = pier every");

    for (BridgeSite site : List.of(bare, hung)) {
      // The box of the site ends above the rock.
      site.bounds = new Box(new Position(-64, 45, -64), new Position(191, 127, 63));
      site.ground = (_, _) -> 40;

      site.solved();
    }
  }

  @Test
  void stopsABeamLongerThanItsMaxSpan() {
    Stopped stopped = BridgeSite.straight("std_beam", 40).valley(40).stopped();

    assertTrue(
        stopped.summary().contains("within max_span, 16, of the type std_beam"), stopped.summary());
    assertEquals("max_span", stopped.stops().getFirst().subject().orElseThrow().member().text());
  }

  @Test
  void stopsAClearHeightOfTheSiteThatIsOutOfRange() {
    for (String setting : List.of("clear_over_road", "clear_over_water")) {
      for (long blocks : new long[] {-1, 65}) {
        BridgeSite site = BridgeSite.straight("std_piers", 40);
        site.settings.put(setting, blocks);

        assertEquals(
            "The setting "
                + setting
                + " is "
                + blocks
                + ". Set it from 0 to 64 in settings urban_infrastructure.",
            site.stopped().summary());
      }
    }
  }

  @Test
  void stopsATypeThatIsNoBridgeType() {
    for (String type : List.of("std_retaining", "std_bored")) {
      Stopped stopped = BridgeSite.straight(type, 40).stopped();

      assertEquals(
          "The element " + type + ", named as a type, is not a bridge_type.", stopped.summary());
      assertEquals("type", stopped.stops().getFirst().subject().orElseThrow().member().text());
    }
  }

  @Test
  void stopsADeckTooWideForABendAtTheCornerAndThePathForEveryType() {
    // A turn back with legs as far apart as the deck is wide less one, and a sharp turn back on
    // which the guides that stand beside the deck cannot be laid either.
    var turns =
        Map.of(
            List.of(
                new Position(0, 64, 0),
                new Position(20, 64, 0),
                new Position(20, 64, 6),
                new Position(0, 64, 6)),
            List.of(3L, 3L),
            List.of(new Position(0, 64, 0), new Position(27, 64, 0), new Position(-5, 64, 5)),
            List.of(2L));
    for (String type :
        List.of(
            "std_piers",
            "std_bents",
            "std_flared",
            "std_beam",
            "std_arch",
            "std_truss",
            "std_suspension")) {
      turns.forEach((path, radius) -> {
        BridgeSite site = BridgeSite.straight(type, 40).valley(40);
        site.bridge.put("path", path);
        site.bridge.put("radius", radius);
        site.bridge.put("width", 7L);

        Stopped stopped = site.stopped();

        assertTrue(
            stopped
                .summary()
                .startsWith("A deck from -3 to 3 across cannot be laid along the line of arch at "),
            type + ": " + stopped.summary());
        assertTrue(stopped.summary().contains("corner"), stopped.summary());
        assertEquals("path", stopped.stops().getFirst().subject().orElseThrow().member().text());
      });
    }
  }

  @Test
  void declaresABoxWithRoomOverALegThatStandsOverEverythingElse() {
    BridgeSite site = BridgeSite.straight("masted", 40);
    site.types =
        TypeSources.library()
            + "\nbridge_type masted { supports = [{ part = pier at = 1/2 side = both across = 2"
            + " rise = 20 }] }\n";

    assertEquals(
        64 + 20 + 8,
        BridgeDesign.read(site.problem(), site.problem().world()).declared().max().y());
  }

  @Test
  void saysHowLongTheSpanIsThatIsOverMaxSpan() {
    Stopped stopped = BridgeSite.straight("std_beam", 40).valley(40).stopped();

    assertTrue(
        stopped.summary().endsWith("of the type std_beam: one span would be 29 stations."),
        stopped.summary());
  }

  @Test
  void stopsASupportAtAFixedPlaceWhoseGuideDoesNotRunThere() {
    BridgeSite site = BridgeSite.straight("std_suspension", 64).valley(64);
    assertTrue(site.types.contains("at = 0 to = girder"), site.types);
    site.types = site.types.replace("at = 0 to = girder", "at = 0 to = cable");

    Stopped stopped = site.stopped();

    assertTrue(
        stopped.summary().endsWith("it holds up cable, which does not run at station 5."),
        stopped.summary());
  }

  /// A beam bridge with hangers under its beam that end in the air.
  private static final String DANGLING =
      """
      bridge_type dangling {
        guides = [
          { name = edge side = both },
          { name = beam base = soffit up = -1 wide = 2 deep = 2 part = beam },
          { name = air base = soffit up = -6 }
        ]
        supports = [
          { part = bearing at = 0 to = beam footing = footing },
          { part = bearing at = 1 to = beam footing = footing }
        ]
        braces = [ { brace = hanger from = beam to = air every = 8 } ]
      }
      """;

  @Test
  void stopsWhatTheLayoutJoinedAndTheCellsDoNotHold() {
    BridgeSite site = BridgeSite.straight("dangling", 14);
    site.types = site.types + DANGLING;

    Stopped stopped = site.stopped();

    assertTrue(stopped.summary().contains("braces_reach_both_ends"), stopped.summary());
  }

  @Test
  void stopsAWidthItCannotDraw() {
    for (long width : new long[] {0, 4, 35}) {
      BridgeSite site = BridgeSite.straight("std_piers", 40);
      site.bridge.put("width", width);

      assertEquals(
          "The width of arch is " + width + ". Write an odd width from 1 to 33.",
          site.stopped().summary());
    }
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.bridge.remove("width");
    assertTrue(site.stopped().summary().contains("has no width"), site.stopped().summary());
  }

  private static String layout(Solution solution) {
    return solution.summary().split(" Checked: ")[0];
  }

  @Test
  void aChangedSpanGivesAnotherLayoutAndTheSummarySaysWhatMoved() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    Solution even = site.solved();
    site.bridge.put("span", 13L);
    Solution spaced = site.solved();
    site.protections.add(new Box(new Position(13, 50, -3), new Position(13, 55, 3)));
    Solution moved = site.solved();

    assertTrue(!even.data().equals(spaced.data()));
    assertEquals("5 spans, the longest 7 stations.", layout(even));
    assertEquals("3 spans, the longest 12 stations.", layout(spaced));
    assertEquals(
        "3 spans, the longest 14 stations. The support wanted at station 14 stands at station 16:"
            + " a box the assembly protects is in the way.",
        layout(moved));
  }

  @Test
  void standsAPierInARiverWithSeagrassOnlyWhenItMayStandInWater() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (_, _) -> 40;
    for (long x = 3; x <= 37; x++) {
      for (long z = -4; z <= 4; z++) {
        site.blocks.put(new Position(x, 41, z), "minecraft:seagrass");
        site.blocks.put(new Position(x, 42, z), "minecraft:water");
      }
    }
    Stopped dry = site.stopped();
    site.bridge.put("in_water", 1);
    Solution wet = site.solved();

    assertEquals(wetStop(9), dry.summary());
    assertEquals(1, dry.stops().size());
    assertEquals("in_water", member(dry));
    Box pier = dry.stops().getFirst().box();
    assertTrue(pier.min().x() <= 9 && pier.max().x() >= 9, pier.toString());
    assertEquals(41, pier.min().y());
    assertEquals("5 spans, the longest 7 stations.", layout(wet));
  }

  @Test
  void movesAPierToADryPlaceInItsReachInsteadOfStopping() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (_, _) -> 40;
    flood(site, 9, 9);

    assertEquals(
        "5 spans, the longest 8 stations. The support wanted at station 9 stands at station 7: a"
            + " support would stand in water, and in_water is not yes.",
        layout(site.solved()));
  }

  @Test
  void stopsForWaterOnlyWhereInWaterWouldLetThePierStand() {
    BridgeSite mixed = BridgeSite.straight("std_piers", 40);
    mixed.ground = (_, _) -> 40;
    flood(mixed, 3, 9);
    mixed.bridge.put("keep", List.of(under(10, 15)));
    BridgeSite boxed = BridgeSite.straight("std_piers", 40);
    boxed.ground = (_, _) -> 40;
    flood(boxed, 5, 13);
    boxed.bridge.put("keep", List.of(under(5, 13)));

    assertEquals(wetStop(9), mixed.stopped().summary());
    assertEquals(
        "4 spans, the longest 15 stations. The support wanted at station 9 is left out: a keep box"
            + " is in the way.",
        layout(boxed.solved()));
  }

  @Test
  void namesThePierInWaterBeforeTheSpanThatItsLossLeavesTooLong() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.types =
        TypeSources.library()
            .replace("bridge_type std_piers {", "bridge_type std_piers {\n  max_span = 16");
    site.ground = (_, _) -> 40;
    flood(site, 3, 37);

    Stopped stopped = site.stopped();

    assertEquals(2, stopped.stops().size());
    assertEquals(wetStop(9), stopped.summary());
    String span = stopped.stops().getLast().reason();
    assertTrue(span.contains("within max_span, 16"), span);
  }

  @Test
  void namesAPierForWaterThoughAStationInItsReachHasRockOverTheDeck() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    // Rock banks that reach over the deck, so that they take every leg, and a river between them.
    site.ground = (x, _) -> x >= 9 && x <= 16 ? 40 : 72;
    for (long x = 9; x <= 16; x++) {
      for (long z = -4; z <= 4; z++) {
        site.blocks.put(new Position(x, 41, z), "minecraft:water");
      }
    }

    Stopped stopped = site.stopped();

    assertEquals("in_water", member(stopped), stopped.summary());
    assertTrue(stopped.summary().contains("would stand in water"), stopped.summary());
  }

  @Test
  void saysThatInWaterWouldStillStopAtACapTooLowOverTheWater() {
    BridgeSite site = BridgeSite.straight("std_bents", 40);
    site.ground = (_, _) -> 40;
    for (long x = 3; x <= 37; x++) {
      for (long y = 41; y <= 57; y++) {
        for (long z = -4; z <= 4; z++) {
          site.blocks.put(new Position(x, y, z), "minecraft:water");
        }
      }
    }

    Stopped dry = site.stopped();
    site.bridge.put("in_water", 1);
    Stopped wet = site.stopped();

    assertTrue(
        dry.summary()
            .endsWith(
                "a support would stand in water, and in_water is not yes. With in_water = yes it"
                    + " still could not stand, as a cap would be too low over water. Set in_water ="
                    + " yes and raise the line, or give a type or path that needs no support"
                    + " there."),
        dry.summary());
    assertEquals("in_water", member(dry));
    assertTrue(wet.summary().contains("a cap would be too low over water"), wet.summary());
  }

  @Test
  void tellsTheSecondReasonOfThePlaceNearestToWhereTheSupportIsWanted() {
    BridgeSite site = BridgeSite.straight("std_bents", 40);
    // Water too deep under the deck for a cap, but for rock that reaches over the deck at the low
    // end of the first support's reach, where its cap would lie on the ground.
    site.ground = (x, _) -> x >= 5 && x <= 10 ? 72 : 40;
    for (long x = 3; x <= 37; x++) {
      for (long y = 41; y <= 57 && (x < 5 || x > 10); y++) {
        for (long z = -4; z <= 4; z++) {
          site.blocks.put(new Position(x, y, z), "minecraft:water");
        }
      }
    }

    String dry = site.stopped().summary();

    assertTrue(dry.contains("it still could not stand, as a cap would be too low"), dry);
  }

  @Test
  void saysToRaiseTheLineWhereOnlyACapWouldBeTooLowOverWater() {
    BridgeSite site = BridgeSite.straight("std_bents", 40);
    site.bridge.put("width", 7L);
    // Rock that carries the legs, with a shallow trench of water between them under each cap.
    site.ground = (_, z) -> z == 0 ? 56 : 57;
    for (long x = 3; x <= 37; x++) {
      site.blocks.put(new Position(x, 57, 0), "minecraft:water");
    }

    Stopped stopped = site.stopped();

    assertTrue(
        stopped
            .summary()
            .endsWith(
                "a cap would be too low over water. Raise the line, or give a type or path that"
                    + " needs no support there."),
        stopped.summary());
    assertEquals("path", member(stopped));
  }

  @Test
  void tellsTheSupportsThatWaterKeepsOutFromTheStartOfTheLine() {
    BridgeSite site = BridgeSite.straight("std_suspension", 64);
    site.ground = (_, _) -> 40;
    for (long x = 3; x <= 61; x++) {
      for (long z = -6; z <= 6; z++) {
        site.blocks.put(new Position(x, 41, z), "minecraft:water");
      }
    }

    Stopped stopped = site.stopped();

    List<Long> stations =
        stopped.stops().stream()
            .map(stop -> Pattern.compile("at station (\\d+)").matcher(stop.reason()))
            .filter(Matcher::find)
            .map(found -> Long.valueOf(found.group(1)))
            .toList();
    assertTrue(stations.size() > 1, stopped.summary());
    assertEquals(stations.stream().sorted().toList(), stations);
  }

  @Test
  void stopsADeckThatTheWaterBesideItWouldFill() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> x <= 4 ? 63 : 40;
    site.bridge.put("in_water", 1);
    site.defaults.put("test:deck", Map.of("waterlogged", "false"));
    // Water against two sides of the deck's first corner, which holds none itself.
    site.blocks.put(new Position(-1, 64, -1), "minecraft:water");
    site.blocks.put(new Position(0, 64, -2), "minecraft:water");

    Stopped stopped = site.stopped();

    assertTrue(
        stopped
            .summary()
            .startsWith(
                "The bridge arch would take water at [0, 64, -1] from the water beside it."),
        stopped.summary());
    assertEquals("path", member(stopped));
  }

  @Test
  void countsTheStationOfAPierInWaterFromTheStartOfTheCarriedLine() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (_, _) -> 40;
    flood(site, 3, 37);
    // The stretch starts 20 stations along the road that it carries.
    site.road.put("line", List.of(new Position(-20, 64, 0), new Position(60, 64, 0)));
    site.road.put("width", 3L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    site.bridge.put("from", 20L);
    site.bridge.put("to", 60L);

    assertEquals(wetStop(29), site.stopped().summary());
  }

  private static String wetStop(int station) {
    return "The bridge arch has no layout: at station "
        + station
        + ", a support would stand in water, and in_water is not yes. Set in_water = yes, or give a"
        + " type or path that needs no support there.";
  }

  private static void flood(BridgeSite site, long from, long to) {
    for (long x = from; x <= to; x++) {
      for (long z = -4; z <= 4; z++) {
        site.blocks.put(new Position(x, 41, z), "minecraft:water");
      }
    }
  }

  private static Box under(long from, long to) {
    return new Box(new Position(from, 38, -4), new Position(to, 45, 4));
  }

  @Test
  void fellsATreeWithATrunkInItsWayAndOnlyCutsTheLeavesOfOneThatReachesIn() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    // One tree grows up through the deck, with leaves over it and to one side of it.
    var felled = new ArrayList<Position>();
    for (long y = 52; y <= 66; y++) {
      felled.add(new Position(12, y, 0));
      site.blocks.put(new Position(12, y, 0), "minecraft:oak_log");
    }
    for (Position at :
        List.of(
            new Position(12, 67, 0),
            new Position(12, 66, 1),
            new Position(12, 66, 2),
            new Position(12, 66, 3))) {
      felled.add(at);
      site.blocks.put(at, "minecraft:oak_leaves");
    }
    // Another stands beside the deck and reaches over its edge.
    for (long y = 54; y <= 66; y++) {
      site.blocks.put(new Position(30, y, 5), "minecraft:oak_log");
    }
    for (long z = 1; z <= 4; z++) {
      site.blocks.put(new Position(30, 66, z), "minecraft:oak_leaves");
    }

    Solved solved = read(site, site.solved());

    var cleared = new HashSet<Position>();
    var set = new HashSet<Position>();
    for (SolvedCell cell : solved.cells()) {
      if (cell.expected() == null) {
        set.add(cell.at());
      } else if (cell.part() == null) {
        assertEquals(
            site.block(cell.at().x(), cell.at().y(), cell.at().z()), cell.expected().block());
        cleared.add(cell.at());
      }
    }
    var lowered =
        (Lowered)
            BridgeSite.lower(
                StructureForms.forms(
                    solved.line().sweep(),
                    solved.cells().stream().filter(cell -> cell.expected() == null).toList()));
    set.addAll(lowered.cells().keySet());
    assertEquals(
        List.of(),
        felled.stream().filter(at -> !cleared.contains(at) && !set.contains(at)).toList());
    assertEquals(
        Set.of(new Position(30, 66, 1)),
        cleared.stream().filter(at -> at.x() == 30).collect(Collectors.toSet()));
  }

  @Test
  void stopsOverLeavesInItsWayThatNoTrunkHolds() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.blocks.put(new Position(12, 66, 0), "minecraft:oak_leaves");

    Stopped stopped = site.stopped();

    assertTrue(stopped.summary().contains("no trunk of theirs was found"), stopped.summary());
    assertEquals("path", member(stopped));
  }

  /// A road 5 wide at height 50 across the bridge at x = 20, built in the world.
  private static BridgeSite overARoad() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.road.put("line", List.of(new Position(20, 50, -30), new Position(20, 50, 30)));
    site.road.put("width", 5L);
    for (long x = 18; x <= 22; x++) {
      for (long z = -30; z <= 30; z++) {
        site.blocks.put(new Position(x, 50, z), "minecraft:gray_concrete");
      }
    }
    return site;
  }

  @Test
  void stopsOverSomethingBuiltThatCrossesDoesNotName() {
    Stopped stopped = overARoad().stopped();

    assertTrue(
        stopped.summary().contains("neither known natural ground nor named in crosses"),
        stopped.summary());
    assertEquals("crosses", stopped.stops().getFirst().subject().orElseThrow().member().text());
  }

  @Test
  void keepsItsSupportsOffARoadThatCrossesNames() {
    BridgeSite site = overARoad();
    site.bridge.put("crosses", List.of("road"));
    site.bridge.put("span", 13L);
    site.bridge.put("width", 3L);

    assertEquals("3 spans, the longest 12 stations.", layout(site.solved()));
  }

  /// A pier on a sidewalk is in somebody's way too, so a road that says it has no lanes at all
  /// keeps its whole width free under `crosses`.
  @Test
  void keepsItsSupportsOffTheWholeWidthOfACrossedRoadWhateverItsLanes() {
    BridgeSite site = overARoad();
    site.bridge.put("crosses", List.of("road"));
    site.bridge.put("span", 13L);
    site.bridge.put("width", 3L);
    ByteBuffer silent = site.solved().data();
    var inputs = new SolvedInputs(new Name("road"), SolvedExample.digest(1));
    SolvedLine line = SolvedWriter.withLanes(SolvedExample.curvedLine(), Set.of());

    site.roadFiles.put("solved", SolvedWriter.write(1, inputs, null, line, List.of()));

    assertEquals(silent, site.solved().data());
  }

  @Test
  void takesARoadAtTheHeightOfItsParapetsForItsOwnAndPassesUnderOneAbove() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.road.put("width", 5L);
    site.bridge.put("section", "full_3");
    site.bridge.put("crosses", List.of("road"));

    site.road.put("line", List.of(new Position(20, 65, -30), new Position(20, 65, 30)));
    Stopped stopped = site.stopped();
    site.road.put("line", List.of(new Position(20, 70, -30), new Position(20, 70, 30)));

    assertTrue(
        stopped.summary().matches(".*: at station \\d+, the bridge would take blocks of road\\."),
        stopped.summary());
    site.solved();
  }

  @Test
  void carriesARoadWithoutSettingACellOfItsDeck() {
    BridgeSite site = BridgeSite.straight("std_bents", 40).valley(40);
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.road.put("width", 5L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");

    Solved solved = read(site, site.solved());
    var lowered =
        (Lowered) BridgeSite.lower(StructureForms.forms(solved.line().sweep(), solved.cells()));

    assertTrue(lowered.cells().size() > 100);
    assertEquals(
        List.of(),
        lowered.cells().keySet().stream()
            .filter(at -> at.y() == 64 && Math.abs(at.z()) <= 2 && at.x() >= 0 && at.x() <= 40)
            .toList());
    assertEquals(
        List.of(new Box(new Position(0, 64, -2), new Position(40, 64, 2))), solved.carried());
  }

  @Test
  void stopsAWidthOrASectionBesideCarries() {
    for (String member : List.of("width", "section")) {
      BridgeSite site = BridgeSite.straight("std_piers", 40);
      site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
      site.road.put("width", 5L);
      site.bridge.remove("path");
      site.bridge.remove("width");
      site.bridge.put("carries", "road");
      site.bridge.put(member, member.equals("width") ? 5L : "deck_5");

      assertEquals(
          "The bridge arch has "
              + member
              + " beside carries. It has the deck of what it carries, so leave "
              + member
              + " out.",
          site.stopped().summary());
    }
  }

  @Test
  void stopsACarriedDeckWiderThanABridgeTakes() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.road.put("width", 35L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");

    assertEquals(
        "The deck of road is 35 blocks wide, and a bridge carries at most 33.",
        site.stopped().summary());
  }

  @Test
  void stopsASectionThatDoesNotDrawTheWidthOrDrawsTooWideADeck() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.bridge.put("section", "deck_5");

    assertEquals(
        "The section deck_5 draws a deck 5 blocks wide, and the width of arch is 3.",
        site.stopped().summary());

    site.bridge.put("section", "deck_35");
    site.bridge.remove("width");

    assertEquals(
        "The section deck_35 draws a deck 35 blocks wide, and a deck is at most 33.",
        site.stopped().summary());
  }

  @Test
  void stopsAWidthThatTheKitDrawsNoSectionFor() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.lacking = new String[] {"deck_3"};

    Stopped stopped = site.stopped();

    assertTrue(stopped.summary().contains("has no section deck_3"), stopped.summary());
    assertEquals("width", stopped.stops().getFirst().subject().orElseThrow().member().text());
  }

  @Test
  void stopsASectionOfTheTypeThatTheKitLacks() {
    for (String guide :
        new String[] {"{ name = head up = -2 }", "{ name = head over = span up = -2 }"}) {
      BridgeSite site = BridgeSite.straight("headed", 40).valley(40);
      site.lacking = new String[] {"gone"};
      site.types +=
          """
          bridge_type headed {
            guides = [ %s ]
            sections = [ { section = gone follows = head every = 8 } ]
            supports = [ { part = pier every = 8 } ]
          }
          """
              .formatted(guide);

      Stopped stopped = site.stopped();

      assertTrue(stopped.summary().contains("has no section gone"), stopped.summary());
      assertEquals("sections", stopped.stops().getFirst().subject().orElseThrow().member().text());
    }
  }

  @Test
  void stopsASpanBelowOne() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.bridge.put("span", 0L);

    assertEquals(
        "The span of arch is 0. Write 1 or more, or leave it out.", site.stopped().summary());
  }

  @Test
  void stopsAtTheEntryOfCrossesThatItCannotRead() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.road.put("line", List.of(new Position(20, 50, -30), new Position(20, 50, 30)));
    site.road.put("width", 4L);
    site.bridge.put("crosses", List.of("road"));

    Stopped stopped = site.stopped();

    assertTrue(stopped.summary().contains("such as a road"), stopped.summary());
    assertEquals("crosses", member(stopped));

    site.road.put("width", 3L);
    site.bridge.put("crosses", List.of("road", "lane"));

    assertEquals(
        Optional.of(new StopSubject(new Name("arch"), new Name("crosses"), 1)),
        site.stopped().stops().getFirst().subject());
  }

  private static String member(Stopped stopped) {
    return stopped.stops().getFirst().subject().orElseThrow().member().text();
  }

  @Test
  void stopsADeckThroughAKeepBoxOrAProtectedOne() {
    var box = new Box(new Position(20, 64, -1), new Position(20, 65, 1));
    BridgeSite kept = BridgeSite.straight("std_piers", 40).valley(40);
    kept.bridge.put("keep", List.of(box));
    BridgeSite held = BridgeSite.straight("std_piers", 40).valley(40);
    held.protections.add(box);

    Stopped keep = kept.stopped();
    Stopped protection = held.stopped();

    assertEquals(
        "The structure arch would touch keep box 1, from [20, 64, -1] to [20, 65, 1].",
        keep.summary());
    assertEquals("keep", member(keep));
    assertEquals(
        "The assembly protects the box from [20, 64, -1] to [20, 65, 1], which the "
            + "structure arch would"
            + " touch. If arch belongs there, it can be listed in the allows of that protection.",
        protection.summary());
    assertEquals(Optional.empty(), protection.stops().getFirst().subject());
  }

  @Test
  void namesTheStationTheBoxAndTheMemberToChangeOfAReason() {
    var box = new Box(new Position(7, 60, 0), new Position(7, 63, 0));
    BridgeDesign design = BridgeSite.straight("std_beam", 14).design();
    var members = new ArrayList<String>();
    for (String word :
        List.of("in_water", "keep", "built", "unnamed", "max_span", "protected", "spacing")) {
      Stopped stopped =
          BridgeWords.refused(
              design,
              List.of(
                  new SupportPlacement.Stopping(
                      new Supports.Rejection(word, box, 7, Optional.of(new Name("lane"))), "")),
              OptionalLong.empty());
      Stop stop = stopped.stops().getFirst();

      assertTrue(stop.reason().startsWith("The bridge arch has no layout: at station 7, "), word);
      assertEquals(box, stop.box(), word);
      members.add(
          stop.subject()
              .map(subject -> subject.element().text() + "." + subject.member().text())
              .orElse("none"));
    }

    assertEquals(
        List.of(
            "arch.in_water",
            "arch.keep",
            "arch.crosses",
            "arch.crosses",
            "std_beam.max_span",
            "none",
            "arch.path"),
        members);
  }

  @Test
  void namesTheRoadInTheWayOfEachSupportAndTellsLegsThatFaredAlikeOnce() {
    BridgeSite site = BridgeSite.straight("std_bents", 40).valley(40);
    site.road.put("line", List.of(new Position(13, 55, -30), new Position(13, 55, 30)));
    site.road.put("width", 1L);
    site.lane.put("line", List.of(new Position(27, 55, -30), new Position(27, 55, 30)));
    site.lane.put("width", 1L);
    for (long z = -30; z <= 30; z++) {
      site.blocks.put(new Position(13, 55, z), "minecraft:gray_concrete");
      site.blocks.put(new Position(27, 55, z), "minecraft:gray_concrete");
    }
    site.bridge.put("crosses", List.of("road", "lane"));

    assertEquals(
        "3 spans, the longest 13 stations. The support wanted at station 14 stands at station 15:"
            + " road is in the way, with the clear height over it. The support wanted at station 26"
            + " stands at station 25: lane is in the way, with the clear height over it.",
        layout(site.solved()));
  }

  /// A pier that a road moves out of its place must not end up beside the next one.
  @Test
  void keepsTheFlaredPiersTheirLeastDistanceApartWhereARoadTakesThePlaceOfOne() {
    for (long width : List.of(5L, 7L, 9L)) {
      for (long at = 8; at <= 38; at++) {
        BridgeSite site = BridgeSite.straight("std_flared", 46).valley(46);
        site.bridge.put("width", 5L);
        site.road.put("line", List.of(new Position(at, 55, -30), new Position(at, 55, 30)));
        site.road.put("width", width);
        site.bridge.put("crosses", List.of("road"));

        List<Long> middles = middles(site);
        assertTrue(closest(middles) >= 9, "road " + width + " wide at " + at + ": " + middles);
      }
    }
  }

  /// Two roads close together leave a pier fewer places, so here some come to the limit itself.
  @Test
  void putsFlaredPiersNoCloserThanTheirLeastDistanceBetweenTwoRoads() {
    long closest = Long.MAX_VALUE;
    for (long at = 8; at <= 40; at++) {
      BridgeSite site = BridgeSite.straight("std_flared", 60);
      site.ground = (_, _) -> 50;
      site.bridge.put("width", 5L);
      site.road.put("line", List.of(new Position(at, 50, -30), new Position(at, 50, 30)));
      site.road.put("width", 5L);
      site.lane.put("line", List.of(new Position(at + 8, 50, -30), new Position(at + 8, 50, 30)));
      site.lane.put("width", 5L);
      site.bridge.put("crosses", List.of("road", "lane"));

      closest = Math.min(closest, closest(middles(site)));
    }
    assertEquals(9, closest);
  }

  /// The station in the middle of each support that is built.
  private static List<Long> middles(BridgeSite site) {
    return site.accept(site.solved()).line().supports().stream()
        .filter(support -> support.outcome() != SolvedSupport.SKIPPED)
        .map(support -> (support.firstStation() + support.lastStation()) / 2L)
        .toList();
  }

  private static long closest(List<Long> middles) {
    long closest = Long.MAX_VALUE;
    for (int next = 1; next < middles.size(); next++) {
      closest = Math.min(closest, middles.get(next) - middles.get(next - 1));
    }
    return closest;
  }

  /// Something takes a pier's place in two ways: by so little that the pier stands `every` less
  /// `least` stations back, or by one station more, so that it is left out.
  @Test
  void movesAFlaredPierSixStationsOutOfTheWayAndNoFurther() {
    BridgeSite reached = keptUnderTheFirstPier(9);
    BridgeSite beyond = keptUnderTheFirstPier(8);

    String moved = layout(reached.solved());
    String dropped = layout(beyond.solved());

    assertTrue(
        moved.endsWith(
            "The support wanted at station 13 stands at station 7: a keep box is in the way."),
        moved);
    assertTrue(
        dropped.endsWith("The support wanted at station 13 is left out: a keep box is in the way."),
        dropped);
  }

  /// A flared bridge 38 long with a keep box from `from` to station 18, above the footings.
  private static BridgeSite keptUnderTheFirstPier(long from) {
    BridgeSite site = BridgeSite.straight("std_flared", 38);
    site.bridge.put("width", 5L);
    site.ground = (_, _) -> 40;
    site.bridge.put("keep", List.of(new Box(new Position(from, 50, -4), new Position(18, 55, 4))));
    return site;
  }

  /// A sharp corner of a climb, wide enough that the even grade would step two blocks beside it.
  private static final List<Position> CLIMBING_CORNER =
      List.of(new Position(0, 64, 30), new Position(0, 69, 0), new Position(30, 74, 0));

  @Test
  void placesTheStepsOfADeckOfItsOwnThatClimbsRoundACorner() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (_, _) -> 50;
    site.bridge.put("path", CLIMBING_CORNER);
    site.bridge.put("width", 15L);

    String summary = site.solved().summary();

    assertTrue(summary.contains("deck_is_continuous"), summary);
  }

  @Test
  void leavesAClimbingLineAsDrawnWhereTheBridgesMaxStepTakesItsSteps() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (_, _) -> 50;
    site.bridge.put("path", CLIMBING_CORNER);
    site.bridge.put("width", 15L);
    site.bridge.put("max_step", 3L);

    assertEquals(
        LaidLine.of(CLIMBING_CORNER, List.of(0L, 0L, 0L)).stations(),
        site.design().line().stations());
    site.solved();
  }

  @Test
  void carriesARoadThatClimbsRoundACornerAtTheStepsOfTheRoad() {
    // Bent twice within its width, so the bands of the first and the last leg meet, at other
    // heights as drawn than with the steps placed.
    var line =
        List.of(
            new Position(0, 64, 30),
            new Position(0, 69, 0),
            new Position(8, 70, 0),
            new Position(8, 74, -30));
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (_, _) -> 50;
    site.road.put("line", line);
    site.road.put("width", 15L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");

    BridgeDesign design = site.design();
    var frame = new Frame(design.type().spec(), design.request());
    DeckLayout.of(frame);

    HostLine road = HostLine.read(site.problem(), new Name("road"));
    var columns = road.laid().line().cells(15).stream().map(Path.BandCell::at).toList();
    int[] stations = SteppedHeights.stationsOf(road.stations(), columns);
    var deck = new HashSet<Position>(HostLine.crossings(road.laid(), 15));
    assertTrue(!deck.isEmpty(), "no two legs meet");
    for (int i = 0; i < stations.length; i++) {
      Position at = columns.get(i);
      deck.add(new Position(at.x(), road.stations().get(stations[i]).y(), at.z()));
    }
    // The deck that the check knows the road by, and the one that the supports keep off.
    assertEquals(deck, design.carried().whole());
    assertEquals(deck, frame.hostDeck);
    site.solved();
  }

  @Test
  void refusesTheTrialWhenTheLoweredDeckStepsTooFar() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.relaid =
        lowered -> {
          var cells = new LinkedHashMap<>(((Lowered) lowered).cells());
          LoweredCell deck = cells.get(new Position(20, 64, 0));
          if (deck != null) {
            cells.put(new Position(20, 66, 0), deck);
          }
          return new Lowered(cells, ((Lowered) lowered).slots());
        };

    var refused = assertInstanceOf(Supports.Answer.Refused.class, site.trial().answer());
    var stop = site.stopped().stops().getFirst();

    assertEquals(stop.reason(), refused.rejections().getFirst().reason());
    assertEquals(stop.box(), refused.rejections().getFirst().box());
    assertEquals(19, refused.rejections().getFirst().station());
  }

  @Test
  void preservesTheFirstStationOfAReversedStep() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.bridge.put("path", List.of(new Position(40, 64, 0), new Position(0, 64, 0)));
    site.relaid =
        lowered -> {
          var cells = new LinkedHashMap<>(((Lowered) lowered).cells());
          LoweredCell deck = cells.get(new Position(20, 64, 0));
          if (deck != null) {
            cells.put(new Position(20, 66, 0), deck);
          }
          return new Lowered(cells, ((Lowered) lowered).slots());
        };

    var refused = assertInstanceOf(Supports.Answer.Refused.class, site.trial().answer());
    var stop = site.stopped().stops().getFirst();

    assertEquals(19, refused.rejections().getFirst().station());
    assertEquals(stop.reason(), refused.rejections().getFirst().reason());
    assertEquals(stop.box(), refused.rejections().getFirst().box());
  }

  @Test
  void stopsAStepInTheLineAndOneInTheCellsLaid() {
    BridgeSite steep = BridgeSite.straight("std_piers", 6);
    steep.bridge.put("path", List.of(new Position(0, 64, 0), new Position(6, 76, 0)));
    steep.bridge.put("max_grade", new Rational(2, 1));
    BridgeSite laid = BridgeSite.straight("std_piers", 40).valley(40);
    laid.relaid =
        lowered -> {
          var cells = new LinkedHashMap<>(((Lowered) lowered).cells());
          LoweredCell deck = cells.get(new Position(20, 64, 0));
          if (deck != null) {
            cells.put(new Position(20, 66, 0), deck);
          }
          return new Lowered(cells, ((Lowered) lowered).slots());
        };

    assertEquals(
        "The deck of arch steps 2 blocks at station 0, to the column beside it at station 1. Climb"
            + " over a longer run, turn less sharply or narrow the deck. Or set max_step higher.",
        steep.stopped().summary());
    assertEquals(
        "The deck of arch steps 2 blocks at station 19, from [19, 64, 0] to [20, 66, 0] beside it."
            + " Climb over a longer run, turn less sharply or narrow the deck. Or set max_step"
            + " higher.",
        laid.stopped().summary());
  }

  @Test
  void stopsADeckThatWouldDisplaceWaterThoughSupportsMayStandInIt() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.bridge.put("in_water", 1);
    for (long x = 18; x <= 22; x++) {
      site.blocks.put(new Position(x, 64, 0), "minecraft:water");
    }

    Stopped stopped = site.stopped();

    assertTrue(
        stopped.summary().startsWith("The bridge arch would displace water at [18, 64, 0]."),
        stopped.summary());
    assertEquals("path", member(stopped));
  }

  @Test
  void stopsAnAbutmentInWaterUnlessSupportsMayStandThere() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> Math.max(40, 23 + x);
    for (long z = -1; z <= 1; z++) {
      site.blocks.put(new Position(0, 41, z), "minecraft:water");
    }

    Stopped stopped = site.stopped();
    site.bridge.put("in_water", 1);

    assertTrue(stopped.summary().contains("would displace water"), stopped.summary());
    assertEquals("in_water", stopped.stops().getFirst().subject().orElseThrow().member().text());
    site.solved();
  }

  @Test
  void carriesAStretchOfARoad() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.road.put("line", List.of(new Position(-20, 64, 0), new Position(60, 64, 0)));
    site.road.put("width", 5L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    site.bridge.put("from", 20L);
    site.bridge.put("to", 60L);

    Solved solved = read(site, site.solved());

    assertEquals(20, solved.line().first());
    assertEquals(60, solved.line().last());
    assertTrue(
        solved.cells().stream().allMatch(cell -> cell.at().x() >= -1 && cell.at().x() <= 41));
    assertEquals(
        List.of(new Box(new Position(0, 64, -2), new Position(40, 64, 2))), solved.carried());
  }

  /// A bridge that carries a road 5 wide over a valley, which climbs 3 blocks in 40 stations. It
  /// steps up at stations 7, 20 and 34.
  private static BridgeSite climbingRoad(long span) {
    BridgeSite site =
        carrying(List.of(new Position(0, 64, 0), new Position(40, 67, 0)), 5, 0, 40).valley(40);
    site.bridge.put("type", "std_bents");
    site.bridge.put("span", span);
    return site;
  }

  /// Where the road's steps are: the cell under the higher side of each.
  private static final List<Position> STEPS =
      List.of(new Position(7, 64, 0), new Position(20, 65, 0), new Position(34, 66, 0));

  /// The z of the blocks that the solve sets under a step, across the road.
  private static List<Long> under(Solved solved, Position step) {
    return solved.cells().stream()
        .filter(cell -> cell.part() != null)
        .map(SolvedCell::at)
        .filter(at -> at.x() == step.x() && at.y() == step.y() && Math.abs(at.z()) <= 2)
        .map(Position::z)
        .sorted()
        .toList();
  }

  /// A felled tree is not left to hold the stretches that it lies against.
  @Test
  void closesTheStepsWhereOnlyABlockThatThePlanTakesAwayIsAgainstTheDeck() {
    BridgeSite site = climbingRoad(20);
    // A trunk where the abutment goes, with a limb in leaf along the side of the road.
    for (long y = 62; y <= 66; y++) {
      site.blocks.put(new Position(40, y, 2), "minecraft:oak_log");
    }
    for (long x = 17; x <= 40; x++) {
      long height = x < 20 ? 65 : x < 34 ? 66 : 67;
      site.blocks.put(new Position(x, height, 3), "minecraft:oak_log");
      site.blocks.put(new Position(x, Math.max(64, height - 1), 3), "minecraft:oak_log");
      site.blocks.put(new Position(x, height + 1, 3), "minecraft:oak_leaves");
    }

    Solved solved = read(site, site.solved());
    for (Position step : STEPS) {
      assertEquals(List.of(-2L, -1L, 0L, 1L, 2L), under(solved, step), step.toString());
    }
  }

  @Test
  void closesTheStepsWithTheBlockOfTheCap() {
    BridgeSite site = climbingRoad(20);

    Solved solved = read(site, site.solved());

    assertEquals(
        Set.of("test:cap"),
        solved.cells().stream()
            .filter(cell -> cell.part() != null)
            .filter(cell -> cell.at().x() == 7 && cell.at().y() == 64)
            .map(cell -> cell.part().content().block())
            .collect(Collectors.toSet()));
  }

  @Test
  void closesTheStepsBesideTheStretchesOfACarriedRoadThatNoSupportStandsUnder() {
    BridgeSite site = climbingRoad(20);

    Solved solved = read(site, site.solved());

    for (Position step : STEPS) {
      assertEquals(List.of(-2L, -1L, 0L, 1L, 2L), under(solved, step), step.toString());
    }
  }

  @Test
  void setsNothingUnderTheStepsOfARoadWhoseStretchesAllHaveASupport() {
    BridgeSite site = climbingRoad(12);

    Solved solved = read(site, site.solved());

    for (Position step : STEPS) {
      assertEquals(List.of(), under(solved, step), step.toString());
    }
  }

  @Test
  void stopsWhereTheStepsBesideAStretchCannotBeClosed() {
    BridgeSite site = climbingRoad(20);
    for (Position step : STEPS) {
      site.protections.add(
          new Box(new Position(step.x(), step.y(), -2), new Position(step.x(), step.y(), 2)));
    }

    Stopped stopped = site.stopped();

    assertEquals(
        "The deck of road from station 7 to station 19 would hang free, and arch cannot fill a step"
            + " beside it. Clear what is in the way under its steps, or give span a smaller value.",
        stopped.summary());
    assertTrue(stopped.summary().length() <= 200, stopped.summary());
    assertEquals("span", member(stopped));
  }

  @Test
  void leavesTheStepsOfARoadThatATypeWhoseCellsMayFloatCarries() {
    BridgeSite site = climbingRoad(20);
    site.types =
        site.types.replace("bridge_type std_bents {", "bridge_type std_bents {\n  floating = yes");

    Solved solved = read(site, site.solved());

    for (Position step : STEPS) {
      assertEquals(List.of(), under(solved, step), step.toString());
    }
  }

  /// A block beside each stretch of the climbing road.
  private static final List<Position> BESIDE =
      List.of(
          new Position(3, 64, 3),
          new Position(10, 65, 3),
          new Position(25, 66, 3),
          new Position(37, 67, 3));

  /// A bank of stone that goes from the floor of the valley up to a block.
  private static void bank(BridgeSite site, Position top) {
    for (long y = 41; y <= top.y(); y++) {
      site.blocks.put(new Position(top.x(), y, top.z()), "minecraft:stone");
    }
  }

  @Test
  void setsNothingBesideStretchesThatGroundHolds() {
    BridgeSite site = climbingRoad(20);
    BESIDE.forEach(at -> bank(site, at));

    Solved solved = read(site, site.solved());

    for (Position step : STEPS) {
      assertEquals(List.of(), under(solved, step), step.toString());
    }
  }

  /// A block in the air before anything is built is no ground, whatever it is of.
  @Test
  void closesTheStepsBesideStretchesThatOnlyABlockOfSomebodyTouches() {
    for (String block :
        List.of(
            "minecraft:stone",
            "minecraft:andesite",
            "minecraft:grass_block",
            "minecraft:stone_bricks",
            "minecraft:torch",
            "minecraft:oak_fence",
            "minecraft:snow",
            "minecraft:oak_leaves",
            "minecraft:water",
            "minecraft:sand",
            "minecraft:gravel")) {
      BridgeSite site = climbingRoad(20);
      BESIDE.forEach(at -> site.blocks.put(at, block));

      Solved solved = read(site, site.solved());

      for (Position step : STEPS) {
        assertEquals(
            List.of(-2L, -1L, 0L, 1L, 2L), under(solved, step), block + " " + step.toString());
      }
    }
  }

  /// What is put on a finished bridge changes none of the blocks under its steps.
  @Test
  void setsTheSameBlocksAgainWithItsDeckCovered() {
    for (String block :
        List.of("minecraft:torch", "minecraft:oak_fence", "minecraft:snow", "minecraft:stone")) {
      BridgeSite site = climbingRoad(20);
      Solved first = site.accept(site.solved());
      site.build(first);
      for (long x = 0; x <= 40; x++) {
        long deck = x < 7 ? 64 : x < 20 ? 65 : x < 34 ? 66 : 67;
        for (long z = -2; z <= 2; z++) {
          // A row of posts, or all of the deck.
          if (z == 0 || !block.equals("minecraft:oak_fence")) {
            site.put(new Position(x, deck + 1, z), new BlockState(block, Map.of()));
          }
        }
      }

      Solved again = read(site, site.solved());

      for (Position step : STEPS) {
        assertEquals(under(first, step), under(again, step), block + " " + step);
      }
    }
  }

  /// A walkway or a planter hung on a finished bridge can be of blocks that ground is made of.
  @Test
  void setsTheSameBlocksAgainWithAWalkwayOrAPlanterHungBesideItsDeck() {
    for (String hung :
        List.of("stone walkway with a fence", "andesite on cobblestone", "planter")) {
      BridgeSite site = climbingRoad(20);
      Solved first = site.accept(site.solved());
      site.build(first);
      if (hung.equals("planter")) {
        hang(site, 12, 0, 3, "minecraft:grass_block");
        hang(site, 11, 0, 3, "minecraft:stone_bricks");
        hang(site, 13, 0, 3, "minecraft:stone_bricks");
        hang(site, 12, 0, 4, "minecraft:stone_bricks");
      } else {
        for (long x = 0; x <= 40; x++) {
          if (hung.equals("andesite on cobblestone")) {
            hang(site, x, 0, 3, "minecraft:andesite");
            hang(site, x, -1, 3, "minecraft:cobblestone");
          } else {
            hang(site, x, 0, 3, "minecraft:stone");
            hang(site, x, 1, 3, "minecraft:oak_fence");
          }
        }
      }

      Solved again = read(site, site.solved());

      for (Position step : STEPS) {
        assertEquals(List.of(-2L, -1L, 0L, 1L, 2L), under(again, step), hung + " " + step);
      }
    }
  }

  /// Puts a block beside the climbing road, so far over the height of its deck there.
  private static void hang(BridgeSite site, long x, long up, long z, String block) {
    long deck = x < 7 ? 64 : x < 20 ? 65 : x < 34 ? 66 : 67;
    site.put(new Position(x, deck + up, z), new BlockState(block, Map.of()));
  }

  /// The ground beside one stretch holds it, and the block under a step hangs the next one from it.
  /// The protections keep both off the abutment and off the ground that the first stretch lies on.
  @Test
  void takesWhatHangsWithAStretchThatTheGroundHoldsAsHeld() {
    BridgeSite site = climbingRoad(20);
    for (Position step : List.of(STEPS.get(0), STEPS.get(2))) {
      site.protections.add(
          new Box(new Position(step.x(), step.y(), -2), new Position(step.x(), step.y(), 2)));
    }
    bank(site, new Position(25, 66, 3));

    Solved solved = read(site, site.solved());

    assertEquals(List.of(-2L, -1L, 0L, 1L, 2L), under(solved, STEPS.get(1)));
  }

  /// A type with no support and no built guide closes the steps with its abutments' block.
  @Test
  void closesTheStepsWithTheAbutmentsBlockWhereATypeHasNoOther() {
    BridgeSite site = climbingRoad(20);
    site.types += "bridge_type plain { abutment = pier }\n";
    site.bridge.put("type", "plain");
    site.bridge.remove("span");

    Solved solved = read(site, site.solved());

    assertEquals(
        Set.of("test:pier"),
        solved.cells().stream()
            .filter(cell -> cell.part() != null)
            .filter(cell -> cell.at().x() == 7 && cell.at().y() == 64)
            .map(cell -> cell.part().content().block())
            .collect(Collectors.toSet()));
  }

  @Test
  void saysThatATypeWithNoBlockCannotCarryADeckThatSteps() {
    BridgeSite site = climbingRoad(20);
    site.types += "bridge_type open_deck { abutments = none }\n";
    site.bridge.put("type", "open_deck");
    site.bridge.remove("span");

    Stopped stopped = site.stopped();

    assertEquals(
        "The deck of road from station 7 to station 19 would hang free, and arch has no block to"
            + " fill a step with. Use a type with a beam under the deck.",
        stopped.summary());
  }

  @Test
  void leavesTheGroundThatTheRoadStandsOnToItsEarthwork() throws IOException {
    BridgeSite site = climbingRoad(20);
    var formation = Formation.builder();
    for (int x = 34; x <= 40; x++) {
      for (int z = -2; z <= 2; z++) {
        formation.column(x, z, 66, 8);
      }
    }
    var bytes = new ByteArrayOutputStream();
    formation.writeTo(bytes);
    site.roadFiles.put("formation", ByteBuffer.wrap(bytes.toByteArray()));

    Solved solved = read(site, site.solved());

    assertEquals(List.of(), under(solved, STEPS.get(2)));
    assertEquals(List.of(-2L, -1L, 0L, 1L, 2L), under(solved, STEPS.get(1)));
  }

  @Test
  void doesNotStopForStretchesThatStandOnTheGroundInOneColumn() throws IOException {
    BridgeSite site = climbingRoad(20);
    for (Position step : STEPS) {
      site.protections.add(
          new Box(new Position(step.x(), step.y(), -2), new Position(step.x(), step.y(), 2)));
    }
    var formation = Formation.builder();
    for (int x = 7; x <= 33; x++) {
      formation.column(x, 0, x < 20 ? 64 : 65, 8);
    }
    var bytes = new ByteArrayOutputStream();
    formation.writeTo(bytes);
    site.roadFiles.put("formation", ByteBuffer.wrap(bytes.toByteArray()));

    site.solved();
  }

  @Test
  void doesNotStopForStretchesThatTheRoadStandsOnTheGround() throws IOException {
    BridgeSite site = climbingRoad(20);
    for (Position step : STEPS) {
      site.protections.add(
          new Box(new Position(step.x(), step.y(), -2), new Position(step.x(), step.y(), 2)));
    }
    var formation = Formation.builder();
    for (int x = 7; x <= 33; x++) {
      for (int z = -2; z <= 2; z++) {
        formation.column(x, z, x < 20 ? 64 : 65, 8);
      }
    }
    var bytes = new ByteArrayOutputStream();
    formation.writeTo(bytes);
    site.roadFiles.put("formation", ByteBuffer.wrap(bytes.toByteArray()));

    Solved solved = read(site, site.solved());

    assertEquals(List.of(), under(solved, STEPS.get(1)));
  }

  private static BridgeSite carrying(List<Position> line, long width, long from, long to) {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.road.put("line", line);
    site.road.put("width", width);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    site.bridge.put("from", from);
    site.bridge.put("to", to);
    return site;
  }

  @Test
  void readsAndCountsOnlyTheStretchOfTheDeckThatItCarries() {
    // The first 40 stations of a road carry a bridge that is built. Far past the second one, at
    // stations 60 to 100, the road has water and planks under it.
    var line = List.of(new Position(-60, 64, 0), new Position(180, 64, 0));
    BridgeSite site = carrying(line, 5, 60, 100);
    for (long z = -2; z <= 2; z++) {
      for (long x = -60; x <= -20; x++) {
        site.blocks.put(new Position(x, 63, z), "minecraft:stone_bricks");
      }
      for (long x = 140; x <= 150; x++) {
        site.blocks.put(new Position(x, 62, z), "minecraft:water");
        site.blocks.put(new Position(x, 63, z), "minecraft:oak_planks");
      }
    }

    site.solved();

    assertTrue(site.read.stream().allMatch(at -> at.x() >= -8 && at.x() <= 48), "reads");
    assertTrue(
        site.design().asked().lowest().keySet().stream()
            .allMatch(at -> at.x() >= 0 && at.x() <= 40),
        "lowest");
  }

  @Test
  void readsOnlyInTheBoxItDeclares() {
    var sites = new ArrayList<BridgeSite>();
    for (String type : List.of("std_piers", "std_bents")) {
      sites.add(BridgeSite.straight(type, 40).valley(40));
    }
    sites.add(BridgeSite.straight("std_beam", 14));
    sites.add(carrying(List.of(new Position(-60, 64, 0), new Position(180, 64, 0)), 9, 60, 100));
    BridgeSite bent =
        carrying(
            List.of(new Position(0, 67, 0), new Position(24, 67, 0), new Position(24, 61, 41)),
            9,
            6,
            21);
    sites.add(bent);
    // Over sand in water, where a column in the sand is asked what stands beside it, on a straight
    // line and a slanted one.
    for (long toZ : new long[] {0, 17}) {
      BridgeSite wading = BridgeSite.straight("std_piers", 40);
      wading.bridge.put("path", List.of(new Position(0, 64, 0), new Position(40, 64, toZ)));
      wading.bridge.put("in_water", 1);
      wading.ground = (x, _) -> x <= 4 || x >= 36 ? 63 : 35;
      wading.defaults.put("test:pier", Map.of("waterlogged", "false"));
      for (long x = 5; x <= 35; x++) {
        for (long y = 36; y <= 40; y++) {
          for (long z = -8; z <= 25; z++) {
            wading.blocks.put(new Position(x, y, z), y < 38 ? "minecraft:sand" : "minecraft:water");
          }
        }
      }
      sites.add(wading);
    }

    for (BridgeSite site : sites) {
      Box declared = assertReadsOnlyInItsBox(site);
      assertTrue(declared.max().x() - declared.min().x() < 60, declared.toString());
    }
  }

  /// Solves the bridge and gives the box it declared.
  private static Box assertReadsOnlyInItsBox(BridgeSite site) {
    Box declared = site.design().declared();
    // The record of the ground reads each column that it holds from the bottom to the top.
    Set<Position> held =
        Formation.decode(site.solved().others().getFirst().data()).claims().stream()
            .map(claim -> new Position(claim.x(), 0, claim.z()))
            .collect(Collectors.toSet());

    assertEquals(
        List.of(),
        site.read.stream()
            .filter(at -> !HostLine.contains(declared, at))
            .filter(at -> !held.contains(new Position(at.x(), 0, at.z())))
            .toList(),
        declared.toString());
    return declared;
  }

  @Test
  void standsAnAbutmentOnTheGroundOfColumnsNearestToAStationPastTheStretch() {
    BridgeSite site = carrying(List.of(new Position(0, 63, 0), new Position(12, 63, -6)), 9, 4, 14);
    site.bridge.put("type", "std_bents");
    // Ground that steps down under the last column of the abutment on a slant.
    site.ground = (x, _) -> x >= 12 ? 39 : 40;

    site.solved();

    // And under one column of the first abutment, nearest to the station before the stretch.
    BridgeSite first =
        carrying(List.of(new Position(0, 63, 0), new Position(12, 63, -6)), 9, 3, 14);
    first.bridge.put("type", "std_bents");
    first.ground = (x, z) -> x == 0 && z == -5 ? 39 : 40;

    first.solved();
  }

  @Test
  void solvesAShortStretchAroundABendSharperThanARightAngle() {
    // Both ends of the stretch are near the corner, so the inner side of the deck lies well past
    // the columns square to its stations.
    BridgeSite site =
        carrying(
            List.of(new Position(0, 64, 0), new Position(0, 64, 40), new Position(32, 64, 8)),
            7,
            38,
            46);
    site.road.put("radius", List.of(0L));

    assertReadsOnlyInItsBox(site);
  }

  @Test
  void solvesABridgeAtTheSitesEdgeWhoseSupportsWouldReachPastIt() {
    // The deck's right edge is the site's edge. It is too short for a bent, whose footings would
    // stand a block outside.
    BridgeSite site = BridgeSite.straight("std_bents", 6);
    site.bridge.put("path", List.of(new Position(0, 64, 62), new Position(6, 64, 62)));
    // As the Engine does, say of a slot with a point outside the assembly that it is outside.
    site.relaid = lowering -> outsidePast(lowering, site.bounds.max().z());

    site.solved();
  }

  private static Lowering outsidePast(Lowering lowering, long edge) {
    var lowered = (Lowered) lowering;
    var slots = new HashMap<Name, LoweredSlot>();
    lowered
        .slots()
        .forEach((name, slot) -> {
          boolean outside = slot.points().stream().anyMatch(point -> point.at().z() > edge);
          slots.put(name, outside ? new LoweredSlot(true, List.of()) : slot);
        });
    return new Lowered(lowered.cells(), slots);
  }

  @Test
  void countsTheSpanOfOneStationBetweenTwoBearingsThatMovedTogether() {
    // Boxes beside the deck at both ends of 10, which a footing would reach, so both bearings move
    // toward each other.
    BridgeSite site = BridgeSite.straight("std_beam", 10);
    site.bridge.put(
        "keep",
        List.of(
            new Box(new Position(0, 0, 2), new Position(1, 63, 2)),
            new Box(new Position(9, 0, 2), new Position(10, 63, 2))));

    String summary = site.solved().summary();

    assertTrue(summary.startsWith("3 spans, the longest 2 stations."), summary);
  }

  @Test
  void takesADeckBesideASharpClimbingCornerFromTheNearestStation() {
    BridgeSite site =
        carrying(
            List.of(new Position(0, 67, 0), new Position(24, 67, 0), new Position(24, 61, 41)),
            9,
            6,
            21);

    site.solved();
  }

  /// A bent bridge over a valley with a ridge of rock across it under the second support, up to the
  /// underside of the cap, from `left` to `right` of the line.
  static BridgeSite overARidge(long left, long right) {
    BridgeSite site = BridgeSite.straight("std_bents", 40);
    site.ground =
        (x, z) ->
            x >= 22 && x <= 31 && z >= left && z <= right
                ? 61
                : Math.max(40, Math.max(63 - x, 63 - (40 - x)));
    return site;
  }

  @Test
  void saysThatASupportRestsOnRockOrThatTheGroundTakesOneOfItsLegs() {
    String supports = "3 spans, the longest 12 stations.";

    assertEquals(
        supports + " The support wanted at station 26 rests on rock, which takes every leg.",
        layout(overARidge(-9, 9).solved()));
    // The left leg stands over -1 and 0 and its footing over -2 too.
    assertEquals(
        supports + " The left leg wanted at station 26 is left out: the ground takes it.",
        layout(overARidge(-9, 0).solved()));
    assertEquals(supports, layout(overARidge(-9, -2).solved()));

    BridgeSite kept = overARidge(-9, 9);
    kept.bridge.put("keep", List.of(new Box(new Position(26, 0, -9), new Position(27, 63, 9))));
    assertEquals(
        "3 spans, the longest 14 stations. The support wanted at station 26 stands at station 24:"
            + " a keep box is in the way. It rests on rock, which takes every leg.",
        layout(kept.solved()));
  }

  @Test
  void buildsALegDownWhereRockTouchesOnlyTheRingOfItsFooting() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    // Rock up to the soffit at station 8, beside the pier of stations 9 and 10.
    site.ground = (x, _) -> x == 8 ? 63 : 40;

    assertEquals("5 spans, the longest 7 stations.", layout(site.solved()));
  }

  @Test
  void holdsASupportAtAFixedPlaceByTheGroundOfALevelRim() {
    BridgeSite site = BridgeSite.straight("std_beam", 14);
    site.ground = (x, _) -> x <= 3 || x >= 11 ? 63 : 40;

    assertEquals(
        "1 span of 7 stations. The support wanted at station 1 is left out: the ground takes every"
            + " leg. The support wanted at station 13 is left out: the ground takes every leg.",
        layout(site.solved()));
  }

  @Test
  void buildsACarriedStretchThatLiesOnTheGroundInPart() {
    for (long z : new long[] {0, 17}) {
      BridgeSite site =
          carrying(List.of(new Position(0, 64, 0), new Position(40, 64, z)), 5, 2, 30);
      site.ground = (x, _) -> x <= 15 ? 63 : 40;
      BridgeSite whole =
          carrying(List.of(new Position(0, 64, 0), new Position(40, 64, z)), 5, 2, 30);
      whole.ground = (_, _) -> 63;

      String part = site.solved().summary();

      assertTrue(part.contains("the ground takes every leg"), part);
      assertTrue(!part.startsWith("Nothing to bridge"), part);
      assertTrue(whole.solved().summary().startsWith("Nothing to bridge"), "z " + z);
    }
  }

  @Test
  void tellsADeckThatNothingHoldsOnceAndNotWhereItLiesOnTheGround() {
    BridgeSite free = BridgeSite.straight("std_piers", 40);
    free.types =
        free.types.replace(
            "bridge_type std_piers {",
            "bridge_type std_piers {\n  abutments = none floating = yes");
    free.bridge.put("keep", List.of(new Box(new Position(-4, 45, -4), new Position(44, 62, 4))));
    free.ground = (_, _) -> 40;

    String hanging = layout(free.solved());
    free.ground = (x, _) -> x >= 10 && x <= 30 ? 63 : 40;
    free.bridge.remove("keep");
    free.bridge.put("keep", List.of(new Box(new Position(-4, 45, -4), new Position(9, 62, 4))));
    String lying = layout(free.solved());

    assertTrue(hanging.contains(" 41 stations hang free."), hanging);
    assertTrue(!hanging.contains("open"), hanging);
    assertTrue(!lying.contains("free"), lying);
  }

  @Test
  void solvesAStretchOnTheGroundAndSaysThereIsNothingToBridge() {
    for (String type : List.of("std_piers", "std_bents", "std_beam")) {
      BridgeSite site =
          carrying(List.of(new Position(0, 64, 0), new Position(40, 64, 0)), 5, 2, 30);
      site.bridge.put("type", type);
      site.ground = (_, _) -> 63;

      Solution solution = site.solved();

      assertTrue(
          solution
              .summary()
              .startsWith(
                  "Nothing to bridge: the ground reaches the deck of road everywhere from station 2"
                      + " to station 30."),
          type + ": " + solution.summary());
    }
  }

  @Test
  void tellsThePositionsOfAStretchThatHasNothingToBridge() {
    BridgeSite site = carrying(List.of(new Position(0, 64, 0), new Position(40, 64, 0)), 5, 2, 9);
    site.bridge.remove("from");
    site.bridge.remove("to");
    site.bridge.put("from_at", List.of(2L, 64L, 0L));
    site.bridge.put("to_at", List.of(9L, 64L, 0L));
    site.ground = (_, _) -> 63;

    String summary = site.solved().summary();

    assertTrue(
        summary.startsWith(
            "Nothing to bridge: the ground reaches the deck of road everywhere from station 2"
                + " to station 9."),
        summary);
    assertTrue(
        summary.contains(" Stations from positions: from_at 2, to_at 9. Checked: "), summary);
  }

  @Test
  void takesTheRulesOfAnyCarriedBridgeWithEndsGivenAsPositions() {
    List<Position> line = List.of(new Position(0, 64, 0), new Position(40, 64, 0));
    BridgeSite site = carrying(line, 5, 2, 30);
    site.valley(40);
    site.types =
        site.types.replace("bridge_type std_piers {", "bridge_type std_piers {\n  floating = yes");
    site.bridge.remove("from");
    site.bridge.remove("to");
    site.bridge.put("from_at", List.of(2L, 64L, 0L));
    site.bridge.put("to_at", List.of(30L, 64L, 0L));
    site.bridge.put("max_step", 2L);

    String summary = site.solved().summary();
    // A carried deck has no gaps, however the ends are given.
    site.bridge.put("gaps", List.of(Map.of("from", 10L, "to", 12L)));
    Stopped gapped = site.stopped();

    assertTrue(summary.contains(" Stations from positions: from_at 2, to_at 30."), summary);
    assertEquals("gaps", gapped.stops().getFirst().subject().orElseThrow().member().text());
  }

  @Test
  void savesAndReportsTheStationsThatItsPositionsResolvedTo() throws LoweringRefusal {
    List<Position> line = List.of(new Position(0, 64, 0), new Position(40, 64, 0));
    BridgeSite stations = carrying(line, 5, 2, 30);
    stations.valley(40);
    BridgeSite positions = carrying(line, 5, 2, 30);
    positions.valley(40);
    positions.bridge.remove("from");
    positions.bridge.remove("to");
    positions.bridge.put("from_at", List.of(2L, 70L, 4L));
    positions.bridge.put("to_at", List.of(30L, 64L, 0L));

    Solution solution = positions.solved();
    Solved solved = positions.accept(solution);

    assertTrue(
        solution.summary().contains(" Stations from positions: from_at 2, to_at 30. Checked: "),
        solution.summary());
    assertEquals(2, solved.line().first());
    assertEquals(30, solved.line().last());
    Solution written = stations.solved();
    assertEquals(stations.accept(written).cells(), solved.cells());
    assertFalse(written.summary().contains("positions"), written.summary());
  }

  @Test
  void saysThatAnAbutmentStandsOnARoadThatCrossesNames() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.ground = (x, _) -> x <= 1 ? 55 : Math.max(40, 63 - (40 - x));
    site.road.put("line", List.of(new Position(0, 58, -30), new Position(0, 58, 30)));
    site.road.put("width", 1L);
    site.lane.put("line", List.of(new Position(0, 20, 40), new Position(40, 20, 40)));
    site.lane.put("width", 1L);
    site.bridge.put("crosses", List.of("lane", "road"));
    site.roadFiles.put("solved", BridgeSite.emptyRoadway("road"));
    site.laneFiles.put("solved", BridgeSite.emptyRoadway("lane"));

    var refused = assertInstanceOf(Supports.Answer.Refused.class, site.trial().answer());
    var rejection = refused.rejections().getFirst();
    Stopped stopped = site.stopped();

    assertEquals(0, rejection.station());
    assertEquals("road", rejection.crossed().orElseThrow().text());
    assertEquals(stopped.stops().getFirst().box(), rejection.box());
    assertEquals(stopped.summary(), rejection.reason());
    assertEquals(
        "The bridge arch has its abutment at station 0 in the way of road, which crosses names: it"
            + " stands in the roadway or in the clear height over it. Move that end of the bridge"
            + " off the road.",
        stopped.summary());
    assertEquals("crosses", stopped.stops().getFirst().subject().orElseThrow().member().text());
    assertEquals(1, stopped.stops().getFirst().subject().orElseThrow().row().orElseThrow());
  }

  @Test
  void saysWhatIsWrongInTheWordsOfTheTypeItHas() {
    BridgeSite beam = BridgeSite.straight("std_beam", 14);
    beam.bridge.put("span", 5L);
    Stopped spanned = beam.stopped();

    assertEquals(
        "The bridge arch writes span, but its type std_beam has no support that repeats, so span"
            + " changes nothing. Leave span out.",
        spanned.summary());
    assertEquals("span", spanned.stops().getFirst().subject().orElseThrow().member().text());

    assertEquals("1 span of 1 station.", layout(BridgeSite.straight("std_beam", 4).solved()));
  }

  @Test
  void stopsInTheWordsOfTheCheckWhereItsDeckWouldTakeSomethingBuilt() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    site.blocks.put(new Position(20, 64, 0), "minecraft:oak_planks");

    Stopped stopped = site.stopped();

    assertTrue(stopped.summary().contains("cells_allowed"), stopped.summary());
  }

  @Test
  void countsNoSpanBetweenABeamsBearingsAndTheAbutments() {
    BridgeSite site = BridgeSite.straight("std_beam", 14);

    String summary = site.solved().summary();

    assertTrue(summary.startsWith("1 span of "), summary);
  }

  /// A line over flat ground that comes back past a rounded corner, nearer to it than the arc of
  /// that corner does.
  private static BridgeSite returning(
      long width, long ground, List<Position> path, Long... radius) {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.bounds = new Box(new Position(-64, 0, -64), new Position(191, 191, 127));
    site.ground = (_, _) -> ground;
    site.bridge.put("path", path);
    site.bridge.put("radius", List.of(radius));
    site.bridge.put("width", width);
    return site;
  }

  @Test
  void givesARoundedCornerItsStationThoughTheLineComesBackNearIt() {
    var path =
        List.of(
            new Position(2, 8, 10),
            new Position(14, 10, 10),
            new Position(50, 10, 10),
            new Position(50, 10, 50),
            new Position(80, 10, 50),
            new Position(80, 10, 4),
            new Position(50, 10, 4));

    returning(5, 6, path, 0L, 20L, 15L, 10L, 10L).solved();
  }

  @Test
  void stopsOnAGradeThatOnlyALaterPassCouldSpreadOut() {
    var path =
        List.of(
            new Position(0, 100, 0),
            new Position(100, 125, 0),
            new Position(100, 125, 100),
            new Position(160, 125, 100),
            new Position(160, 125, -12),
            new Position(60, 125, -12));
    BridgeSite site = returning(9, 80, path, 40L, 40L, 20L, 20L);
    site.bridge.put("max_grade", new Rational(1, 8));

    assertEquals(
        "The path of arch climbs 25 in 99 from station 0, steeper than the limit of 1 in 8.",
        site.stopped().summary());
  }

  @Test
  void laysAClimbWhoseCornersALaterPassComesNear() {
    var path =
        List.of(
            new Position(0, 100, 0),
            new Position(100, 110, 0),
            new Position(100, 120, 100),
            new Position(160, 126, 100),
            new Position(160, 140, -12),
            new Position(60, 150, -12));

    returning(9, 80, path, 40L, 40L, 20L, 20L).solved();
  }

  /// Arcs of 1 to 3 blocks on a line that returns to its own end.
  @Test
  void givesEveryLegOfAShortLineThatDoublesBackAStationOfItsOwn() {
    var corners =
        List.of(
            new Position(0, 101, 1),
            new Position(0, 100, 10),
            new Position(8, 100, 9),
            new Position(2, 100, 5),
            new Position(0, 100, 9));

    LaidLine laid = LaidLine.of(corners, List.of(0L, 3L, 1L, 2L, 0L));
    LaidLine stepped =
        laid.stepped(
            List.of(SteppedHeights.Deck.nearest(laid.stations(), laid.line().cells(3))), 1);

    assertTrue(
        laid.legs().stream().allMatch(leg -> leg.start() < leg.end()), laid.legs().toString());
    assertEquals(101, stepped.stations().getFirst().y());
    assertEquals(100, stepped.stations().getLast().y());
  }

  @Test
  void placesTheStepsOfALineThatEndsAtTheHeightItStartsFrom() {
    var corners = List.of(new Position(0, 64, 30), new Position(0, 76, 0), new Position(60, 64, 0));
    LaidLine laid = LaidLine.of(corners, List.of(0L, 0L, 0L));
    var deck = SteppedHeights.Deck.nearest(laid.stations(), laid.line().cells(15));

    assertNotEquals(laid.stations(), laid.stepped(List.of(deck), 1).stations());
  }

  /// The first leg passes 6 blocks from the last corner, nearer than the arc of that corner does.
  @Test
  void looksForARoundedCornerAfterTheStationOfTheCornerBeforeIt() {
    var corners =
        List.of(
            new Position(30, 70, -6),
            new Position(70, 70, -6),
            new Position(70, 70, 40),
            new Position(40, 70, 40),
            new Position(40, 70, 0),
            new Position(0, 70, 0));

    LaidLine laid = LaidLine.of(corners, List.of(0L, 5L, 5L, 10L, 20L, 0L));

    assertTrue(
        laid.legs().stream().allMatch(leg -> leg.start() < leg.end()), laid.legs().toString());
  }
}
