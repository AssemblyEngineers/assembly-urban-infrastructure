package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The mouths of tunnels whose line is at a slant, five blocks wide inside. A square face is flat
/// along x or z. A frame of even width stands in the plane square to the line.
final class TunnelSlantedPortalTest {
  private static final String SQUARE = "gets a square face.";
  private static final String EVEN = "gets a frame of even width.";

  /// A line from one point to another, high ground over its middle and none over its last blocks at
  /// either end.
  private record Line(Position from, Position to) {
    Line(long fromX, long fromZ, long toX, long toZ) {
      this(new Position(fromX, 64, fromZ), new Position(toX, 64, toZ));
    }

    double length() {
      return Math.hypot(to.x() - from.x(), to.z() - from.z());
    }

    /// How far along the line a column is.
    double along(Position at) {
      return ((at.x() - from.x()) * (to.x() - from.x()) + (at.z() - from.z()) * (to.z() - from.z()))
          / length();
    }

    /// How far to one side of the line a column is.
    double aside(Position at) {
      return ((at.z() - from.z()) * (to.x() - from.x()) - (at.x() - from.x()) * (to.z() - from.z()))
          / length();
    }

    /// The coordinate of a column along whichever of x and z is nearer to the line.
    long major(Position at) {
      return Math.abs(to.x() - from.x()) >= Math.abs(to.z() - from.z()) ? at.x() : at.z();
    }

    /// Whether the ground is high over a column: twelve blocks from either end, counted along the
    /// line or along the nearer of x and z. With one of the two alone, a collar on some slants is
    /// left without cover by a corner of the step.
    boolean buries(Position at) {
      double along = along(at);
      long first = Math.min(major(from), major(to));
      long last = Math.max(major(from), major(to));
      return along >= 12 && along <= length() - 12
          || major(at) >= first + 12 && major(at) <= last - 12;
    }

    Position point(double along, double aside, long y) {
      double x = (to.x() - from.x()) / length();
      double z = (to.z() - from.z()) / length();
      return new Position(
          Math.round(from.x() + along * x - aside * z),
          y,
          Math.round(from.z() + along * z + aside * x));
    }
  }

  private static final List<Line> SLIGHT =
      List.of(
          new Line(0, 0, 40, 5),
          new Line(0, 0, 40, 13),
          new Line(0, 0, 40, 14),
          new Line(40, 15, 0, 0),
          new Line(0, 0, 40, -13),
          new Line(0, 0, 13, 39));

  private static final List<Line> STEEP =
      List.of(
          new Line(0, 0, 40, 16),
          new Line(40, 16, 0, 0),
          new Line(0, 0, 40, 18),
          new Line(0, 0, 16, 40),
          new Line(0, 0, 28, 28));

  private static BridgeSite site(String type, Line line, boolean buried) {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(line.from(), line.to()));
    site.bridge.put("clear_width", 5L);
    site.bridge.put("type", type);
    site.types +=
        TunnelPortalSolveTest.type("ringed", "portal_form = collar\n  portal = portal")
            + TunnelPortalSolveTest.type(
                "ringed_cover", "method = covered\n  portal_form = collar\n  portal = portal");
    site.ground = (x, z) -> buried && line.buries(new Position(x, 0, z)) ? 90 : 64;
    return site;
  }

  @Test
  void aBoredHeadwallTakesTheShapeOfItsSlant() {
    bothShapes("std_bored", true);
  }

  @Test
  void aCoveredHeadwallTakesTheShapeOfItsSlant() {
    bothShapes("std_covered", false);
  }

  @Test
  void aBoredCollarTakesTheShapeOfItsSlant() {
    bothShapes("ringed", true);
  }

  @Test
  void aCoveredCollarTakesTheShapeOfItsSlant() {
    bothShapes("ringed_cover", false);
  }

  @Test
  void aSquareFaceWithNoRoomForItsLongerSideGivesWayToAnEvenFrame() {
    Line line = new Line(0, 0, 40, 13);
    BridgeSite open = site("std_bored", line, true);
    Solution square = TunnelPortalSolveTest.solved(open);
    open.build(TunnelPortalSolveTest.accept(open, square));
    List<Position> face = portal(open, line, true);
    // The line runs towards +z, so the near face has further to reach on its -z side.
    long edge = face.stream().mapToLong(Position::z).min().orElseThrow();
    long flat = line.major(face.getFirst());

    BridgeSite site = site("std_bored", line, true);
    site.protections.add(new Box(new Position(flat, 60, edge), new Position(flat, 80, edge)));
    Solution solution = TunnelPortalSolveTest.solved(site);

    assertTrue(
        solution
            .summary()
            .contains(
                "The near mouth is on a slant and gets a frame of even width, since a square face"
                    + " would reach into a protected box."),
        solution.summary());
    assertTrue(solution.summary().contains("The far mouth is on a slant and " + SQUARE));
    site.build(TunnelPortalSolveTest.accept(site, solution));
    assertEven(line, portal(site, line, true));
  }

  /// A block that somebody built where only the longer side of a square face would stand is missing
  /// room, as a protected box is, and a later solve chooses the same.
  @Test
  void aBuiltBlockInTheLongerSideGivesWayToAnEvenFrame() {
    Line line = new Line(0, 0, 40, 13);
    BridgeSite site = site("std_bored", line, true);
    Position block = edgeOfTheNearFace(line, 70);
    site.blocks.put(block, "minecraft:oak_planks");
    Solution solution = TunnelPortalSolveTest.solved(site);

    assertTrue(
        solution
            .summary()
            .contains(
                "The near mouth is on a slant and gets a frame of even width, since a square face"
                    + " would reach into a block that somebody built."),
        solution.summary());
    site.build(TunnelPortalSolveTest.accept(site, solution));
    assertEquals("minecraft:oak_planks", site.now(block).block());
    var changes = site.changes();
    site.build(TunnelPortalSolveTest.accept(site, TunnelPortalSolveTest.solved(site)));
    assertEquals(changes, site.changes());
  }

  /// A tree that grew there is felled as any other, and takes no room from the face.
  @Test
  void aGrownTreeInTheLongerSideLeavesTheSquareFace() {
    Line line = new Line(0, 0, 40, 13);
    BridgeSite site = site("std_bored", line, true);
    Position log = edgeOfTheNearFace(line, 70);
    site.blocks.put(log, "minecraft:oak_log");
    site.blocks.put(new Position(log.x(), log.y() + 1, log.z()), "minecraft:oak_leaves");
    Solution solution = TunnelPortalSolveTest.solved(site);

    assertTrue(
        solution.summary().contains("The near mouth is on a slant and " + SQUARE),
        solution.summary());
  }

  /// A headwall goes down into a dip beside its mouth, so a box down there takes the room of the
  /// side that would stand over it.
  @Test
  void aProtectedBoxUnderTheLongerSideInADipGivesWayToAnEvenFrame() {
    Line line = new Line(0, 0, 40, 13);
    BridgeSite site = site("std_bored", line, true);
    Position under = edgeOfTheNearFace(line, 58);
    var ground = site.ground;
    site.ground = (x, z) -> x == under.x() && z == under.z() ? 57 : ground.applyAsLong(x, z);
    site.protections.add(new Box(under, under));
    Solution solution = TunnelPortalSolveTest.solved(site);

    assertTrue(
        solution
            .summary()
            .contains(
                "The near mouth is on a slant and gets a frame of even width, since a square face"
                    + " would reach into a protected box."),
        solution.summary());
    site.build(TunnelPortalSolveTest.accept(site, solution));
    assertTrue(!site.changes().containsKey(under), "a block in the protected box");
  }

  /// The column of the near face of a bored tunnel that reaches furthest towards -z, at a height.
  private static Position edgeOfTheNearFace(Line line, long y) {
    BridgeSite open = site("std_bored", line, true);
    open.build(TunnelPortalSolveTest.accept(open, TunnelPortalSolveTest.solved(open)));
    List<Position> face = portal(open, line, true);
    long edge = face.stream().mapToLong(Position::z).min().orElseThrow();
    return new Position(line.major(face.getFirst()), y, edge);
  }

  /// A course that ran in from a wing of the face would stand in the open at this collar, and stop
  /// the solve for want of ground over it.
  @Test
  void theWingsOfASquareFaceRunNoCourseInwards() {
    Line line = new Line(0, 0, 40, 13);
    BridgeSite site = site("ringed", line, false);
    site.ground = (x, _) -> x >= 12 && x <= 28 ? 90 : 64;

    built(site, line, SQUARE);
  }

  /// The lining of the stations behind a face reaches into the columns right behind it, where the
  /// walked line strays from the drawn one.
  @Test
  void theWayStaysClearRightBehindAFace() {
    for (Line line : List.of(new Line(32, 0, -9, 11), new Line(32, 0, -5, 19))) {
      BridgeSite site = underARidge("ringed", line, 7);
      Solution solution = TunnelPortalSolveTest.solved(site);
      site.build(TunnelPortalSolveTest.accept(site, solution));

      assertNoBlockInTheWay(site, line, 7);
    }
  }

  /// Where the walked lining strays into the clear width behind a face, the way in from past the
  /// end takes it, and the column beside it has to close the bore.
  @Test
  void theBoreStaysClosedWhereTheWayTakesAStrayedColumn() {
    Line line = new Line(0, 0, 42, -2);
    BridgeSite site = site("std_bored", line, false);
    site.bridge.put("clear_width", 7L);
    site.ground = (x, _) -> x >= 9 && x <= 33 ? 90 : 64;

    built(site, line, SQUARE);
  }

  /// A line that shifts by exactly two blocks lays a column in the row of the face and skips the
  /// one behind it, which would leave the roof open to the sky there.
  @Test
  void theRoofStaysClosedRightBehindAFaceWhereTheLineShiftsByTwo() {
    Line along = new Line(0, 0, -2, 37);
    BridgeSite collar = site("ringed", along, false);
    collar.ground = (_, z) -> z >= 12 && z <= 25 ? 90 : 64;
    assertRoofedBehindTheFaces(built(collar, along, SQUARE), along, 5);

    // A clear width of 4 is not centered on its line, so the way through has a measure of its own.
    BridgeSite even = site("ringed", along, false);
    even.bridge.put("clear_width", 4L);
    even.ground = collar.ground;
    Solution solution = TunnelPortalSolveTest.solved(even);
    even.build(TunnelPortalSolveTest.accept(even, solution));
    TunnelPortalSolveTest.cut(even, TunnelPortalSolveTest.formation(solution));
    assertRoofedBehindTheFaces(even, along, 4);
    assertNoBlockInTheWay(even, along, 4);
    assertClosed(even, along);
    assertHeld(even, along);

    Line across = new Line(0, 0, -24, 2);
    BridgeSite headwall = site("std_bored", across, false);
    headwall.bridge.put("clear_width", 6L);
    headwall.ground = (x, _) -> x <= -8 && x >= -16 ? 90 : 64;
    assertRoofedBehindTheFaces(built(headwall, across, SQUARE), across, 6);
  }

  /// The way of the far mouth reaches back to the near face of a tunnel that is four stations long,
  /// and counts a jamb of that face to its clear width. A tunnel that short has no bore to close.
  @Test
  void theWayOfOneEndTakesNothingFromTheFaceOfTheOther() {
    Line line = new Line(32, 0, 91, 14);
    BridgeSite site = site("ringed", line, false);
    site.bridge.put("clear_width", 11L);
    site.ground = (x, _) -> 64 + Math.round(Math.clamp((21 - Math.abs(x - 55)) * 0.75, 0, 24));

    Solution solution = TunnelPortalSolveTest.solved(site);
    site.build(TunnelPortalSolveTest.accept(site, solution));
    TunnelPortalSolveTest.cut(site, TunnelPortalSolveTest.formation(solution));

    assertClear(site, line);
    assertHeld(site, line);
  }

  /// The Engine's filling between offsets gives the clear space a column beside the opening on some
  /// slants, where the face would have a hole with lining a block ahead of it.
  @Test
  void theFaceStandsInFrontOfAllOfTheLining() {
    for (Line line : List.of(new Line(0, -20, 96, 8), new Line(96, 8, 0, -20))) {
      BridgeSite site = site("std_bored", line, false);
      site.bridge.put("clear_width", 7L);
      site.ground = (x, _) -> 64 + Math.clamp((x + 16) / 2, 0, 24);

      Solution solution = TunnelPortalSolveTest.solved(site);
      site.build(TunnelPortalSolveTest.accept(site, solution));

      assertTrue(solution.summary().contains(SQUARE), solution.summary());
      assertEquals(List.of(), aheadOfTheFace(site), line.toString());
    }
  }

  /// A square face leaves the plane square to the line, so on one side of it there is ground before
  /// the face and beside the mouth's own station.
  @Test
  void anEarthworkClearsTheGroundBeforeTheWholeFace() {
    List<Line> lines =
        List.of(
            new Line(0, -20, 96, 5),
            new Line(96, -4, 0, -20),
            new Line(0, -20, 96, 11),
            new Line(0, -20, 96, 16));
    for (Line line : lines) {
      BridgeSite site = hillSide(line);

      Solution solution = TunnelPortalSolveTest.solved(site);
      site.build(TunnelPortalSolveTest.accept(site, solution));
      TunnelPortalSolveTest.cut(site, TunnelPortalSolveTest.formation(solution));

      assertTrue(solution.summary().contains(SQUARE), solution.summary());
      assertEquals(List.of(), groundBeforeTheFace(site, line), line.toString());
    }
  }

  /// The lining of a station past the mouth reaches out before the face, and the cover of that
  /// station is measured there. An earthwork that cut it would move the mouth at the next solve.
  @Test
  void theMouthStaysOnceTheGroundBeforeItsFaceIsCut() {
    BridgeSite site = hillSide(new Line(0, -20, 96, 11));
    Solution first = TunnelPortalSolveTest.solved(site);
    site.build(TunnelPortalSolveTest.accept(site, first));
    TunnelPortalSolveTest.cut(site, TunnelPortalSolveTest.formation(first));
    Map<Position, String> built = site.changes();

    Solution second = TunnelPortalSolveTest.solved(site);

    assertEquals(first.summary(), second.summary());
    site.build(TunnelPortalSolveTest.accept(site, second));
    assertEquals(built, site.changes());
  }

  /// The columns before the front are cut only by an earthwork that fits the tunnel. With one, a
  /// mouth moves out while the stations behind its front have their cover.
  @Test
  void aFittedMouthDoesNotCountTheColumnsBeforeItsFaceAgainstItsCover() {
    Line line = new Line(0, -20, 96, 16);
    BridgeSite bare = hillSide(line);
    bare.namers.clear();

    long fitted = nearStation(TunnelPortalSolveTest.solved(hillSide(line)));
    long alone = nearStation(TunnelPortalSolveTest.solved(bare));

    assertTrue(fitted < alone, fitted + " " + alone);
  }

  /// Where a front reaches past the width of every station, the formation still holds the column.
  /// An earthwork would slope it otherwise, and could not fill it again around the tunnel.
  @Test
  void theFormationHoldsEveryColumnOfASlantedFace() {
    BridgeSite site = hillSide(new Line(0, -20, 96, 16));
    Solution solution = TunnelPortalSolveTest.solved(site);
    site.build(TunnelPortalSolveTest.accept(site, solution));
    Set<Position> asked =
        TunnelPortalSolveTest.formation(solution).rows().stream()
            .map(row -> new Position(row.x(), 0, row.z()))
            .collect(Collectors.toSet());

    List<Position> left =
        site.changes().entrySet().stream()
            .filter(change -> change.getValue().equals("test:portal") && change.getKey().y() > 64)
            .map(change -> new Position(change.getKey().x(), 0, change.getKey().z()))
            .filter(column -> !asked.contains(column))
            .distinct()
            .toList();

    assertEquals(List.of(), left);
  }

  /// The mouth is judged with what stands round it, as its layout judges it. One that moved out as
  /// though it had a face, and then got none, would stand under less cover than the type asks for.
  @Test
  void aFittedMouthWithoutRoomForAFrontStandsWhereTheCoverIs() {
    Line line = new Line(0, -20, 96, 16);
    BridgeSite open = hillSide(line);
    open.build(TunnelPortalSolveTest.accept(open, TunnelPortalSolveTest.solved(open)));
    int face =
        open.changes().entrySet().stream()
            .filter(change -> change.getValue().equals("test:portal"))
            .mapToInt(change -> (int) change.getKey().x())
            .min()
            .orElseThrow();
    // Water in the hill, straight out before the face that the fitted mouth gets without it.
    BridgeSite fitted = hillSide(line);
    BridgeSite bare = hillSide(line);
    bare.namers.clear();
    for (BridgeSite site : List.of(fitted, bare)) {
      for (long z = -19; z <= -17; z++) {
        site.blocks.put(new Position(face - 2, 66, z), "minecraft:water");
      }
    }

    Solution solution = TunnelPortalSolveTest.solved(fitted);

    assertEquals(nearStation(TunnelPortalSolveTest.solved(bare)), nearStation(solution));
    fitted.build(TunnelPortalSolveTest.accept(fitted, solution));
  }

  /// The station that a summary names for the near portal.
  private static long nearStation(Solution solution) {
    Matcher named =
        Pattern.compile("The near portal stands at station (\\d+)").matcher(solution.summary());
    assertTrue(named.find(), solution.summary());
    return Long.parseLong(named.group(1));
  }

  private static BridgeSite hillSide(Line line) {
    BridgeSite site = site("std_bored", line, false);
    site.bridge.put("clear_width", 7L);
    site.ground = (x, _) -> 64 + Math.clamp((x + 16) / 2, 0, 24);
    // An earthwork that fits the tunnel cuts what the formation asks for.
    site.namers.put("fits", List.of(new Name("land")));
    return site;
  }

  /// The ground above the floor straight out from the face, as far as the face reaches to either
  /// side of the line.
  private static List<Position> groundBeforeTheFace(BridgeSite site, Line line) {
    List<Position> face =
        site.changes().entrySet().stream()
            .filter(change -> change.getValue().equals("test:portal"))
            .map(Map.Entry::getKey)
            .toList();
    long front = face.stream().mapToLong(Position::x).min().orElseThrow();
    double widest =
        face.stream()
            .filter(at -> at.x() == front)
            .mapToDouble(at -> Math.abs(line.aside(at)))
            .max()
            .orElseThrow();
    var found = new ArrayList<Position>();
    for (Position at : face) {
      for (long x = front - 4; at.x() == front && x < front; x++) {
        var before = new Position(x, at.y(), at.z());
        if (at.y() > 64
            && Math.abs(line.aside(before)) <= widest
            && site.now(before).block().equals("minecraft:stone")) {
          found.add(before);
        }
      }
    }
    return found;
  }

  /// The lining nearer to the low ground, toward negative x, than any of the portal.
  private static List<Position> aheadOfTheFace(BridgeSite site) {
    long face =
        site.changes().entrySet().stream()
            .filter(change -> change.getValue().equals("test:portal"))
            .mapToLong(change -> change.getKey().x())
            .min()
            .orElseThrow();
    return site.changes().entrySet().stream()
        .filter(change -> change.getValue().equals("test:lining") && change.getKey().x() < face)
        .map(Map.Entry::getKey)
        .toList();
  }

  /// What a carried road has to itself past a mouth is reserved over its deck, which on a slant
  /// reaches behind the face, where a side of the tunnel belongs.
  @Test
  void bothSidesStandBehindTheFacesWhereARoadIsCarried() {
    var line = new Line(60, -22, 55, 13);
    BridgeSite site = site("std_covered", line, false);
    site.road.put("line", List.of(line.from(), line.to()));
    site.road.put("width", 7L);
    site.bridge.remove("path");
    site.bridge.remove("clear_width");
    site.bridge.put("carries", "road");
    site.bridge.put("from", 5L);
    site.bridge.put("to", 31L);
    Solution solution = TunnelPortalSolveTest.solved(site);
    site.build(TunnelPortalSolveTest.accept(site, solution));

    for (int side : new int[] {-1, 1}) {
      var rows =
          site.changes().entrySet().stream()
              .filter(cell -> cell.getValue().startsWith("test:") && cell.getKey().y() == 66)
              .map(Map.Entry::getKey)
              .filter(at -> side * line.aside(at) > 3 && side * line.aside(at) < 5.7)
              .mapToLong(line::major)
              .distinct()
              .summaryStatistics();
      assertEquals(rows.getMax() - rows.getMin() + 1, rows.getCount(), "side " + side);
    }
  }

  /// A walk that the road holds over its deck can lie in a column that is a side of the tunnel
  /// behind a face. The wall there stands over it.
  @Test
  void theWallOfASideStandsOverAWalkThatTheRoadHolds() throws IOException {
    var line = new Line(60, -22, 55, 13);
    BridgeSite site = site("std_covered", line, false);
    site.road.put("line", List.of(line.from(), line.to()));
    site.road.put("width", 7L);
    site.bridge.remove("path");
    site.bridge.remove("clear_width");
    site.bridge.put("carries", "road");
    site.bridge.put("from", 5L);
    site.bridge.put("to", 31L);
    var walk = new LinkedHashSet<Position>();
    var formation = Formation.builder();
    var stone = new BlockState("minecraft:stone", Map.of());
    for (int x = -10; x <= 70; x++) {
      for (int z = -35; z <= 25; z++) {
        var at = new Position(x, 65, z);
        if (Math.abs(line.aside(at)) > 2 && Math.abs(line.aside(at)) < 3.5) {
          walk.add(at);
          formation.hold(x, z, 65, 65, stone);
        }
      }
    }
    var bytes = new ByteArrayOutputStream();
    formation.writeTo(bytes);
    site.roadFiles.put("formation", ByteBuffer.wrap(bytes.toByteArray()));

    Solution solution = TunnelPortalSolveTest.solved(site);
    site.build(TunnelPortalSolveTest.accept(site, solution));

    assertFalse(site.changes().keySet().stream().anyMatch(walk::contains), solution.summary());
  }

  /// In a short tunnel through a narrow ridge, portals that reach far to the sides leave no station
  /// a column that needs cover.
  @Test
  void aTunnelThatIsAllPortalTellsNoCover() {
    Line line = new Line(32, 0, 53, 26);
    BridgeSite site = site("wide", line, false);
    site.bridge.put("clear_width", 7L);
    site.types +=
        TunnelPortalSolveTest.type("wide", "portal = portal\n  portal_out = 6\n  portal_up = 4");
    double middle = line.length() / 2;
    site.ground = (x, z) -> Math.abs(line.along(new Position(x, 0, z)) - middle) < 5 ? 86 : 64;

    Solution solution = TunnelPortalSolveTest.solved(site);
    site.build(TunnelPortalSolveTest.accept(site, solution));

    TunnelPortalSolveTest.cut(site, TunnelPortalSolveTest.formation(solution));

    String summary = solution.summary();
    assertTrue(summary.contains("blocks long. The near portal"), summary);
    assertFalse(summary.contains("cover"), summary);
    assertClear(site, line);
  }

  /// Where the line climbs, the stations past an end reach higher than the mouth. The way in stops
  /// at the mouth's own height, or it would take the ground from under the sand over the road.
  @Test
  void theWayInOfARisingLineLeavesNoSandHanging() {
    Line line = new Line(new Position(60, 64, -22), new Position(98, 66, -10));
    BridgeSite site = site("wide_ring", line, false);
    site.bridge.put("clear_width", 4L);
    site.types +=
        TunnelPortalSolveTest.type(
            "wide_ring",
            "portal_form = collar\n  portal = portal\n  portal_out = 2\n  portal_up = 1");
    site.rock = "minecraft:sand";
    site.ground =
        (x, z) -> {
          var column = new Position(x, 0, z);
          double inside = Math.min(line.along(column), line.length() - line.along(column));
          return Math.clamp(64 + Math.round((inside + 0.3 * line.aside(column) - 5) * 3), 64, 100);
        };

    Solution solution = TunnelPortalSolveTest.solved(site);

    assertTrue(solution.summary().contains("The near mouth is on a slant and " + SQUARE));
    site.build(TunnelPortalSolveTest.accept(site, solution));
  }

  /// A portal wider than the way reaches columns at its sides that need no cover, as those of a
  /// portal that follows the stations don't, though the lining is all that stands in them.
  @Test
  void theLiningInAColumnOfThePortalNeedsNoCover() {
    Line line = new Line(60, -22, 82, -10);
    BridgeSite site = site("std_bored", line, false);
    site.bridge.put("clear_width", 4L);
    site.ground = (x, _) -> x >= 68 && x <= 74 ? 90 : 64;

    Solution solution = TunnelPortalSolveTest.solved(site);

    assertTrue(
        solution.summary().contains("The near mouth is on a slant and " + EVEN),
        solution.summary());
    site.build(TunnelPortalSolveTest.accept(site, solution));
  }

  /// The sweep also fills columns between two offsets on a slant, which no station is walked to.
  /// One of those past the mouth station is the portal's too.
  @Test
  void aColumnThatTheSweepFillsPastAMouthNeedsNoCover() {
    Line line = new Line(32, 0, 44, 38);
    BridgeSite site = site("std_bored", line, false);
    site.bridge.put("clear_width", 7L);
    double half = line.length() / 2 - 4;
    site.ground =
        (x, z) -> {
          double far = Math.abs((x - 38) * 0.46 + (z - 19) * 0.89);
          double wave = 1.4 * (Math.sin(x / 4.1 + 1.4) + Math.sin(z / 5.3 + 3.6));
          return 64 + Math.round(Math.clamp(half - far + wave, 0, 24));
        };

    Solution solution = TunnelPortalSolveTest.solved(site);

    assertTrue(
        solution.summary().contains("The near mouth is on a slant and " + SQUARE),
        solution.summary());
    site.build(TunnelPortalSolveTest.accept(site, solution));
  }

  /// A front opens cells that the line's own portal would leave shut. Where water stands beside one
  /// of them, the mouth keeps its own front instead of stopping the tunnel.
  @Test
  void waterBesideTheOpeningOfAFrontLeavesTheMouthAsItWas() {
    Line line = new Line(60, -22, 77, 12);
    BridgeSite site = site("wide_head", line, false);
    site.bridge.put("clear_width", 4L);
    site.types +=
        TunnelPortalSolveTest.type(
            "wide_head", "portal = portal\n  portal_out = 6\n  portal_up = 4");
    site.ground =
        (x, z) -> {
          double along = line.along(new Position(x, 0, z));
          boolean inside = z >= -13 && z <= 3 || along >= 9 && along <= line.length() - 9;
          return inside ? 90 : 64;
        };
    for (long x = 63; x <= 65; x++) {
      for (long z = -17; z <= -15; z++) {
        site.blocks.put(new Position(x, 64, z), "minecraft:water");
        site.blocks.put(new Position(x, 65, z), "minecraft:water");
      }
    }

    Solution solution = TunnelPortalSolveTest.solved(site);

    assertTrue(solution.summary().contains("open beside water or lava"), solution.summary());
    site.build(TunnelPortalSolveTest.accept(site, solution));
  }

  /// The way straight out of a front is judged with the front, so that a box that it would empty
  /// gives the mouth another shape.
  @Test
  void aProtectedBoxInTheWayOutOfAFrontGivesTheMouthAnotherShape() {
    Line line = new Line(60, -22, 62, 18);
    BridgeSite site = site("ringed", line, false);
    site.bridge.put("clear_width", 4L);
    site.ground =
        (x, z) -> {
          double along = line.along(new Position(x, 0, z));
          return along >= 9 && along <= line.length() - 9 ? 90 : 64;
        };
    site.protections.add(new Box(new Position(58, 68, 9), new Position(59, 71, 10)));

    Solution solution = TunnelPortalSolveTest.solved(site);

    assertTrue(solution.summary().contains("reach into a protected box"), solution.summary());
    site.build(TunnelPortalSolveTest.accept(site, solution));
  }

  /// A tunnel through a ridge that crosses the line and rises a block a block from four blocks
  /// inside each end, so that both mouths stand in the middle of the line.
  private static BridgeSite underARidge(String type, Line line, long width) {
    BridgeSite site = site(type, line, false);
    site.bridge.put("clear_width", width);
    site.ground =
        (x, z) -> {
          double half = line.length() / 2;
          double inside = half - 4 - Math.abs(line.along(new Position(x, 0, z)) - half);
          return 64 + Math.round(Math.clamp(inside, 0, 24));
        };
    return site;
  }

  /// Nothing of the tunnel stands in the clear width, short of a block's jag at either side of it.
  private static void assertNoBlockInTheWay(BridgeSite site, Line line, long width) {
    var blocking =
        site.changes().entrySet().stream()
            .filter(cell -> cell.getValue().startsWith("test:"))
            .map(Map.Entry::getKey)
            .filter(at -> at.y() >= 65 && at.y() <= 67)
            .filter(at -> Math.abs(line.aside(at)) < width / 2.0 - 0.75)
            .toList();
    assertEquals(List.of(), blocking, line.toString());
  }

  /// A line that bends gently at a mouth still gets the square face there, after the way it runs
  /// right at the mouth, and the road on the arc stays clear.
  @Test
  void aMouthWhereTheLineBendsGentlyGetsASquareFace() {
    BridgeSite site = onAnArc(-2, 24);
    Solution solution = TunnelPortalSolveTest.solved(site);
    assertTrue(
        solution.summary().contains("The far mouth is on a slant and " + SQUARE),
        solution.summary());
    site.build(TunnelPortalSolveTest.accept(site, solution));

    List<Position> face =
        site.changes().entrySet().stream()
            .filter(cell -> cell.getValue().equals("test:portal") && cell.getKey().x() > -16)
            .map(Map.Entry::getKey)
            .toList();
    assertEquals(1, face.stream().mapToLong(Position::x).distinct().count(), face.toString());
    var line = StructureLine.read(site.problem());
    List<Position> stations = line.stations();
    for (int station = stations.size() / 2; station < stations.size() - 3; station++) {
      Position at = stations.get(station);
      double dx = stations.get(station + 3).x() - stations.get(station - 3).x();
      double dz = stations.get(station + 3).z() - stations.get(station - 3).z();
      double length = Math.hypot(dx, dz);
      for (double aside = -2.5; aside <= 2.5; aside += 0.25) {
        for (long y = 65; y <= 67; y++) {
          var cell =
              new Position(
                  Math.round(at.x() - dz / length * aside),
                  y,
                  Math.round(at.z() + dx / length * aside));
          if (cell.x() < face.getFirst().x()) {
            assertEquals("minecraft:air", site.now(cell).block(), station + " " + cell);
          }
        }
      }
    }
  }

  @Test
  void aMouthWhereTheLineBendsTooSharplyKeepsTheFrontThatFollowsTheStations() {
    Solution solution = TunnelPortalSolveTest.solved(onAnArc(-24, 14));

    assertTrue(
        solution
            .summary()
            .contains(
                "The far mouth is on a slant and keeps the front that follows the stations, since"
                    + " the line bends there."),
        solution.summary());
  }

  /// A tunnel through one hill whose line turns towards `z` at (22, 18), with the far mouth on the
  /// turn.
  private static BridgeSite onAnArc(long z, long radius) {
    var site = new BridgeSite();
    site.bridge.put(
        "path",
        List.of(new Position(-60, 64, -10), new Position(22, 64, 18), new Position(64, 64, z)));
    site.bridge.put("radius", List.of(radius));
    site.bridge.put("clear_width", 7L);
    site.bridge.put("type", "std_bored");
    site.ground = (x, at) -> 64 + Math.clamp(Math.min(x + 52, 38 - x), 0, 24);
    return site;
  }

  /// One block at the far end takes both mouths across the limit. What was built at either shape
  /// becomes what a new tunnel on the changed line is, and nothing of it stays when it is taken
  /// out.
  @Test
  void aTunnelThatCrossesTheLimitIsBuiltAgainInOnePlan() {
    Line slight = new Line(0, 0, 40, 15);
    Line steep = new Line(0, 0, 40, 16);
    for (String type : List.of("std_bored", "std_covered", "ringed", "ringed_cover")) {
      changed(type, slight, steep, EVEN);
      changed(type, steep, slight, SQUARE);
    }
  }

  private static void changed(String type, Line from, Line to, String shape) {
    BridgeSite site = onOneHill(type, from);
    site.build(TunnelPortalSolveTest.accept(site, TunnelPortalSolveTest.solved(site)));
    BridgeSite fresh = onOneHill(type, to);
    fresh.build(TunnelPortalSolveTest.accept(fresh, TunnelPortalSolveTest.solved(fresh)));
    assertNotEquals(fresh.changes(), site.changes(), type);

    site.bridge.put("path", List.of(to.from(), to.to()));
    Solution solution = TunnelPortalSolveTest.solved(site);
    for (String mouth : List.of("near", "far")) {
      assertTrue(
          solution.summary().contains("The " + mouth + " mouth is on a slant and " + shape),
          type + " " + solution.summary());
    }
    site.build(TunnelPortalSolveTest.accept(site, solution));
    assertEquals(fresh.changes(), site.changes(), type + " " + to);

    site.build(TunnelPortalSolveTest.accept(site, TunnelPortalSolveTest.solved(site)));
    assertEquals(fresh.changes(), site.changes(), type + " " + to);

    site.bridge.put("remove", 1);
    site.build(TunnelPortalSolveTest.accept(site, TunnelPortalSolveTest.solved(site)));
    assertEquals(Map.of(), site.changes(), type + " " + to);
  }

  /// A tunnel on ground that does not move with the line: flat for a covered one, and for a bored
  /// one high between two faces along z.
  private static BridgeSite onOneHill(String type, Line line) {
    BridgeSite site = site(type, line, false);
    if (type.equals("std_bored") || type.equals("ringed")) {
      site.ground = (x, _) -> x >= 12 && x <= 28 ? 90 : 64;
    }
    return site;
  }

  private static void bothShapes(String type, boolean buried) {
    for (Line line : SLIGHT) {
      BridgeSite site = built(site(type, line, buried), line, SQUARE);
      for (boolean near : new boolean[] {true, false}) {
        List<Position> face = portal(site, line, near);
        assertEquals(1, face.stream().mapToLong(line::major).distinct().count(), line + " " + face);
      }
    }
    for (Line line : STEEP) {
      BridgeSite site = built(site(type, line, buried), line, EVEN);
      for (boolean near : new boolean[] {true, false}) {
        List<Position> face = portal(site, line, near);
        assertEven(line, face);
        assertFramed(site, face);
      }
    }
  }

  /// Beside its opening, too, a frame is of the portal's block.
  private static void assertFramed(BridgeSite site, List<Position> face) {
    for (Position column : face) {
      for (long y = 65; y <= 67; y++) {
        var at = new Position(column.x(), y, column.z());
        String block = site.now(at).block();
        assertTrue(
            block.equals("test:portal") || block.equals("minecraft:air"), at + " is " + block);
      }
    }
  }

  /// A frame in the plane square to the line, which a face flat along an axis is not.
  private static void assertEven(Line line, List<Position> face) {
    var along = face.stream().mapToDouble(line::along).summaryStatistics();
    assertTrue(along.getMax() - along.getMin() <= 2.5, line + " " + face);
    assertTrue(face.stream().mapToLong(line::major).distinct().count() > 2, line + " " + face);
    var apart = new HashSet<>(face);
    var next = new ArrayDeque<>(List.of(face.getFirst()));
    apart.remove(face.getFirst());
    while (!next.isEmpty()) {
      for (Position by : beside(next.remove())) {
        if (apart.remove(by)) {
          next.add(by);
        }
      }
    }
    assertEquals(Set.of(), apart, line + " columns that touch the others at a corner alone");
  }

  private static BridgeSite built(BridgeSite site, Line line, String shape) {
    Solution solution = TunnelPortalSolveTest.solved(site);
    for (String mouth : List.of("near", "far")) {
      assertTrue(
          solution.summary().contains("The " + mouth + " mouth is on a slant and " + shape),
          line + " " + solution.summary());
    }
    site.build(TunnelPortalSolveTest.accept(site, solution));
    TunnelPortalSolveTest.cut(site, TunnelPortalSolveTest.formation(solution));
    assertClear(site, line);
    assertClosed(site, line);
    assertHeld(site, line);
    return site;
  }

  /// The columns of the portal's block at one end.
  private static List<Position> portal(BridgeSite site, Line line, boolean near) {
    var columns = new HashSet<Position>();
    site.changes()
        .forEach((at, block) -> {
          if (block.equals("test:portal") && line.along(at) < line.length() / 2 == near) {
            columns.add(new Position(at.x(), 0, at.z()));
          }
        });
    assertTrue(!columns.isEmpty(), "no portal at " + (near ? "the near end" : "the far end"));
    return new ArrayList<>(columns);
  }

  /// The road is open over its width, from one end of the line to the other.
  private static void assertClear(BridgeSite site, Line line) {
    for (double along = 0; along <= line.length(); along += 0.25) {
      for (double aside = -1.5; aside <= 1.5; aside += 0.25) {
        for (long y = 65; y <= 67; y++) {
          Position at = line.point(along, aside, y);
          assertEquals("minecraft:air", site.now(at).block(), line + " " + at);
        }
      }
    }
  }

  /// Each column of the clear width that is right behind a column of a face has a block over it, in
  /// the heights above a clear height of 7. The flood of [#assertClosed] starts further in.
  private static void assertRoofedBehindTheFaces(BridgeSite site, Line line, long width) {
    long alongX = line.to().x() - line.from().x();
    long alongZ = line.to().z() - line.from().z();
    boolean mostlyX = Math.abs(alongX) >= Math.abs(alongZ);
    for (boolean near : new boolean[] {true, false}) {
      long inward = near ? 1 : -1;
      var behind =
          portal(site, line, near).stream()
              .map(face ->
                  new Position(
                      face.x() + (mostlyX ? inward * Long.signum(alongX) : 0),
                      0,
                      face.z() + (mostlyX ? 0 : inward * Long.signum(alongZ))))
              .filter(at -> line.aside(at) >= -((width - 1) / 2) - 0.5)
              .filter(at -> line.aside(at) <= width / 2 + 0.5)
              .toList();
      assertTrue(!behind.isEmpty(), line.toString());
      for (Position at : behind) {
        assertTrue(
            LongStream.rangeClosed(72, 80)
                .mapToObj(y -> new Position(at.x(), y, at.z()))
                .anyMatch(block -> site.now(block).block().startsWith("test:")),
            line + " no roof at " + at);
      }
    }
  }

  /// No air in the bore touches the ground, up to two blocks behind each face.
  private static void assertClosed(BridgeSite site, Line line) {
    double first = portal(site, line, true).stream().mapToDouble(line::along).max().orElseThrow();
    double last = portal(site, line, false).stream().mapToDouble(line::along).min().orElseThrow();
    var seen = new HashSet<Position>();
    var next = new ArrayDeque<>(List.of(line.point(line.length() / 2, 0, 66)));
    while (!next.isEmpty()) {
      Position at = next.remove();
      for (Position beside : beside(at)) {
        String block = site.now(beside).block();
        double along = line.along(beside);
        if (along < first + 1 || along > last - 1 || beside.y() < 65) {
          continue;
        }
        if (block.equals("minecraft:air")) {
          assertTrue(seen.size() < 20_000, line + " the bore is open at " + beside);
          if (seen.add(beside)) {
            next.add(beside);
          }
        } else {
          assertTrue(block.startsWith("test:"), line + " " + block + " shows at " + beside);
        }
      }
    }
    assertTrue(seen.size() > 100, line + " " + seen.size());
  }

  /// Every block of the tunnel reaches the ground through blocks that share a side.
  private static void assertHeld(BridgeSite site, Line line) {
    Set<Position> loose = new HashSet<>();
    site.changes()
        .forEach((at, block) -> {
          if (block.startsWith("test:")) {
            loose.add(at);
          }
        });
    var next = new ArrayDeque<Position>();
    for (Position at : loose) {
      if (beside(at).stream()
          .anyMatch(by -> !loose.contains(by) && !site.now(by).block().equals("minecraft:air"))) {
        next.add(at);
      }
    }
    next.forEach(loose::remove);
    while (!next.isEmpty()) {
      for (Position by : beside(next.remove())) {
        if (loose.remove(by)) {
          next.add(by);
        }
      }
    }
    assertEquals(Set.of(), loose, line.toString());
  }

  private static List<Position> beside(Position at) {
    return List.of(
        new Position(at.x() - 1, at.y(), at.z()),
        new Position(at.x() + 1, at.y(), at.z()),
        new Position(at.x(), at.y() - 1, at.z()),
        new Position(at.x(), at.y() + 1, at.z()),
        new Position(at.x(), at.y(), at.z() - 1),
        new Position(at.x(), at.y(), at.z() + 1));
  }
}
