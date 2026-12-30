package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.SupportAsk.at;
import static urban_infrastructure.authoring.SupportAsk.stations;
import static urban_infrastructure.authoring.SupportAsk.surface;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.TreeMap;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Where the supports stand on made ground. The line is level at height 64 toward +x, the deck is 5
/// wide, and flat ground has its grass at 54 and its bearing at 51.
class SupportsTest {
  private static Supports.Place place(Supports.Answer.Placed placed, int station) {
    return placed.places().stream()
        .filter(place -> place.wanted() == station)
        .findFirst()
        .orElseThrow();
  }

  @Test
  void standsEvenlyOnFlatRock() {
    var placed = SupportAsk.straight(60, SupportTerrain.flat(54)).bents().placed();

    assertEquals(List.of(13, 25, 35, 47), stations(placed));
    for (Supports.Place support : placed.places()) {
      assertEquals(0, support.move());
      assertEquals("", support.reason());
      assertEquals(List.of(OptionalLong.of(52), OptionalLong.of(52)), support.footings());
    }
    assertEquals(11, placed.longestSpan());
  }

  @Test
  void standsAtTheFractionOfAFixedSupport() {
    var ask = SupportAsk.straight(40, SupportTerrain.flat(54));
    ask.rows.add(ask.pier(at(1, 2)));

    var placed = ask.placed();

    assertEquals(List.of(20), stations(placed));
    assertEquals(0, placed.places().getFirst().move());
    assertEquals(19, placed.longestSpan());
  }

  @Test
  void straddlesARoadThatRunsUnderTheBridge() {
    var ground = SupportTerrain.flat(54).fill(0, 60, 54, 54, -1, 1, "gray_concrete");
    var ask = SupportAsk.straight(60, ground);
    ask.rows.add(ask.bent(9, new Supports.Every(12, 6)));
    ask.road(surface(0, 60, 54, -1, 1));

    var placed = ask.placed();

    assertEquals(List.of(13, 25, 35, 47), stations(placed));
    assertTrue(placed.places().stream().allMatch(support -> support.move() == 0));
  }

  @Test
  void movesASupportOutOfARoadTowardTheMiddle() {
    var ground = SupportTerrain.flat(54).fill(22, 27, 54, 54, -8, 8, "gray_concrete");
    var ask = SupportAsk.straight(60, ground).bents().road(surface(22, 27, 54, -8, 8));

    var placed = ask.placed();

    // 20 and 28 are as near to the wanted 24, and 28 is nearer the middle.
    Supports.Place moved = place(placed, 25);
    assertEquals(29, moved.station());
    assertEquals(4, moved.move());
    assertEquals("over_road", moved.reason());
    assertEquals(Optional.of(new Name("road")), moved.crossed());
    assertEquals(List.of(13, 29, 35, 47), stations(placed));
  }

  @Test
  void goesThroughTheSoilToTheRock() {
    var ground = SupportTerrain.flat(54);
    ground.soil = 6;

    var placed = SupportAsk.straight(60, ground).bents().placed();

    for (Supports.Place support : placed.places()) {
      assertEquals(List.of(OptionalLong.of(49), OptionalLong.of(49)), support.footings());
    }
  }

  @Test
  void bearsOnNoRockThatIsOnlyTwoDeep() {
    // A slab of stone two thick at 49 and 50, over dirt down to 44.
    var ground =
        SupportTerrain.flat(54)
            .fill(0, 60, 45, 48, -8, 8, "dirt")
            .fill(0, 60, 51, 51, -8, 8, "dirt");

    var placed = SupportAsk.straight(60, ground).bents().placed();

    assertEquals(
        List.of(OptionalLong.of(45), OptionalLong.of(45)), placed.places().getFirst().footings());
  }

  @Test
  void bearsOnNothingThatWasBuilt() {
    // Stone brick paving from 49 up, named in crosses nowhere, but the site's own.
    var ground = SupportTerrain.flat(54).fill(0, 60, 49, 54, -8, 8, "stone_bricks");
    ground.own.addAll(surface(0, 60, 49, -8, 8));
    for (long y = 50; y <= 54; y++) {
      ground.own.addAll(surface(0, 60, y, -8, 8));
    }

    var placed = SupportAsk.straight(60, ground).bents().placed();

    assertEquals(
        List.of(OptionalLong.of(49), OptionalLong.of(49)), placed.places().getFirst().footings());
  }

  @Test
  void bearsOnNoRockThatTheSiteBuilt() {
    var ground = SupportTerrain.flat(54);
    ground.own.addAll(surface(0, 60, 51, -8, 8));

    var placed = SupportAsk.straight(60, ground).bents().placed();

    assertEquals(
        List.of(OptionalLong.of(51), OptionalLong.of(51)), placed.places().getFirst().footings());
  }

  @Test
  void keepsACapOutOfTheClearHeightOverARoad() {
    // The cap's lowest block is at 62, so it clears a road at 57 by 4 blocks and one at 58 by 3.
    var clear = SupportAsk.straight(60, SupportTerrain.flat(54)).bents();
    clear.road(surface(22, 27, 57, 0, 0));
    assertEquals(0, place(clear.placed(), 25).move());

    var low = SupportAsk.straight(60, SupportTerrain.flat(54)).bents();
    low.road(surface(22, 27, 58, 0, 0));
    assertEquals("over_road", place(low.placed(), 25).reason());
  }

  @Test
  void keepsABridgeBesideOutOfTheCapAndFootingButNotTheirWholeColumns() {
    var neighbor = new Name("other");
    var clear = SupportAsk.straight(60, SupportTerrain.flat(54)).bents();
    clear.below.add(
        new Supports.Below(
            neighbor,
            Supports.Below.Kind.BESIDE,
            List.of(new Position(25, 61, 0), new Position(25, 49, 3))));

    assertEquals(0, place(clear.placed(), 25).move());
    for (Position at : List.of(new Position(25, 62, 0), new Position(25, 52, 3))) {
      var hit = SupportAsk.straight(60, SupportTerrain.flat(54)).bents();
      hit.below.add(new Supports.Below(neighbor, Supports.Below.Kind.BESIDE, List.of(at)));

      var moved = place(hit.placed(), 25);

      assertTrue(moved.move() != 0);
      assertEquals("built", moved.reason());
      assertEquals(Optional.of(neighbor), moved.crossed());
    }
  }

  @Test
  void endsNoFootingAtTheSurfaceOfARoad() {
    // A footing's highest block is at 52. At 20 one of them would end in the road at that height.
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54)).bents();
    ask.road(surface(22, 27, 52, -8, 8));

    Supports.Place moved = place(ask.placed(), 25);

    assertEquals("over_road", moved.reason());
    assertEquals(20, moved.station());
  }

  /// A river across the line: water from 51 to 54 over a bed of gravel at 50.
  private static SupportTerrain river(long from, long to) {
    return SupportTerrain.flat(54)
        .fill(from, to, 51, 54, -8, 8, "water")
        .fill(from, to, 50, 50, -8, 8, "gravel")
        .fill(from, to, 45, 49, -8, 8, "stone");
  }

  @Test
  void keepsOutOfWaterWithoutInWater() {
    var placed = SupportAsk.straight(60, river(22, 27)).bents().placed();

    // The footing of a support at 29 would be clear too, but it would come closer than least to
    // the next one.
    Supports.Place moved = place(placed, 25);
    assertEquals("in_water", moved.reason());
    assertEquals(20, moved.station());
  }

  @Test
  void goesDownToTheBedWithInWater() {
    var ask = SupportAsk.straight(60, river(22, 27)).bents();
    ask.inWater = true;

    var placed = ask.placed();

    assertEquals(List.of(13, 25, 35, 47), stations(placed));
    assertEquals(List.of(OptionalLong.of(50), OptionalLong.of(50)), place(placed, 25).footings());
  }

  @Test
  void countsWaterPlantsAsWater() {
    for (String plant : List.of("seagrass", "kelp", "bubble_column")) {
      var ground = SupportTerrain.flat(54).fill(22, 27, 52, 52, -8, 8, plant);

      var placed = SupportAsk.straight(60, ground).bents().placed();

      assertEquals("in_water", place(placed, 25).reason(), plant);
    }
  }

  @Test
  void countsAWaterloggedPlantAsWater() {
    var ground = SupportTerrain.flat(54).fill(22, 27, 52, 52, -8, 8, "oak_leaves");
    ground.waterlogged.addAll(surface(22, 27, 52, -8, 8));

    var placed = SupportAsk.straight(60, ground).bents().placed();

    assertEquals("in_water", place(placed, 25).reason());
  }

  @Test
  void keepsOutOfWaterThatIsNamedAndNotThereYet() {
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54)).bents();
    ask.below.add(
        new Supports.Below(
            new Name("canal"), Supports.Below.Kind.WATER, surface(22, 27, 54, -8, 8)));

    Supports.Place moved = place(ask.placed(), 25);

    assertEquals("in_water", moved.reason());
    assertEquals(Optional.of(new Name("canal")), moved.crossed());
  }

  @Test
  void refusesAStructureThatDoesNotClearNamedWater() {
    // Six blocks over the water have to be free: 58 to 63 under a deck at 64.
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54)).bents();
    ask.below.add(
        new Supports.Below(
            new Name("canal"), Supports.Below.Kind.WATER, surface(22, 27, 58, -2, 2)));

    Supports.Rejection rejection = ask.refused();

    assertEquals("clearance", rejection.reason());
    assertEquals(Optional.of(new Name("canal")), rejection.crossed());
  }

  @Test
  void spacesByTheStructuresOwnSpan() {
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54)).bents();
    ask.span = OptionalLong.of(20);

    assertEquals(List.of(21, 39), stations(ask.placed()));
  }

  @Test
  void reachesAsFarAsTheStructuresOwnSpanLessLeast() {
    // With a span of 20 and a least of 6, a support may move 14 either way.
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54)).bents().keep(11, 30);
    ask.span = OptionalLong.of(20);

    Supports.Place moved = place(ask.placed(), 21);

    assertEquals(12, moved.move());
  }

  @Test
  void countsSpansFromTheEndsOfTheAbutments() {
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54)).bents();
    ask.startAbutment = 5;
    ask.endAbutment = 3;
    ask.maxSpan = OptionalLong.of(10);

    var placed = ask.placed();

    assertEquals(10, placed.longestSpan());
    assertEquals(5, Supports.ground(ask.question(), placed).abutment(true));
    assertEquals(3, Supports.ground(ask.question(), placed).abutment(false));
  }

  @Test
  void refusesACapThatDoesNotClearTheWater() {
    var ground = SupportTerrain.flat(54).fill(22, 27, 55, 57, -8, 8, "water");
    var ask = SupportAsk.straight(60, ground).bents();
    ask.inWater = true;

    var placed = ask.placed();

    // The cap's lowest block is at 62, and 6 blocks under it have to be free of water.
    Supports.Place moved = place(placed, 25);
    assertEquals("over_water", moved.reason());
  }

  @Test
  void refusesALakeThatTheCapsAreTooLowOverWithInWater() {
    // The deck clears the lake by exactly 6 blocks, the caps by 4.
    var ground = SupportTerrain.flat(54).fill(20, 100, 55, 57, -8, 8, "water");
    var ask = SupportAsk.straight(120, ground).bents();
    ask.inWater = true;

    var refused = (Supports.Answer.Refused) ask.answer();

    // Each bent over the lake is refused, not left out.
    assertEquals(
        List.of("over_water"),
        refused.rejections().stream().map(Supports.Rejection::reason).distinct().toList());
    assertEquals(6, refused.rejections().size());
  }

  @Test
  void namesTheWaterThatACapIsTooLowOverWithInWater() {
    var ask = SupportAsk.straight(120, SupportTerrain.flat(54)).bents();
    ask.inWater = true;
    ask.below.add(
        new Supports.Below(
            new Name("canal"), Supports.Below.Kind.WATER, surface(20, 100, 57, -8, 8)));

    var refused = (Supports.Answer.Refused) ask.answer();

    Supports.Rejection rejection = refused.rejections().getFirst();
    assertEquals("over_water", rejection.reason());
    assertEquals(Optional.of(new Name("canal")), rejection.crossed());
  }

  @Test
  void leavesOutASupportThatIsKeptOutWhereItsCapWouldAlsoBeTooLow() {
    var ground = SupportTerrain.flat(54).fill(20, 40, 55, 57, -8, 8, "water");
    var ask = SupportAsk.straight(60, ground).bents().keep(15, 45);
    ask.inWater = true;

    var placed = ask.placed();

    assertEquals("keep", place(placed, 25).reason());
    assertTrue(place(placed, 25).leftOut());
  }

  @Test
  void saysUnnamedWhereAPlaceAlsoHasAFault() {
    // The water is too close under every cap, and a brick stands where the footing would.
    var ground =
        SupportTerrain.flat(54)
            .fill(0, 60, 55, 57, -8, 8, "water")
            .fill(29, 30, 52, 52, -3, -3, "bricks");
    var ask = SupportAsk.straight(60, ground);
    ask.inWater = true;
    ask.rows.add(ask.bent(5, at(1, 2)));

    var refused = (Supports.Answer.Refused) ask.answer();

    assertEquals("unnamed", refused.rejections().getFirst().reason());
  }

  @Test
  void takesTheMiddleStationNearerTheMiddleOfAnEvenSupport() {
    // Wanted at stations 28 and 29 of 61, the support moves 3 to stations 31 and 32.
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54)).keep(26, 30);
    ask.rows.add(slim(ask, at(28, 60)));

    Supports.Place place = ask.placed().places().getFirst();

    assertEquals(29, place.wanted());
    assertEquals(3, place.move());
    assertEquals(31, place.station());
  }

  @Test
  void refusesAStructureThatDoesNotClearTheWater() {
    var ground = SupportTerrain.flat(54).fill(22, 27, 55, 58, -8, 8, "water");
    var ask = SupportAsk.straight(60, ground).bents();
    ask.inWater = true;

    Supports.Rejection rejection = ask.refused();

    assertEquals("clearance", rejection.reason());
    assertEquals(new Box(new Position(22, 58, -2), new Position(27, 58, 2)), rejection.box());
    assertEquals(22, rejection.station());
  }

  @Test
  void clearsARoadByExactlyTheClearHeight() {
    // Clear blocks 60 to 63 between the road and the deck.
    var ground = SupportTerrain.flat(54).fill(22, 27, 59, 59, -2, 2, "gray_concrete");
    var ask = SupportAsk.straight(60, ground).road(surface(22, 27, 59, -2, 2));

    assertTrue(ask.answer() instanceof Supports.Answer.Placed);

    var near = SupportTerrain.flat(54).fill(22, 27, 60, 60, -2, 2, "gray_concrete");
    var low = SupportAsk.straight(60, near).road(surface(22, 27, 60, -2, 2));

    Supports.Rejection rejection = low.refused();
    assertEquals("clearance", rejection.reason());
    assertEquals(Optional.of(new Name("road")), rejection.crossed());
  }

  @Test
  void refusesARoadOrNamedWaterAboveTheLowestBlockThatTheStructureTakes() {
    // The structure takes 64 and 65 in each of its columns.
    for (var kind : List.of(Supports.Below.Kind.ROADWAY, Supports.Below.Kind.WATER)) {
      var ask = SupportAsk.straight(60, SupportTerrain.flat(54)).bents();
      ask.highest.replaceAll((_, _) -> 65L);
      ask.below.add(new Supports.Below(new Name("way"), kind, surface(22, 27, 65, -2, 2)));

      Supports.Rejection rejection = ask.refused();

      assertEquals("clearance", rejection.reason(), kind.name());
      assertEquals(Optional.of(new Name("way")), rejection.crossed(), kind.name());
    }
  }

  @Test
  void letsARoadPassOverTheStructure() {
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54)).bents();
    ask.highest.replaceAll((_, _) -> 65L);
    ask.road(surface(30, 31, 66, -2, 2));

    assertEquals(List.of(13, 25, 35, 47), stations(ask.placed()));
  }

  @Test
  void movesOffAKeepBox() {
    var placed = SupportAsk.straight(60, SupportTerrain.flat(54)).bents().keep(23, 26).placed();

    Supports.Place moved = place(placed, 25);
    assertEquals("keep", moved.reason());
    assertEquals(29, moved.station());
  }

  @Test
  void movesOffAProtection() {
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54)).bents();
    ask.protections.add(new Box(new Position(23, 52, -8), new Position(26, 52, 8)));

    assertEquals("protected", place(ask.placed(), 25).reason());
  }

  @Test
  void leavesOutASupportWhoseWholeReachIsBarred() {
    var placed = SupportAsk.straight(60, SupportTerrain.flat(54)).bents().keep(18, 31).placed();

    Supports.Place out = place(placed, 25);
    assertTrue(out.leftOut());
    assertEquals("keep", out.reason());
    assertEquals(25, out.station());
    assertEquals(List.of(), out.footings());
    assertEquals(List.of(13, 35, 47), stations(placed));
    assertEquals(21, placed.longestSpan());
  }

  @Test
  void namesAWidestGapWhereNoOneStretchIsAtFault() {
    // Sixteen supports 24 apart are too few to hold 18, though they reach every station.
    var ask = SupportAsk.straight(400, SupportTerrain.flat(54));
    ask.rows.add(slim(ask, new Supports.Every(24, 12)));
    ask.maxSpan = OptionalLong.of(18);

    Supports.Rejection rejection = ask.refused();

    assertEquals("max_span", rejection.reason());
    long gap = rejection.box().max().x() - rejection.box().min().x() + 1;
    assertTrue(gap > 18 && gap <= 23, rejection.box().toString());
  }

  @Test
  void namesTheGapThatNoLayoutCloses() {
    // Supports 24 apart can be moved to hold 18 everywhere but over the box.
    var ask = SupportAsk.straight(400, SupportTerrain.flat(54)).keep(190, 209);
    ask.rows.add(slim(ask, new Supports.Every(24, 12)));
    ask.maxSpan = OptionalLong.of(18);

    Supports.Rejection rejection = ask.refused();

    assertEquals("max_span", rejection.reason());
    assertEquals(190, rejection.box().min().x());
    assertEquals(209, rejection.box().max().x());
  }

  @Test
  void refusesAGapWiderThanMaxSpan() {
    // Neither of the two in the middle has a place, and the two left cannot close the gap.
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54)).bents().keep(18, 42);
    ask.maxSpan = OptionalLong.of(16);

    Supports.Rejection rejection = ask.refused();

    assertEquals("max_span", rejection.reason());
    assertEquals(17, rejection.station());
    assertEquals(new Box(new Position(17, 52, -2), new Position(43, 63, 2)), rejection.box());
  }

  @Test
  void movesSupportsSoThatNoSpanIsLongerThanMaxSpan() {
    // The one at 25 has no place, so the two beside it close in on the gap.
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54)).bents().keep(18, 31);
    ask.maxSpan = OptionalLong.of(16);

    var placed = ask.placed();

    assertEquals(List.of(16, 33, 47), stations(placed));
    assertEquals("max_span", place(placed, 13).reason());
    assertEquals("max_span", place(placed, 35).reason());
    assertEquals(16, placed.longestSpan());
  }

  @Test
  void neverLeavesOutAFixedSupport() {
    var ask = SupportAsk.straight(40, SupportTerrain.flat(54)).keep(14, 26);
    ask.rows.add(ask.pier(at(1, 2)));

    Supports.Rejection rejection = ask.refused();

    assertEquals("keep", rejection.reason());
    assertEquals(20, rejection.station());
  }

  @Test
  void takesTheEarlierOfTwoPlacesAsNearToTheMiddle() {
    var ask = SupportAsk.straight(61, SupportTerrain.flat(54)).keep(30, 31);
    ask.rows.add(ask.pier(at(1, 2)));

    var placed = ask.placed();

    assertEquals(-3, placed.places().getFirst().move());
    assertEquals(28, placed.places().getFirst().station());
  }

  @Test
  void refusesABentWhoseLegsTheGroundTakesAndWhoseCapHangs() {
    // Rock as high as the cap beside a gully at z = 0.
    var ground =
        SupportTerrain.flat(54)
            .fill(18, 31, 52, 63, -8, -1, "stone")
            .fill(18, 31, 52, 63, 1, 8, "stone");

    Supports.Rejection rejection = SupportAsk.straight(60, ground).bents().refused();

    assertEquals("on_ground", rejection.reason());
    assertEquals(25, rejection.station());
  }

  @Test
  void movesABentWhoseLegsTheGroundTakes() {
    var ground =
        SupportTerrain.flat(54)
            .fill(23, 26, 52, 63, -8, -1, "stone")
            .fill(23, 26, 52, 63, 1, 8, "stone");

    var placed = SupportAsk.straight(60, ground).bents().placed();

    Supports.Place moved = place(placed, 25);
    assertEquals("on_ground", moved.reason());
    assertTrue(moved.footings().stream().allMatch(OptionalLong::isPresent));
  }

  @Test
  void levelsAFootingBelowTheRockThatReachesOverTheTopOfItsLeg() {
    // A rib of rock between the legs, under the rings of their footings and higher than their tops.
    var ground = SupportTerrain.flat(54).fill(0, 60, 52, 63, 0, 0, "stone");

    var placed = SupportAsk.straight(60, ground).bents().placed();

    for (Supports.Place support : placed.places()) {
      assertEquals(List.of(OptionalLong.of(52), OptionalLong.of(52)), support.footings());
    }
  }

  @Test
  void keepsABentWhoseCapRestsOnTheRockThatTakesItsLegs() {
    var ground = SupportTerrain.flat(54).fill(23, 26, 52, 61, -8, 8, "stone");

    var placed = SupportAsk.straight(60, ground).bents().placed();

    Supports.Place rests = place(placed, 25);
    assertEquals(0, rests.move());
    assertEquals(List.of(OptionalLong.empty(), OptionalLong.empty()), rests.footings());
  }

  @Test
  void movesABentWithAPieceOfCapThatNothingHolds() {
    // A ridge of rock at offset 4 cuts off the last column of a cap that reaches to 5.
    var ground = SupportTerrain.flat(54).fill(23, 26, 52, 63, 4, 4, "stone");
    var ask = SupportAsk.straight(60, ground);
    ask.rows.add(
        new Supports.Row(
            List.of(new Supports.Across(-2, -1), new Supports.Across(1, 2)),
            1,
            1,
            2,
            new Supports.Every(12, 6),
            _ -> 61,
            Optional.of(new Supports.Cap(new Supports.Across(-5, 5), 2, _ -> 63))));

    var placed = ask.placed();

    // At 27 the cap is one piece again, by its column past the end of the ridge.
    Supports.Place moved = place(placed, 25);
    assertEquals("loose_cap", moved.reason());
    assertEquals(27, moved.station());
  }

  @Test
  void refusesAPierWithNoCapThatTheGroundTakes() {
    var ground = SupportTerrain.flat(54).fill(18, 31, 52, 63, -8, 8, "stone");
    var ask = SupportAsk.straight(60, ground);
    ask.rows.add(ask.pier(new Supports.Every(12, 6)));

    assertEquals("on_ground", ask.refused().reason());
  }

  @Test
  void holdsAPieceOfCapByALegOrByTheDeck() {
    // Legs beside the deck, and a ridge on each side that cuts the cap into three pieces: two on
    // a leg each, and the one between them under the deck.
    var ground =
        SupportTerrain.flat(54)
            .fill(0, 60, 52, 63, -3, -3, "stone")
            .fill(0, 60, 52, 63, 3, 3, "stone");
    var ask = SupportAsk.straight(60, ground);
    ask.rows.add(
        new Supports.Row(
            List.of(new Supports.Across(-5, -4), new Supports.Across(4, 5)),
            0,
            0,
            2,
            new Supports.Every(12, 6),
            _ -> 61,
            Optional.of(new Supports.Cap(new Supports.Across(-5, 5), 2, _ -> 63))));

    var placed = ask.placed();

    assertEquals(List.of(13, 25, 35, 47), stations(placed));
    assertTrue(placed.places().stream().allMatch(support -> support.move() == 0));
  }

  @Test
  void reachesNoFartherThanEveryLessLeast() {
    // The nearest places clear of the box are 7 from where the support at 25 is wanted.
    var placed = SupportAsk.straight(60, SupportTerrain.flat(54)).bents().keep(20, 29).placed();

    assertTrue(place(placed, 25).leftOut());
  }

  /// Ground under which nothing bears from one x to another.
  private static SupportWorld hollow(SupportTerrain ground, long from, long to) {
    return new SupportWorld() {
      @Override
      public Optional<BlockState> block(Position at) {
        return ground.block(at);
      }

      @Override
      public boolean bears(Position at) {
        return (at.x() < from || at.x() > to) && ground.bears(at);
      }

      @Override
      public boolean natural(Position at) {
        return ground.natural(at);
      }

      @Override
      public boolean owned(Position at) {
        return false;
      }
    };
  }

  @Test
  void leavesOutASupportThatIsKeptOutAlsoWhereNothingBears() {
    var ask = SupportAsk.straight(60, hollow(SupportTerrain.flat(54), 11, 11)).keep(12, 13);
    ask.rows.add(ask.pier(new Supports.Every(12, 11)));

    var placed = ask.placed();

    assertEquals("keep", place(placed, 13).reason());
    assertTrue(place(placed, 13).leftOut());
  }

  @Test
  void leavesOutASupportThatIsKeptOutOverACapColumnThatNothingBearsIn() {
    // Only the cap of a bent 9 wide is at z 0, and nothing bears there.
    SupportTerrain ground = SupportTerrain.flat(54);
    var world =
        new SupportWorld() {
          @Override
          public Optional<BlockState> block(Position at) {
            return ground.block(at);
          }

          @Override
          public boolean bears(Position at) {
            return (at.z() != 0 || at.x() < 11 || at.x() > 14) && ground.bears(at);
          }

          @Override
          public boolean natural(Position at) {
            return ground.natural(at);
          }

          @Override
          public boolean owned(Position at) {
            return false;
          }
        };
    var ask = SupportAsk.straight(60, world);
    ask.keep.add(new Box(new Position(12, -64, 0), new Position(13, 100, 0)));
    ask.rows.add(ask.bent(9, new Supports.Every(12, 11)));

    var placed = ask.placed();

    assertEquals("keep", place(placed, 13).reason());
    assertTrue(place(placed, 13).leftOut());
  }

  @Test
  void leavesOutASupportThatIsKeptOutWhereItAlsoMeetsSomethingUnnamed() {
    var ground = SupportTerrain.flat(54).fill(24, 24, 52, 52, -3, -3, "bricks");

    var placed = SupportAsk.straight(60, ground).bents().keep(20, 30).placed();

    assertEquals("keep", place(placed, 25).reason());
    assertTrue(place(placed, 25).leftOut());
  }

  @Test
  void standsASupportFlushWithTheEndOfTheStructure() {
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54));
    ask.rows.add(ask.pier(at(1, 1)));

    Supports.Place last = ask.placed().places().getFirst();

    assertEquals(0, last.move());
    assertEquals("", last.reason());
  }

  @Test
  void refusesForTheFaultNearestToWhereTheSupportIsWanted() {
    // Nothing bears at any place in reach.
    var ask = SupportAsk.straight(60, hollow(SupportTerrain.flat(54), 20, 40));
    ask.rows.add(ask.pier(at(1, 2)));

    Supports.Rejection rejection = ask.refused();

    assertEquals("no_bearing", rejection.reason());
    assertEquals(28, rejection.box().min().x());
    assertEquals(31, rejection.box().max().x());
  }

  @Test
  void cutsAFootingAtTheTopOfItsLeg() {
    // The footing is 5 deep and the leg ends 4 over its bearing, at 55. A box lies above that,
    // beside the leg.
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54));
    ask.keep.add(new Box(new Position(0, 56, -1), new Position(60, 56, -1)));
    ask.rows.add(
        new Supports.Row(
            List.of(new Supports.Across(0, 1)), 1, 5, 2, at(1, 2), _ -> 55, Optional.empty()));
    ask.lowest.replaceAll((_, _) -> 56L);
    ask.highest.replaceAll((_, _) -> 56L);

    assertEquals("", ask.placed().places().getFirst().reason());
  }

  @Test
  void letsALegStandInNamedWaterWithInWater() {
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54)).bents();
    ask.inWater = true;
    ask.below.add(
        new Supports.Below(
            new Name("canal"), Supports.Below.Kind.WATER, surface(22, 27, 54, -8, 8)));

    assertEquals(List.of(13, 25, 35, 47), stations(ask.placed()));
  }

  @Test
  void refusesSomethingBuiltThatCrossesDoesNotName() {
    var ground = SupportTerrain.flat(54).fill(30, 30, 55, 56, 0, 0, "bricks");

    Supports.Rejection rejection = SupportAsk.straight(60, ground).bents().refused();

    assertEquals("unnamed", rejection.reason());
    assertEquals(new Box(new Position(30, 55, 0), new Position(30, 56, 0)), rejection.box());
    assertEquals(30, rejection.station());
  }

  @Test
  void takesNoNoticeOfSomethingUnnamedThatOnlyAPlaceNoSupportNeedsMeets() {
    // A post beside the deck, where the footing of a bent at 18 would be.
    var ground = SupportTerrain.flat(54).fill(18, 18, 52, 60, 3, 3, "bricks");

    var placed = SupportAsk.straight(60, ground).bents().placed();

    assertEquals(List.of(13, 25, 35, 47), stations(placed));
    assertEquals(0, place(placed, 13).move());
  }

  @Test
  void movesASupportOffSomethingUnnamedBesideTheDeck() {
    // Offset -3 is past the deck, under a footing and nothing else.
    var ground = SupportTerrain.flat(54).fill(24, 24, 52, 52, -3, -3, "bricks");

    Supports.Place moved = place(SupportAsk.straight(60, ground).bents().placed(), 25);

    assertEquals("unnamed", moved.reason());
    assertFalse(moved.leftOut());
  }

  @Test
  void refusesRatherThanLeavingOutASupportThatSomethingUnnamedBars() {
    // Every place in reach of the bent at 25 meets a keep box, or else only the bricks.
    var ground = SupportTerrain.flat(54).fill(24, 24, 52, 52, -3, -3, "bricks");

    Supports.Rejection rejection =
        SupportAsk.straight(60, ground).bents().keep(20, 20).keep(28, 28).keep(32, 32).refused();

    assertEquals("unnamed", rejection.reason());
    assertEquals(new Box(new Position(24, 52, -3), new Position(24, 52, -3)), rejection.box());
    assertEquals(24, rejection.station());
  }

  @Test
  void movesOffSomethingThatCrossesNamesAndIsNotBuiltYet() {
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54)).bents();
    ask.below.add(
        new Supports.Below(
            new Name("sewer"), Supports.Below.Kind.BUILT, surface(23, 26, 53, -8, 8)));

    Supports.Place moved = place(ask.placed(), 25);

    assertEquals("built", moved.reason());
    assertEquals(Optional.of(new Name("sewer")), moved.crossed());
  }

  @Test
  void takesAllThatIsBuiltInTheColumnsOfANamedThingForIt() {
    // Only the roof is named, far above the supports, over walls that reach down to the rock.
    var ground = SupportTerrain.flat(54).fill(23, 26, 52, 56, -8, 8, "bricks");
    var ask = SupportAsk.straight(60, ground).bents();
    ask.below.add(
        new Supports.Below(
            new Name("shed"), Supports.Below.Kind.BUILT, surface(23, 26, 80, -8, 8)));

    Supports.Place moved = place(ask.placed(), 25);

    assertEquals("built", moved.reason());
    assertEquals(Optional.of(new Name("shed")), moved.crossed());
  }

  @Test
  void movesOffSomethingBuiltThatCrossesNames() {
    var ground = SupportTerrain.flat(54).fill(23, 26, 52, 56, -8, 8, "bricks");
    var ask = SupportAsk.straight(60, ground).bents();
    var cells = surface(23, 26, 56, -8, 8);
    ask.below.add(new Supports.Below(new Name("shed"), Supports.Below.Kind.BUILT, cells));

    var placed = ask.placed();

    Supports.Place moved = place(placed, 25);
    assertEquals("built", moved.reason());
    assertEquals(Optional.of(new Name("shed")), moved.crossed());
  }

  @Test
  void namesTheTreesWhereASupportStands() {
    var ground =
        SupportTerrain.flat(54)
            .fill(24, 24, 55, 57, -1, -1, "oak_log")
            .fill(24, 24, 58, 58, -1, -1, "oak_leaves")
            .fill(25, 25, 55, 55, 1, 1, "vine");

    var placed = SupportAsk.straight(60, ground).bents().placed();

    Supports.Place support = place(placed, 25);
    assertEquals(0, support.move());
    assertEquals(
        List.of(
            new Position(24, 55, -1),
            new Position(25, 55, 1),
            new Position(24, 56, -1),
            new Position(24, 57, -1),
            new Position(24, 58, -1)),
        support.trees());
  }

  @Test
  void refusesACellThatWasNotCaptured() {
    var ground = SupportTerrain.flat(54);
    ground.uncaptured = at -> at.x() == 40 && at.y() < 53;

    Supports.Rejection rejection = SupportAsk.straight(60, ground).bents().refused();

    assertEquals("uncaptured", rejection.reason());
    assertEquals(40, rejection.station());
  }

  @Test
  void refusesASupportLongerThanTheStructure() {
    var ask = SupportAsk.straight(2, SupportTerrain.flat(54));
    ask.rows.add(
        new Supports.Row(
            List.of(new Supports.Across(0, 1)), 0, 0, 4, at(1, 2), _ -> 63, Optional.empty()));

    assertEquals("long", ask.refused().reason());
  }

  @Test
  void refusesSupportsThatCannotKeepLeast() {
    // Both fit only between the two boxes, where they would be closer than 6.
    var ask = SupportAsk.straight(36, SupportTerrain.flat(54)).bents().keep(0, 14).keep(22, 36);

    assertEquals("spacing", ask.refused().reason());
  }

  @Test
  void refusesTwoSupportsWantedAtOneMiddle() {
    // Every 1, so two supports 2 long are wanted with the same middle station. The box leaves only
    // one of them a place, and an answer for both would be two answers for one station.
    var ask = SupportAsk.straight(4, SupportTerrain.flat(54)).keep(4, 4);
    ask.rows.add(ask.bent(5, new Supports.Every(1, 1)));

    assertEquals("spacing", ask.refused().reason());
  }

  @Test
  void letsTheRowsStandInEachOtherAndSpanTogether() {
    var ask = SupportAsk.straight(40, SupportTerrain.flat(54));
    ask.rows.add(ask.pier(at(1, 2)));
    ask.rows.add(ask.pier(at(1, 2)));
    ask.maxSpan = OptionalLong.of(18);

    var placed = ask.placed();

    assertEquals(List.of(20, 20), stations(placed));
    assertEquals(18, placed.longestSpan());
  }

  @Test
  void movesOneRowForTheSpanOfAll() {
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54));
    ask.rows.add(ask.pier(at(1, 4)));
    ask.rows.add(ask.pier(at(2, 3)));
    ask.maxSpan = OptionalLong.of(21);

    var placed = ask.placed();

    assertEquals(21, placed.longestSpan());
    assertEquals(
        1, placed.places().stream().filter(support -> support.reason().equals("max_span")).count());
  }

  @Test
  void movesTwoRowsThatMirrorEachOtherAlike() {
    var ask = SupportAsk.straight(523, SupportTerrain.flat(54));
    ask.rows.add(ask.pier(at(1, 4)));
    ask.rows.add(ask.pier(at(3, 4)));
    ask.maxSpan = OptionalLong.of(259);

    var placed = ask.placed();

    assertEquals(List.of(1, -1), placed.places().stream().map(support -> support.move()).toList());
  }

  @Test
  void givesTheSameAnswerInEveryOrderOfTheRows() {
    // Row b has two layouts that move as little and lead as much toward the middle, and takes the
    // earlier stations.
    var ask = SupportAsk.straight(19, SupportTerrain.flat(54)).keep(10, 10);
    ask.startAbutment = 4;
    ask.endAbutment = 4;
    ask.maxSpan = OptionalLong.of(3);
    Supports.Row a = slim(ask, new Supports.Every(6, 6));
    Supports.Row b = slim(ask, new Supports.Every(7, 4));

    ask.rows.addAll(List.of(a, b));
    var forward = byRow(ask.placed(), List.of("a", "b"));
    ask.rows.clear();
    ask.rows.addAll(List.of(b, a));
    var backward = byRow(ask.placed(), List.of("b", "a"));

    assertEquals(Map.of("a", List.of(7, 12), "b", List.of(7, 11)), forward);
    assertEquals(forward, backward);
  }

  /// A pier 2 long whose footing is no longer than it is.
  private static Supports.Row slim(SupportAsk ask, Supports.Spacing spacing) {
    return new Supports.Row(
        List.of(new Supports.Across(0, 1)), 0, 1, 2, spacing, _ -> ask.deck - 1, Optional.empty());
  }

  /// The stations of each row, by the name given to the row.
  private static Map<String, List<Integer>> byRow(
      Supports.Answer.Placed placed, List<String> names) {
    var found = new TreeMap<String, List<Integer>>();
    for (Supports.Place place : placed.places()) {
      found.computeIfAbsent(names.get(place.row()), _ -> new ArrayList<>()).add(place.station());
    }
    return found;
  }

  @Test
  void sendsTwoEqualRowsOppositeWaysFromTheMiddle() {
    var ask = SupportAsk.straight(61, SupportTerrain.flat(54)).keep(30, 31);
    ask.rows.add(ask.pier(at(1, 2)));
    ask.rows.add(ask.pier(at(1, 2)));

    var placed = ask.placed();

    assertEquals(List.of(28, 33), stations(placed).stream().sorted().toList());
  }

  @Test
  void searchesEachRowAloneWhereMirroredRowsHaveNoMirroredLayout() {
    // The middle support of the row every 30 cannot stay where it mirrors itself, over a road.
    var ask = SupportAsk.straight(60, SupportTerrain.flat(54)).road(surface(28, 32, 54, -8, 8));
    for (Supports.Spacing spacing :
        List.of(new Supports.Every(30, 15), new Supports.Every(20, 10))) {
      ask.rows.add(
          new Supports.Row(
              List.of(new Supports.Across(0, 0)),
              1,
              1,
              1,
              spacing,
              _ -> ask.deck - 1,
              Optional.empty()));
    }

    var moves = ask.placed().places().stream().map(Supports.Place::move).toList();

    assertEquals(List.of(-3, 0, 0), moves);
  }

  @Test
  void mirrorsNoTwoRowsThatAreBuiltUnlike() {
    // Two rows with a support at the middle that has to leave it. Built alike, they go one each
    // way. Built unlike, each goes toward the start.
    var like = new Built(new Supports.Across(0, 1), 1, 2, Optional.empty());
    var cap = new Supports.Across(0, 1);
    var others =
        List.of(
            new Built(new Supports.Across(-1, 0), 1, 2, Optional.empty()),
            new Built(new Supports.Across(0, 1), 2, 2, Optional.empty()),
            new Built(new Supports.Across(0, 1), 1, 2, Optional.of(new Deep(cap, 1))));

    assertEquals(List.of(28, 33), twoAtTheMiddle(like, like));
    for (Built other : others) {
      assertEquals(List.of(28, 28), twoAtTheMiddle(like, other), other.toString());
    }
    var capped = new Built(new Supports.Across(0, 1), 1, 2, Optional.of(new Deep(cap, 2)));
    assertEquals(List.of(28, 28), twoAtTheMiddle(others.getLast(), capped), "deeper cap");
  }

  private record Deep(Supports.Across columns, long deep) {}

  private record Built(Supports.Across leg, long footingDeep, int thick, Optional<Deep> cap) {}

  private static List<Integer> twoAtTheMiddle(Built one, Built other) {
    var ask = SupportAsk.straight(61, SupportTerrain.flat(54)).keep(30, 31);
    for (Built built : List.of(one, other)) {
      ask.rows.add(
          new Supports.Row(
              List.of(built.leg()),
              1,
              built.footingDeep(),
              built.thick(),
              at(1, 2),
              _ -> ask.deck - 3,
              built.cap().map(c -> new Supports.Cap(c.columns(), c.deep(), _ -> ask.deck - 1))));
    }
    return stations(ask.placed()).stream().sorted().toList();
  }

  @Test
  void mirrorsNoRowOfAQuestionThatIsNotMirrored() {
    // Each support has one place two stations inward and one three stations outward, and the two
    // cannot both move inward. A mirrored layout moves both outward, one that is not moves one
    // each way.
    var mirrored = SupportAsk.straight(60, SupportTerrain.flat(54));
    var lopsided = SupportAsk.straight(60, SupportTerrain.flat(54));
    for (SupportAsk ask : List.of(mirrored, lopsided)) {
      ask.keep(18, 21).keep(23, 23).keep(37, 37).keep(39, 42);
      ask.rows.add(
          new Supports.Row(
              List.of(new Supports.Across(0, 1)),
              0,
              1,
              1,
              new Supports.Every(20, 17),
              _ -> ask.deck - 1,
              Optional.empty()));
    }
    lopsided.rows.add(lopsided.pier(at(1, 6)));

    var alone = mirrored.placed().places();
    var beside = lopsided.placed().places();

    assertEquals(List.of(-3, 3), alone.stream().map(Supports.Place::move).toList());
    assertEquals(
        5,
        beside.stream()
            .filter(support -> support.row() == 0)
            .mapToInt(support -> Math.abs(support.move()))
            .sum());
  }

  @Test
  void judgesTheGroundWhereALegStandsAtItsStation() {
    var ground = SupportTerrain.flat(54);
    var moved =
        new SupportWorld() {
          @Override
          public Optional<BlockState> block(Position at) {
            return ground.block(at);
          }

          @Override
          public boolean bears(Position at) {
            return at.z() < 4 && ground.bears(at);
          }

          @Override
          public boolean natural(Position at) {
            return ground.natural(at);
          }

          @Override
          public boolean owned(Position at) {
            return false;
          }
        };
    var ask = SupportAsk.straight(40, moved);
    Supports.Row pier = ask.pier(at(1, 2));
    ask.rows.add(
        new Supports.Row(
            pier.legs(),
            pier.footingOut(),
            pier.footingDeep(),
            pier.thick(),
            pier.spacing(),
            pier.top(),
            pier.cap(),
            pier.bearing(),
            pier.down(),
            Optional.of(_ ->
                new Supports.Row(
                    List.of(new Supports.Across(4, 5)),
                    pier.footingOut(),
                    pier.footingDeep(),
                    pier.thick(),
                    pier.spacing(),
                    pier.top(),
                    pier.cap()))));

    assertEquals("no_bearing", ask.refused().reason());
  }
}
