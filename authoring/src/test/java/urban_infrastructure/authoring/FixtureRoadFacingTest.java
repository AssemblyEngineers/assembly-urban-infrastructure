package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Bridge;
import urban_infrastructure.Fixtures;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.SolvedSupport;

/// Parts that face the road, beside a road and at the slot of a structure. A sign reaches to its
/// right, arms to both sides with the sign as their `else`, and a bollard to neither.
final class FixtureRoadFacingTest {
  /// Where the top of each part of the test kit lies over its foot.
  private static final int TOP = 4;

  private static final int LENGTH = 24;

  @Test
  void armsStandBetweenTwoRoadwaysAndGiveWayToTheSignAtAnOuterEdge() {
    var site = street("arms", "both", 8);

    Solved solved = site.solvedFile();

    // Outside the first roadway, at z -8, the board reaches to +z and in the median both do.
    assertEquals(List.of(-7L), boards(solved, -8));
    assertEquals(List.of(7L, 9L), boards(solved, 8));
    assertEquals(List.of("sign", "arms"), parts(solved).subList(0, 2));
  }

  @Test
  void aSignIsTurnedToTheRoadFromEitherSideOfIt() {
    // Left of the line its own right is the road's side. At z 24, past both roadways, it is not.
    assertEquals(List.of(-7L), boards(street("sign", "left", 8).solvedFile(), -8));
    assertEquals(List.of(23L), boards(street("sign", "right", 24).solvedFile(), 24));
  }

  @Test
  void aSignInAMedianTurnsToTheRoadOfItsOwnLine() {
    assertEquals(List.of(7L), boards(street("sign", "right", 8).solvedFile(), 8));
  }

  @Test
  void theWordsOfFacesStandForTheNumbersThatTheSolverReads() {
    var words = Fixtures.FACES.choices();

    assertEquals("road", words.get(Fixtures.FACES_ROAD));
    assertEquals("line", words.get(Fixtures.FACES_LINE));
  }

  @Test
  void aRoadwayFartherThanRoadWithinDoesNotCount() {
    // The median is at z 8, and the roadway of the other leg starts 6 blocks past it.
    var near = street("arms", "right", 8);
    near.lamps.put("road_within", 6L);
    var far = street("arms", "right", 8);
    far.lamps.put("road_within", 5L);

    assertEquals(List.of("arms", "arms", "arms"), parts(near.solvedFile()));
    assertEquals(List.of("sign", "sign", "sign"), parts(far.solvedFile()));
  }

  @Test
  void roadWithinIsEightWhenLeftOut() {
    // The roadway of the other leg starts 8 blocks past a lamp at z 6, and 9 past one at z 5.
    assertEquals(List.of("arms", "arms", "arms"), parts(street("arms", "right", 6).solvedFile()));
    assertEquals(List.of("sign", "sign", "sign"), parts(street("arms", "right", 5).solvedFile()));
  }

  @Test
  void theRoadOfTheLineCountsAtAnyDistance() {
    var site = street("sign", "left", 8);
    site.lamps.put("road_within", 1L);

    Solved solved = site.solvedFile();

    assertEquals(List.of(), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertEquals(List.of(-7L), boards(solved, -8));
  }

  @Test
  void aLineOfItsOwnIsNoRoadWhicheverSideOfItAPartStands() {
    var site = FixtureSite.path(8);
    site.lamps.put("faces", Fixtures.FACES_ROAD);
    site.lamps.put("part", "sign");
    site.lamps.put("side", Fixtures.SIDE_BOTH);
    site.lamps.put("offset", 2L);

    assertEquals(
        List.of("0 1 no_roadway_there", "0 2 no_roadway_there"),
        FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY).subList(0, 2));
  }

  @Test
  void aRoadWithinOutOfItsRangeStopsTheSolveWithThatMember() {
    for (long within : new long[] {0, 65}) {
      var site = street("sign", "right", 8);
      site.lamps.put("road_within", within);

      var stopped = (Stopped) site.solve();

      assertEquals(
          "road_within",
          stopped.stops().getFirst().subject().orElseThrow().member().text(),
          stopped.summary());
      assertTrue(
          stopped.summary().endsWith("needs a road_within from 1 to 64, not " + within + "."),
          stopped.summary());
    }
  }

  @Test
  void aRoadWithinWithoutFacesRoadIsSaidToBeUnreadAndStopsNothing() {
    var site = street("sign", "right", 8);
    site.lamps.remove("faces");
    site.lamps.put("road_within", 4L);
    var facing = street("sign", "right", 8);
    facing.lamps.put("road_within", 4L);

    assertTrue(
        summary(site).contains(" road_within is not read, since faces is not road."),
        summary(site));
    assertFalse(summary(facing).contains("road_within"), summary(facing));
  }

  @Test
  void aPartWithoutBlocksLeavesItsPlaceOutWithAReason() {
    var skipped = List.of("0 2 no_blocks", "8 2 no_blocks", "16 2 no_blocks");
    var named = street("nothing", "right", 8);
    var along = street("nothing", "right", 8);
    along.lamps.remove("faces");
    var otherwise = street("lantern", "right", 24);

    assertEquals(skipped, FixtureSite.skips(named.solvedFile(), Fixtures.PART_ENTRY));
    assertEquals(skipped, FixtureSite.skips(along.solvedFile(), Fixtures.PART_ENTRY));
    // Past both roadways the lantern has road on one side only, and gives way to nothing.
    assertEquals(skipped, FixtureSite.skips(otherwise.solvedFile(), Fixtures.PART_ENTRY));
  }

  @Test
  void aTwoSidedPartWithNoElseIsSkippedWhereOnlyOneSideHasARoad() {
    var site = street("pylon", "both", 8);

    Solved solved = site.solvedFile();

    assertEquals(
        List.of("0 1 no_roadway_there", "8 1 no_roadway_there", "16 1 no_roadway_there"),
        FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertEquals(
        List.of(8L),
        FixtureSite.set(solved, Fixtures.PART_TAG).stream()
            .filter(at -> at.y() == 41)
            .map(Position::z)
            .distinct()
            .toList());
  }

  @Test
  void anElseThatLeadsInACircleEndsAsASkip() {
    var site = street("seesaw", "left", 8);

    assertEquals(
        List.of("0 1 no_roadway_there", "8 1 no_roadway_there", "16 1 no_roadway_there"),
        FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY));
  }

  @Test
  void aBollardStandsWithNoRoadAndASignDoesNot() {
    var bollard = FixtureSite.path(8);
    bollard.lamps.put("faces", Fixtures.FACES_ROAD);
    var sign = FixtureSite.path(8);
    sign.lamps.put("faces", Fixtures.FACES_ROAD);
    sign.lamps.put("part", "sign");

    assertEquals(List.of(), FixtureSite.skips(bollard.solvedFile(), Fixtures.PART_ENTRY));
    assertEquals(
        List.of("0 0 no_roadway_there"), FixtureSite.skips(sign.solvedFile(), Fixtures.PART_ENTRY));
  }

  @Test
  void withoutFacesOrWithFacesLineThePartsFaceTheWayTheLineRuns() {
    var left = street("arms", "left", 8);
    left.lamps.remove("faces");
    var line = street("sign", "right", 24);
    line.lamps.put("faces", Fixtures.FACES_LINE);

    assertEquals(List.of(-9L, -7L), boards(left.solvedFile(), -8));
    assertEquals(List.of(25L), boards(line.solvedFile(), 24));
  }

  @Test
  void anUnknownPartStopsBeforeTheKitIsAskedForItsElse() {
    var omitted = parapets(structure(Optional.empty()), "lamp_typo");
    omitted.lamps.remove("faces");
    var road = parapets(structure(Optional.empty()), "lamp_typo");

    for (var site : List.of(omitted, road)) {
      Stopped stopped = site.stopped();

      assertEquals(1, stopped.stops().size());
      var stop = stopped.stops().getFirst();
      assertEquals(FixtureSite.BOUNDS, stop.box());
      assertEquals(
          new StopSubject(new Name("lamps"), Fixtures.PART.name()), stop.subject().orElseThrow());
      assertTrue(
          stopped.summary().contains("The kit test has no part lamp_typo, which lamps places."),
          stopped.summary());
      assertTrue(stopped.summary().contains("Its parts are arms, bollard,"), stopped.summary());
    }
  }

  @Test
  void omittedFacesTurnsArmsInwardAndUsesElseAtADeckButWrittenLineKeepsBothArms() {
    var omitted = parapets(structure(Optional.empty()), "arms");
    omitted.lamps.remove("faces");
    var line = parapets(structure(Optional.empty()), "arms");
    line.lamps.put("faces", Fixtures.FACES_LINE);

    Solved inward = omitted.solvedFile();
    Solved along = line.solvedFile();

    assertEquals(List.of(-1L), boards(inward, -2));
    assertEquals(List.of(1L), boards(inward, 2));
    assertTrue(parts(inward).stream().allMatch("sign"::equals));
    assertEquals(List.of(1L, 3L), boards(along, 2));
    assertTrue(parts(along).stream().allMatch("arms"::equals));
  }

  @Test
  void theDefaultFacesTheCarriedRoadRatherThanTheDeck() {
    var road = new Box(new Position(0, 40, 6), new Position(LENGTH, 40, 8));
    var site = parapets(structure(Optional.of(road)), "sign");
    site.lamps.remove("faces");

    Solved solved = site.solvedFile();

    assertEquals(List.of(3L), boards(solved, 2));
  }

  @Test
  void theDefaultReportsClearanceSkipsAndNamesTheLineChoice() {
    var site = parapets(drawn(".s...", "s.sss"), "arms");
    site.lamps.remove("faces");

    String summary = summary(site);

    assertTrue(summary.contains("Skipped: in_roadway 4."), summary);
    assertTrue(summary.contains("faces = line"), summary);
    assertFalse(summary(parapets(drawn(".s...", "s.sss"), "arms")).contains("faces = line"));
    assertFalse(summary(parapets(structure(Optional.empty()), "arms")).contains("faces = line"));
  }

  @Test
  void aSlotOfAStructureOnItsOwnPathFacesTheDeckBetweenItsEdges() {
    var site = parapets(structure(Optional.empty()), "arms");

    Solved solved = site.solvedFile();

    // The parapets stand at z -2 and 2, so each side gives way to a sign turned inward.
    assertEquals(List.of(-1L), boards(solved, -2));
    assertEquals(List.of(1L), boards(solved, 2));
  }

  @Test
  void atAStepTheDeckUnderAParapetIsNoRoadway() {
    // Past each parapet its column goes on a step lower, with two blocks of deck under the wall.
    var site = parapets(structure(Optional.empty(), 3), "arms");

    Solved solved = site.solvedFile();

    assertEquals(List.of(-1L), boards(solved, -2));
    assertEquals(List.of(1L), boards(solved, 2));
  }

  @Test
  void aSlotOfAStructureThatCarriesARoadFacesThatRoadAndNotItsOwnBlocks() {
    var road = new Box(new Position(0, 40, 6), new Position(LENGTH, 40, 8));
    var site = parapets(structure(Optional.of(road)), "sign");

    Solved solved = site.solvedFile();

    assertEquals(List.of(-1L), boards(solved, -2));
    assertEquals(List.of(3L), boards(solved, 2));
  }

  @Test
  void aPartOverTheDeckIsInTheRoadwayOfPartsThatFaceTheRoadButNotAtItsOwnPlace() {
    // The nose reaches a block along the line, over the deck between two places. The last place is
    // at the end of the deck, past which there is none.
    var facing = parapets(structure(Optional.empty()), "nose");
    facing.lamps.put("slot", "middle");
    var line = parapets(structure(Optional.empty()), "nose");
    line.lamps.put("slot", "middle");
    line.lamps.put("faces", Fixtures.FACES_LINE);
    var post = parapets(structure(Optional.empty()), "bollard");
    post.lamps.put("slot", "middle");

    assertEquals(
        List.of("0 0 in_roadway", "8 0 in_roadway", "16 0 in_roadway"),
        FixtureSite.skips(facing.solvedFile(), Fixtures.PART_ENTRY));
    assertEquals(List.of(), FixtureSite.skips(line.solvedFile(), Fixtures.PART_ENTRY));
    assertEquals(List.of(), FixtureSite.skips(post.solvedFile(), Fixtures.PART_ENTRY));
  }

  @Test
  void aDeckWithNoWallHasTheSlotsOwnColumnsAsNoRoadway() {
    var arms = parapets(drawn("sssss"), "arms");
    var post = parapets(drawn("sssss"), "bollard");

    Solved solved = arms.solvedFile();

    assertEquals(List.of(), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertEquals(List.of(-1L), boards(solved, -2));
    assertEquals(List.of(1L), boards(solved, 2));
    assertEquals(List.of(), FixtureSite.skips(post.solvedFile(), Fixtures.PART_ENTRY));
  }

  @Test
  void aWalkwayOutsideAWallIsNoRoadway() {
    var site = parapets(drawn(".e...e.", "sssssss"), "arms");

    Solved solved = site.solvedFile();

    assertEquals(List.of(), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertEquals(List.of(-1L), boards(solved, -2));
    assertEquals(List.of(1L), boards(solved, 2));
  }

  @Test
  void anEdgeHighOverTheDeckShutsOffWhatLiesPastIt() {
    var site = parapets(drawn(".e...e.", ".b...b.", ".b...b.", "sssssss"), "arms");

    Solved solved = site.solvedFile();

    assertEquals(List.of(-1L), boards(solved, -2));
    assertEquals(List.of(1L), boards(solved, 2));
  }

  @Test
  void theBodyOfAStructureIsNoRoadway() {
    var site = parapets(drawn("bsssssb"), "arms");

    Solved solved = site.solvedFile();

    assertEquals(List.of(-1L), boards(solved, -2));
    assertEquals(List.of(1L), boards(solved, 2));
  }

  @Test
  void aDeckHasARoadwayOnBothSidesOfABarrierOnItsLine() {
    var site = parapets(drawn("e.e.e", "sssss"), "arms");
    // The deck on either side is a block from a place, and the other side's three.
    site.lamps.put("road_within", 1L);

    Solved solved = site.solvedFile();

    assertEquals(List.of(), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertEquals(List.of(-1L), boards(solved, -2));
    assertEquals(List.of(1L), boards(solved, 2));
  }

  @Test
  void aDeckIsRoadwayAStepHigherBesideItsLineToo() {
    var site = parapets(drawn(".s...", "s.sss"), "arms");

    // The arm from the left is as high as the clear height over the raised deck.
    assertEquals(
        List.of("0 1 in_roadway", "8 1 in_roadway", "16 1 in_roadway", "24 1 in_roadway"),
        FixtureSite.skips(site.solvedFile(), Fixtures.PART_ENTRY));
  }

  @Test
  void theRoadUnderTheLineOfASlotCountsAtAnyDistance() {
    var road = new Box(new Position(0, 40, 0), new Position(LENGTH, 40, 0));
    var site = parapets(structure(Optional.of(road)), "sign");
    site.lamps.put("road_within", 1L);

    Solved solved = site.solvedFile();

    assertEquals(List.of(), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertEquals(List.of(-1L), boards(solved, -2));
    assertEquals(List.of(1L), boards(solved, 2));
  }

  @Test
  void everyStretchOfACarriedRoadIsRoadway() {
    // One stretch on the right of the line and one, farther along, on its left.
    var right = new Box(new Position(0, 40, 6), new Position(12, 40, 8));
    var left = new Box(new Position(13, 40, -8), new Position(LENGTH, 40, -6));
    var site = parapets(drawn(List.of(right, left), "e...e", "sssss"), "sign");
    site.lamps.put("slot", "parapet_left");

    Solved solved = site.solvedFile();

    assertEquals(List.of(), FixtureSite.skips(solved, Fixtures.PART_ENTRY));
    assertEquals(List.of(-3L, -1L), boards(solved, -2));
  }

  /// A road 5 wide that runs east along z 0 and back along z 16, so it has a roadway on each side
  /// of z 8, with parts every 8 stations of the first leg.
  private static FixtureSite street(String part, String side, long offset) {
    var site = FixtureSite.carrying("road");
    site.road.put(
        "line",
        List.of(
            new Position(0, 40, 0),
            new Position(48, 40, 0),
            new Position(48, 40, 16),
            new Position(0, 40, 16)));
    site.lamps.put("part", part);
    site.lamps.put("faces", Fixtures.FACES_ROAD);
    site.lamps.put("side", Map.of("left", 0, "right", 1, "both", Fixtures.SIDE_BOTH).get(side));
    site.lamps.put("offset", offset);
    site.lamps.put("every", 8L);
    site.lamps.put("to", 16L);
    return site;
  }

  private static FixtureSite parapets(ByteBuffer arch, String part) {
    var site = FixtureSite.carrying("arch");
    site.arch = arch;
    site.lamps.put("slot", "parapet");
    site.lamps.put("part", part);
    site.lamps.put("faces", Fixtures.FACES_ROAD);
    site.lamps.put("every", 8L);
    return site;
  }

  /// The solved file of a structure along +x: a deck at z -1 to 1, a curb and a parapet on it at z
  /// -2 and 2, with a slot `parapet` in each parapet and a slot `middle` over the deck.
  ///
  /// @param carried the box of the road it carries
  private static ByteBuffer structure(Optional<Box> carried) {
    return structure(carried, 0);
  }

  /// @param step how far from the line on each side a parapet's step stands, two blocks of deck
  ///   with a wall on them, or 0 for none
  private static ByteBuffer structure(Optional<Box> carried, long step) {
    var surface = part(Bridge.SURFACE);
    var edge = part(Bridge.EDGE);
    var cells = new ArrayList<SolvedCell>();
    for (long x = 0; x <= LENGTH; x++) {
      for (long z = -2; z <= 2; z++) {
        if (z != 0) {
          cells.add(new SolvedCell(new Position(x, 40, z), null, surface));
        }
      }
      cells.add(new SolvedCell(new Position(x, 41, -2), null, edge));
      cells.add(new SolvedCell(new Position(x, 41, 2), null, edge));
      for (long z : step == 0 ? new long[0] : new long[] {-step, step}) {
        cells.add(new SolvedCell(new Position(x, 38, z), null, surface));
        cells.add(new SolvedCell(new Position(x, 39, z), null, surface));
        cells.add(new SolvedCell(new Position(x, 40, z), null, edge));
      }
    }
    return solvedStructure(cells, carried.stream().toList());
  }

  private static ByteBuffer drawn(String... rows) {
    return drawn(List.of(), rows);
  }

  /// A structure as [#structure] with another cross section, drawn from its top row down to the row
  /// at the deck's height, with the line in the middle column: `s` is deck surface, `e` edge and
  /// `b` body.
  private static ByteBuffer drawn(List<Box> carried, String... rows) {
    var roles = Map.of('s', Bridge.SURFACE, 'e', Bridge.EDGE, 'b', Bridge.BODY);
    var cells = new ArrayList<SolvedCell>();
    for (int up = 0; up < rows.length; up++) {
      String row = rows[rows.length - 1 - up];
      for (int column = 0; column < row.length(); column++) {
        Role role = roles.get(row.charAt(column));
        if (role == null) {
          continue;
        }
        for (long x = 0; x <= LENGTH; x++) {
          var at = new Position(x, 40 + up, column - row.length() / 2);
          cells.add(new SolvedCell(at, null, part(role)));
        }
      }
    }
    return solvedStructure(cells, carried);
  }

  private static Part part(Role role) {
    return Part.of(role, "deck", new BlockState("minecraft:stone_bricks", Map.of()));
  }

  private static ByteBuffer solvedStructure(List<SolvedCell> cells, List<Box> carried) {
    var corners = List.of(new Position(0, 40, 0), new Position(LENGTH, 40, 0));
    var name = new Name("deck");
    var surface = part(Bridge.SURFACE);
    var slots =
        List.of("middle", "parapet_left", "parapet_right").stream()
            .map(slot -> new Slot(new Name(slot), 0, 1, 8, Optional.of(name)))
            .toList();
    var sweep =
        new Form.Sweep(
            corners.stream().<Anchor>map(Anchor.At::new).toList(),
            List.of(0L, 0L),
            Path.Laying.WALKED,
            List.of(),
            slots,
            List.of(
                new Key(
                    new Place.Station(0),
                    List.of(new Section(0, 0, 0, surface, Optional.of(name))))),
            List.of());

    var points = new ArrayList<List<SolvedSlotPoint>>();
    for (long z : new long[] {0, -2, 2}) {
      var row = new ArrayList<SolvedSlotPoint>();
      for (int x = 0; x <= LENGTH; x += 8) {
        row.add(new SolvedSlotPoint(x, new Position(x, 41, z), Side.EAST));
      }
      points.add(row);
    }
    var line = new SolvedLine(LENGTH + 1, 0, LENGTH, sweep, points, List.of());
    var inputs = new SolvedInputs(new Name("bridge_of_another"), digest("deck"));
    if (!carried.isEmpty()) {
      inputs.with(new Name("carries"), digest("road"));
    }
    return SolvedWriter.write(1, inputs, null, line, cells, carried);
  }

  private static ByteBuffer digest(String of) {
    try {
      var sha = MessageDigest.getInstance("SHA-256");
      return ByteBuffer.wrap(sha.digest(of.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException missing) {
      throw new AssertionError(missing);
    }
  }

  /// The z of each block that reaches from a post at a z, at its top.
  private static List<Long> boards(Solved solved, long post) {
    var found = new TreeSet<Long>();
    for (Position at : FixtureSite.set(solved, Fixtures.PART_TAG)) {
      if (at.y() > 40 + TOP && Math.abs(at.z() - post) == 1) {
        found.add(at.z());
      }
    }
    return List.copyOf(found);
  }

  private static String summary(FixtureSite site) {
    return ((Solution) site.solve()).summary();
  }

  private static List<String> parts(Solved solved) {
    return solved.line().supports().stream().map(SolvedSupport::part).toList();
  }
}
