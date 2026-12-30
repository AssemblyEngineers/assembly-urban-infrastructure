package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// A trial and the full bridge judge the same drawn legs, even when only part of a leg is carried.
final class SupportGradeTest {
  private static final Rational QUARTER = new Rational(1, 4);

  private static BridgeSite road(List<Position> corners, int first, int last) {
    BridgeSite site = new BridgeSite();
    site.road.put("line", corners);
    site.road.put("width", 3L);
    site.bridge.put("carries", "road");
    site.bridge.put("from", (long) first);
    site.bridge.put("to", (long) last);
    site.bridge.put("type", "std_piers");
    return site;
  }

  /// Draw the request under a generous limit, then try the default independently of the bridge.
  private static Box refuses(BridgeSite site, int station) {
    site.bridge.put("max_grade", new Rational(1, 2));
    BridgeDesign design = site.design();
    site.bridge.remove("max_grade");
    TypeRequest request = design.request();
    var trial =
        new TypeRequest(
                request.line(),
                request.lower(),
                request.kit(),
                request.ground(),
                request.roles(),
                request.deck())
            .keeping(design.keepOut());

    var settled =
        TypeSupports.of(design.type(), trial)
            .settle(
                design.problem(),
                design.world(),
                Set.of(),
                List.of(),
                false,
                Set.of(),
                Optional.empty());
    var refused = assertInstanceOf(Supports.Answer.Refused.class, settled.answer());
    var stop = site.stopped().stops().getFirst();

    assertEquals(station, refused.rejections().getFirst().station());
    assertEquals(stop.box(), refused.rejections().getFirst().box());
    assertEquals(
        stop.reason().replace("The line of road, which arch carries,", "The line of arch"),
        refused.rejections().getFirst().reason());
    return stop.box();
  }

  @Test
  void refusesAQuarterByDefaultAndAcceptsItWhenWritten() {
    BridgeSite site = road(List.of(new Position(0, 64, 0), new Position(40, 74, 0)), 0, 40);

    refuses(site, 0);
    site.bridge.put("max_grade", QUARTER);
    assertInstanceOf(Supports.Answer.Placed.class, site.trial().answer());
    site.solved();
  }

  @Test
  void seesAClimbBetweenLevelEnds() {
    refuses(
        road(
            List.of(new Position(0, 64, 0), new Position(20, 69, 0), new Position(40, 64, 0)),
            0,
            40),
        0);
  }

  @Test
  void seesTheFirstSteepLegBetweenLevelLegs() {
    refuses(
        road(
            List.of(
                new Position(0, 64, 0),
                new Position(10, 64, 0),
                new Position(30, 69, 0),
                new Position(40, 69, 0)),
            0,
            40),
        10);
  }

  @Test
  void judgesTheWholeLegForAPartialStretch() {
    refuses(road(List.of(new Position(0, 64, 0), new Position(40, 74, 0)), 9, 26), 9);
  }

  @Test
  void locatesARefusedGradeAtTheSteppedHeightsOfTheHost() {
    var corners =
        List.of(new Position(0, 70, 0), new Position(24, 76, 0), new Position(24, 82, 24));
    BridgeSite site = road(corners, 17, 21);
    site.road.put("radius", List.of(6L));
    site.road.put("width", 11L);
    var drawn = LaidLine.of(corners, List.of(0L, 6L, 0L));

    Box box = refuses(site, 17);

    assertEquals(new Box(new Position(17, 75, 0), new Position(20, 76, 1)), box);
    assertNotEquals(StructureBlocks.around(drawn.stations().subList(17, 22)), box);
  }

  @Test
  void ignoresALegWithOnlyOneStationInTheStretch() {
    BridgeSite site =
        road(
            List.of(new Position(0, 64, 0), new Position(20, 69, 0), new Position(40, 69, 0)),
            20,
            40);
    site.bridge.put("max_grade", new Rational(0, 1));

    assertInstanceOf(Supports.Answer.Placed.class, site.trial().answer());
    site.solved();
  }

  @Test
  void keepsTheGradeWithoutGapsAndRefusesANegativeLimit() {
    var site = road(List.of(new Position(0, 64, 0), new Position(40, 74, 0)), 0, 40);
    site.bridge.put("max_grade", QUARTER);
    assertEquals(QUARTER, site.design().request().withoutGaps().choices().maxGrade());
    assertEquals(new Rational(1, 6), TypeRequest.Choices.none().maxGrade());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new TypeRequest.Choices(
                OptionalLong.empty(),
                Optional.empty(),
                OptionalLong.empty(),
                OptionalLong.empty(),
                OptionalLong.empty(),
                Optional.empty(),
                new Rational(-1, 6),
                1,
                List.of()));
  }
}
