package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.check.HandBuilt.BEAM;
import static urban_infrastructure.authoring.check.HandBuilt.assertOnly;
import static urban_infrastructure.authoring.check.HandBuilt.assertSound;
import static urban_infrastructure.authoring.check.HandBuilt.at;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The rows about members, each on the sound bridge with one thing about a member made wrong.
///
/// The bridge's deck is at height 10 over z 0 to 2, on abutments at x 0 and 10 and a pier at x 5
/// whose legs at z 0 and 2 end at height 7 under a cap.
final class CheckJoinedTest {
  /// A rib beside the deck, on the side of z 3, from one abutment to the other.
  private static final List<Position> RIB =
      LongStream.rangeClosed(0, 10).mapToObj(x -> at(x, 10, 3)).toList();

  private static final Set<Position> ENDS = Set.of(at(0, 10, 2), at(10, 10, 2));

  /// A post under the deck beside the pier, from its left leg to the deck.
  private static final List<Position> POST = List.of(at(4, 7, 0), at(4, 8, 0), at(4, 9, 0));

  private static final Set<Position> LEG =
      IntStream.rangeClosed(1, 7).mapToObj(y -> at(5, y, 0)).collect(Collectors.toSet());

  private static HandBuilt ribbed() {
    HandBuilt bridge = HandBuilt.bridge();
    RIB.forEach(at -> bridge.set(at.x(), at.y(), at.z(), BEAM));
    return bridge.guide(
        Set.copyOf(RIB), true, List.of(Set.of(at(0, 10, 2)), Set.of(at(10, 10, 2))));
  }

  private static HandBuilt posted() {
    HandBuilt bridge = HandBuilt.bridge();
    POST.forEach(at -> bridge.set(at.x(), at.y(), at.z(), BEAM));
    return bridge.brace(POST, LEG, Set.of());
  }

  @Test
  void aBridgeWithItsMembersWholePassesEveryRow() {
    assertSound(ribbed());
    assertSound(posted());
    assertSound(HandBuilt.bridge().support(LEG, List.of(), 5, true, false));
    assertSound(HandBuilt.bridge().support(Set.of(), List.of(at(3, 0, 1)), 3, true, false));
  }

  @Test
  void aFixedSupportWithABlockOutBreaksOnlyItsBearing() {
    var told = new HashSet<Position>(LEG);
    told.add(at(5, 1, 1));

    assertOnly(
        HandBuilt.bridge().support(told, List.of(), 5, true, false).check(),
        "fixed_supports_on_bearing",
        at(5, 1, 1));
  }

  @Test
  void aGuideThatMeetsWhatItJoinsOnlyAtACornerBreaksOnlyTheGuides() {
    HandBuilt bridge =
        ribbed().set(11, 10, 4, BEAM).guide(Set.copyOf(RIB), true, List.of(Set.of(at(11, 10, 4))));

    assertEquals(
        List.of(at(11, 10, 4)), HandBuilt.failed(bridge.check()).get("guides_are_continuous"));
  }

  @Test
  void piecesOfAGuideThatMeetOnlyAtACornerBreakOnlyTheGuides() {
    var bent = new HashSet<Position>(RIB);
    bent.add(at(11, 10, 4));
    HandBuilt bridge =
        ribbed().set(11, 10, 4, BEAM).guide(bent, true, List.of()).set(10, 10, 4, BEAM);

    assertEquals(
        List.of(at(11, 10, 4)), HandBuilt.failed(bridge.check()).get("guides_are_continuous"));
  }

  @Test
  void aGuideAtTheHeightOfTheDeckDoesNotStandOverIt() {
    assertSound(HandBuilt.bridge().guide(Set.of(at(2, 10, 1)), true, List.of()));
  }

  @Test
  void aGuideWithABlockOutBreaksOnlyTheGuides() {
    CheckReport report = ribbed().without(7, 10, 3).check();

    assertOnly(
        report, "guides_are_continuous", at(7, 10, 3), at(8, 10, 3), at(9, 10, 3), at(10, 10, 3));
  }

  @Test
  void aGuideThatStopsShortOfWhatItJoinsBreaksOnlyTheGuides() {
    HandBuilt bridge = ribbed().guide(Set.copyOf(RIB), true, List.of(Set.of(at(5, 5, 0))));

    assertOnly(bridge.check(), "guides_are_continuous", at(5, 5, 0));
  }

  @Test
  void aBraceWithABlockOutBreaksOnlyTheBraces() {
    assertOnly(posted().without(4, 7, 0).check(), "braces_reach_both_ends", at(4, 7, 0));
  }

  @Test
  void aBraceThatDoesNotReachWhatItStandsOnBreaksOnlyTheBraces() {
    HandBuilt bridge = HandBuilt.bridge().set(4, 8, 0, BEAM).set(4, 9, 0, BEAM);

    CheckReport report = bridge.brace(POST.subList(1, 3), LEG, Set.of()).check();

    assertOnly(report, "braces_reach_both_ends", at(4, 8, 0));
  }

  @Test
  void aBraceThatDoesNotReachTheDeckBreaksOnlyTheBraces() {
    HandBuilt bridge = HandBuilt.bridge().set(4, 7, 0, BEAM).set(4, 8, 0, BEAM);

    CheckReport report = bridge.brace(POST.subList(0, 2), LEG, Set.of(at(4, 10, 0))).check();

    assertOnly(report, "braces_reach_both_ends", at(4, 8, 0));
  }

  @Test
  void aBraceReachesABlockAtItsCornerOnTheSameLevelAsOnASlant() {
    // The deck ends at x 10 and z 2, so the first post is at its corner and the second a block off.
    for (int x : new int[] {11, 12}) {
      List<Position> post = List.of(at(x, 9, 3), at(x, 10, 3));
      HandBuilt bridge = HandBuilt.bridge().set(x, 9, 3, BEAM).set(x, 10, 3, BEAM);

      CheckReport report = bridge.brace(post, Set.of(at(x, 9, 3)), Set.of()).check();

      assertEquals(x == 12, HandBuilt.failed(report).containsKey("braces_reach_both_ends"));
    }
  }

  @Test
  void aBeamBetweenTwoLinesThatAreNotBuiltOnlyHasToTouchSomething() {
    List<Position> beam = List.of(at(2, 9, 0), at(2, 9, 2));
    HandBuilt bridge = HandBuilt.bridge().set(2, 9, 0, BEAM).set(2, 9, 2, BEAM);

    assertEquals(Map.of(), HandBuilt.failed(bridge.brace(beam, Set.of(), Set.of()).check()));
  }

  @Test
  void aGuideOrSupportBesideTheDeckThatStandsOverItBreaksOnlyTheRoadway() {
    Set<Position> block = Set.of(at(2, 11, 1));

    assertOnly(
        HandBuilt.bridge().set(2, 11, 1, BEAM).guide(block, true, List.of()).check(),
        "roadway_is_clear",
        at(2, 11, 1));
    CheckReport report =
        HandBuilt.bridge()
            .set(2, 11, 1, HandBuilt.PIER)
            .support(block, List.of(), 2, false, true)
            .check();
    assertEquals(List.of(at(2, 11, 1)), HandBuilt.failed(report).get("roadway_is_clear"));
  }

  @Test
  void aGuideThatCrossesTheDeckBreaksTheRoadwayOnlyWhereItIsBesideItOrComesDownLower() {
    // It stands over the deck 2 and 3 up at one station and 3 up at another. A block that joins the
    // first to what is beside comes down to 1 up.
    var low =
        new CheckMembers.Crossing(
            Set.of(at(2, 12, 1), at(2, 13, 1)),
            Set.of(at(2, 12, 1), at(2, 13, 1), at(3, 12, 1), at(3, 11, 1)));
    var high = new CheckMembers.Crossing(Set.of(at(3, 13, 1)), Set.of(at(3, 13, 1), at(3, 12, 1)));
    Set<Position> blocks =
        Set.of(at(2, 12, 1), at(2, 13, 1), at(3, 11, 1), at(3, 12, 1), at(3, 13, 1), at(4, 12, 1));
    HandBuilt bridge = HandBuilt.bridge();
    blocks.forEach(block -> bridge.set(block.x(), block.y(), block.z(), BEAM));

    CheckReport report = bridge.crossing(blocks, low, high).check();

    assertEquals(
        List.of(at(3, 11, 1), at(4, 12, 1)), HandBuilt.failed(report).get("roadway_is_clear"));
  }

  @Test
  void aBraceBesideTheDeckThatStandsOverItOrItsJointBreaksOnlyTheRoadway() {
    var brace = HandBuilt.part("t400");
    var joint = HandBuilt.part("t999");
    List<Position> line = List.of(at(2, 11, 1), at(3, 12, 1));
    Set<Position> joints = Set.of(at(3, 11, 1));
    HandBuilt bridge =
        HandBuilt.bridge().set(2, 11, 1, brace).set(3, 12, 1, brace).set(3, 11, 1, joint);

    CheckReport report = bridge.brace(line, Set.of(), Set.of(), joints, true).check();

    assertEquals(
        List.of(at(2, 11, 1), at(3, 11, 1), at(3, 12, 1)),
        HandBuilt.failed(report).get("roadway_is_clear"));
    String told = report.stopped().orElseThrow().summary();
    assertTrue(told.contains("A gentler bend, guides further out (across)"), told);
  }

  /// The deck is at 10, and a type that writes no `clear_over_deck` keeps 4 blocks clear.
  @Test
  void aGuideABraceAndASupportAreInTheWayUpToTheClearHeightOfTheType() {
    assertEquals(
        Set.of(at(2, 14, 1), at(4, 14, 1), at(6, 14, 1), at(8, 14, 1)), inTheWay(overhead()));
    assertEquals(
        Set.of(
            at(2, 14, 1),
            at(4, 14, 1),
            at(6, 14, 1),
            at(8, 14, 1),
            at(3, 15, 1),
            at(5, 15, 1),
            at(7, 15, 1),
            at(9, 15, 1)),
        inTheWay(overhead().clearOverDeck(5)));
    assertEquals(Set.of(), inTheWay(overhead().clearOverDeck(3)));
    assertEquals(Set.of(), inTheWay(overhead().clearOverDeck(0)));
  }

  @Test
  void aBraceIsHeldToTheClearHeightOfItsRecordWhereItWritesOne() {
    HandBuilt lower = HandBuilt.bridge().set(2, 14, 1, HandBuilt.part("t400"));
    lower.brace(List.of(at(2, 14, 1)), Set.of(), Set.of(), Set.of(), true, 3);
    assertEquals(Set.of(), inTheWay(lower));

    HandBuilt higher = HandBuilt.bridge().set(2, 18, 1, HandBuilt.part("t400")).clearOverDeck(0);
    higher.brace(List.of(at(2, 18, 1)), Set.of(), Set.of(), Set.of(), true, 8);
    assertEquals(Set.of(at(2, 18, 1)), inTheWay(higher));
  }

  private static Set<Position> inTheWay(HandBuilt bridge) {
    return Set.copyOf(HandBuilt.failed(bridge.check()).getOrDefault("roadway_is_clear", List.of()));
  }

  /// A brace, its joint, a guide and a support beside the deck, each with a block 4 over it and one
  /// 5 over it. Nothing holds these up, which other rows see.
  private static HandBuilt overhead() {
    var brace = HandBuilt.part("t400");
    var joint = HandBuilt.part("t999");
    HandBuilt bridge =
        HandBuilt.bridge()
            .set(2, 14, 1, brace)
            .set(3, 15, 1, brace)
            .set(4, 14, 1, joint)
            .set(5, 15, 1, joint)
            .set(6, 14, 1, BEAM)
            .set(7, 15, 1, BEAM)
            .set(8, 14, 1, HandBuilt.PIER)
            .set(9, 15, 1, HandBuilt.PIER);
    return bridge
        .brace(
            List.of(at(2, 14, 1), at(3, 15, 1)),
            Set.of(),
            Set.of(),
            Set.of(at(4, 14, 1), at(5, 15, 1)),
            true)
        .guide(Set.of(at(6, 14, 1), at(7, 15, 1)), true, List.of())
        .support(Set.of(at(8, 14, 1), at(9, 15, 1)), List.of(), 8, false, true);
  }

  @Test
  void theClearanceUnderABraceCountsFromTheTopOfTheDeckInEachColumn() {
    var brace = HandBuilt.part("t400");
    List<Position> line = List.of(at(2, 14, 1), at(2, 15, 1), at(3, 16, 1), at(3, 17, 1));
    HandBuilt bridge = HandBuilt.bridge().set(3, 11, 1, 3, 12, 1, HandBuilt.DECK);
    line.forEach(block -> bridge.set(block.x(), block.y(), block.z(), brace));

    CheckReport report = bridge.brace(line, Set.of(), Set.of(), Set.of(), true).check();

    assertEquals(
        Set.of(at(2, 14, 1), at(3, 16, 1)),
        Set.copyOf(HandBuilt.failed(report).get("roadway_is_clear")));
  }

  @Test
  void aBraceAcrossTheDeckOrAParapetInItsPlaceDoesNotBreakTheRoadway() {
    List<Position> line = List.of(at(2, 11, 1));

    CheckReport across =
        HandBuilt.bridge()
            .set(2, 11, 1, HandBuilt.part("t400"))
            .brace(line, Set.of(), Set.of(), Set.of(), false)
            .check();
    assertEquals(null, HandBuilt.failed(across).get("roadway_is_clear"));
    CheckReport parapet =
        HandBuilt.bridge()
            .set(2, 11, 1, HandBuilt.edge())
            .brace(line, Set.of(), Set.of(), Set.of(), true)
            .check();
    assertEquals(null, HandBuilt.failed(parapet).get("roadway_is_clear"));
    // A chord that the line runs through is judged as the guide it is, not as the brace.
    CheckReport chord =
        HandBuilt.bridge()
            .set(2, 11, 1, HandBuilt.part("t100"))
            .brace(line, Set.of(), Set.of(), Set.of(), true)
            .check();
    assertEquals(null, HandBuilt.failed(chord).get("roadway_is_clear"));
  }

  @Test
  void aParapetWhereTheGroundTookAFootingIsNotTheSupports() {
    Set<Position> footing = Set.of(at(2, 11, 1));

    assertSound(
        HandBuilt.bridge()
            .set(2, 11, 1, HandBuilt.edge())
            .support(footing, List.of(), 2, false, true));
  }

  @Test
  void whatStandsAtTheEdgeOfTheDeckOrIsNotBesideItDoesNotBreakTheRoadway() {
    assertSound(
        HandBuilt.bridge().set(2, 11, 0, BEAM).guide(Set.of(at(2, 11, 0)), true, List.of()));
    assertSound(
        HandBuilt.bridge().set(2, 11, 1, BEAM).guide(Set.of(at(2, 11, 1)), false, List.of()));
  }

  @Test
  void twoFixedSupportsOfTwoStationsInOneBlockBreakOnlyTheirDistance() {
    Set<Position> one = Set.of(at(5, 1, 0));

    CheckReport report =
        HandBuilt.bridge()
            .support(one, List.of(), 4, true, false)
            .support(one, List.of(), 6, true, false)
            .check();

    assertOnly(report, "fixed_supports_are_apart", at(5, 1, 0));
    assertSound(
        HandBuilt.bridge()
            .support(one, List.of(), 5, true, false)
            .support(one, List.of(), 5, true, false));
    // At neighboring stations, as an anchorage and the tower beside it on a short stretch.
    assertSound(
        HandBuilt.bridge()
            .support(one, List.of(), 5, true, false)
            .support(one, List.of(), 6, true, false));
  }

  @Test
  void theRockThatStandsForAColumnOfASupportHoldsWhatLiesOnIt() {
    Set<Position> end = Set.of(at(2, 1, 1));
    List<Set<Position>> onRock = List.of(Set.of(at(2, 0, 1)));
    HandBuilt loose = HandBuilt.bridge().set(2, 1, 1, BEAM).guide(end, true, onRock);

    assertEquals(
        Set.of("nothing_floats", "guides_are_continuous"),
        HandBuilt.failed(loose.check()).keySet());
    assertSound(loose.support(Set.of(), List.of(at(2, 0, 1)), 2, true, false));

    // A place with no rock holds nothing.
    HandBuilt over =
        HandBuilt.bridge()
            .set(2, 6, 1, BEAM)
            .guide(Set.of(at(2, 6, 1)), true, List.of(Set.of(at(2, 5, 1))))
            .support(Set.of(), List.of(at(2, 5, 1)), 2, false, false);
    assertEquals(
        Set.of("nothing_floats", "guides_are_continuous"), HandBuilt.failed(over.check()).keySet());
  }

  /// A cable along the side of the deck whose tower stands a column farther out, a block short of
  /// where it starts, and the stay that stands against the tower and leads into the cable.
  private static final Set<Position> CABLE = Set.of(at(5, 10, 3), at(6, 10, 3), at(7, 10, 3));

  private static final Set<Position> STAY = Set.of(at(2, 10, 3), at(3, 10, 3), at(4, 10, 3));

  private static final Set<Position> TOWER = Set.of(at(4, 10, 4));

  private static HandBuilt stayed() {
    HandBuilt bridge = HandBuilt.bridge().set(4, 10, 4, BEAM);
    CABLE.forEach(at -> bridge.set(at.x(), at.y(), at.z(), BEAM));
    STAY.forEach(at -> bridge.set(at.x(), at.y(), at.z(), BEAM));
    return bridge;
  }

  @Test
  void aRunReachesWhatHoldsItThroughAGuideThatItCarriesOnInto() {
    assertSound(stayed().joined(CABLE, List.of(TOWER), List.of(STAY)));

    // A guide that it does not carry on into takes it nowhere.
    assertOnly(
        stayed().joined(CABLE, List.of(TOWER), List.of()).check(),
        "guides_are_continuous",
        at(4, 10, 4));
  }

  @Test
  void theGuideThatARunCarriesOnIntoHasToTouchItAndWhatHoldsIt() {
    // Against the tower and not against the run.
    Set<Position> apart = Set.of(at(2, 10, 3), at(3, 10, 3), at(3, 10, 4));
    // Against the run and not against the tower.
    Set<Position> elsewhere = Set.of(at(6, 10, 4));
    for (Set<Position> partner : List.of(apart, elsewhere)) {
      HandBuilt bridge = stayed().set(3, 10, 4, BEAM).set(6, 10, 4, BEAM);

      assertOnly(
          bridge.joined(CABLE, List.of(TOWER), List.of(partner)).check(),
          "guides_are_continuous",
          at(4, 10, 4));
    }

    // A block of the guide that is missing neither touches the run nor holds it.
    Set<Position> gappedAtTheRun = Set.of(at(3, 10, 4), at(5, 10, 4));
    Set<Position> gappedAtTheTower = Set.of(at(5, 10, 4), at(6, 10, 4));
    assertEquals(
        List.of(at(4, 10, 4)),
        HandBuilt.failed(
                stayed()
                    .set(3, 10, 4, BEAM)
                    .joined(CABLE, List.of(TOWER), List.of(gappedAtTheRun))
                    .check())
            .get("guides_are_continuous"));
    assertEquals(
        List.of(at(4, 10, 4)),
        HandBuilt.failed(
                stayed()
                    .set(6, 10, 4, BEAM)
                    .joined(CABLE, List.of(TOWER), List.of(gappedAtTheTower))
                    .check())
            .get("guides_are_continuous"));

    // Where the block of the stay that stands against both is missing, the two do not touch.
    assertEquals(
        List.of(at(4, 10, 4)),
        HandBuilt.failed(
                stayed().without(4, 10, 3).joined(CABLE, List.of(TOWER), List.of(STAY)).check())
            .get("guides_are_continuous"));
  }

  @Test
  void aRunTouchesItselfTheGuideThatItIsToCarryOnFrom() {
    Set<Position> before = Set.of(at(2, 10, 3), at(3, 10, 3));
    Set<Position> between = Set.of(at(4, 10, 3));
    HandBuilt bridge = stayed().joined(CABLE, List.of(before), List.of(before, between));

    assertEquals(
        List.of(at(2, 10, 3), at(3, 10, 3)),
        HandBuilt.failed(bridge.check()).get("guides_are_continuous"));
  }

  @Test
  void theRockInAColumnOfASupportIsThereToLieAgainst() {
    Set<Position> end = Set.of(at(5, 0, 1));
    List<Set<Position>> rock = List.of(Set.of(at(5, 0, 0)));
    HandBuilt bridge = HandBuilt.bridge().set(5, 0, 1, BEAM).guide(end, false, rock);

    // Rock that no support has a column in holds nothing.
    assertEquals(
        List.of(at(5, 0, 0)), HandBuilt.failed(bridge.check()).get("guides_are_continuous"));

    bridge.support(LEG, List.of(), 5, true, false);

    assertFalse(HandBuilt.failed(bridge.check()).containsKey("guides_are_continuous"));
  }

  @Test
  void aFixedSupportThatRestsOnNothingBreaksOnlyItsBearing() {
    assertOnly(
        HandBuilt.bridge().support(Set.of(), List.of(at(3, 5, 1)), 3, true, false).check(),
        "fixed_supports_on_bearing",
        at(3, 5, 1));
    // One that was left out is named by its place.
    assertOnly(
        HandBuilt.bridge().support(Set.of(), List.of(), 3, true, false).check(),
        "fixed_supports_on_bearing",
        at(3, 10, 1));
    // Rock under one column of a leg does not hold the others.
    assertOnly(
        HandBuilt.bridge()
            .support(Set.of(), List.of(at(3, 0, 1), at(3, 5, 1)), 3, true, false)
            .check(),
        "fixed_supports_on_bearing",
        at(3, 5, 1));
    assertSound(HandBuilt.bridge().support(Set.of(), List.of(at(3, 5, 1)), 3, false, false));
  }

  @Test
  void aSupportThatEndsInTheAirIsAskedForNoBearing() {
    assertSound(
        HandBuilt.bridge()
            .leg(Set.of(), List.of(at(3, 5, 1)), 3, true, "pier", CheckMembers.Bearing.NONE));
  }

  @Test
  void twoFixedSupportsOfOnePartMergeAndTwoOfDifferentPartsDoNot() {
    Set<Position> one = Set.of(at(5, 1, 0));
    CheckMembers.Bearing rock = CheckMembers.Bearing.ROCK;

    assertSound(
        HandBuilt.bridge()
            .leg(one, List.of(), 4, true, "tower", rock)
            .leg(one, List.of(), 6, true, "tower", rock));
    assertOnly(
        HandBuilt.bridge()
            .leg(one, List.of(), 4, true, "tower", rock)
            .leg(one, List.of(), 6, true, "anchorage", rock)
            .check(),
        "fixed_supports_are_apart",
        at(5, 1, 0));
  }

  @Test
  void aCarriedDeckThatLiesOnSoilHoldsWhatIsJoinedToIt() {
    HandBuilt lying = HandBuilt.nothing().set(3, 11, 1, BEAM).carries(3, 10, 1).covers(3, 10, 1);
    HandBuilt hanging = HandBuilt.nothing().set(3, 11, 1, BEAM).carries(3, 10, 1).covers(3, 10, 1);
    lying.world(3, 9, 1, "minecraft:dirt");

    assertFalse(HandBuilt.failed(lying.check()).containsKey("nothing_floats"));
    assertTrue(HandBuilt.failed(hanging.check()).containsKey("nothing_floats"));
  }
}
