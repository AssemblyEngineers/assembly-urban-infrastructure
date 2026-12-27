package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;
import static urban_infrastructure.authoring.TypeCells.BED;
import static urban_infrastructure.authoring.TypeCells.LINE;

import earthworks.authoring.Refusal;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.stream.IntStream;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedSlotPoint;

/// The cells that each rule of a bridge type in `docs/types.md` gives, on a deck 5 wide whose
/// offsets run from -2 to 2 with its surface at height 0.
final class BridgeRuleTest {
  private static TypeCells bridge(String members, long length) {
    return TypeCells.of(BRIDGE, "abutment = abutment " + members, length);
  }

  private static TypeCells bridge(String members, long length, Ground ground) {
    return TypeCells.of(
        BRIDGE,
        "abutment = abutment " + members,
        length,
        TypeDeck.section(new Name("deck_5")),
        ground,
        TypeRequest.Choices.none());
  }

  // Guides

  @Test
  void aGuideRunsStraightAndItsHigherColumnFillsAClimb() {
    TypeCells cells = bridge("guides = [ { name = g across = 6 up = 2 up_end = 6 part = g } ]", 16);

    // 2 + 4k/16 with halves going up: 2.5 at station 2 is 3, and 3.5 at station 6 is 4.
    assertEquals("2 g", cells.column(1, 6));
    assertEquals("2..3 g", cells.column(2, 6));
    assertEquals("3 g", cells.column(5, 6));
    assertEquals("3..4 g", cells.column(6, 6));
    assertEquals("6 g", cells.column(16, 6));
  }

  @Test
  void aMiddleHeightMakesAParabola() {
    TypeCells cells = bridge("guides = [ { name = g across = 6 up_middle = 8 part = g } ]", 16);

    // 32t - 32t^2: 3.5 at station 2, 6 at station 4 and 8 at the middle.
    assertEquals("0 g", cells.column(0, 6));
    assertEquals("2..4 g", cells.column(2, 6));
    assertEquals("5..6 g", cells.column(4, 6));
    assertEquals("8 g", cells.column(8, 6));
    assertEquals("5..6 g", cells.column(12, 6));
    assertEquals("0 g", cells.column(16, 6));
  }

  @Test
  void aShareIsOfTheLengthOfTheStructure() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g across = 6 up = 1 share_middle = 1/8 part = g },"
                + " { name = h across = 8 up = 1 share_end = 1/4 part = h } ]",
            16);

    assertEquals("1 g", cells.column(0, 6));
    assertEquals("3 g", cells.column(8, 6));
    assertEquals("1 g", cells.column(16, 6));
    assertEquals("5 h", cells.column(16, 8));
  }

  @Test
  void aShareMiddleAloneIsAddedToHalfwayBetweenTheEndsWithTheirShares() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g across = 6 share = 1/2 share_end = 0 share_middle = 1/4"
                + " part = g } ]",
            16);

    // The ends are at 8 and 0, so the middle is 4 more than 4.
    assertEquals("7..8 g", cells.column(8, 6));
    assertEquals("0 g", cells.column(16, 6));
  }

  @Test
  void aShareIsNotOfTheGuidesOwnStretch() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g across = 6 from = 1/4 to = 3/4 share_middle = 1/8 part = g } ]",
            16);

    assertEquals("2 g", cells.column(8, 6));
  }

  @Test
  void aGuideOverEachSpanTakesItsShareFromTheSpan() {
    TypeCells cells =
        bridge(
            "supports = [ { part = pier every = 8 long = 1 } ]"
                + " guides = [ { name = g across = 6 share_middle = 1/2 over = span part = g } ]",
            16);

    // The spans are stations 0 to 7 and 9 to 16. Each rises half of 7 in its middle.
    assertEquals("0 g", cells.column(0, 6));
    assertEquals("3 g", cells.column(3, 6));
    assertEquals("0 g", cells.column(7, 6));
    assertEquals("", cells.column(8, 6));
    assertEquals("0 g", cells.column(9, 6));
  }

  @Test
  void aStretchEndsOnStationsTowardTheMiddle() {
    TypeCells quarters =
        bridge("guides = [ { name = g across = 6 from = 1/4 to = 3/4 part = g } ]", 16);
    TypeCells halves =
        bridge(
            "guides = [ { name = g across = 6 to = 1/2 part = g },"
                + " { name = h across = 6 from = 1/2 up = 2 part = h } ]",
            15);

    assertEquals(List.of(4L, 5L, 6L, 7L, 8L, 9L, 10L, 11L, 12L), quarters.stations(16, 0, 6, "g"));
    assertEquals(List.of(0L, 1L, 2L, 3L, 4L, 5L, 6L, 7L), halves.stations(15, 0, 6, "g"));
    assertEquals(List.of(8L, 9L, 10L, 11L, 12L, 13L, 14L, 15L), halves.stations(15, 2, 6, "h"));
  }

  @Test
  void aWideGuideRunsInwardOnASideAndItsOddColumnIsRightAtTheCenter() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g side = both across = 1 up = 5 wide = 2 deep = 3 part = g },"
                + " { name = h across = 8 up = 2 wide = 4 part = h } ]",
            8);

    for (long across : new long[] {-3, -2, 2, 3}) {
      assertEquals("3..5 g", cells.column(4, across).split(", ")[offsetRuns(across)]);
    }
    assertEquals("", cells.column(4, -4));
    assertEquals("", cells.column(4, 4));
    assertEquals("", cells.column(4, 6));
    for (long across = 7; across <= 10; across++) {
      assertEquals("2 h", cells.column(4, across));
    }
    assertEquals("", cells.column(4, 11));
  }

  /// Which run of a column is above the deck: the second over the deck's own offsets.
  private static int offsetRuns(long across) {
    return Math.abs(across) <= 2 ? 1 : 0;
  }

  @Test
  void heightsCountFromTheSurfaceOrTheSoffit() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g across = 6 up = -3 part = g },"
                + " { name = h across = 0 base = soffit up = -1 part = h } ]",
            8);

    assertEquals("-3 g", cells.column(4, 6));
    assertEquals("-1 h, 0 deck", cells.column(4, 0));
  }

  @Test
  void theSoffitIsTheLowestCellOfADeckMoreThanOneBlockThick() {
    TypeCells cells =
        TypeCells.of(
            BRIDGE,
            "abutment = abutment guides = [ { name = g across = 6 base = soffit up = -1 part = g } ]",
            8,
            TypeDeck.carried(5, 2),
            BED,
            TypeRequest.Choices.none());

    assertEquals("-2 g", cells.column(4, 6));
  }

  @Test
  void aSectionIsMirroredOnTheLeftAndDrawnAtASpacing() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g side = both across = 3 up = 2 } ]"
                + " sections = [ { section = hand follows = g up = 1 every = 8 } ]",
            16);

    assertEquals("3 hand", cells.column(8, 5));
    assertEquals("3..4 hand", cells.column(8, 6));
    assertEquals("3 hand", cells.column(8, -5));
    assertEquals("3..4 hand", cells.column(8, -6));
    assertEquals(List.of(0L, 8L, 16L), cells.stations(16, 3, 5, "hand"));
  }

  /// The stations that a section drawn with `every = 8` and these fields takes on a bridge.
  private static List<Long> drawnAt(String spacing, long length) {
    return bridge(
            "guides = [ { name = g side = both across = 3 up = 2 } ]"
                + " sections = [ { section = hand follows = g up = 1 every = 8 "
                + spacing
                + " } ]",
            length)
        .stations(length, 3, 5, "hand");
  }

  @Test
  void aSectionAtAFixedSpacingStandsFromItsStartAsASupportDoes() {
    String fromThree = "spacing = fixed start = 3 long = 2";

    assertEquals(List.of(3L, 4L, 11L, 12L), drawnAt(fromThree, 16));
    assertEquals(List.of(3L, 4L, 11L, 12L, 19L, 20L, 27L, 28L), drawnAt(fromThree, 30));
    // Of three stations from station 0, the first would reach past the start of the structure.
    assertEquals(List.of(7L, 8L, 9L), drawnAt("spacing = fixed long = 3", 16));
  }

  // Supports and abutments

  @Test
  void aSupportEndsUnderTheDeckOrItsCapAndGoesDownToBearing() {
    TypeCells plain = bridge("supports = [ { part = pier at = 1/2 long = 1 wide = 1 } ]", 16);
    TypeCells capped =
        bridge(
            "supports = [ { part = pier at = 1/2 long = 1 wide = 1 cap = cap cap_deep = 2 } ]", 16);

    assertEquals("-9..-1 pier, 0 deck", plain.column(8, 0));
    assertEquals("0 deck", plain.column(8, 1));
    assertEquals("-9..-3 pier, -2..-1 cap, 0 deck", capped.column(8, 0));
    assertEquals("-2..-1 cap, 0 deck", capped.column(8, -2));
    assertEquals("-9..-1 abutment, 0 deck", plain.column(0, -2));
    assertEquals("-9..-1 abutment, 0 deck", plain.column(16, 2));
    assertEquals("0 deck", plain.column(1, 2));
  }

  @Test
  void aSupportWithAGuideOrARiseEndsWhereTheyPutIt() {
    TypeCells under =
        bridge(
            "guides = [ { name = g across = 6 up = -3 part = g } ]"
                + " supports = [ { part = pier at = 1/2 long = 1 wide = 1 to = g across = 6 } ]",
            16);
    TypeCells unbuilt =
        bridge(
            "guides = [ { name = g across = 6 up = -3 } ]"
                + " supports = [ { part = pier at = 1/2 long = 1 wide = 1 to = g across = 6 } ]",
            16);
    TypeCells above =
        bridge(
            "guides = [ { name = g across = 6 up = 5 part = g } ]"
                + " supports = [ { part = pier at = 1/2 long = 1 wide = 1 to = g across = 6"
                + " rise = 2 } ]",
            16);
    TypeCells risen =
        bridge(
            "supports = [ { part = pier at = 1/2 long = 1 wide = 1 across = 4 rise = 1"
                + " share_rise = 1/4 } ]",
            16);

    assertEquals("-9..-4 pier, -3 g", under.column(8, 6));
    // Under a guide that is not built the pier's own top shows.
    assertEquals("-9..-4 pier", unbuilt.column(8, 6));
    assertEquals("-9..4 pier, 5 g, 6..7 pier", above.column(8, 6));
    assertEquals("-9..5 pier", risen.column(8, 4));
  }

  @Test
  void aFootingIsLevelOverTheHighestBearingAndFillsDownToTheRest() {
    var ground =
        new TypeCells.Uneven((x, _) -> x == 7 ? LINE - 12 : LINE - 10, LINE - 10, 0, false);
    String support =
        "supports = [ { part = pier at = 1/2 long = 1 wide = 1 footing = footing"
            + " footing_deep = 2 } ]";
    TypeCells cells = bridge(support, 16, ground);
    TypeCells end = bridge(support.replace("at = 1/2", "at = 0"), 16);

    assertEquals("-11..-8 footing, 0 deck", cells.column(7, 0));
    assertEquals("-9..-8 footing, -7..-1 pier, 0 deck", cells.column(8, 0));
    assertEquals("-9..-8 footing, 0 deck", cells.column(9, 1));
    assertEquals("0 deck", cells.column(10, 0));
    // Cut off at the end of the structure, which the abutment's other columns show.
    assertEquals("-9..-8 footing, -7..-1 pier, 0 deck", end.column(0, 0));
    assertEquals("-9..-8 footing, 0 deck", end.column(1, 0));
  }

  @Test
  void aFootingDoesNotRiseOverTheTopOfItsLeg() {
    // Beside the deck, with bearing one block under the leg's top at one column of the ring.
    var ground = new TypeCells.Uneven((x, _) -> x == 7 ? LINE - 2 : LINE - 10, LINE - 10, 0, false);
    TypeCells cells =
        bridge(
            "supports = [ { part = pier at = 1/2 long = 1 side = both across = 4"
                + " footing = footing footing_deep = 3 } ]",
            16,
            ground);

    assertEquals("-9..-1 footing", cells.column(8, 4));
    assertEquals("-1 footing", cells.column(7, 4));
  }

  @Test
  void aLegWhoseTopIsNotAboveItsBearingSetsNothing() {
    var high = new TypeCells.Uneven((_, _) -> LINE - 1, LINE - 1, 0, false);

    TypeCells cells = bridge("supports = [ { part = pier at = 1/2 long = 1 } ]", 16, high);

    assertEquals("0 deck", cells.column(8, 0));
    assertEquals("on_ground", cells.layout.line().supports().getFirst().reason());
  }

  @Test
  void theStructuresOwnSpanReplacesTheSpacingOfItsSupports() {
    String supports = "supports = [ { part = pier every = 8 long = 1 wide = 1 } ]";
    TypeCells own =
        TypeCells.of(
            BRIDGE,
            "abutment = abutment " + supports,
            16,
            TypeDeck.section(new Name("deck_5")),
            BED,
            new TypeRequest.Choices(
                OptionalLong.of(4),
                Optional.empty(),
                OptionalLong.empty(),
                OptionalLong.empty(),
                OptionalLong.empty(),
                Optional.empty()));

    assertEquals(List.of(8L), bridge(supports, 16).stations(16, -5, 0, "pier"));
    assertEquals(List.of(4L, 8L, 12L), own.stations(16, -5, 0, "pier"));
  }

  @Test
  void aSupportThatIsMovedTakesTheEndsOfBuiltGuidesAtItsPlace() {
    var ground = new TypeCells.Uneven((_, _) -> LINE - 10, LINE - 10, 2, false);

    TypeCells cells =
        bridge(
            "guides = [ { name = g across = 6 up = 3 to = 1/2 part = g },"
                + " { name = h across = 8 up = 3 to = 1/2 } ]"
                + " supports = [ { part = pier at = 1/2 long = 1 wide = 1 to = g across = 6 } ]"
                + " slots = [ { name = s follows = h } ]"
                + " sections = [ { section = deck_1 follows = h } ]",
            16,
            ground);

    assertEquals("-9..2 pier, 3 g", cells.column(10, 6));
    assertEquals("", cells.column(11, 6));
    // The guide that is not built stays as long as it was.
    assertEquals(List.of(0L, 1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L), cells.stations(16, 3, 8, "deck"));
  }

  // Which cell wins

  @Test
  void theFirstInTheOrderOfTheContractKeepsACell() {
    TypeCells cells =
        bridge(
            "guides = [ { name = first across = 6 up = 3 part = first },"
                + " { name = second across = 6 up = 3 part = second },"
                + " { name = over across = 0 part = over },"
                + " { name = low across = 4 up = -5 part = low } ]"
                + " sections = [ { section = deck_1 follows = first },"
                + " { section = hand follows = low } ]"
                + " supports = [ { part = pier at = 0 long = 1 wide = 1 across = 4 } ]",
            8);

    assertEquals("3 first", cells.column(4, 6));
    assertEquals("0 deck", cells.column(4, 0));
    // The guide passes through the column, and the section gives up the guide's cell.
    assertEquals("-9..-6 pier, -5 low, -4..-1 pier", cells.column(0, 4));
    assertEquals("-5 low", cells.column(4, 4));
    assertEquals("-5..-4 hand", cells.column(4, 5));
  }

  @Test
  void aSectionKeepsACellBeforeASupport() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g across = 4 up = -5 } ]"
                + " sections = [ { section = deck_1 follows = g } ]"
                + " supports = [ { part = pier at = 1/2 long = 1 wide = 1 across = 4 rise = -1 } ]",
            16);

    assertEquals("-9..-6 pier, -5 deck, -4..-1 pier", cells.column(8, 4));
  }

  /// A bridge on a deck two blocks thick under its surface height, or with a rail and a girder.
  private static TypeCells onDeck(String deck, String members, TypeRequest.Choices choices) {
    return TypeCells.of(
        BRIDGE,
        "abutment = abutment " + members,
        16,
        TypeDeck.section(new Name(deck)),
        TypeCells.BED,
        choices);
  }

  @Test
  void aSectionThatReachesIntoTheDeckTakesItsCellsUnderTheSurface() {
    String section = "guides = [ { name = g } ] sections = [ { section = hand follows = g up = -2";

    TypeCells held = onDeck("deep_5", section + " } ]", TypeRequest.Choices.none());
    TypeCells reaching =
        onDeck("deep_5", section + " into_deck = yes } ]", TypeRequest.Choices.none());

    assertEquals("-2 hand, -1..0 deck", held.column(8, 1));
    assertEquals("-2..-1 hand, 0 deck", reaching.column(8, 1));
  }

  @Test
  void aSectionThatReachesIntoTheDeckTakesNeitherTheSurfaceNorWhatStandsOnIt() {
    TypeCells cells =
        onDeck(
            "full_5",
            "guides = [ { name = g }, { name = low across = -1 up = -2 part = low } ] sections = ["
                + " { part = light follows = g across = -1 up = -2 into_deck = yes },"
                + " { part = light follows = g across = 2 up = 1 into_deck = yes },"
                + " { part = light follows = g across = 1 into_deck = yes },"
                + " { part = light follows = g up = -1 into_deck = yes } ]",
            TypeRequest.Choices.none());

    assertEquals("0 deck, 1 rail", cells.column(8, 2));
    assertEquals("-1 beam, 0 deck", cells.column(8, 1));
    assertEquals("-1 light, 0 deck", cells.column(8, 0));
    // A guide's cell is not the deck's to give.
    assertEquals("-2 low, -1 beam, 0 deck", cells.column(8, -1));
  }

  @Test
  void aGapDoesNotPutTheDeckBackWhereASectionReachedIntoIt() {
    TypeCells cells =
        onDeck(
            "deep_5",
            "floating = yes guides = [ { name = g } ]"
                + " sections = [ { section = hand follows = g up = -2 into_deck = yes } ]",
            new TypeRequest.Choices(
                OptionalLong.empty(),
                Optional.empty(),
                OptionalLong.empty(),
                OptionalLong.empty(),
                OptionalLong.empty(),
                Optional.empty(),
                1,
                List.of(new TypeRequest.Gap(3, 4))));

    assertEquals("-2..-1 hand, 0 deck", cells.column(8, 1));
    assertEquals("-2..-1 hand", cells.column(3, 1));
  }

  /// Which of a brace and a column wins is for the Engine to say, by their tags, and the plan tests
  /// hold it to that.
  @Test
  void aSupportComesBeforeAnAbutment() {
    TypeCells cells = bridge("supports = [ { part = pier at = 0 long = 1 wide = 1 } ]", 16);

    assertEquals("-9..-1 pier, 0 deck", cells.column(0, 0));
    assertEquals("-9..-1 abutment, 0 deck", cells.column(0, 1));
  }

  // Braces, between two built guides 4 apart at offset 6

  private static final String POSTS =
      "guides = [ { name = low across = 6 part = low }, { name = high across = 6 up = 4 part = high } ]";

  private static List<Long> posts(String brace, long height) {
    return bridge(POSTS + " braces = [ { brace = post " + brace + " } ]", 16)
        .stations(16, height, 6, "post");
  }

  @Test
  void repeatedBracesStandEvenlyOrAtAFixedSpacing() {
    assertEquals(List.of(0L, 5L, 11L, 16L), posts("from = high to = low every = 5", 2));
    assertEquals(
        List.of(0L, 5L, 10L, 15L), posts("from = high to = low every = 5 spacing = fixed", 2));
    assertEquals(List.of(4L, 8L, 12L), posts("from = high to = low every = 4 start = 1", 2));
    assertEquals(
        List.of(5L, 10L, 15L),
        posts("from = high to = low every = 5 spacing = fixed start = 1", 2));
  }

  @Test
  void theNumberOfBaysIsRoundedWithHalvesGoingDown() {
    String brace = "braces = [ { brace = post from = high to = low every = 8 } ]";

    assertEquals(List.of(0L, 12L), bridge(POSTS + " " + brace, 12).stations(12, 2, 6, "post"));
  }

  @Test
  void aStepEndsABraceThatManyPlacesAlong() {
    // From a top at 0, 4, 8 and 12 to a foot one place on, so half way it is half way down.
    assertEquals(List.of(2L, 6L, 10L, 14L), posts("from = high to = low every = 4 step = 1", 2));
    assertEquals(List.of(1L, 5L, 9L, 13L), posts("from = high to = low every = 4 step = 1/2", 2));
  }

  @Test
  void aBraceAtOnePlaceEndsAsFarAsItReachesWithHalvesTowardZero() {
    assertEquals(List.of(10L), posts("from = high to = low at = 1/2 reach = 1/4", 2));
    assertEquals(List.of(6L), posts("from = high to = low at = 1/2 reach = -1/4", 2));
    assertEquals(List.of(8L), posts("from = high to = low at = 1/2 reach = 1/32", 2));
    assertEquals(List.of(8L), posts("from = high to = low at = 1/2 reach = -1/32", 2));
  }

  @Test
  void whereLaysABraceOnlyAboveOrBelow() {
    String guides =
        "guides = [ { name = low across = 6 part = low },"
            + " { name = high across = 6 up = 4 up_end = -4 part = high } ]";
    String brace = " braces = [ { brace = post from = high to = low every = 2 where = ";
    TypeCells above = bridge(guides + brace + "above } ]", 16);
    TypeCells below = bridge(guides + brace + "below } ]", 16);

    assertEquals(List.of(0L, 2L, 4L), above.stations(16, 1, 6, "post"));
    assertEquals(List.of(), above.stations(16, -1, 6, "post"));
    assertEquals(List.of(), below.stations(16, 1, 6, "post"));
    assertEquals(List.of(12L, 14L, 16L), below.stations(16, -1, 6, "post"));
  }

  @Test
  void theEndsOfABraceAreMovedAcrossAndUp() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g side = both across = 2 up = 3 part = g } ]"
                + " braces = [ { brace = post from = g to = g from_up = 4 at = 1/2 },"
                + " { brace = arm from = g to = g to_across = 2 at = 1/4 } ]",
            16);

    // Mirrored: outward is away from the deck on both sides.
    for (long side : new long[] {-1, 1}) {
      assertEquals("3 g, 4..7 post", cells.column(8, 4 * side));
      assertEquals("3 g", cells.column(4, 4 * side));
      assertEquals("3 arm", cells.column(4, 5 * side));
      assertEquals("3 arm", cells.column(4, 6 * side));
    }
  }

  @Test
  void aBraceToTheOtherSideCrossesOnce() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g side = both across = 1 base = soffit up = -1 part = g } ]"
                + " braces = [ { brace = tie from = g to = g to_side = opposite every = 4 } ]",
            16);

    // The abutments at the two ends keep their cells.
    assertEquals(List.of(4L, 8L, 12L), cells.stations(16, -1, 0, "tie"));
    assertEquals("-1 tie, 0 deck", cells.column(8, -2));
    assertEquals(1, cells.layout.line().sweep().braces().size());
  }

  @Test
  void aBraceBetweenTheLegsOfASupportIsLaidAtEachOfItsStations() {
    TypeCells cells =
        bridge(
            "supports = [ { name = leg part = pier at = 1/2 long = 3 wide = 1 side = both"
                + " across = 2 } ]"
                + " braces = [ { brace = tie from = leg to = leg to_side = opposite } ]",
            16);

    assertEquals(List.of(7L, 8L, 9L), cells.stations(16, -1, 0, "tie"));
    assertEquals("-9..-1 pier", cells.column(8, 4));
  }

  @Test
  void aBraceFromASupportReachesFromItsOutermostStationThatWay() {
    String type =
        "guides = [ { name = g across = 6 part = g } ]"
            + " supports = [ { name = mast part = pier at = 1/2 long = 3 wide = 1 across = 6"
            + " rise = 4 } ]"
            + " braces = [ { brace = stay from = mast to = g reach = ";
    TypeCells forward = bridge(type + "1/4 } ]", 16);
    TypeCells back = bridge(type + "-1/4 } ]", 16);

    // The mast covers stations 7 to 9 up to 4. Each stay goes 4 stations from its near end and
    // down 4.
    assertEquals(List.of(11L), forward.stations(16, 2, 6, "stay"));
    assertEquals(List.of(5L), back.stations(16, 2, 6, "stay"));
  }

  // Slots

  @Test
  void slotsCountFromTheStartOfTheLineAndASideBothHasTwo() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g side = both part = g up = 1 } ]"
                + " slots = [ { name = s follows = g up = 2 every = 5 } ]",
            16);

    var line = cells.layout.line();
    assertEquals(
        List.of("s_left", "s_right"),
        line.sweep().slots().stream().map(slot -> slot.name().text()).toList());
    assertEquals(
        List.of(0, 5, 10, 15),
        line.pointLists().getFirst().stream().map(SolvedSlotPoint::station).toList());
    assertEquals(LINE + 3, line.pointLists().getFirst().getFirst().at().y());
    assertEquals(-2, line.pointLists().getFirst().getFirst().at().z());
    assertEquals(2, line.pointLists().getLast().getFirst().at().z());
  }

  /// The stations of the places of a slot along a guide, on a bridge `length` long, and those of
  /// the cells that the Engine lays it from, with the spacing that the Engine's slot has.
  private static Placed lamps(String slot, long length) {
    var line =
        bridge(
                "guides = [ { name = g across = 6 part = g up = 1 } ]"
                    + " slots = [ { name = s follows = g up = 1 "
                    + slot
                    + " } ]",
                length)
            .layout
            .line();
    var engine = line.sweep().slots().getFirst();
    Name follows = engine.follows().orElseThrow();
    var named =
        IntStream.rangeClosed(0, (int) length)
            .filter(station ->
                LaidCells.sections(line.sweep().keys(), station).stream()
                    .anyMatch(section -> section.name().equals(Optional.of(follows))))
            .boxed()
            .toList();
    return new Placed(
        line.pointLists().getFirst().stream().map(SolvedSlotPoint::station).toList(),
        named,
        engine.every());
  }

  private record Placed(List<Integer> points, List<Integer> named, long every) {}

  @Test
  void aSlotWithASpacingStandsWhereASectionOfThatSpacingDoes() {
    Placed fixed = lamps("every = 10 spacing = fixed start = 1", 30);
    Placed even = lamps("every = 8 spacing = even", 27);

    assertEquals(List.of(1, 11, 21), fixed.points());
    assertEquals(List.of(0, 9, 18, 27), even.points());
    assertEquals(List.of(0L, 9L, 18L, 27L), drawnAt("spacing = even", 27));
    // The Engine is given those cells alone, and is asked for every one.
    for (Placed placed : List.of(fixed, even)) {
      assertEquals(1, placed.every());
    }
    assertEquals(List.of(1, 11, 21), fixed.named());
    assertEquals(List.of(0, 9, 18, 27), even.named());
  }

  @Test
  void aSlotWithoutASpacingCountsFromTheStartOfTheLineAsBefore() {
    assertEquals(List.of(0, 8, 16, 24), lamps("every = 8", 27).points());
    assertEquals(8, lamps("every = 8", 27).every());
  }

  @Test
  void aCarriedStructureLaysASlotWithASpacingOutOverItself() {
    var line =
        TypeCells.on(
                TypeSite.stretch(30, 7, 23),
                BRIDGE,
                "abutment = abutment guides = [ { name = g across = 4 part = g } ]"
                    + " slots = [ { name = s follows = g up = 1 every = 5 spacing = fixed"
                    + " start = 2 } ]",
                TypeDeck.carried(5, 1),
                BED,
                TypeRequest.Choices.none())
            .layout
            .line();

    assertEquals(
        List.of(9, 14, 19),
        line.pointLists().getFirst().stream().map(SolvedSlotPoint::station).toList());
  }

  @Test
  void aCarriedStructureCountsItsPlacesFromItsOwnStartAndItsSlotsFromTheLines() {
    TypeCells cells =
        TypeCells.on(
            TypeSite.stretch(30, 7, 23),
            BRIDGE,
            "abutment = abutment guides = [ { name = g across = 4 part = g },"
                + " { name = h across = 4 up = 4 part = h } ]"
                + " braces = [ { brace = post from = h to = g every = 8 } ]"
                + " slots = [ { name = s follows = h up = 1 every = 5 } ]",
            TypeDeck.carried(5, 1),
            BED,
            TypeRequest.Choices.none());

    assertEquals("", cells.column(6, 4));
    assertEquals("0 g, 4 h", cells.column(8, 4));
    assertEquals("", cells.column(24, 4));
    assertEquals(List.of(7L, 15L, 23L), cells.stations(30, 2, 4, "post"));
    assertEquals(
        List.of(10, 15, 20),
        cells.layout.line().pointLists().getFirst().stream()
            .map(SolvedSlotPoint::station)
            .toList());
  }

  @Test
  void theDeckOfAHostKeepsItsCells() {
    TypeCells carried =
        TypeCells.of(
            BRIDGE,
            "abutment = abutment guides = [ { name = g across = 0 base = soffit part = g"
                + " deep = 2 } ]",
            8,
            TypeDeck.carried(5, 1),
            BED,
            TypeRequest.Choices.none());

    assertEquals("-1 g", carried.column(4, 0));
  }

  @Test
  void aSlotOfAGuideThatIsNotBuiltIsMovedUpFromTheCellItIsPlacedFrom() {
    TypeCells cells =
        bridge(
            "guides = [ { name = low across = 6 part = low }, { name = g across = 6 up = 4 } ]"
                + " sections = [ { section = deck_1 follows = g } ]"
                + " slots = [ { name = s follows = g up = 2 } ]",
            8);

    var points = cells.layout.line().pointLists().getFirst();
    assertEquals(9, points.size());
    assertEquals(LINE + 6, points.getFirst().at().y());
  }

  @Test
  void eachCellTakesTheClassOfWhatItIs() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g across = 0 up = 1 part = g },"
                + " { name = h across = 0 base = soffit up = -1 part = h } ]",
            8);

    assertEquals("SURFACE test:deck", cells.cell(4, 0, 0));
    assertEquals("BODY test:h", cells.cell(4, -1, 0));
    assertEquals("BODY test:g", cells.cell(4, 1, 0));
  }

  @Test
  void aCapReachesPastTheDeckByItsOwnNumberOfBlocksOnBothSides() {
    TypeCells cells =
        bridge(
            "supports = [ { part = pier every = 8 long = 1 across = 1 side = both cap = cap"
                + " cap_out = 2 } ]",
            16);

    assertEquals(List.of(8L), cells.stations(16, -1, 4, "cap"));
    assertEquals(List.of(8L), cells.stations(16, -1, -4, "cap"));
    assertEquals("", cells.column(8, 5));
    assertEquals("", cells.column(8, -5));
  }

  @Test
  void aDrawnSectionCoversItsOwnNumberOfStations() {
    TypeCells cells =
        bridge(
            "guides = [ { name = g across = 5 } ]"
                + " sections = [ { section = deck_1 follows = g every = 8 long = 2 } ]",
            16);

    assertEquals(List.of(0L, 1L, 15L, 16L), cells.stations(16, 0, 5, "deck"));
  }

  /// A level bed where each abutment is three stations long and supports move by some stations.
  private static Ground long3(int move) {
    var bed = new TypeCells.Uneven((_, _) -> LINE - 10, LINE, move, false);
    return new Ground() {
      @Override
      public OptionalLong bearing(long x, long z) {
        return bed.bearing(x, z);
      }

      @Override
      public long surface(long x, long z) {
        return bed.surface(x, z);
      }

      @Override
      public Stand stand(SupportPlace place) {
        return bed.stand(place);
      }

      @Override
      public int abutment(boolean atStart) {
        return 3;
      }

      @Override
      public boolean fallsAway(long x, long z, long top) {
        return false;
      }
    };
  }

  @Test
  void anAbutmentIsAsLongAsTheGroundAsks() {
    TypeCells cells = bridge("", 16, long3(0));

    assertEquals(List.of(0L, 1L, 2L, 14L, 15L, 16L), cells.stations(16, -5, 0, "abutment"));
  }

  @Test
  void aFootingReachesPastItsLegByItsOwnNumberOfBlocks() {
    TypeCells cells =
        bridge(
            "supports = [ { part = pier at = 1/2 long = 1 footing = footing footing_out = 2 } ]",
            16);

    assertEquals(List.of(6L, 7L, 8L, 9L, 10L), cells.stations(16, -9, 0, "footing"));
    assertEquals(List.of(6L, 7L, 8L, 9L, 10L), cells.stations(16, -9, 3, "footing"));
    assertEquals("", cells.column(8, 4));
  }

  @Test
  void aSupportMovedFartherThanItsWithinIsAFaultOfTheGround() {
    var moves = new TypeCells.Uneven((_, _) -> LINE - 10, LINE, 3, false);

    IllegalArgumentException fault =
        assertThrows(
            IllegalArgumentException.class,
            () -> bridge("supports = [ { part = pier at = 1/2 within = 1 } ]", 16, moves));

    assertEquals("the ground moved a support 3 stations, more than its within", fault.getMessage());
  }

  @Test
  void anUprightLineMovesOffAHostsDeckWholeAndAsFarAsTwoBlocks() {
    TypeCells cells =
        TypeCells.of(
            BRIDGE,
            "abutment = abutment"
                + " guides = [ { name = top across = 1 up = 6 part = g },"
                + " { name = low across = 1 } ]"
                + " braces = [ { brace = tie from = top to = low every = 8 } ]",
            16,
            TypeDeck.carried(5, 1),
            TypeCells.BED,
            TypeRequest.Choices.none());

    // Offsets 1 and 2 are the deck's, so both ends stand 2 blocks farther out.
    assertEquals("0..6 tie", cells.column(8, 3));
    assertEquals("6 g", cells.column(8, 1));
    assertEquals("", cells.column(8, 2));
    // The deck holds the lower end. The upper one was moved off its guide, and one block joins it.
    assertEquals(
        List.of("8 70 2 test:tie"),
        cells.layout.joins().stream()
            .filter(join -> join.at().x() == 8)
            .map(join ->
                join.at().x()
                    + " "
                    + join.at().y()
                    + " "
                    + join.at().z()
                    + " "
                    + join.part().content().block())
            .toList());
  }

  /// A place of a slot is where something else stands, a lamp for one. Here it is the only block
  /// that would join the upper end to its guide.
  @Test
  void noJoinTakesAPlaceOfASlot() {
    TypeCells cells =
        TypeCells.of(
            BRIDGE,
            "abutment = abutment"
                + " guides = [ { name = top across = 1 up = 6 part = g },"
                + " { name = low across = 1 } ]"
                + " braces = [ { brace = tie from = top to = low every = 8 } ]"
                + " slots = [ { name = s follows = top across = 1 } ]",
            16,
            TypeDeck.carried(5, 1),
            TypeCells.BED,
            TypeRequest.Choices.none());

    assertEquals(List.of(), cells.layout.joins());
  }

  /// The top of this post meets the deck along an edge. The first block that would join it is in a
  /// box the bridge may not touch, and the block above it reaches the deck too.
  @Test
  void aJoinTakesNoBlockOfABoxTheStructureMayNotTouch() {
    var types =
        TypeText.read(
            "bridge_type t {\n abutment = abutment"
                + " guides = [ { name = low across = 3 up = -6 part = g } ]"
                + " braces = [ { brace = tie from = low from_up = 5 to = low every = 8 } ]\n}");
    var type = StructureType.read(TypeSite.problem(types), new Name("t"), BRIDGE);
    var request =
        new TypeRequest(
            TypeSite.straight(16),
            TypeSite.engine(),
            TypeSite.kit(),
            TypeCells.BED,
            TypeSite.ROLES,
            TypeDeck.carried(5, 1),
            TypeRequest.Choices.none());
    var under = new Position(8, 63, 2);
    var keep = new KeepOut(new Name("bridge"), List.of(new Box(under, under)), List.of());

    assertEquals(under, joinAt(TypeLayout.lay(type, request), 8));
    assertEquals(new Position(8, 64, 3), joinAt(TypeLayout.lay(type, request.keeping(keep)), 8));
  }

  /// The one joining block at a station of a line that runs along X.
  private static Position joinAt(TypeLayout layout, long x) {
    var joins = layout.joins().stream().map(SolvedCell::at).filter(at -> at.x() == x).toList();
    assertEquals(1, joins.size(), joins::toString);
    return joins.getFirst();
  }

  @Test
  void aPostWithAnEndAtTheCenterLeansFromIt() {
    // On a diagonal the two offsets share blocks, so a post between them stands upright.
    TypeCells cells =
        TypeCells.on(
            TypeSite.line(List.of(new Position(0, 64, 0), new Position(8, 64, 8)), List.of(0L, 0L)),
            BRIDGE,
            "abutment = abutment"
                + " guides = [ { name = mid side = center base = top up = 4 part = g },"
                + " { name = off side = right across = 1 base = soffit up = -3 part = g } ]"
                + " braces = [ { brace = post from = mid to = off every = 1 } ]",
            TypeDeck.carried(1, 1),
            TypeCells.BED,
            TypeRequest.Choices.none());

    // The lower end stands one block farther out, clear of the deck, and the upper end stays.
    assertEquals("-3..-2 post", cells.column(1, 2));
    assertEquals("-3 g, -1..2 post", cells.column(1, 1));
  }

  private static TypeCells tied(long width, String guides) {
    return TypeCells.of(
        BRIDGE,
        "abutment = abutment guides = [ "
            + guides
            + " ] braces = [ { brace = tie from = top to = low every = 8 } ]",
        16,
        TypeDeck.carried(width, 1),
        TypeCells.BED,
        TypeRequest.Choices.none());
  }

  @Test
  void aPostThatWouldHaveToMoveThreeBlocksStopsTheSolve() {
    var refused =
        assertThrows(
            Refusal.class,
            () -> tied(7, "{ name = top across = 1 up = 6 part = g }, { name = low across = 1 }"));

    assertTrue(
        refused.getMessage().contains("which is the deck of the host"), refused.getMessage());
  }

  @Test
  void aLineToAGuideThatNothingBuildsStopsTheSolveBesideAHostsDeck() {
    var refused =
        assertThrows(
            Refusal.class,
            () -> tied(5, "{ name = top across = 3 up = 6 }, { name = low across = 2 }"));

    assertTrue(
        refused.getMessage().contains("a line has no built section at station"),
        refused.getMessage());
  }

  @Test
  void theSecondEndOfALineAlsoMovesOffTheDeck() {
    TypeCells cells =
        tied(5, "{ name = top across = 3 up = 6 part = g }, { name = low across = 2 }");

    assertEquals("0..5 tie, 6 g", cells.column(8, 3));
  }
}
