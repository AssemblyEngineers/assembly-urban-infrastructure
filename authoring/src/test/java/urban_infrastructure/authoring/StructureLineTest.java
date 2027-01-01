package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.TestStructure.ARCH;
import static urban_infrastructure.authoring.TestStructure.ROAD;
import static urban_infrastructure.authoring.TestStructure.SITE;
import static urban_infrastructure.authoring.TestStructure.assertStop;
import static urban_infrastructure.authoring.TestStructure.box;
import static urban_infrastructure.authoring.TestStructure.subject;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.junit.jupiter.api.Test;

final class StructureLineTest {
  /// Level for 20 stations along x, then 5 blocks up in the next 10.
  private static final Map<String, Object> ROAD_MEMBERS =
      Map.of("line", List.of(at(0, 70, 0), at(20, 70, 0), at(30, 75, 0)), "width", 3L);

  /// The same road climbing 2 blocks a station after its level part.
  private static final Map<String, Object> STAIR_MEMBERS =
      Map.of("line", List.of(at(0, 70, 0), at(10, 70, 0), at(14, 78, 0)), "width", 3L);

  private static final Rational TWO_IN_ONE = new Rational(2, 1);

  @Test
  void laysItsOwnPathWithARoundedCornerFromStationZeroToTheLast() {
    var path = List.of(at(0, 70, 4), at(0, 70, 0), at(4, 70, 0), at(16, 72, 0));

    StructureLine line = read(Map.of("path", path, "radius", List.of(2L, 0L)));

    assertEquals(path, line.corners());
    assertEquals(List.of(0L, 2L, 0L, 0L), line.radii());
    assertEquals(21, line.stations().size());
    assertEquals(at(1, 70, 1), line.stations().get(4));
    assertEquals(at(16, 72, 0), line.stations().get(20));
    assertEquals(21, line.line().stations().size());
    assertEquals(0, line.first());
    assertEquals(20, line.last());
    assertEquals(subject("path"), line.source());
  }

  @Test
  void takesEveryCornerAsSharpWhenRadiusIsLeftOut() {
    StructureLine line = read(Map.of("path", List.of(at(0, 70, 0), at(6, 70, 0), at(6, 70, 6))));

    assertEquals(List.of(0L, 0L, 0L), line.radii());
    assertEquals(at(6, 70, 0), line.stations().get(6));
  }

  @Test
  void carriesTheWholeLineOfItsHostFromItsStartToItsEndWhenNoStretchIsWritten() {
    StructureLine line = carried(Map.of("max_grade", new Rational(1, 2)));
    HostLine road = HostLine.read(TestStructure.element(ROAD, ROAD_MEMBERS));

    assertEquals(road.stations(), line.stations());
    assertEquals(road.corners(), line.corners());
    assertEquals(road.radii(), line.radii());
    assertEquals(0, line.first());
    assertEquals(30, line.last());
    assertEquals(subject("carries"), line.source());
  }

  @Test
  void placesNoStepsOnACarriedLineSinceItsHostHasPlacedThem() {
    StructureLine line = carried(Map.of("max_grade", new Rational(1, 2)));

    var same =
        line.stepped(
            -20,
            20,
            1,
            new Supports.Walked() {
              @Override
              public List<Position> stretch(long across, int station) {
                throw new AssertionError("a carried line is not walked");
              }

              @Override
              public Side facing(int station) {
                throw new AssertionError("a carried line is not walked");
              }
            },
            _ -> {
              throw new AssertionError("nor is its deck laid");
            });

    assertSame(line, same);
  }

  @Test
  void countsFromAndToFromTheStartOfTheHostsLineAndKeepsTheWholeLine() {
    StructureLine line = carried(Map.of("from", 4L, "to", 19L));

    assertEquals(4, line.first());
    assertEquals(19, line.last());
    assertEquals(31, line.stations().size());
    assertEquals(at(0, 70, 0), line.stations().getFirst());
  }

  @Test
  void refusesAStructureWithNeitherAPathNorSomethingToCarry() {
    assertStop(
        refused(Map.of()),
        "The element arch has no line. Give it a path, or name in carries the element it follows.",
        SITE,
        Optional.of(subject("path")));
  }

  @Test
  void refusesAStructureWithBothAPathAndSomethingToCarry() {
    var path = List.of(at(0, 70, 0), at(6, 70, 0));

    assertStop(
        refused(Map.of("path", path, "carries", ROAD)),
        "The element arch has both a path and carries. Keep the path for a line of its own, or"
            + " carries to follow another element.",
        SITE,
        Optional.of(subject("carries")));
  }

  @Test
  void refusesFewerThanTwoCorners() {
    assertStop(
        refused(Map.of("path", List.of(at(3, 70, 4)))),
        "The path of arch needs from 2 to 1024 corners, not 1.",
        box(3, 70, 4, 3, 70, 4),
        Optional.of(subject("path")));
    assertStop(
        refused(Map.of("path", List.of())),
        "The path of arch needs from 2 to 1024 corners, not 0.",
        SITE,
        Optional.of(subject("path")));
  }

  @Test
  void refusesMoreThanOneThousandAndTwentyFourCorners() {
    assertEquals(1024, read(Map.of("path", zigzag(1024))).corners().size());
    assertStop(
        refused(Map.of("path", zigzag(1025))),
        "The path of arch needs from 2 to 1024 corners, not 1025.",
        box(0, 70, 0, 63, 70, 16),
        Optional.of(subject("path")));
  }

  @Test
  void laysAPathAsLongAsASolvedFileHoldsAndNoLonger() {
    var wide = box(0, 0, 0, 2_000_000, 127, 127);
    // The line comes straight back over its last 63 blocks, so one that is laid stops there, before
    // its stations are kept.
    var limit = List.of(at(0, 70, 0), at(1_048_512, 70, 0), at(1_048_449, 70, 0));
    var over = List.of(at(0, 70, 0), at(1_048_513, 70, 0), at(1_048_450, 70, 0));

    var atLimit =
        assertThrows(
            Refusal.class,
            () ->
                StructureLine.read(
                    TestStructure.problem(Map.of("path", limit), Map.of(), List.of(), wide)));
    var refused =
        assertThrows(
            Refusal.class,
            () ->
                StructureLine.read(
                    TestStructure.problem(Map.of("path", over), Map.of(), List.of(), wide)));

    assertEquals(Optional.of(subject("path", 1)), atLimit.stopped().stops().getFirst().subject());
    assertStop(
        refused,
        "The path of arch is 1048576 blocks long, measured along x and z, and a line has at most"
            + " 1048575.",
        box(0, 70, 0, 1_048_513, 70, 0),
        Optional.of(subject("path")));
  }

  @Test
  void namesACornerOutsideTheSiteBeforeLayingAnything() {
    // Laid, this line would run for 30 million cells and fold back on itself.
    var path = List.of(at(0, 70, 0), at(30_000_000, 70, 0), at(0, 70, 0));

    assertStop(
        refused(Map.of("path", path)),
        "Corner 2 of the path of arch, at [30000000, 70, 0], is outside the assembly.",
        box(30_000_000, 70, 0, 30_000_000, 70, 0),
        Optional.of(subject("path", 1)));
  }

  @Test
  void refusesTwoNeighboringCornersInOneColumn() {
    var path = List.of(at(0, 70, 0), at(5, 70, 0), at(5, 74, 0), at(9, 74, 0));

    assertStop(
        refused(Map.of("path", path)),
        "Corners 2 and 3 of the path of arch are in one column, so the line has no direction"
            + " between them.",
        box(5, 70, 0, 5, 74, 0),
        Optional.of(subject("path", 2)));
    var twice = List.of(at(0, 70, 0), at(5, 70, 0), at(5, 70, 0), at(9, 70, 0));
    assertStop(
        refused(Map.of("path", twice)),
        "Corners 2 and 3 of the path of arch are in one column, so the line has no direction"
            + " between them.",
        box(5, 70, 0, 5, 70, 0),
        Optional.of(subject("path", 2)));
  }

  @Test
  void refusesOtherThanOneRadiusForEachInnerCorner() {
    var path = List.of(at(0, 70, 0), at(6, 70, 0), at(6, 70, 6));

    assertStop(
        refused(Map.of("path", path, "radius", List.of(1L, 1L))),
        "Corner radii for arch hold 2 entries, but its 3 path points have 1 corner between the first"
            + " and the last. Give one radius for each, or leave Corner radii blank.",
        box(0, 70, 0, 6, 70, 6),
        Optional.of(subject("radius")));
  }

  @Test
  void refusesARadiusOutsideWhatALineCanBeRoundedBy() {
    var path = List.of(at(0, 70, 0), at(20, 70, 0), at(20, 70, 20));

    assertStop(
        refused(Map.of("path", path, "radius", List.of(-1L))),
        "Corner radius 1 for arch is -1 blocks. Use 0 for a sharp corner or a positive radius.",
        box(0, 70, 0, 20, 70, 20),
        Optional.of(subject("radius", 0)));
    assertStop(
        refused(Map.of("path", path, "radius", List.of(33_554_433L))),
        "Corner radius 1 for arch is 33554433 blocks, above the 33554432 blocks a line can be"
            + " rounded by.",
        box(0, 70, 0, 20, 70, 20),
        Optional.of(subject("radius", 0)));
    // The largest radius is taken as written, and then does not fit these legs.
    assertStop(
        refused(Map.of("path", path, "radius", List.of(33_554_432L))),
        "The radius 33554432 at corner 2 of arch does not fit the line. Lower it or move the"
            + " corners apart.",
        box(0, 70, 0, 20, 70, 20),
        Optional.of(subject("radius", 0)));
  }

  @Test
  void namesTheRadiusWhoseArcDoesNotFit() {
    var path =
        List.of(
            at(0, 70, 0),
            at(20, 70, 0),
            at(20, 70, 20),
            at(40, 70, 20),
            at(40, 70, 40),
            at(60, 70, 40));

    for (int entry = 0; entry < 4; entry++) {
      var radius = new ArrayList<>(List.of(2L, 2L, 2L, 2L));
      radius.set(entry, 30L);

      Refusal refused = refused(Map.of("path", path, "radius", radius));

      assertEquals(
          Optional.of(subject("radius", entry)),
          refused.stopped().stops().getFirst().subject(),
          refused.getMessage());
      assertEquals(
          "The radius 30 at corner "
              + (entry + 2)
              + " of arch does not fit the line. Lower it or move the corners apart.",
          refused.getMessage());
    }
  }

  @Test
  void namesTheRadiusThatFailsEvenWhereAnotherCornerNeedsItsOwn() {
    // Corner 2 cannot be laid sharp, and takes its radius of 1. The fault is the radius at corner
    // 3.
    var path = List.of(at(0, 70, 0), at(20, 70, 0), at(0, 70, 4), at(0, 70, 34));
    var other = List.of(at(17, 70, -26), at(-21, 70, 0), at(18, 70, -13), at(-19, 70, -11));

    assertStop(
        refused(Map.of("path", path, "radius", List.of(1L, 60L))),
        "The radius 60 at corner 3 of arch does not fit the line. Lower it or move the corners"
            + " apart.",
        box(0, 70, 0, 20, 70, 34),
        Optional.of(subject("radius", 1)));
    assertStop(
        refused(Map.of("path", other, "radius", List.of(4L, 51L))),
        "The radius 51 at corner 3 of arch does not fit the line. Lower it or move the corners"
            + " apart.",
        box(-21, 70, -13, 18, 70, 0),
        Optional.of(subject("radius", 1)));
    assertDoesNotThrow(() -> read(Map.of("path", path, "radius", List.of(1L, 4L))));

    // Too sharp to be laid sharp, so only a smaller radius above 0 lays this one.
    assertStop(
        refused(Map.of("path", path, "radius", List.of(60L, 0L))),
        "The radius 60 at corner 2 of arch does not fit the line. Lower it or move the corners"
            + " apart.",
        box(0, 70, 0, 20, 70, 4),
        Optional.of(subject("radius", 0)));
  }

  @Test
  void namesARadiusOfOneWhereOnlyTheSharpCornerLays() {
    var path = List.of(at(0, 70, 0), at(1, 70, 0), at(0, 70, 2));

    assertDoesNotThrow(() -> read(Map.of("path", path)));
    assertStop(
        refused(Map.of("path", path, "radius", List.of(1L))),
        "The radius 1 at corner 2 of arch does not fit the line. Lower it or move the corners"
            + " apart.",
        box(0, 70, 0, 1, 70, 2),
        Optional.of(subject("radius", 0)));
  }

  @Test
  void namesTheFirstFaultyCornerInLineOrder() {
    var path = List.of(at(0, 70, 0), at(20, 70, 0), at(20, 70, 20), at(40, 70, 20), at(40, 70, 40));

    assertEquals(
        Optional.of(subject("radius", 0)),
        refused(Map.of("path", path, "radius", List.of(30L, 2L, 30L)))
            .stopped()
            .stops()
            .getFirst()
            .subject());
  }

  @Test
  void namesTheCornerWhereALegGoesStraightBackTooFarToWalk() {
    var path = List.of(at(0, 70, 0), at(20, 70, 0), at(20, 70, 20), at(20, 70, 10), at(40, 70, 10));

    assertStop(
        refused(Map.of("path", path)),
        "The path of arch folds back on itself at corner 3.",
        box(20, 70, 0, 20, 70, 20),
        Optional.of(subject("path", 2)));
  }

  @Test
  void saysThatATurnIsTooSharpForARadiusOfZeroAtTheMemberThatIsWritten() {
    var path = List.of(at(0, 70, 0), at(20, 70, 0), at(0, 70, 4), at(0, 70, 34));
    String reason =
        "The turn of arch at corner 2 is too sharp for radius 0. Give the corner a radius or move"
            + " the corners.";

    assertStop(
        refused(Map.of("path", path, "radius", List.of(0L, 0L))),
        reason,
        box(0, 70, 0, 20, 70, 4),
        Optional.of(subject("radius", 0)));
    assertStop(
        refused(Map.of("path", path)),
        reason,
        box(0, 70, 0, 20, 70, 4),
        Optional.of(subject("path", 1)));
  }

  @Test
  void namesTheCornerOfATurnThatNoRadiusLays() {
    var path = List.of(at(2, 70, 3), at(0, 70, 0), at(1, 70, 2));

    assertStop(
        refused(Map.of("path", path)),
        "The turn of arch at corner 2 is too sharp between two straight legs. Move the corners or"
            + " change a radius beside it.",
        box(0, 70, 0, 2, 70, 3),
        Optional.of(subject("path", 1)));

    // A smaller radius at corner 3 would lay this one.
    var beside = List.of(at(4, 70, 8), at(1, 70, 3), at(4, 70, 6), at(9, 70, 6));

    assertDoesNotThrow(() -> read(Map.of("path", beside, "radius", List.of(0L, 9L))));
    assertStop(
        refused(Map.of("path", beside, "radius", List.of(0L, 18L))),
        "The turn of arch at corner 2 is too sharp between two straight legs. Move the corners or"
            + " change a radius beside it.",
        box(1, 70, 3, 4, 70, 8),
        Optional.of(subject("path", 1)));
  }

  @Test
  void namesBothCornersWhoseArcsDoNotFitTheLegBetweenThem() {
    var path = List.of(at(0, 70, 0), at(20, 70, 0), at(20, 70, 20), at(40, 70, 20));

    assertStop(
        refused(Map.of("path", path, "radius", List.of(15L, 15L))),
        "The arcs at corners 2 and 3 of arch do not both fit on the leg between them. Lower a radius"
            + " or move the corners apart.",
        box(0, 70, 0, 40, 70, 20),
        Optional.of(subject("radius", 1)));
  }

  @Test
  void namesTheOneArcThatDoesNotFitBesideASharpTurn() {
    var path = List.of(at(31, 70, 9), at(5, 70, 21), at(35, 70, 31), at(3, 70, 0));
    var other = List.of(at(4, 70, 6), at(7, 70, 3), at(7, 70, 4), at(0, 70, 7));

    assertStop(
        refused(Map.of("path", path, "radius", List.of(2L, 0L))),
        "The arc at corner 2 of arch does not fit beside the turn at corner 3. Lower its radius or"
            + " move the corners apart.",
        box(3, 70, 0, 35, 70, 31),
        Optional.of(subject("radius", 0)));
    assertStop(
        refused(Map.of("path", other, "radius", List.of(0L, 1L))),
        "The arc at corner 3 of arch does not fit beside the turn at corner 2. Lower its radius or"
            + " move the corners apart.",
        box(0, 70, 3, 7, 70, 7),
        Optional.of(subject("radius", 1)));
  }

  @Test
  void namesBothSharpCornersThatDoNotFitTogether() {
    var path = List.of(at(0, 70, 0), at(0, 70, 1), at(-1, 70, 1), at(0, 70, 0));
    String reason =
        "The turns of arch at corners 2 and 3 do not both fit on the leg between them. Move the"
            + " corners apart.";

    assertStop(
        refused(Map.of("path", path)),
        reason,
        box(-1, 70, 0, 0, 70, 1),
        Optional.of(subject("path", 2)));
    assertStop(
        refused(Map.of("path", path, "radius", List.of(0L, 0L))),
        reason,
        box(-1, 70, 0, 0, 70, 1),
        Optional.of(subject("radius", 1)));
  }

  @Test
  void stopsForTheWholePathWhenNoFewCornersShowTheFault() {
    var path = List.of(at(0, 70, 0), at(0, 70, -1), at(-1, 70, -1), at(0, 70, -2), at(0, 70, 0));

    assertStop(
        refused(Map.of("path", path)),
        "The path of arch cannot be laid: the line folds back on itself too far.",
        box(-1, 70, -2, 0, 70, 0),
        Optional.of(subject("path")));
  }

  @Test
  void refusesAPathThatFoldsBackAtACorner() {
    var path = List.of(at(0, 70, 0), at(0, 70, 4), at(1, 70, 2));

    assertStop(
        refused(Map.of("path", path)),
        "The path of arch folds back on itself at corner 2.",
        box(0, 70, 0, 0, 70, 4),
        Optional.of(subject("path", 1)));
  }

  @Test
  void laysARoundedCornerThatClimbs() {
    var path = List.of(at(0, 70, 0), at(20, 70, 0), at(20, 71, 20));

    StructureLine line = read(Map.of("path", path, "radius", List.of(4L)));

    assertEquals(70, line.stations().getFirst().y());
    assertEquals(70, line.stations().get(18).y());
    assertEquals(71, line.stations().getLast().y());
    assertDoesNotThrow(() -> line.requireSteps(-4, 4));
  }

  @Test
  void resolvesAPositionByTheSteppedHeightsOfAHostThatClimbsAroundACurve() {
    var line = List.of(at(0, 70, 0), at(24, 76, 0), at(24, 82, 24));
    var road = Map.<String, Object>of("line", line, "radius", List.of(6L), "width", 11L);
    // As near to station 17 as to station 21 along the ground, so their heights decide.
    Position between = at(17, 75, 5);

    StructureLine carried =
        carried(Map.of("from_at", List.of(17L, 75L, 5L), "max_grade", new Rational(1, 2)), road);

    assertEquals(17, carried.first());
    assertEquals(at(17, 75, 0), carried.stations().get(17));
    assertEquals(at(20, 76, 1), carried.stations().get(21));
    // On the line as drawn the position is station 21.
    var drawn = LaidLine.of(line, List.of(0L, 6L, 0L)).stations();
    assertEquals(21, StretchEnds.nearest(between, drawn));
  }

  @Test
  void saysAtCarriesWhatIsWrongWithTheHost() {
    var road = new HashMap<>(ROAD_MEMBERS);
    road.put("line", List.of(at(0, 70, 0), at(0, 70, 4), at(1, 70, 2)));
    road.put("radius", List.of(0L));

    var refused =
        assertThrows(
            Refusal.class,
            () ->
                StructureLine.read(
                    TestStructure.problem(Map.of("carries", ROAD), road, List.of())));

    assertStop(
        refused,
        "The element road has a line that folds back on itself at corner 2.",
        SITE,
        Optional.of(subject("carries")));
  }

  @Test
  void refusesAReversedStretchAndSaysWhatToWrite() {
    assertStop(
        refusedCarried(Map.of("from", 12L, "to", 4L)),
        "The from of arch, 12, is past its to, 4. Write from = 4 and to = 12.",
        box(4, 70, 0, 12, 70, 0),
        Optional.of(subject("from")));
  }

  @Test
  void refusesAStretchOfOneStation() {
    String both =
        "The from and to of arch are both station %d, and a structure has at least two stations."
            + " Write a from below its to.";

    assertStop(
        refusedCarried(Map.of("from", 7L, "to", 7L)),
        both.formatted(7),
        box(7, 70, 0, 7, 70, 0),
        Optional.of(subject("to")));
    assertStop(
        refusedCarried(Map.of("to", 0L)),
        both.formatted(0),
        box(0, 70, 0, 0, 70, 0),
        Optional.of(subject("to")));
    assertStop(
        refusedCarried(Map.of("from", 30L)),
        both.formatted(30),
        box(30, 75, 0, 30, 75, 0),
        Optional.of(subject("from")));
    assertEquals(1, carried(Map.of("from", 7L, "to", 8L)).last() - 7);
  }

  @Test
  void refusesAStationOffTheLineAndGivesTheLastOne() {
    for (String member : List.of("from", "to")) {
      assertStop(
          refusedCarried(Map.of(member, -1L)),
          "The " + member + " of arch is station -1, but the line of road has stations 0 to 30.",
          box(0, 70, 0, 0, 70, 0),
          Optional.of(subject(member)));
      assertStop(
          refusedCarried(Map.of(member, 31L)),
          "The " + member + " of arch is station 31, but the line of road has stations 0 to 30.",
          box(30, 75, 0, 30, 75, 0),
          Optional.of(subject(member)));
    }
    // A station that would fit an int once cut down to one.
    assertStop(
        refusedCarried(Map.of("to", 4_294_967_300L)),
        "The to of arch is station 4294967300, but the line of road has stations 0 to 30.",
        box(30, 75, 0, 30, 75, 0),
        Optional.of(subject("to")));
  }

  @Test
  void takesARunAtTheDefaultLimitOfOneInSix() {
    var path = List.of(at(0, 70, 0), at(12, 72, 0), at(24, 70, 0));

    assertDoesNotThrow(() -> read(Map.of("path", path)));
  }

  @Test
  void refusesARunSteeperThanOneInSixAndNamesItsStationGradeAndLimit() {
    var path = List.of(at(0, 70, 0), at(20, 70, 0), at(30, 72, 0), at(40, 72, 0));

    assertStop(
        refused(Map.of("path", path)),
        "The path of arch climbs 1 in 5 from station 20, steeper than the limit of 1 in 6.",
        box(20, 70, 0, 30, 72, 0),
        Optional.of(subject("path", 2)));
  }

  @Test
  void givesAFallThatIsNoOneInNAsItsRiseAndRun() {
    var path = List.of(at(0, 80, 0), at(10, 77, 0));

    assertStop(
        refused(Map.of("path", path, "max_grade", new Rational(2, 7))),
        "The path of arch falls 3 in 10 from station 0, steeper than the limit of 2 in 7.",
        box(0, 77, 0, 10, 80, 0),
        Optional.of(subject("path", 1)));
  }

  @Test
  void comparesAGradeWithMaxGradeExactly() {
    var path = List.of(at(0, 70, 0), at(30, 77, 0));
    // Under 7 in 30 by less than a float tells apart, and too large to multiply in a long.
    var justUnder = new Rational(700_000_000_000_000_000L, 3_000_000_000_000_000_001L);

    assertDoesNotThrow(() -> read(Map.of("path", path, "max_grade", new Rational(7, 30))));
    assertThrows(Refusal.class, () -> read(Map.of("path", path, "max_grade", justUnder)));
    // A limit that 30 stations of it would carry past a long.
    var huge = new Rational(1_000_000_000_000_000_000L, 1);
    assertDoesNotThrow(() -> read(Map.of("path", path, "max_grade", huge)));
  }

  @Test
  void takesAMaxGradeOfZeroAsALevelLine() {
    var climbing = List.of(at(0, 70, 0), at(30, 71, 0));
    var level = List.of(at(0, 70, 0), at(30, 70, 0));
    var none = new Rational(0, 1);

    assertDoesNotThrow(() -> read(Map.of("path", level, "max_grade", none)));
    assertStop(
        refused(Map.of("path", climbing, "max_grade", none)),
        "The path of arch climbs 1 in 30 from station 0, steeper than the limit, which allows no"
            + " climb.",
        box(0, 70, 0, 30, 71, 0),
        Optional.of(subject("path", 1)));
  }

  @Test
  void refusesAMaxGradeBelowZeroEvenForALevelLine() {
    var level = List.of(at(0, 70, 0), at(30, 70, 0));

    assertStop(
        refused(Map.of("path", level, "max_grade", new Rational(-1, 6))),
        "The max_grade of arch is below 0. Write 0 for a line that stays level, or a grade such as"
            + " 1/6.",
        SITE,
        Optional.of(subject("max_grade")));
  }

  @Test
  void refusesAStretchWrittenBesideAPathOfItsOwn() {
    var path = List.of(at(0, 70, 0), at(30, 70, 0));

    for (String member : List.of("from", "to")) {
      assertStop(
          refused(Map.of("path", path, member, 4L)),
          "The element arch has "
              + member
              + " beside path. A structure on its own path covers all of it, so leave "
              + member
              + " out.",
          SITE,
          Optional.of(subject(member)));
    }
  }

  @Test
  void refusesARadiusWrittenBesideCarries() {
    // An empty list is written too.
    for (List<Long> radius : List.of(List.of(4L), List.<Long>of())) {
      assertStop(
          refusedCarried(Map.of("radius", radius)),
          "The element arch has radius beside carries. A carried line has the radii of its host, so"
              + " leave radius out.",
          SITE,
          Optional.of(subject("radius")));
    }
  }

  @Test
  void holdsTheCarriedLineToTheGradeWithinTheStretchOnly() {
    // The road climbs from station 20, so a stretch that ends there has no two stations on it.
    assertDoesNotThrow(() -> carried(Map.of("to", 20L)));
    assertStop(
        refusedCarried(Map.of("to", 21L)),
        "The line of road, which arch carries, climbs 1 in 2 from station 20, steeper than the"
            + " limit of 1 in 6.",
        box(20, 70, 0, 21, 71, 0),
        Optional.of(subject("carries")));
    assertStop(
        refusedCarried(Map.of("from", 24L, "to", 26L)),
        "The line of road, which arch carries, climbs 1 in 2 from station 24, steeper than the"
            + " limit of 1 in 6.",
        box(24, 72, 0, 26, 73, 0),
        Optional.of(subject("carries")));
  }

  @Test
  void ignoresASteepRunBeforeTheStretch() {
    var road = Map.of("line", List.of(at(0, 75, 0), at(10, 70, 0), at(30, 70, 0)), "width", 3L);

    assertDoesNotThrow(() -> carried(Map.of("from", 10L), road));
    assertThrows(Refusal.class, () -> carried(Map.of("from", 9L), road));
  }

  @Test
  void findsNoStepOnADeckThatClimbsStraightAlongAnAxis() {
    var path = List.of(at(0, 64, 0), at(24, 76, 0));

    StructureLine line = read(Map.of("path", path, "max_grade", new Rational(1, 2)));

    assertDoesNotThrow(() -> line.requireSteps(-32, 32));
  }

  @Test
  void takesAStepOfOneBlockAndRefusesOneOfTwo() {
    var path = List.of(at(0, 64, 0), at(6, 70, 0));
    var steep = List.of(at(0, 64, 0), at(6, 76, 0));

    assertDoesNotThrow(
        () -> read(Map.of("path", path, "max_grade", TWO_IN_ONE)).requireSteps(0, 0));
    StructureLine line = read(Map.of("path", steep, "max_grade", TWO_IN_ONE));

    assertStop(
        assertThrows(Refusal.class, () -> line.requireSteps(0, 0)),
        "The deck of arch steps 2 blocks at station 0, to the column beside it at station 1. Climb"
            + " over a longer run, turn less sharply or narrow the deck.",
        box(0, 64, 0, 1, 66, 0),
        Optional.of(subject("path")));
  }

  @Test
  void takesLaidColumnsWhoseHighestCellsAreAtMostOneBlockApart() {
    StructureLine line = read(Map.of("path", List.of(at(0, 70, 0), at(10, 70, 0))));

    // The second column has a second cell two below its neighbor, and two of them only meet at a
    // corner.
    var deck = List.of(at(0, 70, 0), at(1, 71, 0), at(1, 69, 0), at(2, 70, 0), at(3, 72, 1));

    assertDoesNotThrow(() -> line.requireDeckSteps(deck));
  }

  @Test
  void refusesAStepBetweenTheHighestLaidCellsAtTheEarliestStation() {
    StructureLine line = read(Map.of("path", List.of(at(0, 70, 0), at(10, 70, 0))));
    var deck =
        List.of(
            at(7, 70, 0),
            at(7, 72, 1),
            at(4, 72, 0),
            at(4, 71, 0),
            at(4, 70, 1),
            at(5, 71, 0),
            at(5, 71, 1));

    assertStop(
        assertThrows(Refusal.class, () -> line.requireDeckSteps(deck)),
        "The deck of arch steps 2 blocks at station 4, from [4, 72, 0] to [4, 70, 1] beside it."
            + " Climb over a longer run, turn less sharply or narrow the deck.",
        box(4, 70, 0, 4, 72, 1),
        Optional.of(subject("path")));
  }

  @Test
  void namesCarriesForAStepInTheCellsOfACarriedDeck() {
    StructureLine line = carried(Map.of("max_grade", new Rational(1, 2)));

    Refusal refused =
        assertThrows(
            Refusal.class, () -> line.requireDeckSteps(List.of(at(3, 69, 0), at(4, 71, 0))));

    assertEquals(Optional.of(subject("carries")), refused.stopped().stops().getFirst().subject());
  }

  @Test
  void takesColumnsThatOnlyMeetAtACornerAsApart() {
    // Each station of this slant is 1 block up, so two columns meeting at a corner differ by 2.
    var path = List.of(at(0, 64, 0), at(6, 76, 6));

    StructureLine line = read(Map.of("path", path, "max_grade", new Rational(1, 1)));

    assertDoesNotThrow(() -> line.requireSteps(0, 0));
  }

  @Test
  void refusesAStepOnAWideSlantThatANarrowDeckTakes() {
    var path = List.of(at(0, 64, 0), at(30, 109, 60));

    StructureLine line = read(Map.of("path", path, "max_grade", new Rational(1, 2)));

    assertDoesNotThrow(() -> line.requireSteps(0, 0));
    assertThrows(Refusal.class, () -> line.requireSteps(0, 1));
  }

  @Test
  void refusesAStepAcrossTheInsideOfASharpClimbingCorner() {
    var path = List.of(at(0, 64, 0), at(36, 70, 0), at(36, 76, 36));

    StructureLine line = read(Map.of("path", path));

    assertDoesNotThrow(() -> line.requireSteps(-3, 3));
    assertStop(
        assertThrows(Refusal.class, () -> line.requireSteps(-4, 4)),
        "The deck of arch steps 2 blocks at station 32, to the column beside it at station 40."
            + " Climb over a longer run, turn less sharply or narrow the deck.",
        box(32, 69, 4, 33, 71, 4),
        Optional.of(subject("path")));
  }

  @Test
  void countsOnlyTheColumnsOfTheStretchForSteps() {
    // Station 10 is the last level one, and the road climbs 2 blocks to station 11.
    var level = carried(Map.of("to", 10L, "max_grade", TWO_IN_ONE), STAIR_MEMBERS);
    var past = carried(Map.of("to", 11L, "max_grade", TWO_IN_ONE), STAIR_MEMBERS);

    assertDoesNotThrow(() -> level.requireSteps(-1, 1));
    assertStop(
        assertThrows(Refusal.class, () -> past.requireSteps(-1, 1)),
        "The deck of arch steps 2 blocks at station 10, to the column beside it at station 11."
            + " Climb over a longer run, turn less sharply or narrow the deck.",
        box(10, 70, -1, 11, 72, -1),
        Optional.of(subject("carries")));
  }

  @Test
  void countsNoColumnBeforeTheStretchForSteps() {
    var road = Map.of("line", List.of(at(0, 78, 0), at(4, 70, 0), at(14, 70, 0)), "width", 3L);

    var level = carried(Map.of("from", 4L, "max_grade", TWO_IN_ONE), road);
    var before = carried(Map.of("from", 3L, "max_grade", TWO_IN_ONE), road);

    assertDoesNotThrow(() -> level.requireSteps(-1, 1));
    assertThrows(Refusal.class, () -> before.requireSteps(-1, 1));
  }

  @Test
  void namesTheCornerWhereADeckCannotBeLaidHoweverFarFromTheStretch() {
    var road =
        Map.of(
            "line",
            List.of(at(0, 70, 0), at(50, 70, 0), at(50, 70, 3), at(63, 70, 3)),
            "width",
            3L);

    var line = carried(Map.of("from", 2L, "to", 20L), road);

    assertStop(
        assertThrows(Refusal.class, () -> line.requireSteps(-4, 4)),
        "A deck from -4 to 4 across cannot be laid along the line of arch at corner 2 of the line:"
            + " the path cannot be laid at an offset of 4.",
        box(0, 70, 0, 50, 70, 3),
        Optional.of(subject("carries")));
  }

  @Test
  void namesTwoCornersThatOnlyTogetherCannotCarryADeck() {
    var path = List.of(at(0, 70, 0), at(4, 70, 0), at(4, 70, -2), at(0, 70, -2));

    StructureLine line = read(Map.of("path", path));

    assertStop(
        assertThrows(Refusal.class, () -> line.requireSteps(-1, 1)),
        "A deck from -1 to 1 across cannot be laid along the line of arch at corners 2 and 3 of the"
            + " line: the line folds back on itself too far at an offset of -1.",
        box(0, 70, -2, 4, 70, 0),
        Optional.of(subject("path")));
  }

  @Test
  void coversTheStretchWhenNoFewCornersShowWhyADeckCannotBeLaid() {
    var path = List.of(at(0, 70, 0), at(1, 70, 0), at(1, 70, -3), at(3, 70, -3), at(3, 70, 3));

    StructureLine line = read(Map.of("path", path));

    assertStop(
        assertThrows(Refusal.class, () -> line.requireSteps(-1, 1)),
        "A deck from -1 to 1 across cannot be laid along the line of arch: the line folds back on"
            + " itself too far at an offset of 1.",
        box(0, 70, -3, 3, 70, 3),
        Optional.of(subject("path")));
  }

  @Test
  void reportsTheStepAtTheEarliestStationOfALineThatRunsTowardMinusX() {
    var path = List.of(at(0, 64, 0), at(-6, 76, 0));

    StructureLine line = read(Map.of("path", path, "max_grade", TWO_IN_ONE));

    assertStop(
        assertThrows(Refusal.class, () -> line.requireSteps(0, 0)),
        "The deck of arch steps 2 blocks at station 0, to the column beside it at station 1. Climb"
            + " over a longer run, turn less sharply or narrow the deck.",
        box(-1, 64, 0, 0, 66, 0),
        Optional.of(subject("path")));
  }

  @Test
  void laysADeckWithTheOffsetsItIsGivenOnEachSide() {
    // The line turns right, so only the columns to its right are inside the climbing corner.
    var path = List.of(at(0, 64, 0), at(36, 70, 0), at(36, 76, 36));

    StructureLine line = read(Map.of("path", path));

    assertDoesNotThrow(() -> line.requireSteps(-4, 0));
    assertThrows(Refusal.class, () -> line.requireSteps(0, 4));
  }

  @Test
  void findsAStepOverAnEarlierPassOfTheHostUnderTheDeck() {
    // The host runs under the deck 14 blocks down before it climbs to (0, 64, 0).
    var line =
        List.of(
            at(60, 50, 4),
            at(-20, 50, 4),
            at(-20, 64, -20),
            at(0, 64, -20),
            at(0, 64, 0),
            at(36, 70, 0),
            at(36, 76, 36));

    var structure = carried(Map.of("from", 144L), Map.of("line", line, "width", 9L));

    assertEquals(at(0, 64, 0), structure.stations().get(144));
    assertStop(
        assertThrows(Refusal.class, () -> structure.requireSteps(-4, 4)),
        "The deck of arch steps 2 blocks at station 176, to the column beside it at station 184."
            + " Climb over a longer run, turn less sharply or narrow the deck.",
        box(32, 69, 4, 33, 71, 4),
        Optional.of(subject("carries")));
  }

  @Test
  void leavesOutTheColumnsNearestToAStationBeforeOrAfterTheStretch() {
    var site = box(-70, 0, -40, 90, 127, 40);
    // Each of these has a step among the columns just past one end of the stretch.
    var past = List.of(at(0, 100, 0), at(-2, 103, -1), at(0, 103, 1));
    var before = List.of(at(0, 100, 0), at(3, 97, 0), at(2, 99, -1));

    assertDoesNotThrow(() -> carriedOn(past, site, 1, 3).requireSteps(0, 0));
    assertDoesNotThrow(() -> carriedOn(before, site, 3, 5).requireSteps(0, 0));
  }

  @Test
  void findsAStepAtColumnsNearerAlongXAndZThanInAStraightLine() {
    var site = box(-70, 0, -40, 90, 2000, 40);
    var line =
        List.of(
            at(0, 1000, 0), at(3, 1000, -3), at(10, 1000, -14), at(-6, 996, -14), at(-3, 1001, 0));

    StructureLine structure = carriedOn(line, site, 8, 43);

    // Column (3, -10) is 2 along x and 3 along z from station 12, past 3 and a half in a straight
    // line.
    Refusal refusal = assertThrows(Refusal.class, () -> structure.requireSteps(-2, 2));
    assertTrue(refusal.getMessage().contains("at station 12, "), refusal.getMessage());
  }

  private static StructureLine carriedOn(List<Position> line, Box site, long from, long to) {
    Map<String, Object> road = Map.of("line", line, "width", 1L);
    Map<String, Object> structure =
        Map.of("carries", ROAD, "from", from, "to", to, "max_grade", new Rational(100, 1));
    return StructureLine.read(TestStructure.problem(structure, road, List.of(), site));
  }

  @Test
  void givesTheReasonOfTheCornerWhereADeckCannotBeLaid() {
    for (long jog : new long[] {-3, 3}) {
      var path = List.of(at(0, 70, 0), at(20, 70, 0), at(20, 70, jog), at(40, 70, jog));

      StructureLine line = read(Map.of("path", path));

      assertStop(
          assertThrows(Refusal.class, () -> line.requireSteps(-4, 4)),
          "A deck from -4 to 4 across cannot be laid along the line of arch at corner 2 of the line:"
              + " the path cannot be laid at an offset of "
              + (jog < 0 ? -4 : 4)
              + ".",
          box(0, 70, Math.min(jog, 0), 20, 70, Math.max(jog, 0)),
          Optional.of(subject("path")));
    }
  }

  /// A host that climbs round a sharp corner and then comes back beside and across itself.
  private static final List<Position> LOOP =
      List.of(
          at(0, 64, 0),
          at(36, 70, 0),
          at(36, 76, 36),
          at(36, 76, 60),
          at(60, 76, 60),
          at(60, 76, 6),
          at(0, 76, 6));

  @Test
  void keepsAPassThatFollowsTheStretchOutOfItsDeck() {
    var road = Map.of("line", LOOP, "radius", List.of(0L, 0L, 4L, 4L, 4L), "width", 1L);

    var structure = carried(Map.of("to", 72L), road);

    assertDoesNotThrow(() -> structure.requireSteps(-3, 3));
  }

  @Test
  void keepsAPassBeforeTheStretchOutOfItsDeck() {
    var line = new ArrayList<>(LOOP);
    Collections.reverse(line);
    var road = Map.of("line", line, "radius", List.of(4L, 4L, 4L, 0L, 0L), "width", 1L);
    var ramp = read(Map.of("path", List.of(at(36, 76, 36), at(36, 70, 0), at(0, 64, 0))));

    var structure = carried(Map.of("from", 162L), road);

    assertEquals(ramp.stations(), structure.stations().subList(162, structure.stations().size()));
    Refusal alone = assertThrows(Refusal.class, () -> ramp.requireSteps(-3, 3));
    Refusal carried = assertThrows(Refusal.class, () -> structure.requireSteps(-3, 3));
    assertTrue(alone.getMessage().contains("at station 33, to the column beside it at station 40"));
    assertTrue(
        carried.getMessage().contains("at station 195, to the column beside it at station 202"),
        carried.getMessage());
  }

  @Test
  void keepsAPassBesideASwitchbackOutOfItsDeck() {
    var line = List.of(at(0, 64, 0), at(20, 66, 0), at(20, 68, 20), at(-11, 73, -10));
    var reversed = new ArrayList<>(line);
    Collections.reverse(reversed);

    var forward = carried(Map.of("to", 37L), Map.of("line", line, "width", 1L));
    var back = carried(Map.of("from", 64L), Map.of("line", reversed, "width", 1L));

    assertDoesNotThrow(() -> forward.requireSteps(-4, 4));
    // The other way round, two columns a cell past the offsets meet inside the square corner.
    Refusal refusal = assertThrows(Refusal.class, () -> back.requireSteps(-4, 4));
    assertTrue(refusal.getMessage().contains("at station 76, "), refusal.getMessage());
  }

  @Test
  void findsAStepBesideALaterPassOfTheHost() {
    var line =
        List.of(
            at(36, 76, 36),
            at(36, 70, 0),
            at(0, 64, 0),
            at(0, 64, -20),
            at(-20, 64, -20),
            at(-20, 50, 4),
            at(60, 50, 4));

    var structure = carried(Map.of("to", 72L), Map.of("line", line, "width", 9L));

    Refusal refusal = assertThrows(Refusal.class, () -> structure.requireSteps(-4, 4));
    assertTrue(
        refusal.getMessage().contains("at station 32, to the column beside it at station 41"),
        refusal.getMessage());
  }

  @Test
  void findsTheStepsOfColumnsACellPastTheOffsets() {
    // A centre line on a slant, and a corner where the band spreads past its offsets.
    var slant = List.of(at(0, 100, 0), at(-7, 100, -2), at(-3, 108, 10));
    var corner =
        List.of(at(0, 100, 0), at(12, 94, 0), at(33, 94, 7), at(29, 89, -5), at(29, 98, -23));
    var site = box(-70, 0, -40, 90, 127, 40);

    // A line of the structure's own, as a road places steps that keep its one column.
    var members = Map.<String, Object>of("path", slant, "max_grade", new Rational(100, 1));
    var own = StructureLine.read(TestStructure.problem(members, Map.of(), List.of(), site));
    Refusal centre = assertThrows(Refusal.class, () -> own.requireSteps(0, 0));
    Refusal edge =
        assertThrows(Refusal.class, () -> carriedOn(corner, site, 33, 50).requireSteps(-1, 0));

    assertTrue(centre.getMessage().contains("at station 6, "), centre.getMessage());
    assertTrue(edge.getMessage().contains("at station 36, "), edge.getMessage());
  }

  @Test
  void takesTheMarginFromTheFartherOffsetOnEitherSide() {
    var site = box(-70, 0, -40, 90, 127, 40);
    var left = List.of(at(0, 100, 0), at(2, 100, -9), at(-6, 95, -7));
    var right = List.of(at(0, 100, 0), at(4, 95, -1), at(11, 87, 0));

    Refusal onTheLeft =
        assertThrows(Refusal.class, () -> carriedOn(left, site, 1, 16).requireSteps(-3, -2));
    Refusal onTheRight =
        assertThrows(Refusal.class, () -> carriedOn(right, site, 5, 10).requireSteps(2, 3));

    assertTrue(
        onTheLeft.getMessage().contains("at station 7, to the column beside it at station 16"),
        onTheLeft.getMessage());
    assertTrue(
        onTheRight.getMessage().contains("at station 6, to the column beside it at station 9"),
        onTheRight.getMessage());
  }

  @Test
  void laysNoColumnThatTheBandGivesAnotherPass() {
    var alone =
        List.of(at(0, 100, 0), at(11, 104, 0), at(14, 94, 21), at(29, 104, 29), at(29, 104, 84));
    var both = new ArrayList<>(alone);
    both.add(at(-1, 104, 7));
    both.add(at(-14, 104, -6));
    var site = box(-70, 0, -40, 90, 127, 100);

    StructureLine line = carriedOn(alone, site, 47, 67);
    var joined =
        StructureLine.read(
            TestStructure.problem(
                Map.of("carries", ROAD, "from", 47L, "to", 67L, "max_grade", new Rational(100, 1)),
                Map.of("line", both, "radius", List.of(0L, 0L, 0L, 3L, 4L), "width", 1L),
                List.of(),
                site));

    // The later pass runs 8 blocks from these columns, which are 9 from the earlier one.
    var column = at(20, 0, 37);
    assertTrue(line.line().path().band(9, 9).stream().anyMatch(cell -> cell.at().equals(column)));
    assertTrue(
        joined.line().path().band(9, 9).stream().noneMatch(cell -> cell.at().equals(column)));
    assertThrows(Refusal.class, () -> line.requireSteps(9, 9));
    assertDoesNotThrow(() -> joined.requireSteps(9, 9));
  }

  @Test
  void refusesAPassOverAnotherOnlyWhenBothAreInTheStretch() {
    // West to east, round, and back north to south over the first leg 6 blocks up.
    var line =
        List.of(at(-30, 64, 0), at(30, 64, 0), at(30, 64, 30), at(0, 70, 30), at(0, 70, -30));
    Map<String, Object> road = Map.of("line", line, "width", 1L);

    var whole = carried(Map.of("max_grade", new Rational(1, 1)), road);
    var upper = carried(Map.of("from", 125L, "to", 175L, "max_grade", new Rational(1, 1)), road);

    assertThrows(Refusal.class, () -> whole.requireSteps(0, 0));
    assertDoesNotThrow(() -> upper.requireSteps(0, 0));
  }

  /// Corners in rows of 64 along x, each next to the one before it.
  private static List<Position> zigzag(int corners) {
    return IntStream.range(0, corners)
        .mapToObj(i -> at(i / 64 % 2 == 0 ? i % 64 : 63 - i % 64, 70, i / 64))
        .toList();
  }

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  private static StructureLine read(Map<String, Object> members) {
    return StructureLine.read(TestStructure.problem(members));
  }

  private static Refusal refused(Map<String, Object> members) {
    return assertThrows(Refusal.class, () -> read(members), ARCH.text());
  }

  private static StructureLine carried(Map<String, Object> members) {
    return carried(members, ROAD_MEMBERS);
  }

  private static StructureLine carried(Map<String, Object> members, Map<String, Object> road) {
    var structure = new HashMap<>(members);
    structure.put("carries", ROAD);
    return StructureLine.read(TestStructure.problem(structure, road, List.of()));
  }

  private static Refusal refusedCarried(Map<String, Object> members) {
    return assertThrows(Refusal.class, () -> carried(members));
  }
}
