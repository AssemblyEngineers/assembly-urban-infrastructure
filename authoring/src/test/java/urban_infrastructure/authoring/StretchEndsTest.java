package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static urban_infrastructure.authoring.TestStructure.ARCH;
import static urban_infrastructure.authoring.TestStructure.ROAD;
import static urban_infrastructure.authoring.TestStructure.SITE;
import static urban_infrastructure.authoring.TestStructure.assertStop;
import static urban_infrastructure.authoring.TestStructure.box;
import static urban_infrastructure.authoring.TestStructure.subject;

import earthworks.authoring.Refusal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// An end of a carried stretch that is given as a position.
final class StretchEndsTest {
  /// Level for 20 stations along x, then 5 blocks up in the next 10.
  private static final List<Position> ROAD_LINE =
      List.of(at(0, 70, 0), at(20, 70, 0), at(30, 75, 0));

  @Test
  void takesTheStationNearestAlongTheGroundWhateverTheHeight() {
    var stations = List.of(at(0, 70, 0), at(1, 90, 0), at(2, 70, 0));

    assertEquals(1, StretchEnds.nearest(at(1, 70, 3), stations));
  }

  @Test
  void breaksATieAlongTheGroundByTheNearerHeightAndThenByTheLowerStation() {
    var stations = List.of(at(0, 70, 0), at(1, 71, 0), at(1, 72, 1));

    // The position is one block from the first station and from the last.
    assertEquals(2, StretchEnds.nearest(at(0, 72, 1), stations));
    assertEquals(0, StretchEnds.nearest(at(0, 70, 1), stations));
    assertEquals(0, StretchEnds.nearest(at(0, 71, 1), stations));
    assertEquals(2, StretchEnds.nearest(at(0, Long.MAX_VALUE, 1), stations));
    assertEquals(0, StretchEnds.nearest(at(0, Long.MIN_VALUE, 1), stations));
  }

  @Test
  void resolvesBothEndsToTheStationsBesideTheirPositions() {
    StructureLine line =
        carried(Map.of("from_at", position(4, 70, 3), "to_at", position(19, 9, -2)));

    assertEquals(4, line.first());
    assertEquals(19, line.last());
    assertEquals(31, line.stations().size());
  }

  @Test
  void keepsTheSameGroundWhenTheLineBeforeItIsLongerOrShorter() {
    Map<String, Object> ends = Map.of("from_at", position(8, 70, 0), "to_at", position(18, 70, 0));

    for (long start : new long[] {-20, 0, 5}) {
      StructureLine line = carried(ends, List.of(at(start, 70, 0), at(20, 70, 0), at(30, 75, 0)));

      assertEquals(at(8, 70, 0), line.stations().get(line.first()));
      assertEquals(at(18, 70, 0), line.stations().get(line.last()));
      assertEquals(8 - start, line.first());
    }
  }

  @Test
  void keepsTheSameGroundWhenABendIsAddedBeforeIt() {
    Map<String, Object> ends = Map.of("from_at", position(8, 70, 0), "to_at", position(18, 70, 0));

    StructureLine line =
        carried(ends, List.of(at(0, 70, 12), at(0, 70, 0), at(20, 70, 0), at(30, 75, 0)));

    assertEquals(at(8, 70, 0), line.stations().get(line.first()));
    assertEquals(at(18, 70, 0), line.stations().get(line.last()));
    assertEquals(20, line.first());
  }

  @Test
  void resolvesAPositionInsideASharpBendToTheNearerLeg() {
    var bent = List.of(at(0, 70, 0), at(20, 70, 0), at(20, 70, 20));

    // The first position is 3 from the first leg and 5 from the second, the second one the reverse.
    StructureLine line =
        carried(Map.of("from_at", position(15, 70, 3), "to_at", position(17, 70, 5)), bent);

    assertEquals(15, line.first());
    assertEquals(25, line.last());
  }

  @Test
  void givesATieOnASlantToTheLowerStation() {
    var slant = List.of(at(0, 70, 0), at(10, 70, 10));
    StructureLine whole = carried(Map.of(), slant);
    // A corner of a step of the staircase: one block from the station before it and after it.
    Position before = whole.stations().get(4);
    Position after = whole.stations().get(6);
    Position beside =
        at(
            before.x() + after.x() - whole.stations().get(5).x(),
            70,
            before.z() + after.z() - whole.stations().get(5).z());
    assertNotEquals(whole.stations().get(5), beside);

    StructureLine line = carried(Map.of("from_at", position(beside)), slant);

    assertEquals(4, line.first());
  }

  @Test
  void givesATieOnAClimbingSlantToTheStationAtTheNearerHeight() {
    var climbing = List.of(at(0, 70, 0), at(10, 80, 10));
    StructureLine whole = carried(Map.of(), climbing);
    Position before = whole.stations().get(4);
    Position after = whole.stations().get(6);
    Position middle = whole.stations().get(5);
    long x = before.x() + after.x() - middle.x();
    long z = before.z() + after.z() - middle.z();
    assertNotEquals(before.y(), after.y());

    StructureLine low = carried(Map.of("from_at", position(x, before.y(), z)), climbing);
    StructureLine high = carried(Map.of("from_at", position(x, after.y(), z)), climbing);

    assertEquals(4, low.first());
    assertEquals(6, high.first());
  }

  @Test
  void takesOneEndByPositionAndTheOtherByStationOrLeftOut() {
    StructureLine first = carried(Map.of("from_at", position(6, 70, 0), "to", 25L));
    StructureLine last = carried(Map.of("to_at", position(25, 72, 0), "from", 6L));
    StructureLine open = carried(Map.of("from_at", position(6, 70, 0)));
    StructureLine closed = carried(Map.of("to_at", position(25, 72, 0)));

    assertEquals(List.of(6, 25), List.of(first.first(), first.last()));
    assertEquals(List.of(6, 25), List.of(last.first(), last.last()));
    assertEquals(List.of(6, 30), List.of(open.first(), open.last()));
    assertEquals(List.of(0, 25), List.of(closed.first(), closed.last()));
  }

  @Test
  void takesAPositionSixteenBlocksFromTheLineAtAnyHeight() {
    StructureLine line =
        carried(Map.of("from_at", position(4, -999_999, 16), "to_at", position(46, 75, 0)));

    assertEquals(List.of(4, 30), List.of(line.first(), line.last()));
  }

  @Test
  void refusesAPositionSeventeenBlocksFromTheLine() {
    assertStop(
        refused(Map.of("from_at", position(4, 70, 17))),
        "The from_at of arch, [4, 70, 17], is 17 blocks from road along the ground, at its nearest"
            + " station, 4. A position may be 16 blocks from the line at most. Write a position that"
            + " road passes.",
        box(4, 70, 17, 4, 70, 17),
        Optional.of(subject("from_at")));
  }

  @Test
  void refusesAPositionJustPastSixteenBlocksAndRoundsItsDistanceUp() {
    // One block beside the line and 16 past its end, so just over 16 away.
    assertStop(
        refused(Map.of("to_at", position(46, 75, 1))),
        "The to_at of arch, [46, 75, 1], is 16.1 blocks from road along the ground, at its nearest"
            + " station, 30. A position may be 16 blocks from the line at most. Write a position"
            + " that road passes.",
        box(46, 75, 1, 46, 75, 1),
        Optional.of(subject("to_at")));
  }

  @Test
  void refusesAPositionFarOutsideTheSiteWithoutOverflowing() {
    Refusal refusal = refused(Map.of("from_at", position(Long.MIN_VALUE, 70, 0)));

    assertStop(
        refusal,
        "The from_at of arch, [-9223372036854775808, 70, 0], is 9223372036854775808 blocks from"
            + " road along the ground, at its nearest station, 0. A position may be 16 blocks from"
            + " the line at most. Write a position that road passes.",
        box(Long.MIN_VALUE, 70, 0, Long.MIN_VALUE, 70, 0),
        Optional.of(subject("from_at")));
  }

  @Test
  void refusesAPositionThatIsNotThreeNumbers() {
    assertStop(
        refused(Map.of("from_at", List.of(4L, 70L))),
        "The from_at of arch is a position, [x, y, z], and needs three numbers, not 2.",
        SITE,
        Optional.of(subject("from_at")));
    assertStop(
        refused(Map.of("to_at", List.of(4L, 70L, 0L, 1L))),
        "The to_at of arch is a position, [x, y, z], and needs three numbers, not 4.",
        SITE,
        Optional.of(subject("to_at")));
  }

  @Test
  void refusesAnEndGivenBothWaysAtThePosition() {
    assertStop(
        refused(Map.of("from", 4L, "from_at", position(4, 70, 0))),
        "The element arch has both from and from_at. One end of a stretch is a station or a"
            + " position, so keep one of the two.",
        SITE,
        Optional.of(subject("from_at")));
    assertStop(
        refused(Map.of("to", 9L, "to_at", position(9, 70, 0))),
        "The element arch has both to and to_at. One end of a stretch is a station or a position,"
            + " so keep one of the two.",
        SITE,
        Optional.of(subject("to_at")));
  }

  @Test
  void refusesAPositionBesideAPathOfItsOwn() {
    for (String member : List.of("from_at", "to_at")) {
      var structure = new HashMap<String, Object>();
      structure.put("path", List.of(at(0, 70, 0), at(20, 70, 0)));
      structure.put(member, position(4, 70, 0));

      assertStop(
          assertThrows(
              Refusal.class,
              () -> StructureLine.read(TestStructure.problem(structure)),
              ARCH.text()),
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
  void refusesTwoPositionsOnOneStationAndNamesIt() {
    assertStop(
        refused(Map.of("from_at", position(9, 70, 2), "to_at", position(9, 70, -2))),
        "The ends of arch leave no stretch of road: from_at resolves to station 9 and to_at"
            + " resolves to station 9. The first has to be a lower station than the last.",
        box(9, 70, 0, 9, 70, 0),
        Optional.of(subject("from_at")));
  }

  @Test
  void refusesAFirstPositionPastTheLastAndNamesBothStations() {
    assertStop(
        refused(Map.of("from_at", position(20, 70, 0), "to_at", position(5, 70, 0))),
        "The ends of arch leave no stretch of road: from_at resolves to station 20 and to_at"
            + " resolves to station 5. The first has to be a lower station than the last.",
        box(5, 70, 0, 20, 70, 0),
        Optional.of(subject("from_at")));
  }

  @Test
  void namesAStationThatIsWrittenOrLeftOutBesideAPosition() {
    assertStop(
        refused(Map.of("from", 12L, "to_at", position(5, 70, 0))),
        "The ends of arch leave no stretch of road: from is station 12 and to_at resolves to"
            + " station 5. The first has to be a lower station than the last.",
        box(5, 70, 0, 12, 70, 0),
        Optional.of(subject("to_at")));
    assertStop(
        refused(Map.of("from_at", position(30, 75, 0))),
        "The ends of arch leave no stretch of road: from_at resolves to station 30 and to, left"
            + " out, is station 30. The first has to be a lower station than the last.",
        box(30, 75, 0, 30, 75, 0),
        Optional.of(subject("from_at")));
  }

  @Test
  void tellsTheStationsThatPositionsResolvedTo() {
    assertEquals(
        " Stations from positions: from_at 4, to_at 19.",
        told(Map.of("from_at", position(4, 70, 0), "to_at", position(19, 70, 0))));
    assertEquals(
        " Stations from positions: from_at 4.",
        told(Map.of("from_at", position(4, 70, 0), "to", 19L)));
    assertEquals(" Stations from positions: to_at 19.", told(Map.of("to_at", position(19, 70, 0))));
    assertEquals("", told(Map.of("from", 4L, "to", 19L)));
  }

  private static String told(Map<String, Object> members) {
    return carried(members).positionsTold(TestStructure.element(ARCH, members));
  }

  private static StructureLine carried(Map<String, Object> members) {
    return carried(members, ROAD_LINE);
  }

  private static StructureLine carried(Map<String, Object> members, List<Position> line) {
    var structure = new HashMap<>(members);
    structure.put("carries", ROAD);
    structure.put("max_grade", new Rational(1, 1));
    return StructureLine.read(
        TestStructure.problem(structure, Map.of("line", line, "width", 3L), List.of()));
  }

  private static Refusal refused(Map<String, Object> members) {
    return assertThrows(Refusal.class, () -> carried(members), ARCH.text());
  }

  private static List<Long> position(long x, long y, long z) {
    return List.of(x, y, z);
  }

  private static List<Long> position(Position at) {
    return position(at.x(), at.y(), at.z());
  }

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }
}
