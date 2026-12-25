package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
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

  /// A bridge on a copy of the type on piers that has these members too.
  private static BridgeSite own(String members, long length) {
    BridgeSite site = BridgeSite.straight("std_piers", length);
    site.types =
        site.types.replace("bridge_type std_piers {", "bridge_type std_piers {\n  " + members);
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
