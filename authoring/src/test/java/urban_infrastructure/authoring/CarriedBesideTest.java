package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/// What another bridge carries, under or in the way of a deck. The bridge here is 3 wide at height
/// 64 over ground at 40, and the other one, "lane", carries the road "street" and names this one in
/// `beside`.
final class CarriedBesideTest {
  private static final Name STREET = new Name("street");
  private static final String PAVING = "minecraft:gray_concrete";

  private static BridgeSite beside() {
    var site = unlinked();
    site.lane.put("beside", List.of("arch"));
    return site;
  }

  private static BridgeSite unlinked() {
    var site = BridgeSite.straight("std_piers", 40);
    site.lane.put("carries", "street");
    site.peers.put("lane", site.lane);
    return site;
  }

  private static BridgeSite over(String type, long width) {
    var site = beside();
    site.bridge.put("type", type);
    site.bridge.put("width", width);
    return site;
  }

  /// The street along the bridge, short of both ends so that no abutment meets it.
  private static void pave(BridgeSite site, long y, long z) {
    for (long x = 4; x <= 36; x++) {
      var at = new Position(x, y, z);
      site.blocks.put(at, PAVING);
      site.builders.put(at, new Builder(STREET, false));
    }
  }

  private static Position at(long y) {
    return new Position(10, y, 0);
  }

  private static void build(BridgeSite site, String element, long... heights) {
    for (long y : heights) {
      site.blocks.put(at(y), PAVING);
      site.builders.put(at(y), new Builder(new Name(element), false));
    }
  }

  /// The heights of those asked that the deck may pass over.
  private static Set<Long> passable(BridgeSite site, long... heights) {
    var cells = Arrays.stream(heights).mapToObj(CarriedBesideTest::at).toList();
    return BridgeDesign.passable(
            site.problem(),
            cells,
            Map.of(),
            cell -> Optional.of(new BlockState(site.block(10, cell.y(), 0), Map.of())))
        .stream()
        .map(Position::y)
        .collect(Collectors.toSet());
  }

  @Test
  void passesOverACarriedBlockThatStandsClearOfTheGround() {
    var site = beside();
    build(site, "street", 50);

    assertEquals(Set.of(50L), passable(site, 50));
  }

  @Test
  void keepsACarriedBlockThatRestsOnTheGround() {
    var site = beside();
    build(site, "street", 41);

    assertEquals(Set.of(), passable(site, 41));
  }

  @Test
  void looksBelowTheBlocksOfTheSameElementInAColumn() {
    var clear = beside();
    build(clear, "street", 50, 51, 52);
    var resting = beside();
    build(resting, "street", 41, 42, 43);

    assertEquals(Set.of(50L, 51L, 52L), passable(clear, 50, 51, 52));
    assertEquals(Set.of(52L), passable(clear, 52));
    assertEquals(Set.of(), passable(resting, 41, 42, 43));
    assertEquals(Set.of(), passable(resting, 43));
  }

  @Test
  void keepsABlockOfAnElementThatNobodyCarries() {
    var site = beside();
    build(site, "posts", 50);

    assertEquals(Set.of(), passable(site, 50));
  }

  @ParameterizedTest
  @ValueSource(strings = {"lane", "arch"})
  void takesABridgeUnderACarriedBlockForNoGround(String bridge) {
    var site = beside();
    build(site, "street", 50);
    build(site, bridge, 49);

    assertEquals(Set.of(50L), passable(site, 50));
  }

  @Test
  void keepsACarriedBlockThatRestsOnSomethingElseBuilt() {
    var site = beside();
    build(site, "street", 50);
    build(site, "posts", 49);

    assertEquals(Set.of(), passable(site, 50));
  }

  @Test
  void keepsWhatTheBridgeCarriesItself() {
    var site = beside();
    site.bridge.put("carries", "street");
    build(site, "street", 50);

    assertEquals(Set.of(), passable(site, 50));
  }

  @Test
  void keepsACarriedBlockWhereNeitherBridgeNamesTheOther() {
    var site = unlinked();
    build(site, "street", 50);
    build(site, "lane", 52);

    assertEquals(Set.of(52L), passable(site, 50, 52));
  }

  @Test
  void passesWhereThisBridgeNamesTheOther() {
    var site = unlinked();
    site.bridge.put("beside", List.of("lane"));
    site.laneFiles.put("solved", BridgeSite.emptyRoadway("lane"));
    build(site, "street", 55);

    assertEquals(Set.of(55L), passable(site, 55));
    site.solved();
  }

  @Test
  void asksForALinkOrACrossingWhereNeitherBridgeNamesTheOther() {
    var site = unlinked();
    build(site, "street", 55);

    var summary = site.stopped().summary();

    assertTrue(
        summary.contains(
            "the "
                + PAVING
                + " at [10, 55, 0] is a block of street, which the bridge lane carries. Name lane in"
                + " beside if the two stand side by side, or street in crosses if this deck goes"
                + " over it"),
        summary);
  }

  /// The road lies where only the deck and what is under it at the top reach, so the answer is the
  /// one with no road there.
  @ParameterizedTest
  @CsvSource({"7, 0", "11, -2", "19, 6"})
  void passesACapOverACarriedRoadThatItTakesNoCellOf(long width, long z) {
    var site = over("std_bents", width);
    var clear = TypeSupports.place(site.design()).outcome().answer();
    pave(site, 55, z);

    assertEquals(clear, TypeSupports.place(site.design()).outcome().answer());
    site.solved();
  }

  @Test
  void stopsWhereACapWouldTakeACellOfACarriedRoad() {
    var site = over("std_bents", 11);
    pave(site, 62, 0);

    var summary = site.stopped().summary();

    assertTrue(summary.contains(", 62, 0]"), summary);
  }

  /// The columns here hold a footing at the ground and nothing of a support up where the road is.
  @ParameterizedTest
  @CsvSource({
    "std_bents, 11, 6, 55",
    "std_bents, 11, -6, 44",
    "std_piers, 11, 2, 55",
    "std_piers, 11, -1, 55"
  })
  void passesAFootingUnderACarriedRoad(String type, long width, long z, long y) {
    var site = over(type, width);
    var laid = laid(site);
    var clear = site.solved().summary();
    var column =
        laid.stream().filter(cell -> cell.z() == z && cell.x() >= 4 && cell.x() <= 36).toList();
    assertTrue(column.stream().anyMatch(cell -> cell.y() == 41));
    assertTrue(column.stream().noneMatch(cell -> cell.y() > 41 && cell.y() < 62));

    pave(site, y, z);

    assertEquals(clear, site.solved().summary());
  }

  /// A support that would go through a road is barred where its cells are claimed. Nothing names
  /// the road, so the claim has only the blocks that are built to go by.
  @ParameterizedTest
  @CsvSource({
    "std_bents, 11, 4, 55",
    "std_bents, 11, 4, 44",
    "std_flared, 7, 0, 55",
    "std_piers, 11, 0, 55"
  })
  void stopsWhereALegWouldGoThroughACarriedRoad(String type, long width, long z, long y) {
    var site = over(type, width);
    pave(site, y, z);

    var summary = site.stopped().summary();

    assertTrue(summary.contains(", " + y + ", " + z + "] is a block of street"), summary);
  }

  /// A single block leaves room to move, which only the claim finds: a support that took the block
  /// and was refused at the end would stop the solve.
  @ParameterizedTest
  @CsvSource({"std_bents, 11, 4", "std_flared, 7, 0", "std_piers, 11, 0"})
  void movesALegThatWouldGoThroughACarriedBlock(String type, long width, long z) {
    var site = over(type, width);
    var laid = laid(site);
    site.solved();
    var taken =
        laid.stream()
            .filter(cell -> cell.z() == z && cell.y() == 55 && cell.x() >= 4 && cell.x() <= 36)
            .min(Comparator.comparingLong(Position::x))
            .orElseThrow();
    site.blocks.put(taken, PAVING);
    site.builders.put(taken, new Builder(STREET, false));
    laid.clear();

    site.solved();

    assertFalse(laid.contains(taken));
  }

  /// Over a cap, a leg and a footing alike: a trial cannot tell what built the road.
  @ParameterizedTest
  @ValueSource(longs = {0, 4, 6})
  void aTrialCannotTellUnderASupportByANeighborsRoad(long z) {
    var site = over("std_bents", 11);
    pave(site, 55, z);

    var unknown = assertInstanceOf(Supports.Answer.Unknown.class, site.trial().answer());

    assertEquals(STREET, unknown.element());
  }

  /// The cells of each solve from now on, as they are lowered.
  private static Set<Position> laid(BridgeSite site) {
    var cells = new HashSet<Position>();
    site.relaid =
        lowered -> {
          cells.addAll(((Lowered) lowered).cells().keySet());
          return lowered;
        };
    return cells;
  }

  @Test
  void solvesAboveARoadThatTheOtherCarriesClearOfTheGround() {
    var site = beside();
    build(site, "street", 55);

    site.solved();
  }

  @Test
  void stopsAboveARoadThatTheOtherCarriesOnTheGround() {
    var site = beside();
    build(site, "street", 41);

    assertNamesTheCarrier(site, 41);
  }

  /// The road is where the deck is laid, so it is clear of the ground and still in the way. The
  /// check of the laid cells refuses it, as it did before.
  @Test
  void stopsWhereTheDeckWouldTakeACellOfACarriedRoad() {
    var site = beside();
    build(site, "street", 64);

    var summary = site.stopped().summary();

    assertTrue(summary.contains("cells_allowed") && summary.contains("[10, 64, 0]"), summary);
  }

  /// Something lower than the deck can reach a block that the look under the deck passed over.
  @Test
  void stopsWhereSomethingLaidUnderTheDeckWouldTakeACellOfACarriedRoad() {
    var site = beside();
    build(site, "street", 55);
    site.relaid =
        lowered -> {
          var cells = new LinkedHashMap<>(((Lowered) lowered).cells());
          LoweredCell deck = cells.get(at(64));
          if (deck != null) {
            cells.put(at(55), deck);
          }
          return new Lowered(cells, ((Lowered) lowered).slots());
        };

    assertNamesTheCarrier(site, 55);
  }

  private static void assertNamesTheCarrier(BridgeSite site, long y) {
    var summary = site.stopped().summary();
    assertTrue(
        summary.contains(
            "the "
                + PAVING
                + " at [10, "
                + y
                + ", 0] is a block of street, which the bridge lane carries, and crosses does not"
                + " name street"),
        summary);
  }

  /// A trial has no element for a neighbor's road, so it can't tell, whether the solve would pass
  /// over the road or stop.
  @ParameterizedTest
  @ValueSource(longs = {41, 55})
  void aTrialCannotTellOverANeighborsRoad(long y) {
    var site = beside();
    build(site, "street", y);

    assertEquals(new Supports.Answer.Unknown(STREET, Optional.of(at(y))), site.trial().answer());
  }

  @Test
  void aTrialAnswersAsTheSolveWhereNoRoadIsUnderTheDeck() {
    var site = beside();
    var besideTheDeck = new Position(10, 55, 20);
    site.blocks.put(besideTheDeck, PAVING);
    site.builders.put(besideTheDeck, new Builder(STREET, false));

    assertEquals(TypeSupports.place(site.design()).outcome().answer(), site.trial().answer());
    site.solved();
  }
}
