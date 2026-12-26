package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static urban_infrastructure.authoring.check.HandBuilt.assertOnly;
import static urban_infrastructure.authoring.check.HandBuilt.assertSound;
import static urban_infrastructure.authoring.check.HandBuilt.at;
import static urban_infrastructure.authoring.check.HandBuilt.box;
import static urban_infrastructure.authoring.check.HandBuilt.failed;

import java.util.HashSet;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The size of a leg, on a leg of 2 by 2 that stands beside the pier of the hand built bridge, from
/// x 8 to 9 and z 0 to 1 and from the ground up to y 8.
final class CheckSizeTest {
  private static Set<Position> column(long x, long z, long toX, long toZ) {
    return new HashSet<>(HandBuilt.cellsOf(box(x, 1, z, toX, 8, toZ)));
  }

  private static HandBuilt withLeg() {
    return HandBuilt.bridge()
        .set(8, 1, 0, 9, 8, 1, HandBuilt.PIER)
        .sized(column(8, 0, 9, 1), List.of(), 2, 2);
  }

  @Test
  void passesALegWhoseLayersAreAllItsSize() {
    assertSound(withLeg());
  }

  @Test
  void passesALegThatLiesEitherWayRound() {
    assertSound(
        HandBuilt.bridge()
            .set(7, 1, 0, 9, 8, 0, HandBuilt.PIER)
            .sized(column(7, 0, 9, 0), List.of(), 1, 3));
  }

  private static final CheckMembers.Rectangle SQUARE =
      new CheckMembers.Rectangle(
          2,
          2,
          column(8, 0, 9, 1).stream().map(CheckSizeTest::foot).collect(Collectors.toSet()),
          8);

  private static Position foot(Position block) {
    return new Position(block.x(), 0, block.z());
  }

  private static HandBuilt told(Set<Position> blocks, Set<Position> column) {
    return HandBuilt.bridge().rectangled(blocks, column, List.of(), SQUARE, OptionalLong.empty());
  }

  @Test
  void namesTheTopOfAColumnThatWasLeftOut() {
    Set<Position> three = column(8, 0, 9, 1);
    three.removeIf(cell -> cell.x() == 9 && cell.z() == 0);
    HandBuilt bridge = told(three, three).set(8, 1, 0, 9, 8, 1, HandBuilt.PIER);
    for (long y = 1; y <= 8; y++) {
      bridge.without(9, y, 0);
    }

    assertOnly(bridge.check(), "supports_keep_their_size", at(9, 8, 0));
    // A block of the world that is no ground holds no column up there.
    assertOnly(
        bridge.world(9, 8, 0, "minecraft:oak_planks").check(),
        "supports_keep_their_size",
        at(9, 8, 0));
  }

  @Test
  void failsALegThatLacksOneOfItsColumns() {
    Set<Position> three = column(8, 0, 9, 1);
    three.removeIf(cell -> cell.x() == 9 && cell.z() == 0);
    var rectangle =
        new CheckMembers.Rectangle(
            2, 2, three.stream().map(CheckSizeTest::foot).collect(Collectors.toSet()), 8);
    HandBuilt bridge =
        HandBuilt.bridge()
            .set(8, 1, 0, 8, 8, 1, HandBuilt.PIER)
            .set(9, 1, 1, 9, 8, 1, HandBuilt.PIER)
            .rectangled(three, three, List.of(), rectangle, OptionalLong.empty());

    assertOnly(
        bridge.check(),
        "supports_keep_their_size",
        three.stream().sorted().toList().toArray(Position[]::new));
  }

  @Test
  void namesTheBlockUnderWhichALegIsSplitInTwo() {
    // The bearing row has its own say about what hangs.
    assertEquals(
        List.of(at(9, 4, 0)),
        failed(withLeg().without(9, 4, 0).without(9, 3, 0).check())
            .get("supports_keep_their_size"));
  }

  @Test
  void failsALegOfAnotherSize() {
    Set<Position> wider = column(7, 0, 9, 1);
    var rectangle =
        new CheckMembers.Rectangle(
            2, 2, wider.stream().map(CheckSizeTest::foot).collect(Collectors.toSet()), 8);
    HandBuilt bridge =
        HandBuilt.bridge()
            .set(7, 1, 0, 9, 8, 1, HandBuilt.PIER)
            .rectangled(wider, wider, List.of(), rectangle, OptionalLong.empty());

    assertOnly(
        bridge.check(),
        "supports_keep_their_size",
        wider.stream().sorted().toList().toArray(Position[]::new));
  }

  @Test
  void failsALegWithABlockOfItsColumnOutsideItsRectangle() {
    Set<Position> wider = column(8, 0, 9, 1);
    wider.add(at(7, 4, 0));
    HandBuilt bridge =
        told(wider, wider).set(7, 4, 0, HandBuilt.PIER).set(8, 1, 0, 9, 8, 1, HandBuilt.PIER);

    // The block by itself hangs too, which the bearing row says.
    assertEquals(
        wider.stream().sorted().toList(), failed(bridge.check()).get("supports_keep_their_size"));
  }

  @Test
  void asksNothingUnderAColumnThatStandsOnALedge() {
    // The column at x 9 stands on rock from y 2 to 4, with a hollow under it. Its neighbors go
    // to 1.
    HandBuilt bridge = withLeg();
    for (long y = 1; y <= 4; y++) {
      bridge.without(9, y, 0).world(9, y, 0, y == 1 ? "minecraft:air" : "minecraft:stone");
    }

    assertSound(bridge);
  }

  @Test
  void passesALegWhoseFootingFillsWhatTheGroundLeaves() {
    // The ground holds the columns at x 9 up to the top, and one block of footing is all that the
    // others have left: the leg sets no block of its column.
    Set<Position> footing = column(8, 0, 8, 1);
    footing.removeIf(cell -> cell.y() < 8);
    HandBuilt bridge = told(footing, Set.of()).set(8, 8, 0, 8, 8, 1, HandBuilt.PIER);
    for (long y = 1; y <= 8; y++) {
      bridge.world(9, y, 0, "minecraft:stone").world(9, y, 1, "minecraft:stone");
    }
    for (long y = 1; y <= 7; y++) {
      bridge.world(8, y, 0, "minecraft:stone").world(8, y, 1, "minecraft:stone");
    }

    assertSound(bridge);
  }

  @Test
  void asksNothingOfALegThatSetsNoBlock() {
    assertSound(told(Set.of(), Set.of()));
  }

  @Test
  void asksNothingUnderTheFootOfALegThatEndsInTheAir() {
    Set<Position> short4 = column(8, 0, 9, 1);
    short4.removeIf(cell -> cell.y() < 5);
    HandBuilt bridge =
        HandBuilt.bridge()
            .set(8, 5, 0, 9, 8, 1, HandBuilt.PIER)
            .rectangled(short4, short4, List.of(), SQUARE, OptionalLong.of(5));

    // The bearing row has its own say about a leg in the air.
    assertFalse(failed(bridge.check()).containsKey("supports_keep_their_size"));
  }

  @Test
  void takesNoBlockThatThePlanClears() {
    assertOnly(
        withLeg()
            .without(9, 8, 0)
            .removes(9, 8, 0, "minecraft:stone")
            .world(9, 8, 0, "minecraft:stone")
            .check(),
        "supports_keep_their_size",
        at(9, 8, 0));
  }

  @Test
  void takesNoPlantOrWaterForABlockOfALeg() {
    HandBuilt bridge =
        withLeg()
            .without(9, 8, 0)
            .world(9, 8, 0, "minecraft:short_grass")
            .without(8, 8, 0)
            .world(8, 8, 0, "minecraft:water");

    assertOnly(bridge.check(), "supports_keep_their_size", at(8, 8, 0), at(9, 8, 0));
  }

  @Test
  void namesTheBlockThatALayerLacks() {
    assertOnly(withLeg().without(9, 8, 0).check(), "supports_keep_their_size", at(9, 8, 0));
  }

  /// A leg as the stretches of a bend gave one: two columns of one station and two of the next, a
  /// block aside.
  @Test
  void failsALegWhoseColumnsAreNoRectangle() {
    Set<Position> ragged = column(7, 0, 8, 0);
    ragged.addAll(column(8, 1, 9, 1));
    HandBuilt bridge =
        HandBuilt.bridge()
            .set(7, 1, 0, 8, 8, 0, HandBuilt.PIER)
            .set(8, 1, 1, 9, 8, 1, HandBuilt.PIER)
            .sized(ragged, List.of(), 2, 2);

    List<Position> all = ragged.stream().sorted().toList();
    assertOnly(bridge.check(), "supports_keep_their_size", all.toArray(Position[]::new));
  }

  @Test
  void takesABlockThatAPartRankingHigherHasTaken() {
    assertSound(withLeg().set(9, 8, 0, HandBuilt.BEAM));
  }

  @Test
  void refusesABlockThatAPartRankingLowerHasTaken() {
    assertOnly(
        withLeg().set(9, 8, 0, HandBuilt.BRACE).check(), "supports_keep_their_size", at(9, 8, 0));
  }

  @Test
  void takesABlockThatTheGroundHolds() {
    assertSound(withLeg().without(9, 1, 0).world(9, 1, 0, "minecraft:stone"));
  }

  @Test
  void takesABlockOfTheGroundThatAPartRankingLowerRunsThrough() {
    assertSound(
        withLeg().without(9, 1, 0).world(9, 1, 0, "minecraft:stone").set(9, 1, 0, HandBuilt.BRACE));
  }

  @Test
  void takesAColumnThatIsAllRock() {
    Set<Position> open = column(8, 0, 9, 1);
    open.removeIf(cell -> cell.x() == 9 && cell.z() == 0);
    HandBuilt bridge =
        HandBuilt.bridge()
            .set(8, 1, 0, 9, 8, 1, HandBuilt.PIER)
            .sized(open, List.of(at(9, 8, 0)), 2, 2);
    for (long y = 1; y <= 8; y++) {
      bridge.without(9, y, 0).world(9, y, 0, "minecraft:stone");
    }

    assertSound(bridge);
  }

  @Test
  void takesABlockOfTheCarriedDeck() {
    assertSound(withLeg().without(9, 8, 0).carries(9, 8, 0));
  }
}
