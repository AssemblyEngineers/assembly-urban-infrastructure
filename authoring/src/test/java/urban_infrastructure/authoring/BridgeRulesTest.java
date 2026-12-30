package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// What a type or a bridge may ask for that a proper bridge would not have. The deck is at height
/// 64 on a straight line toward +x, and the rock is level at 40 unless a test says otherwise.
final class BridgeRulesTest {
  @Test
  void solvesABridgeWithoutAbutmentsAndTellsWhatHangsOverItsEnds() {
    BridgeSite both = BridgeSite.straight("std_piers", 40);
    BridgeSite none = own("abutments = none", 40);

    built(both, both.solved());
    Solution open = built(none, none.solved());

    assertTrue(!both.block(0, 50, 0).equals("minecraft:air"));
    assertEquals("minecraft:air", none.block(0, 50, 0));
    assertEquals("minecraft:air", none.block(40, 50, 0));
    assertTrue(open.summary().contains("over the open start."), open.summary());
    assertTrue(open.summary().contains("over the open end."), open.summary());
  }

  @Test
  void standsAnAbutmentAtTheEndThatTheTypeNamesAlone() {
    BridgeSite site = own("abutments = start", 40);

    Solution solution = built(site, site.solved());

    assertTrue(!site.block(0, 50, 0).equals("minecraft:air"));
    assertEquals("minecraft:air", site.block(40, 50, 0));
    assertTrue(!solution.summary().contains("over the open start."), solution.summary());
    assertTrue(solution.summary().contains("over the open end."), solution.summary());
  }

  @Test
  void standsAFixedSupportAtAnOpenEnd() {
    BridgeSite site = BridgeSite.straight("std_beam", 14);
    site.types =
        site.types.replace("bridge_type std_beam {", "bridge_type std_beam {\n  abutments = none");

    Solution solution = built(site, site.solved());

    assertTrue(!site.block(1, 50, 0).equals("minecraft:air"), solution.summary());
    assertTrue(!site.block(13, 50, 0).equals("minecraft:air"), solution.summary());
  }

  @Test
  void solvesADeckWithAGapWhereTheBridgeAsksForOne() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.bridge.put("gaps", List.of(Map.of("from", 10L, "to", 12L)));

    built(site, site.solved());

    assertTrue(!site.block(9, 64, 0).equals("minecraft:air"));
    for (long x = 10; x <= 12; x++) {
      assertEquals("minecraft:air", site.block(x, 64, 0), "station " + x);
    }
    assertTrue(!site.block(13, 64, 0).equals("minecraft:air"));
  }

  @Test
  void refusesAGapOutsideTheBridgeOneOverAllOfItAndOneOfACarriedDeck() {
    BridgeSite past = BridgeSite.straight("std_piers", 40);
    past.bridge.put("gaps", List.of(Map.of("from", 10L, "to", 41L)));
    BridgeSite whole = BridgeSite.straight("std_piers", 40);
    whole.bridge.put("gaps", List.of(Map.of("from", 0L, "to", 40L)));
    BridgeSite carried = BridgeSite.straight("std_piers", 40);
    carried.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    carried.road.put("width", 3L);
    carried.bridge.remove("path");
    carried.bridge.remove("width");
    carried.bridge.put("carries", "road");
    carried.bridge.put("gaps", List.of(Map.of("from", 10L, "to", 12L)));

    assertEquals("gaps", member(past.stopped()));
    assertEquals("gaps", member(whole.stopped()));
    assertEquals("gaps", member(carried.stopped()));
  }

  @Test
  void stopsASupportThatIsBuiltOneBlockShort() {
    for (String members : List.of("", "floating = yes")) {
      BridgeSite site = own(members, 40);
      site.relaid =
          lowered -> {
            var cells = new LinkedHashMap<Position, LoweredCell>(((Lowered) lowered).cells());
            cells.keySet().removeIf(at -> at.y() == 41 && at.x() > 3 && at.x() < 37);
            return new Lowered(cells, ((Lowered) lowered).slots());
          };

      Stopped stopped = site.stopped();

      assertTrue(
          stopped.summary().contains("fail the check supports_reach_bearing"), stopped.summary());
    }
  }

  @Test
  void standsOnSoilWhereTheTypeAsksForGround() {
    BridgeSite rock = soil(BridgeSite.straight("std_piers", 40));
    BridgeSite ground = soil(own("", 40));
    ground.types = ground.types.replace("part = pier every", "bearing = ground part = pier every");
    BridgeSite abutments = soil(own("abutment_bearing = rock", 40));
    abutments.types =
        abutments.types.replace("part = pier every", "bearing = ground part = pier every");
    BridgeSite gravel = soil(own("", 40));
    gravel.types = gravel.types.replace("part = pier every", "bearing = ground part = pier every");
    gravel.rock = "minecraft:gravel";

    assertTrue(rock.stopped().summary().contains("rock"), rock.stopped().summary());
    built(ground, ground.solved());
    assertEquals("minecraft:dirt", ground.block(0, 40, 0));
    assertTrue(!ground.block(0, 41, 0).equals("minecraft:air"));
    abutments.stopped();
    gravel.stopped();
  }

  @Test
  void endsALegInTheAirWhereItsBearingIsNone() {
    BridgeSite site = own("", 40);
    site.types =
        site.types.replace("part = pier every", "bearing = none down = 5 part = pier every");

    built(site, site.solved());

    long pier = 0;
    for (long x = 4; x <= 36 && pier == 0; x++) {
      pier = site.block(x, 59, 0).equals("minecraft:air") ? 0 : x;
    }
    assertTrue(pier > 0, "no leg reaches 5 blocks down");
    assertEquals("minecraft:air", site.block(pier, 58, 0));
  }

  @Test
  void letsABridgeHangInTheAirOnlyWhereTheTypeSaysFloating() {
    String legs = "bearing = none down = 5 part = pier every";
    BridgeSite floating = own("abutments = none floating = yes", 40);
    floating.types = floating.types.replace("part = pier every", legs);
    BridgeSite held = own("abutments = none", 40);
    held.types = held.types.replace("part = pier every", legs);

    built(floating, floating.solved());
    Stopped stopped = held.stopped();

    assertTrue(stopped.summary().contains("fail the check nothing_floats"), stopped.summary());
  }

  @Test
  void refusesTheTrialWhenWaterStopsAnOtherwisePlacedLayout() {
    BridgeSite site = flooded(hanging(5), 54);

    var result = site.trial();
    var refused = assertInstanceOf(Supports.Answer.Refused.class, result.answer());
    var stop = site.stopped().stops().getFirst();

    assertInstanceOf(Supports.Answer.Placed.class, Supports.place(result.question()));
    assertEquals("over_water", refused.rejections().getFirst().reason());
    assertEquals(stop.box(), refused.rejections().getFirst().box());

    site.bridge.put("in_water", 1);
    assertInstanceOf(Supports.Answer.Placed.class, site.trial().answer());
    site.solved();
  }

  @Test
  void keepsTheClearHeightOverWaterUnderALegThatEndsInTheAir() {
    // Legs of 5 blocks end at 59, which leaves 4 over water at 54 and the 6 asked over water at 52.
    BridgeSite near = flooded(hanging(5), 54);
    BridgeSite far = flooded(hanging(5), 52);
    // Legs of 9 blocks end in water at 55, which in_water alone answers for.
    BridgeSite into = flooded(hanging(9), 55);
    into.bridge.put("in_water", 1);
    BridgeSite nothingAsked = flooded(hanging(5), 58);
    nothingAsked.settings.put("clear_over_water", 0L);
    // One block short of the 6 is too low for the place, not only for the finished bridge.
    BridgeSite short1 = flooded(hanging(5), 53);
    assertTrue(
        short1
            .stopped()
            .summary()
            .contains("a leg that ends in the air would be too low over water"),
        short1.stopped().summary());

    // Water that keeps a support out stops the solve, as under a cap, until in_water allows for it.
    assertTrue(
        near.stopped().summary().contains("a leg that ends in the air would be too low over water"),
        near.stopped().summary());
    near.bridge.put("in_water", 1);
    Solution low = built(near, near.solved());
    built(far, far.solved());
    built(into, into.solved());
    built(nothingAsked, nothingAsked.solved());

    assertTrue(
        low.summary().contains("a leg that ends in the air would be too low over water"),
        low.summary());
    assertTrue(!legAt(near, 59));
    assertTrue(legAt(far, 59));
    assertTrue(legAt(into, 55));
    assertTrue(legAt(nothingAsked, 59));
  }

  /// Whether anything of a leg stands at a height between the abutments.
  private static boolean legAt(BridgeSite site, long y) {
    return LongStream.rangeClosed(4, 36)
        .anyMatch(x -> !site.block(x, y, 0).equals("minecraft:air"));
  }

  @Test
  void asksForNoRoomOverARoadOrWaterWhereTheSettingIsZero() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.settings.put("clear_over_road", 0L);
    site.settings.put("clear_over_water", 0L);

    site.solved();
  }

  @Test
  void refusesAStepOfNoneAsTheLargestStep() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.bridge.put("max_step", 0L);

    assertEquals("max_step", member(site.stopped()));
  }

  @Test
  void solvesAStretchOnSandThatHasRockUnderIt() {
    for (String type : List.of("std_piers", "std_beam")) {
      BridgeSite site = BridgeSite.straight(type, 40);
      site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
      site.road.put("width", 5L);
      site.bridge.remove("path");
      site.bridge.remove("width");
      site.bridge.put("carries", "road");
      site.ground = (_, _) -> 60;
      for (long x = -10; x <= 50; x++) {
        for (long y = 61; y <= 63; y++) {
          for (long z = -10; z <= 10; z++) {
            site.blocks.put(new Position(x, y, z), "minecraft:sand");
          }
        }
      }

      Solution solution = site.solved();

      assertTrue(
          solution.summary().startsWith("Nothing to bridge"), type + ": " + solution.summary());
    }
  }

  @Test
  void countsNoSpanOverAnOpenEnd() {
    // The boxes leave out the pier nearest each end, so that 15 stations hang past the last one.
    var keep =
        List.of(
            new Box(new Position(-4, 45, -4), new Position(13, 50, 4)),
            new Box(new Position(27, 45, -4), new Position(44, 50, 4)));
    BridgeSite open = own("abutments = none max_span = 8", 40);
    open.bridge.put("keep", keep);
    BridgeSite held = own("max_span = 8", 40);
    held.bridge.put("keep", keep);

    // With one end open the two halves of a layout differ, and are searched in another way.
    BridgeSite oneEnd = own("abutments = start max_span = 8", 40);
    oneEnd.bridge.put("keep", List.of(keep.getLast()));

    String both = open.solved().summary();
    String one = oneEnd.solved().summary();

    assertEquals("max_span", member(held.stopped()));
    assertTrue(both.contains(" 16 stations hang over the open end."), both);
    assertTrue(one.contains(" 16 stations hang over the open end."), one);
    assertTrue(!one.contains("open start"), one);
    String whole = own("", 40).solved().summary();
    assertTrue(!whole.contains(" over the open "), whole);
  }

  @Test
  void holdsNoGroundForAnEndThatIsOpen() {
    BridgeSite open = own("abutments = none", 40);
    BridgeSite both = own("", 40);

    assertEquals(List.of(), ends(both.solved(), 1000));
    assertEquals(List.of(0, 40), ends(both.solved(), 0));
    assertEquals(List.of(), ends(open.solved(), 0));
  }

  @Test
  void laysNoAbutmentAtAnOpenEndOverGroundThatOffersOne() {
    BridgeSite site = own("abutments = end", 40);
    BridgeDesign design = site.design();

    TypeLayout layout = TypeLayout.lay(design.type(), design.over(Ground.level(40)));
    var lowered = (Lowered) design.problem().lower(layout.forms());

    assertTrue(!lowered.cells().containsKey(new Position(0, 50, 0)));
    assertTrue(lowered.cells().containsKey(new Position(40, 50, 0)));
  }

  @Test
  void tiesNoLineToADeckThatAGapTakesAway() {
    String beams =
        """
        bridge_type beams {
          supports = [
            { name = post part = pier every = 10 side = both across = 2 long = 1 wide = 1 rise = 3 }
          ]
          braces = [
            { brace = crossbeam from = post to = post to_side = opposite clear_over_deck = 4 }
          ]
        }
        """;
    BridgeSite whole = BridgeSite.straight("beams", 40);
    whole.types = whole.types + beams;
    BridgeSite gapped = BridgeSite.straight("beams", 40);
    gapped.types = gapped.types + beams;
    gapped.bridge.put("gaps", List.of(Map.of("from", 5L, "to", 35L)));

    assertEquals(0, braces(whole));
    assertTrue(braces(gapped) > 0);
  }

  @Test
  void asksForNoRoomOverARoadThatPassesThroughAGap() {
    BridgeSite whole = overRoad(List.of(new Position(11, 60, -30), new Position(11, 60, 30)));
    BridgeSite gapped = overRoad(List.of(new Position(11, 60, -30), new Position(11, 60, 30)));
    gapped.bridge.put("gaps", List.of(Map.of("from", 9L, "to", 13L)));

    whole.stopped();
    gapped.solved();
  }

  @Test
  void saysHowMuchIsClearAtTheLowestPlaceAndHowMuchIsNeeded() {
    BridgeSite site = overRoad(List.of(new Position(20, 57, -3), new Position(20, 63, 3)));

    assertEquals(
        "The bridge arch has no layout: at station 20, the bridge leaves 2 blocks clear over road,"
            + " which needs 4.",
        site.stopped().summary());
  }

  @Test
  void saysThatTheBridgeWouldTakeABlockRatherThanThatItLeavesNoRoom() {
    BridgeSite site = overRoad(List.of(new Position(20, 64, -30), new Position(20, 64, 30)));
    site.settings.put("clear_over_road", 0L);

    String summary = site.stopped().summary();

    assertTrue(summary.contains(", the bridge would take blocks of road."), summary);
  }

  @Test
  void leavesAKeepBoxUnderALegThatEndsInTheAir() {
    BridgeSite site = own("", 40);
    site.types =
        site.types.replace("part = pier every", "bearing = none down = 5 part = pier every");
    site.bridge.put("keep", List.of(new Box(new Position(4, 45, -4), new Position(36, 50, 4))));

    built(site, site.solved());

    assertTrue(
        LongStream.rangeClosed(4, 36).anyMatch(x -> !site.block(x, 59, 0).equals("minecraft:air")),
        "the piers were left out");
  }

  /// A bridge on piers over a road one block wide, which it crosses.
  private static BridgeSite overRoad(List<Position> road) {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.road.put("line", road);
    site.road.put("width", 1L);
    Position from = road.getFirst();
    for (long z = -30; z <= 30 && from.y() == road.getLast().y(); z++) {
      site.blocks.put(new Position(from.x(), from.y(), z), "minecraft:gray_concrete");
    }
    site.bridge.put("crosses", List.of("road"));
    return site;
  }

  private static int braces(BridgeSite site) {
    BridgeDesign design = site.design();
    return TypeLayout.lay(design.type(), design.over(Ground.level(40))).members().braces().size();
  }

  /// The ends of the line, 0 and 40, at which the formation holds the column on its center line at
  /// the block under the deck, or those of another column.
  private static List<Integer> ends(Solution solution, int beyond) {
    return Formation.decode(solution.others().getFirst().data()).rows().stream()
        .filter(row -> row.z() == 0 && row.topY() == 63)
        .map(row -> row.x() - beyond)
        .filter(x -> x == 0 || x == 40)
        .sorted()
        .toList();
  }

  @Test
  void refusesAGapThatStartsBeforeTheLine() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.bridge.put("gaps", List.of(Map.of("from", -1L, "to", 3L)));

    assertEquals("gaps", member(site.stopped()));
  }

  @Test
  void buildsEveryColumnOfDeckBesideAGap() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.bridge.put("gaps", List.of(Map.of("from", 10L, "to", 12L)));

    built(site, site.solved());

    for (long x = 0; x <= 40; x++) {
      for (long z = -1; z <= 1; z++) {
        boolean gap = x >= 10 && x <= 12;
        assertEquals(gap, site.block(x, 64, z).equals("minecraft:air"), x + " " + z);
      }
    }
  }

  @Test
  void buildsAnAbutmentWholeUnderAGapOverItsEnd() {
    BridgeSite whole = BridgeSite.straight("std_beam", 16);
    BridgeSite gapped = BridgeSite.straight("std_beam", 16);
    // The deck is wider than the beam under it, which would give its own columns a bearing.
    whole.bridge.put("width", 9L);
    gapped.bridge.put("width", 9L);
    gapped.bridge.put("gaps", List.of(Map.of("from", 0L, "to", 1L)));

    built(whole, whole.solved());
    built(gapped, gapped.solved());

    for (long x = 0; x <= 1; x++) {
      for (long y = 40; y <= 62; y++) {
        for (long z = -4; z <= 4; z++) {
          assertEquals(whole.block(x, y, z), gapped.block(x, y, z), x + " " + y + " " + z);
        }
      }
    }
  }

  @Test
  void movesALegThatEndsInTheAirForABoxAtItsLastBlock() {
    BridgeSite free = hanging(5);
    built(free, free.solved());
    long foot = LongStream.rangeClosed(41, 63).filter(y -> legAt(free, y)).findFirst().getAsLong();
    BridgeSite kept = hanging(5);
    kept.bridge.put("keep", List.of(new Box(new Position(4, foot, -4), new Position(36, foot, 4))));

    built(kept, kept.solved());

    assertTrue(!legAt(kept, foot));
  }

  @Test
  void standsNoLegThatEndsInTheAirOnARoadThoughItNeedsNoRoom() {
    BridgeSite free = hanging(5);
    built(free, free.solved());
    long foot = LongStream.rangeClosed(41, 63).filter(y -> legAt(free, y)).findFirst().getAsLong();
    BridgeSite site =
        overRoad(List.of(new Position(16, foot - 1, -30), new Position(16, foot - 1, 30)));
    site.types = hanging(5).types;
    site.settings.put("clear_over_road", 0L);

    built(site, site.solved());

    assertEquals("minecraft:air", site.block(16, foot, 0));
  }

  @Test
  void givesTheClearHeightOverWaterAsWhatAShortfallOverWaterNeeds() {
    BridgeSite site = flooded(BridgeSite.straight("std_piers", 40).valley(40), 61);
    site.bridge.put("in_water", 1);

    String summary = site.stopped().summary();

    assertTrue(summary.contains(" clear over water, which needs 6."), summary);
  }

  @Test
  void tellsTheCheckTheLargestStepThatTheBridgeAsksFor() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.bridge.put("max_step", 2L);
    BridgeDesign design = site.design();

    TypeLayout layout = TypeLayout.lay(design.type(), design.over(Ground.level(40)));

    assertEquals(2, layout.members().asked().maxStep());
  }

  @Test
  void cutsTheDeckOfASlantByTheStationsOfAGap() {
    BridgeSite whole = BridgeSite.straight("std_piers", 40);
    whole.bridge.put("path", List.of(new Position(0, 64, 0), new Position(40, 64, 20)));
    BridgeSite gapped = BridgeSite.straight("std_piers", 40);
    gapped.bridge.put("path", List.of(new Position(0, 64, 0), new Position(40, 64, 20)));
    whole.bridge.put("width", 5L);
    gapped.bridge.put("width", 5L);
    gapped.bridge.put("gaps", List.of(Map.of("from", 10L, "to", 12L)));
    List<Position> stations = whole.design().line().stations();

    built(whole, whole.solved());
    built(gapped, gapped.solved());

    for (long x = -3; x <= 43; x++) {
      for (long z = -5; z <= 25; z++) {
        boolean gap = stationBeside(stations, x, z) >= 10 && stationBeside(stations, x, z) <= 12;
        // The deck and the parapet on it.
        for (long y = 64; y <= 65; y++) {
          String expected = gap ? "minecraft:air" : whole.block(x, y, z);
          assertEquals(
              expected.equals("minecraft:air"),
              gapped.block(x, y, z).equals("minecraft:air"),
              x + " " + y + " " + z);
        }
      }
    }
  }

  /// The station of the line to (40, 20) that a column is abreast of: the one whose cell it holds,
  /// or else the nearest along the line, the earlier of two.
  private static int stationBeside(List<Position> stations, long x, long z) {
    int beside = 0;
    long nearest = Long.MAX_VALUE;
    for (int k = 0; k < stations.size(); k++) {
      Position station = stations.get(k);
      if (station.x() == x && station.z() == z) {
        return k;
      }
      long along = Math.abs(2 * (station.x() - x) + (station.z() - z));
      if (along < nearest) {
        nearest = along;
        beside = k;
      }
    }
    return beside;
  }

  @Test
  void needsNoSupportWhereItIsWantedOnGroundWhateverBarsItThere() {
    // The deck lies on a ridge three stations long, with water too close under a cap on both sides.
    BridgeSite site = BridgeSite.straight("std_bents", 40);
    site.bridge.put("in_water", 1);
    site.ground = (x, _) -> x >= 13 && x <= 15 ? 63 : 40;
    for (long x = 7; x <= 21; x++) {
      for (long z = -10; z <= 10; z++) {
        for (long y = 41; y <= 57 && (x < 13 || x > 15); y++) {
          site.blocks.put(new Position(x, y, z), "minecraft:water");
        }
      }
    }

    String summary = site.solved().summary();

    assertTrue(summary.contains("is left out"), summary);
  }

  /// A bridge on a copy of the type on piers that has these members too.
  private static BridgeSite own(String members, long length) {
    BridgeSite site = BridgeSite.straight("std_piers", length);
    site.types =
        site.types.replace("bridge_type std_piers {", "bridge_type std_piers {\n  " + members);
    return site;
  }

  @Test
  void needsNoSupportWhereTheDeckLiesOnTheGround() {
    BridgeSite middle = own("", 40);
    middle.ground = (x, _) -> x >= 10 && x <= 30 ? 63 : 40;
    BridgeSite side = own("", 40);
    side.ground = (x, _) -> x <= 20 ? 63 : 40;

    for (BridgeSite site : List.of(middle, side)) {
      String summary = site.solved().summary();
      assertTrue(summary.contains("the ground takes every leg"), summary);
    }
  }

  @Test
  void countsTheGroundUnderTheDeckAsBearingForMaxSpan() {
    // The box leaves no pier from station 9 to station 31.
    var keep = List.of(new Box(new Position(9, 45, -4), new Position(31, 58, 4)));
    BridgeSite lies = own("max_span = 8", 40);
    lies.bridge.put("keep", keep);
    lies.ground = (x, _) -> x >= 15 && x <= 25 ? 63 : 40;
    BridgeSite thin = own("max_span = 8", 40);
    thin.bridge.put("keep", keep);
    thin.ground = (x, _) -> x >= 10 && x <= 11 ? 63 : 40;

    String summary = lies.solved().summary();

    assertTrue(summary.startsWith("4 spans, the longest 6 stations. "), summary);
    assertEquals("max_span", member(thin.stopped()));
  }

  @Test
  void needsNoSupportInAGapOverGroundAtTheDecksHeight() {
    BridgeSite site = own("", 39);
    site.bridge.put("width", 5L);
    site.ground = (x, _) -> x >= 10 && x <= 30 ? 63 : 40;
    site.bridge.put("gaps", List.of(Map.of("from", 12L, "to", 28L)));

    String summary = built(site, site.solved()).summary();

    assertTrue(summary.contains("the ground takes every leg"), summary);
  }

  @Test
  void countsNoStationOfAGapOverAGorgeAsHeld() {
    BridgeSite site = own("max_span = 8", 40);
    site.bridge.put("keep", List.of(new Box(new Position(9, 45, -4), new Position(31, 58, 4))));
    site.bridge.put("gaps", List.of(Map.of("from", 9L, "to", 31L)));

    assertEquals("max_span", member(site.stopped()));
  }

  @Test
  void needsNoSupportWhereTheGroundTakesItsLegsThoughTheDeckReachesPastIt() {
    // Ground under the middle of the deck only, and a bank that runs out from under it on a slant.
    BridgeSite middle = own("max_span = 8", 40);
    middle.bridge.put("width", 5L);
    middle.ground = (_, z) -> Math.abs(z) <= 1 ? 63 : 40;
    BridgeSite slant = own("", 49);
    slant.bridge.put("width", 9L);
    slant.ground = (x, z) -> x + 2 * z <= 15 ? 63 : 40;

    for (BridgeSite site : List.of(middle, slant)) {
      String summary = built(site, site.solved()).summary();
      assertTrue(summary.contains("the ground takes every leg"), summary);
    }
  }

  @Test
  void countsTheSpansBetweenThePlacesThatTheGroundHoldsUnderTheLegs() {
    BridgeSite site = own("", 40);
    site.bridge.put("width", 5L);
    site.ground = (_, z) -> Math.abs(z) <= 1 ? 63 : 40;

    String summary = site.solved().summary();

    assertTrue(summary.startsWith("2 spans, the longest 3 stations."), summary);
  }

  @Test
  void holdsNoPlaceByGroundUnderOnlySomeOfASupportsLegs() {
    // Piers two stations long under a deck that reaches past the ground. The box leaves none from
    // station 9 to station 31, and the ground there is under every other station.
    BridgeSite site = own("max_span = 8", 40);
    site.types = site.types.replace("part = pier every = 8", "part = pier every = 8 long = 2");
    site.bridge.put("width", 5L);
    site.bridge.put("keep", List.of(new Box(new Position(9, 45, -4), new Position(31, 58, 4))));
    site.ground = (x, z) -> x >= 15 && x <= 25 && x % 2 == 0 && Math.abs(z) <= 1 ? 63 : 40;

    assertEquals("max_span", member(site.stopped()));
  }

  @Test
  void oneLyingPlaceInReachDoesNotExcuseASupportWantedElsewhere() {
    // A ridge two stations long past where the support is wanted, with water too close under a
    // cap wherever the ground does not stand.
    BridgeSite site = BridgeSite.straight("std_bents", 40);
    site.bridge.put("in_water", 1);
    site.bridge.put("width", 5L);
    site.ground = (x, _) -> x >= 17 && x <= 18 ? 63 : 40;
    for (long x = 7; x <= 21; x++) {
      for (long z = -10; z <= 10; z++) {
        for (long y = 41; y <= 57 && (x < 17 || x > 18); y++) {
          site.blocks.put(new Position(x, y, z), "minecraft:water");
        }
      }
    }

    String summary = site.stopped().summary();

    assertTrue(summary.contains("a cap would be too low over water"), summary);
  }

  /// A bridge on a copy of the type on piers whose legs end in the air, so many blocks down.
  private static BridgeSite hanging(long down) {
    BridgeSite site = own("", 40);
    site.types =
        site.types.replace(
            "part = pier every", "bearing = none down = " + down + " part = pier every");
    return site;
  }

  /// Water over the rock, up to a height, clear of the abutments.
  private static BridgeSite flooded(BridgeSite site, long level) {
    for (long x = 2; x <= 38; x++) {
      for (long z = -10; z <= 10; z++) {
        for (long y = 41; y <= level; y++) {
          site.blocks.put(new Position(x, y, z), "minecraft:water");
        }
      }
    }
    return site;
  }

  private static BridgeSite soil(BridgeSite site) {
    site.rock = "minecraft:dirt";
    return site;
  }

  private static Solution built(BridgeSite site, Solution solution) {
    site.build(site.accept(solution));
    return solution;
  }

  private static String member(Stopped stopped) {
    return stopped.stops().getFirst().subject().orElseThrow().member().text();
  }
}
