package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Bridges whose guide changes across, solved whole: over piers that a `keep` box moves, which
/// moves the guide over the other piers, and in over the deck.
final class SwungGuideTest {
  /// A guide from 1/4 to 3/4 with a pier at each end, each in its reach, and one under its middle.
  private static BridgeSite site(String points, String footing, long within) {
    var site = BridgeSite.straight("t", 80);
    site.types =
        """
        bridge_type t {
          abutment = abutment
          guides = [
            { name = g side = both across = 2 base = soffit up = -4 from = 1/4 to = 3/4 join = steps
              part = rib }
          ]
          points = [%s]
          supports = [
            { part = a at = 1/4 to = g side = both across = 2 long = 1 wide = 1 %s },
            { part = m at = 1/2 within = %d to = g side = both across = 2 long = 1 wide = 1 %s },
            { part = b at = 3/4 within = 6 to = g side = both across = 2 long = 1 wide = 1 %s }
          ]
        }
        """
            .formatted(points, footing, within, footing, footing);
    return site;
  }

  private static final String IN = "{ guide = g at = 0 across = 6 }, { guide = g at = 1/2 }";

  private static final String OUT = "{ guide = g at = 0 }, { guide = g at = 1/2 across = 6 }";

  /// Keeps the pier at 3/4 off station 60.
  private static BridgeSite keep(BridgeSite site) {
    site.bridge.put("keep", List.of(new Box(new Position(57, 0, -30), new Position(61, 50, 30))));
    return site;
  }

  /// Somebody's planks on the ground under both legs of a pier at a station and an offset.
  private static void planks(BridgeSite site, long station, long across) {
    for (long z : new long[] {-across, across}) {
      site.blocks.put(new Position(station, 41, z), "minecraft:oak_planks");
    }
  }

  /// The offsets of the columns that stand on the ground at a station, once the bridge is built.
  private static Set<Long> standing(BridgeSite site, Solution solution, long station) {
    site.build(site.accept(solution));
    return site.changes().keySet().stream()
        .filter(at -> at.x() == station && at.y() == 41)
        .map(Position::z)
        .collect(Collectors.toSet());
  }

  @Test
  void settlesWithTheGuideMovedAndTheBlockUnderRockBuried() {
    BridgeSite site = keep(site(IN, "", 0));
    site.blocks.put(new Position(8, 39, 0), "minecraft:cobblestone");

    var settled = site.trial();
    var placed = assertInstanceOf(Supports.Answer.Placed.class, settled.answer());
    Supports.Row middle = settled.question().rows().get(1).standing().orElseThrow().apply(40);
    assertEquals(List.of(-9L, 9L), middle.holds());
    assertEquals(List.of(0, 0, 2), placed.places().stream().map(Supports.Place::move).toList());
    Ground ground = Supports.ground(settled.question(), placed);
    BridgeDesign design = site.design();
    TypeLayout laid = TypeLayout.lay(design.type(), design.over(ground));
    var lowered = (Lowered) design.problem().lower(laid.forms());

    assertEquals(Set.of(-9L, 9L), standing(site, site.solved(), 40));
    assertEquals(
        Set.of(-9L, 9L),
        lowered.cells().keySet().stream()
            .filter(at -> at.x() == 40 && at.y() == 41)
            .map(Position::z)
            .collect(Collectors.toSet()));
  }

  @Test
  void appliesAProtectionThatLetsTheProposingElementThroughAfterTheGuideMoves() {
    BridgeSite site = keep(site(OUT, "", 0));
    var box = new Box(new Position(40, 0, -3), new Position(40, 43, 3));
    site.newProtections.add(box);

    var settled = site.trial();
    var refused = assertInstanceOf(Supports.Answer.Refused.class, settled.answer());
    site.protections.add(box);
    var stopped = site.stopped();

    assertEquals(List.of(box), settled.question().keepOut().protections());
    assertEquals(40, refused.rejections().getFirst().station());
    assertEquals(stopped.stops().getFirst().box(), refused.rejections().getFirst().box());
  }

  @Test
  void refusesAnAbutmentWhereNothingBears() {
    BridgeSite site = BridgeSite.straight("t", 40);
    site.types = "bridge_type t { abutment = abutment }";
    site.rock = "minecraft:dirt";

    var refused = assertInstanceOf(Supports.Answer.Refused.class, site.trial().answer());
    var stop = site.stopped().stops().getFirst();

    assertEquals(stop.reason(), refused.rejections().getFirst().reason());
    assertEquals(stop.box(), refused.rejections().getFirst().box());
    assertEquals(0, refused.rejections().getFirst().station());
  }

  @Test
  void rejectsMissingInputsBeforeTryingAPlacement() {
    BridgeDesign design = site(IN, "", 0).design();
    var supports = TypeSupports.of(design.type(), design.request());

    assertThrows(
        NullPointerException.class,
        () ->
            supports.settle(
                null, design.world(), Set.of(), List.of(), false, Set.of(), Optional.empty()));
    assertThrows(
        NullPointerException.class,
        () ->
            supports.settle(
                design.problem(), null, Set.of(), List.of(), false, Set.of(), Optional.empty()));
    assertThrows(
        NullPointerException.class,
        () ->
            supports.settle(
                design.problem(),
                design.world(),
                null,
                List.of(),
                false,
                Set.of(),
                Optional.empty()));
    assertThrows(
        NullPointerException.class,
        () ->
            supports.settle(
                design.problem(),
                design.world(),
                Set.of(),
                null,
                false,
                Set.of(),
                Optional.empty()));
  }

  @Test
  void returnsTheCurrentQuestionWhenTheWalkCannotLayALeg() {
    BridgeSite site = BridgeSite.straight("t", 40);
    site.types =
        """
        bridge_type t {
          abutment = abutment
          supports = [{ part = pier at = 1/2 side = right across = 2 long = 1 wide = 1 }]
        }
        """;
    site.relaid =
        lowering -> {
          var lowered = (Lowered) lowering;
          var probe = lowered.slots().get(new Name("probe"));
          if (probe != null && probe.points().getFirst().at().z() == 3) {
            return new Lowered(lowered.cells(), Map.of());
          }
          return lowered;
        };

    var trial = site.trial();
    var refused = assertInstanceOf(Supports.Answer.Refused.class, trial.answer());
    var stop = site.stopped().stops().getFirst();

    assertEquals(1, trial.question().rows().size());
    assertEquals(stop.reason(), refused.rejections().getFirst().reason());
    assertEquals(stop.box(), refused.rejections().getFirst().box());
  }

  @Test
  void requiresTheNewBridgesOwnKeepBoxesEvenWhenEmpty() {
    BridgeDesign design = site(IN, "", 0).design();
    TypeRequest request = design.request();
    var bare =
        new TypeRequest(
            request.line(),
            request.lower(),
            request.kit(),
            request.ground(),
            request.roles(),
            request.deck(),
            request.choices(),
            request.kitPath());
    var supports = TypeSupports.of(design.type(), bare);

    assertThrows(
        IllegalArgumentException.class,
        () ->
            supports.settle(
                design.problem(),
                design.world(),
                Set.of(),
                List.of(),
                false,
                Set.of(),
                Optional.empty()));
  }

  @Test
  void judgesAPierWhereALaterPiersMoveTakesTheGuide() {
    BridgeSite site = keep(site(IN, "", 0));

    assertEquals(Set.of(-9L, 9L), standing(site, site.solved(), 40));
  }

  @Test
  void knowsWhatIsBuriedWhenTheSupportsArePlacedAgain() {
    BridgeSite site = keep(site(IN, "", 0));
    // Under the rock beneath the deck, away from every pier.
    site.blocks.put(new Position(8, 39, 0), "minecraft:cobblestone");

    assertEquals(Set.of(-9L, 9L), standing(site, site.solved(), 40));
  }

  @Test
  void stopsAtThePierThatTheGuideTakesOverSomethingBuilt() {
    BridgeSite site = keep(site(IN, "", 0));
    planks(site, 40, 9);

    String reason = site.stopped().summary();

    assertTrue(reason.contains("at station 40, the minecraft:oak_planks at [40, 41, "), reason);
  }

  @Test
  void movesThePierInItsReachWhereTheGuideTakesItOverSomethingBuilt() {
    BridgeSite site = keep(site(IN, "", 4));
    planks(site, 40, 9);

    Solution solution = site.solved();

    assertTrue(
        solution.summary().contains("The support wanted at station 40 stands at station 39"),
        solution.summary());
  }

  @Test
  void judgesAPierThatAGuideSwingingByOneBlockTakesElsewhere() {
    String one = "{ guide = g at = 0 }, { guide = g at = 1/2 across = 1 }";

    keep(site(one, "footing = foot", 0)).solved();
  }

  @Test
  void judgesAPierUnderAStraightGuideThatAMoveTakesElsewhere() {
    String climbing =
        "{ guide = g at = 0 }, { guide = g at = 2/5 }, { guide = g at = 3/5 across = 8 },"
            + " { guide = g at = 1 across = 8 }";
    BridgeSite site = keep(site(climbing, "footing = foot", 0));
    site.types = site.types.replace("join = steps", "join = straight");

    site.solved();
  }

  @Test
  void doesNotJudgeAPierWhereALaterPiersMoveTakesTheGuideFrom() {
    // Without the move the pier at 1/2 stands 9 out, and with it 3.
    BridgeSite clear = boxed(keep(site(OUT, "", 0)), 9);
    assertEquals(Set.of(-3L, 3L), standing(clear, clear.solved(), 40));

    String reason = boxed(keep(site(OUT, "", 0)), 3).stopped().summary();

    assertTrue(reason.contains("at station 40, a keep box is in the way"), reason);
  }

  /// A pier 2 long that moves past the middle of the bridge, where the guide it holds up ends. Its
  /// middle station has then moved one more or one less than its first.
  @Test
  void judgesALongPierThatMovesPastTheMiddleByTheMoveOfItsFirstStation() {
    var site = BridgeSite.straight("t", 40);
    site.types =
        """
        bridge_type t {
          abutment = abutment
          guides = [
            { name = g side = both across = 2 base = soffit up = -4 from = 0 to = 1/2 join = steps
              part = rib }
          ]
          points = [{ guide = g at = 0 }, { guide = g at = 1 across = 1 }]
          supports = [
            { part = a at = 0 to = g side = both across = 2 long = 1 wide = 1 },
            { part = m at = 1/2 within = 4 to = g side = both across = 2 long = 2 wide = 1 }
          ]
        }
        """;
    site.bridge.put("keep", List.of(new Box(new Position(17, 0, -30), new Position(20, 50, 30))));

    Solution solution = site.solved();

    assertTrue(
        solution.summary().contains("The support wanted at station 20 stands at station 22"),
        solution.summary());
  }

  /// Ribs that start and end beside a deck 7 wide and lean in over it between.
  @Test
  void buildsRibsThatLeanInOverTheDeck() {
    var site = BridgeSite.straight("t", 40);
    site.bridge.put("width", 7L);
    site.types =
        """
        bridge_type t {
          abutment = abutment
          max_span = 96
          guides = [{ name = arch side = both across = 1 join = smooth part = rib }]
          points = [
            { guide = arch at = 0 },
            { guide = arch at = 1/4 up = 11 across = -1 },
            { guide = arch at = 1/2 up = 15 across = -3 },
            { guide = arch at = 3/4 up = 11 across = -1 },
            { guide = arch at = 1 }
          ]
          supports = [
            { part = bearing at = 0 to = arch side = both across = 1 long = 1 wide = 1
              footing = foot },
            { part = bearing at = 1 to = arch side = both across = 1 long = 1 wide = 1
              footing = foot }
          ]
        }
        """;

    site.solved();
  }

  /// A rib that steps from 1 up beside a deck 7 wide to 12 up over it. A join at the low station
  /// would stand in the road, so the high one takes the columns out to it.
  @Test
  void fillsAStepBesideTheDeckAtTheStationThatKeepsTheRoadFree() {
    var site = BridgeSite.straight("t", 40);
    site.bridge.put("width", 7L);
    site.types =
        """
        bridge_type t {
          abutment = abutment
          max_span = 96
          guides = [{ name = g side = both across = 1 up = 1 join = steps part = rib }]
          points = [{ guide = g at = 0 }, { guide = g at = 1/4 up = 11 across = -3 },
            { guide = g at = 3/4 }]
          supports = [
            { part = p at = 0 to = g side = both across = 1 long = 1 wide = 1 },
            { part = q at = 1 to = g side = both across = 1 long = 1 wide = 1 }
          ]
        }
        """;

    Solution solution = site.solved();

    site.build(site.accept(solution));
    List<Position> inTheRoad =
        site.changes().keySet().stream()
            .filter(at -> Math.abs(at.z()) <= 2 && at.y() > 64 && at.y() <= 68)
            .toList();
    assertEquals(List.of(), inTheRoad);
    // The road is counted from the deck, which at the far step is higher than at the start.
    var climbing = BridgeSite.straight("t", 40);
    climbing.bridge.putAll(site.bridge);
    climbing.bridge.put("path", List.of(new Position(0, 64, 0), new Position(40, 70, 0)));
    climbing.types = site.types;
    climbing.solved();
  }

  /// Arch ribs beside a deck 7 wide that lean in over it and step across on the way, with the
  /// type's abutment members and the supports' bearing as given.
  private static BridgeSite ribs(String abutments, String bearing) {
    var site = BridgeSite.straight("t", 40);
    site.bridge.put("width", 7L);
    site.types =
        """
        bridge_type t {
          %s
          max_span = 96
          guides = [{ name = arch side = both across = 1 join = smooth part = rib }]
          points = [
            { guide = arch at = 0 },
            { guide = arch at = 1/4 up = 11 across = -1 },
            { guide = arch at = 1/2 up = 15 across = -3 },
            { guide = arch at = 3/4 up = 11 across = -1 },
            { guide = arch at = 1 }
          ]
          supports = [
            { part = bearing at = 0 to = arch side = both across = 1 long = 1 wide = 1 %s },
            { part = bearing at = 1 to = arch side = both across = 1 long = 1 wide = 1 %s }
          ]
        }
        """
            .formatted(abutments, bearing, bearing);
    return site;
  }

  /// The blocks that a site's bridge sets above its deck.
  private static Set<Position> overTheDeck(BridgeSite site) {
    site.build(site.accept(site.solved()));
    return site.changes().keySet().stream().filter(at -> at.y() > 64).collect(Collectors.toSet());
  }

  @Test
  void laysAGuideAcrossAGapAsOverAWholeDeck() {
    BridgeSite gapped = ribs("abutment = abutment", "");
    gapped.bridge.put("gaps", List.of(Map.of("from", 8L, "to", 12L)));

    Set<Position> across = overTheDeck(gapped);

    assertEquals(overTheDeck(ribs("abutment = abutment", "")), across);
    assertTrue(across.stream().anyMatch(at -> at.x() == 10), across.toString());
    assertTrue(
        gapped.changes().keySet().stream()
            .noneMatch(at -> at.x() == 10 && at.y() == 64 && at.z() == 0));
  }

  @Test
  void laysAGuideOverOpenEndsOfAFloatingBridge() {
    BridgeSite floating = ribs("abutments = none floating = yes", "bearing = none down = 3");

    Set<Position> open = overTheDeck(floating);

    assertEquals(overTheDeck(ribs("abutment = abutment", "")), open);
  }

  @Test
  void hangsALegThatEndsInTheAirUnderTheGuideWhereItHasMovedAcross() {
    BridgeSite site = site(OUT, "", 0);
    site.types =
        site.types.replace("part = m at = 1/2", "part = m at = 1/2 bearing = none down = 5");

    site.build(site.accept(site.solved()));

    // The rib is at height 60, 9 out on each side at station 40, and the leg of 5 is under it.
    Set<Position> hung =
        site.changes().keySet().stream()
            .filter(at -> at.x() == 40 && at.y() < 60)
            .collect(Collectors.toSet());
    var expected = new HashSet<Position>();
    for (long y = 55; y < 60; y++) {
      expected.add(new Position(40, y, -9));
      expected.add(new Position(40, y, 9));
    }
    assertEquals(expected, hung);
  }

  /// Keeps the ground under both legs of a pier at station 40 and an offset.
  private static BridgeSite boxed(BridgeSite site, long across) {
    var boxes = new ArrayList<Object>((List<?>) site.bridge.get("keep"));
    for (long z : new long[] {-across, across}) {
      boxes.add(new Box(new Position(40, 0, z), new Position(40, 43, z)));
    }
    site.bridge.put("keep", boxes);
    return site;
  }
}
