package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.DesignEdit;
import org.assemblyengine.authoring.api.DesignRow;
import org.assemblyengine.authoring.api.DesignValue;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.RoleName;
import org.assemblyengine.extension.api.Scope;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Tunnel;

/// Compare a road's trial with a tunnel of the same type, kit, host and ground on the same site.
final class TypeTunnelTest {
  private static final Position HEADWALL = new Position(10, 68, 5);
  private static final Position ABOVE_ROOF = new Position(10, 74, -3);
  private static final TypeRoles ROLES =
      new TypeRoles(
          StructureRoles.BODY, StructureRoles.SURFACE, StructureRoles.EDGE, StructureRoles.FIXTURE);

  private static BridgeSite site(String type) {
    var site = new BridgeSite();
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.road.put("width", 5L);
    site.bridge.put("carries", "road");
    site.bridge.put("type", type);
    site.ground = (_, _) -> 90;
    return site;
  }

  private static TypeTunnel.Question question(BridgeSite site, Problem host, Set<Position> held) {
    var design = site.problem();
    var line = StructureLine.read(design);
    var type =
        StructureType.read(
            host, new Name((String) site.bridge.get("type")), StructureType.Kind.TUNNEL);
    var kit = host.element().kitOrDefault(StructureMembers.KIT);
    var crossings =
        StructureCrossings.read(design, Tunnel.CROSSES, line, "").stream()
            .map(below -> new TypeTunnel.Crossing(below, Optional.of(Set.of())))
            .toList();
    return new TypeTunnel.Question(
        type, line, kit, host.world(), held, crossings, (long) site.road.get("width"), ROLES);
  }

  /// Starts at the host, without letting the tunnel reader reject the range first.
  private static TypeTunnel.Answer proposed(BridgeSite site, int from, int to) {
    var host = site.hostProblem();
    var road = Host.read(host, host.element());
    var line = TunnelPortals.along(road.line(), from, to);
    var type =
        StructureType.read(
            host, new Name((String) site.bridge.get("type")), StructureType.Kind.TUNNEL);
    var kit = host.element().kitOrDefault(StructureMembers.KIT);
    return TypeTunnel.check(
        host,
        new TypeTunnel.Question(
            type, line, kit, host.world(), Set.of(), List.of(), road.width(), ROLES));
  }

  private static TypeTunnel.Answer trial(BridgeSite site, Set<Position> held) {
    var host = site.hostProblem();
    return TypeTunnel.check(host, question(site, host, held));
  }

  /// The road above the near end has a solved file, but the host sees only the captured hill.
  private static BridgeSite unbuiltCrossing(Position at, Part beside) {
    var site = overhead(11, 82);
    site.bridge.put("type", "std_bored");
    site.ground = (x, _) -> x < 10 ? 64 : 90;
    var inputs = new SolvedInputs(new Name("lane"), SolvedExample.digest(1));
    var cells = List.of(new SolvedCell(at, null, beside));
    site.laneFiles.put("solved", SolvedWriter.write(1, inputs, null, null, cells));
    return site;
  }

  /// The caller shows the off-deck block in its snapshot without changing the captured world.
  private static TypeTunnel.Answer showing(BridgeSite site, Position at, Part beside) {
    var host = site.hostProblem();
    var before = new Reread.Shown(host.world(), Map.of(at, beside.content()));
    return TypeTunnel.check(host, withWorld(question(site, host, Set.of()), before));
  }

  @Test
  void showingTheUnbuiltWallOrWaterBesideTheDeckAgreesWithTheTunnelSolve() {
    var wall = unbuiltCrossing(HEADWALL, SolvedExample.BEAM);
    var water = water();
    var wet = unbuiltCrossing(ABOVE_ROOF, water);

    var blocked = showing(wall, HEADWALL, SolvedExample.BEAM);
    var shifted = showing(wet, ABOVE_ROOF, water);
    var stopped =
        assertInstanceOf(
            Stopped.class,
            new StructureSolver(Tunnel.KIND, TunnelStructure::read).solve(wall.problem(), null));
    var solution = solve(wet);

    var refused = assertInstanceOf(TypeTunnel.Refused.class, blocked);
    assertEquals(stopped.stops().getFirst().reason().replace("arch", "tunnel"), refused.reason());
    assertEquals(10, refused.station());
    assertTrue(refused.reason().contains("minecraft:stone_bricks"), refused.reason());
    var fit = assertInstanceOf(TypeTunnel.Fits.class, shifted);
    assertEquals(11, fit.first(), solution.summary());
    assertTrue(solution.summary().contains("near portal stands at station 11"), solution.summary());
    assertTrue(fit.clear().containsAll(opening(solution)));
  }

  @Test
  void omittingTheUnbuiltWallOrWaterBesideTheDeckMissesTheStopOrTheShiftedEnd() {
    var wall = unbuiltCrossing(HEADWALL, SolvedExample.BEAM);
    var wet = unbuiltCrossing(ABOVE_ROOF, water());

    var blocked = trial(wall, Set.of());
    var shifted = trial(wet, Set.of());
    var result =
        new StructureSolver(Tunnel.KIND, TunnelStructure::read).solve(wall.problem(), null);
    var solution = solve(wet);

    assertEquals(10, assertInstanceOf(TypeTunnel.Fits.class, blocked).first());
    var stopped = assertInstanceOf(Stopped.class, result);
    assertTrue(stopped.summary().contains("minecraft:stone_bricks"), stopped.summary());
    assertEquals(10, assertInstanceOf(TypeTunnel.Fits.class, shifted).first());
    assertTrue(solution.summary().contains("near portal stands at station 11"), solution.summary());
  }

  @Test
  void aTrialAgreesWithTheSolveAtASlantedMouth() {
    for (String type : List.of("std_bored", "std_covered")) {
      agrees(slanted(type, 13), "gets a square face.");
      agrees(slanted(type, 20), "gets a frame of even width.");
    }
  }

  @Test
  void aTrialAgreesWithTheSolveWhereASquareFaceHasNoRoom() {
    for (String type : List.of("std_bored", "std_covered")) {
      BridgeSite open = slanted(type, 13);
      BridgeSite built = slanted(type, 13);
      built.build(TunnelPortalSolveTest.accept(built, solve(built)));
      // The near face, and what it reaches furthest on the side that the road runs away from.
      var face =
          built.changes().entrySet().stream()
              .filter(one -> one.getValue().equals("test:portal") && one.getKey().x() < 20)
              .map(Map.Entry::getKey)
              .toList();
      long edge = face.stream().mapToLong(Position::z).min().orElseThrow();
      long flat = face.getFirst().x();
      BridgeSite site = slanted(type, 13);
      var kept = new Box(new Position(flat, 60, edge), new Position(flat, 80, edge));
      site.protections.add(kept);
      site.newProtections.add(kept);

      var clear =
          agrees(
              site,
              "The near mouth is on a slant and gets a frame of even width, since a square face"
                  + " would reach into a protected box.");
      // The trial sees the box too: without it, it keeps the cells of a square face clear.
      var square = assertInstanceOf(TypeTunnel.Fits.class, trial(open, Set.of()));
      assertNotEquals(square.clear(), clear, type);
    }
  }

  /// A road that climbs away from the x axis, over ground that is high between x 12 and 28 for a
  /// bored tunnel.
  private static BridgeSite slanted(String type, long aside) {
    BridgeSite site = site(type);
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, aside)));
    site.ground = type.equals("std_bored") ? (x, _) -> x >= 12 && x <= 28 ? 90 : 64 : (_, _) -> 64;
    return site;
  }

  /// The trial keeps clear what the solve keeps open and the way in, which follows the face: no
  /// block of the built tunnel is in it, and the road is in it over its width through both faces.
  private static Set<Position> agrees(BridgeSite site, String told) {
    var solution = solve(site);
    assertTrue(solution.summary().contains(told), solution.summary());
    var fit = assertInstanceOf(TypeTunnel.Fits.class, trial(site, Set.of()));
    assertTrue(fit.clear().containsAll(opening(solution)), solution.summary());

    site.build(TunnelPortalSolveTest.accept(site, solution));
    long aside = ((Position) ((List<?>) site.road.get("line")).getLast()).z();
    double length = Math.hypot(40, aside);
    var portal = new ArrayList<Double>();
    site.changes()
        .forEach((at, block) -> {
          if (block.startsWith("test:")) {
            assertFalse(fit.clear().contains(at), block + " " + at);
          }
          if (block.equals("test:portal")) {
            portal.add((at.x() * 40 + at.z() * aside) / length);
          }
        });
    // A block out of each face, and no further than the ends of the line.
    double from = Math.max(0, Collections.min(portal) - 1);
    double to = Math.min(length, Collections.max(portal) + 1);
    for (double along = from; along <= to; along += 0.25) {
      for (double right = -1.5; right <= 1.5; right += 0.25) {
        for (long y = 65; y <= 67; y++) {
          var at =
              new Position(
                  Math.round((along * 40 - right * aside) / length),
                  y,
                  Math.round((along * aside + right * 40) / length));
          assertTrue(fit.clear().contains(at), solution.summary() + " " + at);
        }
      }
    }
    return fit.clear();
  }

  private static Part water() {
    return Part.of(SolvedExample.BEAM.role(), "water", new BlockState("minecraft:water", Map.of()));
  }

  private static Solution solve(BridgeSite site) {
    return assertInstanceOf(
        Solution.class,
        new StructureSolver(Tunnel.KIND, TunnelStructure::read).solve(site.problem(), null));
  }

  private static void refused(BridgeSite site, Set<Position> held, int station) {
    var answer = assertInstanceOf(TypeTunnel.Refused.class, trial(site, held));
    var stop =
        assertInstanceOf(
            Stopped.class,
            new StructureSolver(Tunnel.KIND, TunnelStructure::read).solve(site.problem(), null));
    assertEquals(stop.stops().getFirst().reason().replace("arch", "tunnel"), answer.reason());
    assertEquals(station, answer.station(), answer.reason());
  }

  /// The cells of the opening that the real tunnel holds empty in its formation.
  private static Set<Position> opening(Solution solution) {
    var cells = new HashSet<Position>();
    var formation = Formation.decode(solution.others().getFirst().data());
    for (var claim : formation.claims()) {
      if (claim.keptOpen()) {
        for (int y = claim.fromY(); y <= claim.toY(); y++) {
          cells.add(new Position(claim.x(), y, claim.z()));
        }
      }
    }
    return cells;
  }

  /// The first station lies inside the bounding box of the last leg, far from that leg.
  private static List<Position> returningLine(long end) {
    return List.of(
        new Position(15, 64, 20),
        new Position(0, 64, 20),
        new Position(0, 64, 0),
        new Position(10, 64, 0),
        new Position(40, end, 20));
  }

  @Test
  void aGradeNamesTheStartOfTheSteepLegEvenWhenItsBoxIncludesAnEarlierLeg() {
    var site = site("std_bored");
    site.road.put("line", returningLine(74));
    var answer = assertInstanceOf(TypeTunnel.Refused.class, proposed(site, 0, 95));
    assertEquals(45, answer.station(), answer.reason());
    assertTrue(answer.reason().contains("climbs 1 in 5 from station 45"), answer.reason());
  }

  @Test
  void aVoidNamesItsOwnStartEvenWhenItsBoxIncludesAnEarlierLeg() {
    var site = site("short_bore");
    site.road.put("line", returningLine(64));
    site.types += shortBore();
    var host = site.hostProblem();
    var stations = Host.read(host, host.element()).line().stations();
    for (Position at : stations.subList(45, stations.size())) {
      site.blocks.put(new Position(at.x(), 66, at.z()), "minecraft:air");
    }
    refused(site, Set.of(), 45);
  }

  @Test
  void onlyTheWrittenLegsInsideTheStretchCountForTheDefaultGrade() {
    var site = site("std_bored");
    site.road.put(
        "line", List.of(new Position(0, 64, 0), new Position(20, 64, 0), new Position(40, 68, 0)));
    var refused = assertInstanceOf(TypeTunnel.Refused.class, proposed(site, 12, 21));
    assertEquals(20, refused.station());
    assertTrue(refused.reason().contains("climbs 1 in 5 from station 20"), refused.reason());
    site.bridge.put("from", 12L);
    site.bridge.put("to", 21L);
    var stop =
        assertInstanceOf(
            Stopped.class,
            new StructureSolver(Tunnel.KIND, TunnelStructure::read).solve(site.problem(), null));
    assertEquals(stop.stops().getFirst().reason().replace("arch", "tunnel"), refused.reason());

    site.bridge.put("to", 20L);
    var level = proposed(site, 12, 20);
    var fit = assertInstanceOf(TypeTunnel.Fits.class, level, level::toString);
    assertEquals(20, fit.last());
    assertTrue(fit.clear().containsAll(opening(solve(site))));
  }

  @Test
  void aWrittenGradeCanAdmitAClimbOrRequireLevelGround() {
    var site = site("std_bored");
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 72, 0)));
    site.bridge.put("max_grade", new Rational(1, 5));
    var host = site.hostProblem();
    var question = question(site, host, Set.of());
    var admitted = question.withMaxGrade(new Rational(1, 5)).guardingBore();
    var answer = TypeTunnel.check(host, admitted);
    var fit = assertInstanceOf(TypeTunnel.Fits.class, answer, answer::toString);
    assertEquals(opening(solve(site)), fit.clear());
    assertEquals(new Rational(1, 5), admitted.maxGrade());
    var level = TypeTunnel.check(host, admitted.withMaxGrade(new Rational(0, 1)));
    assertTrue(
        assertInstanceOf(TypeTunnel.Refused.class, level).reason().contains("allows no climb"));
    var negative = TypeTunnel.check(host, question.withMaxGrade(new Rational(-1, 5)));
    assertTrue(assertInstanceOf(TypeTunnel.Refused.class, negative).reason().contains("below 0"));
  }

  @Test
  void aReversedOrSingleStationStretchStopsBeforeLayout() {
    var site = site("std_bored");
    var reversed = assertInstanceOf(TypeTunnel.Refused.class, proposed(site, 20, 12));
    assertTrue(reversed.reason().contains("is past its to"), reversed.reason());
    var single = assertInstanceOf(TypeTunnel.Refused.class, proposed(site, 20, 20));
    assertTrue(single.reason().contains("at least two stations"), single.reason());
    assertEquals(20, single.station());
    assertInstanceOf(TypeTunnel.Refused.class, proposed(site, -1, 20));
    assertInstanceOf(TypeTunnel.Refused.class, proposed(site, 20, 41));
  }

  @Test
  void aWiderBoreCannotGiveTheHostBlocksOutsideItsDeck() {
    var site = site("wide");
    site.types +=
        """

        tunnel_type wide {
          method = bored
          clear_width = 7
          clear_height = 7
          lining = [ { part = lining }, { part = lining where = roof }, { part = invert where = floor } ]
        }
        """;
    for (long height : List.of(65L, 70L)) {
      var at = new Position(20, height, 3);
      site.blocks.put(at, "minecraft:bricks");
      refused(site, Set.of(at), 20);
      site.blocks.clear();
      var fit = assertInstanceOf(TypeTunnel.Fits.class, trial(site, Set.of(at)));
      assertTrue(fit.clear().contains(at));
    }
  }

  private static String shortBore() {
    return """

    tunnel_type short_bore {
      clear_height = 7
      max_void = 4
      lining = [ { part = lining }, { part = lining where = roof } ]
    }
    """;
  }

  @Test
  void aVoidOnAReturningLineReportsItsFirstStation() {
    var site = site("short_bore");
    site.road.put("line", List.of(new Position(40, 64, 0), new Position(0, 64, 0)));
    site.types += shortBore();
    for (int x = 26; x <= 30; x++) {
      site.blocks.put(new Position(x, 66, 0), "minecraft:air");
    }
    refused(site, Set.of(), 10);
  }

  @Test
  void theSitesExtraNaturalSettingAppliesToTheTunnelThroughTheHostProblem() {
    var site = site("std_bored");
    site.blocks.put(new Position(20, 65, 0), "minecraft:bricks");
    refused(site, Set.of(), 20);

    site.extraNatural.add("minecraft:bricks");
    var fit = assertInstanceOf(TypeTunnel.Fits.class, trial(site, Set.of()));
    assertEquals(opening(solve(site)), fit.clear());
  }

  private static TypeTunnel.Question withWorld(TypeTunnel.Question original, SnapshotWorld before) {
    return new TypeTunnel.Question(
        original.type(),
        original.stretch(),
        original.kit(),
        before,
        original.carriedCells(),
        original.crossings(),
        original.width(),
        original.roles());
  }

  @Test
  void aFittedWorldTakesPrecedenceOverTheHostsSnapshot() {
    var site = site("std_bored");
    var host = site.hostProblem();
    var original = question(site, host, Set.of());
    var at = new Position(20, 65, 0);
    var fitted = new Reread(host, Map.of(at, new BlockState("minecraft:bricks", Map.of())));
    var question = withWorld(original, fitted.world());
    var refused = assertInstanceOf(TypeTunnel.Refused.class, TypeTunnel.check(host, question));
    assertEquals(20, refused.station());
    assertTrue(refused.reason().contains("minecraft:bricks"));
    assertInstanceOf(TypeTunnel.Fits.class, TypeTunnel.check(host, original));
  }

  @Test
  void aBoredTunnelUsesTheWholeRoofAndLeavesTheHostsFilesAlone() {
    var site = site("std_bored");
    site.roadFiles.put("solved", ByteBuffer.wrap(new byte[] {1}));
    site.protections.add(site.bounds);
    var fit = assertInstanceOf(TypeTunnel.Fits.class, trial(site, Set.of()));

    assertEquals(0, fit.first());
    assertEquals(40, fit.last());
    assertEquals(41 * 7 * 5, fit.clear().size());
    assertEquals(Set.of(), fit.allows());
    assertTrue(site.read.contains(new Position(20, 74, 3)));
    assertTrue(site.asked.isEmpty());
    assertTrue(site.stores.isEmpty());
    assertTrue(site.files.isEmpty());

    site.protections.clear();
    assertEquals(opening(solve(site)), fit.clear());
  }

  @Test
  void aThinRoofStopsAtAWholeLineStationInsideTheWrittenStretch() {
    var site = site("std_bored");
    site.bridge.put("from", 12L);
    site.bridge.put("to", 36L);
    site.ground = (x, _) -> x == 28 ? 74 : 90;
    refused(site, Set.of(), 28);
    assertTrue(site.read.contains(new Position(28, 75, 0)));
  }

  @Test
  void aCutAtEachEndLeavesTheEffectiveEndsInsideTheRequestedRange() {
    var site = site("std_bored");
    site.ground = (x, _) -> x < 10 || x > 30 ? 64 : 90;
    var fit = assertInstanceOf(TypeTunnel.Fits.class, trial(site, Set.of()));
    var solution = solve(site);
    assertEquals(10, fit.first());
    assertEquals(30, fit.last());
    assertTrue(solution.summary().contains("21 blocks long."));
    assertTrue(fit.clear().containsAll(opening(solution)));
    assertTrue(fit.clear().contains(new Position(9, 65, 0)));
    assertTrue(fit.clear().contains(new Position(31, 65, 0)));
  }

  @Test
  void aCoveredTunnelCanAskForTheGroundThatABoredOneLacks() {
    var site = site("std_covered");
    site.ground = (_, _) -> 64;
    var fit = assertInstanceOf(TypeTunnel.Fits.class, trial(site, Set.of()));
    assertEquals(0, fit.first());
    assertEquals(40, fit.last());
    assertTrue(fit.clear().containsAll(opening(solve(site))));
  }

  @Test
  void aRaisedWalkAndAStepStayWithTheHostButABuildBesideThemStops() throws IOException {
    var site = site("std_bored");
    var walk = new Position(20, 65, -2);
    var step = new Position(20, 65, 0);
    var held = Set.of(walk, step);
    var stone = new BlockState("minecraft:stone", Map.of());
    var bytes = new ByteArrayOutputStream();
    Formation.builder().hold(20, -2, 65, 65, stone).hold(20, 0, 65, 65, stone).writeTo(bytes);
    site.roadFiles.put("formation", ByteBuffer.wrap(bytes.toByteArray()));

    var fit = assertInstanceOf(TypeTunnel.Fits.class, trial(site, held));
    assertFalse(fit.clear().contains(walk));
    assertFalse(fit.clear().contains(step));
    assertEquals(opening(solve(site)), fit.clear());

    site.blocks.put(new Position(20, 65, 1), "minecraft:bricks");
    refused(site, held, 20);
  }

  @Test
  void headroomIsMeasuredAboveTheHighestHeldBlock() throws IOException {
    var site = site("std_bored");
    var sign = new Position(20, 70, 0);
    var bytes = new ByteArrayOutputStream();
    Formation.builder()
        .hold(20, 0, 70, 70, new BlockState("minecraft:stone", Map.of()))
        .writeTo(bytes);
    site.roadFiles.put("formation", ByteBuffer.wrap(bytes.toByteArray()));
    refused(site, Set.of(sign), 20);
  }

  @Test
  void theProposedWidthAndNewProtectionDecideTheLining() {
    var site = site("std_bored");
    var host = site.hostProblem();
    var question = question(site, host, Set.of());
    var wider =
        new TypeTunnel.Question(
            question.type(),
            question.stretch(),
            question.kit(),
            question.before(),
            question.carriedCells(),
            question.crossings(),
            7,
            ROLES);
    var fit = assertInstanceOf(TypeTunnel.Fits.class, TypeTunnel.check(host, wider));
    assertTrue(fit.clear().contains(new Position(20, 65, 3)));

    var lining = new Position(20, 65, 4);
    site.newProtections.add(new Box(lining, lining));
    assertInstanceOf(TypeTunnel.Refused.class, TypeTunnel.check(host, wider));
    assertInstanceOf(TypeTunnel.Fits.class, TypeTunnel.check(host, question));
  }

  @Test
  void onlyAnExplicitBoreGuardReadsBuildersAndAllowsTheHostAndTheCrossing() {
    var site = site("std_bored");
    site.lane.put("line", List.of(new Position(30, 82, -20), new Position(30, 82, 20)));
    site.lane.put("width", 1L);
    site.bridge.put("crosses", List.of("lane"));
    site.builders.put(new Position(20, 68, 3), new Builder(new Name("lamp"), false));
    site.builders.put(new Position(20, 68, 4), new Builder(new Name("beyond"), false));
    var host = site.hostProblem();
    var question = question(site, host, Set.of());
    var plain = assertInstanceOf(TypeTunnel.Fits.class, TypeTunnel.check(host, question));
    assertEquals(Set.of(), plain.allows());
    assertTrue(site.asked.isEmpty());

    var guarded =
        assertInstanceOf(TypeTunnel.Fits.class, TypeTunnel.check(host, question.guardingBore()));
    site.bridge.put("guard", 0);
    var guard = assertInstanceOf(DesignEdit.GuardBox.class, solve(site).edits().getFirst());
    assertEquals(Set.copyOf(guard.allows()), guarded.allows());
    assertEquals(Set.of(new Name("road"), new Name("lane"), new Name("lamp")), guarded.allows());
  }

  /// The host cannot read the element overhead. The fixture supplies its surface and ground
  /// separately, as a host with access to its own design would.
  private static TypeTunnel.Answer crossing(BridgeSite site, Optional<Set<Position>> ground) {
    var host = site.hostProblem();
    var original = question(site, host, Set.of());
    var below = original.crossings().getFirst().below();
    var crossing = new TypeTunnel.Crossing(below, ground);
    return TypeTunnel.check(
        host,
        new TypeTunnel.Question(
            original.type(),
            original.stretch(),
            original.kit(),
            original.before(),
            original.carriedCells(),
            List.of(crossing),
            original.width(),
            original.roles()));
  }

  private static BridgeSite overhead(long x, long y) {
    var site = site("std_covered");
    site.ground = (_, _) -> 73;
    site.lane.put("line", List.of(new Position(x, y, -20), new Position(x, y, 20)));
    site.lane.put("width", 1L);
    site.bridge.put("crosses", List.of("lane"));
    return site;
  }

  private static void standing(BridgeSite site, Set<Position> columns, int top) throws IOException {
    var formation = Formation.builder();
    for (Position column : columns) {
      formation.column(Math.toIntExact(column.x()), Math.toIntExact(column.z()), top, 9);
    }
    var bytes = new ByteArrayOutputStream();
    formation.writeTo(bytes);
    site.laneFiles.put("formation", ByteBuffer.wrap(bytes.toByteArray()));
  }

  private static void sameRefusal(BridgeSite site, Optional<Set<Position>> ground, int station) {
    var answer = assertInstanceOf(TypeTunnel.Refused.class, crossing(site, ground));
    var stopped =
        assertInstanceOf(
            Stopped.class,
            new StructureSolver(Tunnel.KIND, TunnelStructure::read).solve(site.problem(), null));
    assertEquals(stopped.stops().getFirst().reason().replace("arch", "tunnel"), answer.reason());
    assertEquals(station, answer.station());
  }

  @Test
  void standingGroundMakesUpTheCoverWhereABridgeOrAMissingFormationCannot() throws IOException {
    var site = overhead(30, 75);
    var columns = new LinkedHashSet<Position>();
    for (int z = -20; z <= 20; z++) {
      columns.add(new Position(30, 0, z));
    }
    standing(site, columns, 74);
    var fit = assertInstanceOf(TypeTunnel.Fits.class, crossing(site, Optional.of(columns)));
    var solution = solve(site);
    assertEquals(opening(solution), fit.clear());
    var rows =
        TunnelCoverTest.formation(solution).rows().stream().filter(row -> row.x() == 30).toList();
    assertEquals(7, rows.size());
    assertTrue(rows.stream().allMatch(row -> row.topY() == 74 && row.faceMask() == 0));

    columns.remove(new Position(30, 0, 0));
    standing(site, columns, 74);
    sameRefusal(site, Optional.of(columns), 30);
    standing(site, Set.of(), 74);
    sameRefusal(site, Optional.of(Set.of()), 30);
    site.laneFiles.clear();
    sameRefusal(site, Optional.of(Set.of()), 30);
    site.laneFiles.put("formation", ByteBuffer.wrap(new byte[] {1}));
    sameRefusal(site, Optional.of(Set.of()), 30);
  }

  @Test
  void aBoredRoofKeepsItsOpeningUnderStandingGroundAndUnderABridge() throws IOException {
    var site = overhead(30, 82);
    site.bridge.put("type", "std_bored");
    site.ground = (_, _) -> 90;
    var columns = Set.of(new Position(30, 0, 0));
    standing(site, columns, 81);
    var fit = assertInstanceOf(TypeTunnel.Fits.class, crossing(site, Optional.of(columns)));
    var solution = solve(site);
    assertEquals(opening(solution), fit.clear());
    var rows = TunnelCoverTest.formation(solution).rows();
    assertEquals(1, rows.size());
    assertEquals(81, rows.getFirst().topY());

    site.laneFiles.clear();
    var bridge = assertInstanceOf(TypeTunnel.Fits.class, crossing(site, Optional.of(Set.of())));
    var underBridge = solve(site);
    assertEquals(opening(underBridge), bridge.clear());
    assertTrue(TunnelCoverTest.formation(underBridge).rows().isEmpty());
  }

  @Test
  void aMixedCrossingAsksForGroundOnlyUnderItsStandingColumns() throws IOException {
    var site = overhead(30, 78);
    var columns = Set.of(new Position(30, 0, 0), new Position(30, 0, 2));
    standing(site, columns, 77);
    var fit = assertInstanceOf(TypeTunnel.Fits.class, crossing(site, Optional.of(columns)));
    var solution = solve(site);
    assertEquals(opening(solution), fit.clear());
    var rows =
        TunnelCoverTest.formation(solution).rows().stream().filter(row -> row.x() == 30).toList();
    assertEquals(7, rows.size());
    for (var row : rows) {
      assertEquals(columns.contains(new Position(30, 0, row.z())) ? 77 : 75, row.topY());
    }
  }

  @Test
  void aColumnOfASelfCrossingCountsForBothHeights() throws IOException {
    var site = overhead(30, 78);
    site.lane.put(
        "line",
        List.of(
            new Position(30, 78, -20),
            new Position(30, 78, 20),
            new Position(50, 86, 20),
            new Position(50, 86, 0),
            new Position(10, 86, 0)));
    var columns = Set.of(new Position(30, 0, 0));
    standing(site, columns, 77);
    var road =
        StructureCrossings.read(
                site.problem(), Tunnel.CROSSES, StructureLine.read(site.problem()), "")
            .getFirst();
    var expected = Set.of(new Position(30, 78, 0), new Position(30, 86, 0));
    assertEquals(expected, StructureCrossings.onGround(site.problem(), List.of(road)));
    var actual = new HashSet<Position>();
    StructureCrossings.addStanding(actual, road, columns);
    assertEquals(expected, actual);
    var fit = assertInstanceOf(TypeTunnel.Fits.class, crossing(site, Optional.of(columns)));
    assertEquals(opening(solve(site)), fit.clear());
  }

  private static BridgeSite repeatedColumn() {
    var site = overhead(6, 82);
    site.road.put(
        "line",
        List.of(
            new Position(6, 64, 2),
            new Position(6, 64, 10),
            new Position(2, 64, 10),
            new Position(2, 64, 6),
            new Position(6, 64, 6),
            new Position(31, 65, 6)));
    site.road.put("radius", List.of(1L, 1L, 1L, 0L));
    site.road.put("width", 3L);
    site.bridge.put("from", 24L);
    site.bridge.put("to", 45L);
    site.lane.put("line", List.of(new Position(6, 82, 6), new Position(6, 82, 20)));
    return site;
  }

  @Test
  void theTrialFindsThePassThatLeadsToTheMouth() {
    var site = repeatedColumn();
    site.bridge.put("type", "thin");
    site.types +=
        """

        tunnel_type thin {
          method = covered
          clear_height = 7
          portal_form = flush
          lining = [ { part = lining } ]
        }
        """;
    var answer = assertInstanceOf(TypeTunnel.Refused.class, crossing(site, Optional.empty()));
    assertEquals(20, answer.station(), answer.reason());
    assertTrue(answer.reason().contains("lane stands on its own ground"), answer.reason());
  }

  @Test
  void aWideLiningDoesNotExtendTheWayInToAnEarlierPassThroughTheSameColumn() {
    var site = repeatedColumn();
    site.bridge.put("type", "thick");
    site.types +=
        """

        tunnel_type thick {
          method = covered
          clear_height = 7
          portal_form = flush
          lining = [
            { part = lining },
            { part = lining where = walls }, { part = lining where = walls },
            { part = lining where = walls }, { part = lining where = walls },
            { part = lining where = walls }, { part = lining where = walls },
            { part = lining where = walls }
          ]
        }
        """;
    var host = site.hostProblem();
    var stations = Host.read(host, host.element()).line().stations();
    assertEquals(stations.get(4), stations.get(20));

    // The tight bend cannot carry all eight layers. Lay the actual clear-space sweep alone
    // and give the survey the outer offsets that the eight layers would have at the mouth.
    var input = question(site, host, Set.of());
    var below = input.crossings().getFirst().below();
    var unknown = new TypeTunnel.Crossing(below, Optional.empty());
    var question =
        new TypeTunnel.Question(
            input.type(),
            input.stretch(),
            input.kit(),
            input.before(),
            input.carriedCells(),
            List.of(unknown),
            input.width(),
            input.roles());
    var trial = TunnelProblem.of(host, question);
    var tunnel = TunnelStructure.trial(trial, question, input.before());
    var context = new StructureContext(trial, input.before(), NaturalGround.read(trial), tunnel);
    var request =
        new TypeRequest(
            input.stretch(),
            host::lower,
            input.kit(),
            Ground.level(90),
            ROLES,
            TypeDeck.carried(3, 1));
    var layout =
        TunnelLayout.of(
            new Frame(input.type().spec(), request), new TunnelEnds(true, false), TunnelRoom.OPEN);
    var way = layout.way(-1, new HashSet<>(layout.space()));
    assertEquals(new StretchEnds.Stations(20, 23), way.stations());
    assertTrue(way.cells().contains(new Position(6, 65, 6)));
    var mouth =
        new TunnelMouth(24, -1, -9, 9, -9, 9, 8, Set.of(), Optional.of(way), Optional.empty());
    var survey =
        new TunnelSurvey(
            context,
            input.stretch(),
            null,
            List.of(below),
            List.of(),
            new Lowered(Map.of(), Map.of()));
    var refusal = assertThrows(Refusal.class, () -> survey.onGround(trial, List.of(mouth)));
    var stop = refusal.stopped().stops().getFirst();
    assertEquals(20, trial.stations().get(stop), stop.reason());
    assertTrue(stop.reason().contains("lane stands on its own ground"), stop.reason());
  }

  @Test
  void anUnknownCrossingMattersOnlyAboveTheTunnelOrTheWayIn() {
    var site = overhead(38, 82);
    site.bridge.put("from", 12L);
    site.bridge.put("to", 28L);
    var away = assertInstanceOf(TypeTunnel.Fits.class, crossing(site, Optional.empty()));
    assertTrue(away.clear().containsAll(opening(solve(site))));
    site.lane.put("line", List.of(new Position(8, 82, -20), new Position(8, 82, 20)));
    var mouth = assertInstanceOf(TypeTunnel.Refused.class, crossing(site, Optional.empty()));
    assertEquals(8, mouth.station(), mouth.reason());
    site.lane.put("line", List.of(new Position(20, 82, -20), new Position(20, 82, 20)));
    var inside = assertInstanceOf(TypeTunnel.Refused.class, crossing(site, Optional.empty()));
    assertEquals(20, inside.station());
    assertTrue(inside.reason().contains("lane stands on its own ground"));
  }

  @Test
  void anUnknownSurfaceInsideTheBoreStillFailsTheOrdinaryClearanceCheck() {
    var site = overhead(30, 66);
    sameRefusal(site, Optional.empty(), 30);
  }

  @Test
  void unknownGroundNamesTheFirstStationInLineOrderRatherThanCrossingOrder() {
    var site = overhead(30, 82);
    site.lane.put("line", List.of(new Position(30, 82, 0), new Position(10, 82, 0)));
    var answer = assertInstanceOf(TypeTunnel.Refused.class, crossing(site, Optional.empty()));
    assertEquals(10, answer.station(), answer.reason());
    site.road.put("line", List.of(new Position(40, 64, 0), new Position(0, 64, 0)));
    var reversed = assertInstanceOf(TypeTunnel.Refused.class, crossing(site, Optional.empty()));
    assertEquals(10, reversed.station(), reversed.reason());
  }

  @Test
  void aTunnelCrossingRequiresARoadwayEvenWhenTheGroundIsUnknown() {
    for (var kind : Supports.Below.Kind.values()) {
      if (kind == Supports.Below.Kind.ROADWAY) {
        continue;
      }
      var below = new Supports.Below(new Name("lane"), kind, List.of(new Position(20, 82, 1)));

      var refusal =
          assertThrows(
              IllegalArgumentException.class,
              () -> new TypeTunnel.Crossing(below, Optional.empty()));

      assertEquals(
          "A tunnel can cross only an element with a line, and lane was given as " + kind + ".",
          refusal.getMessage());
    }
  }

  @Test
  void standingColumnsMustBeAtZeroUnderTheElementAndAreCopiedInOrder() {
    var below =
        new Supports.Below(
            new Name("upper"),
            Supports.Below.Kind.ROADWAY,
            List.of(new Position(20, 82, 1), new Position(20, 82, -1)));
    var columns = new LinkedHashSet<>(List.of(new Position(20, 0, 1), new Position(20, 0, -1)));
    var crossing = new TypeTunnel.Crossing(below, Optional.of(columns));
    columns.clear();
    assertEquals(
        List.of(new Position(20, 0, -1), new Position(20, 0, 1)),
        List.copyOf(crossing.onGround().orElseThrow()));
    assertThrows(
        IllegalArgumentException.class,
        () -> new TypeTunnel.Crossing(below, Optional.of(Set.of(new Position(20, 1, 1)))));
    assertThrows(
        IllegalArgumentException.class,
        () -> new TypeTunnel.Crossing(below, Optional.of(Set.of(new Position(21, 0, 1)))));
  }

  @Test
  void anObstructionInWaterAndAChangedCrossingUseTheTunnelSurvey() {
    var site = site("std_bored");
    site.blocks.put(new Position(20, 74, -3), "minecraft:water");
    refused(site, Set.of(), 20);
    site.blocks.clear();
    site.lane.put("line", List.of(new Position(30, 82, -20), new Position(30, 82, 20)));
    site.lane.put("width", 1L);
    site.bridge.put("crosses", List.of("lane"));
    assertInstanceOf(TypeTunnel.Fits.class, trial(site, Set.of()));

    site.lane.put("line", List.of(new Position(30, 74, -20), new Position(30, 74, 20)));
    refused(site, Set.of(), 30);
  }

  @Test
  void aCustomLiningAndAMissingKitPartUseTheSameTypeReaderAndLayout() {
    var site = site("custom");
    site.bridge.put("kit", "custom_kit");
    site.types +=
        """

        tunnel_type custom {
          method = bored
          clear_height = 7
          lining = [ { part = lining }, { part = lining where = roof }, { part = invert where = floor } ]
        }
        """;
    var fit = assertInstanceOf(TypeTunnel.Fits.class, trial(site, Set.of()));
    assertEquals(opening(solve(site)), fit.clear());

    site.lacking = new String[] {"lining"};
    refused(site, Set.of(), 0);
  }

  @Test
  void aSlantedApproachIncludesTheOpenWayUnderTheMouth() {
    var site = site("std_bored");
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 14)));
    site.ground = (x, _) -> x < 10 ? 64 : 90;
    var fit = assertInstanceOf(TypeTunnel.Fits.class, trial(site, Set.of()));
    assertTrue(fit.clear().containsAll(opening(solve(site))));
    assertTrue(fit.first() > 0);
  }

  @Test
  void theSameHeldCellsInOppositeOrdersGiveTheSameFirstRefusal() {
    var site = site("std_bored");
    var host = site.hostProblem();
    var cells = List.of(new Position(30, 70, 0), new Position(10, 71, 1), new Position(15, 70, -1));
    var forward = question(site, host, new LinkedHashSet<>(cells));
    var backward = question(site, host, new LinkedHashSet<>(cells.reversed()));
    var ordered = cells.stream().sorted().toList();

    assertEquals(ordered, List.copyOf(forward.carriedCells()));
    assertEquals(ordered, List.copyOf(backward.carriedCells()));
    var refusal = assertInstanceOf(TypeTunnel.Refused.class, TypeTunnel.check(host, forward));
    assertEquals(refusal, TypeTunnel.check(host, backward));
    assertTrue(refusal.reason().contains("needs two clear blocks"), refusal.reason());
  }

  @Test
  void theOpeningAndGuardNamesIterateInOrderRegardlessOfInputOrder() {
    var cells = List.of(new Position(30, 70, 0), new Position(10, 71, 1), new Position(15, 70, -1));
    var names = List.of(new Name("road"), new Name("lane"), new Name("lamp"));
    var forward =
        new TypeTunnel.Fits(0, 40, new LinkedHashSet<>(cells), new LinkedHashSet<>(names));
    var backward =
        new TypeTunnel.Fits(
            0, 40, new LinkedHashSet<>(cells.reversed()), new LinkedHashSet<>(names.reversed()));

    var ordered = cells.stream().sorted().toList();
    assertEquals(ordered, List.copyOf(forward.clear()));
    assertEquals(ordered, List.copyOf(backward.clear()));
    var allowed = List.of(new Name("lamp"), new Name("lane"), new Name("road"));
    assertEquals(allowed, List.copyOf(forward.allows()));
    assertEquals(allowed, List.copyOf(backward.allows()));
  }

  @Test
  void theHostsRoleNamesDoNotChangeTheFitOrTheRefusal() {
    var site = site("std_bored");
    var host = site.hostProblem();
    var original = question(site, host, Set.of()).guardingBore();
    var roles =
        new TypeRoles(
            new Role(new RoleName("host:body"), SpatialClass.BODY, Scope.UNSCOPED),
            new Role(new RoleName("host:surface"), SpatialClass.SURFACE, Scope.UNSCOPED),
            new Role(new RoleName("host:edge"), SpatialClass.EDGE, Scope.UNSCOPED),
            new Role(new RoleName("host:fixture"), SpatialClass.FIXTURE, Scope.UNSCOPED));
    var other =
        new TypeTunnel.Question(
                original.type(),
                original.stretch(),
                original.kit(),
                original.before(),
                original.carriedCells(),
                original.crossings(),
                original.width(),
                roles)
            .guardingBore();

    var fit = assertInstanceOf(TypeTunnel.Fits.class, TypeTunnel.check(host, original));
    assertEquals(fit, TypeTunnel.check(host, other));
    assertEquals(opening(solve(site)), fit.clear());

    site.blocks.put(new Position(20, 67, 0), "minecraft:bricks");
    var stop = assertInstanceOf(TypeTunnel.Refused.class, TypeTunnel.check(host, original));
    assertEquals(stop, TypeTunnel.check(host, other));
    refused(site, Set.of(), 20);
  }

  @Test
  void theSameIncomingQuestionsAreAskedOnceForEachTrialEvenAtTheEndsOfTheHost() {
    var site = site("std_bored");
    var host = site.hostProblem();
    var question = question(site, host, Set.of());
    var expected = TypeTunnel.neighbors(host.element());
    assertInstanceOf(TypeTunnel.Fits.class, TypeTunnel.check(host, question));
    assertInstanceOf(TypeTunnel.Fits.class, TypeTunnel.check(host, question));
    assertEquals(2 * expected.size(), site.incoming.size());
    for (int i = 0; i < site.incoming.size(); i++) {
      var actual = site.incoming.get(i);
      var link = expected.get(i % expected.size());
      assertTrue(actual.subject() == link.subject());
      assertEquals(link.kind(), actual.kind());
      assertEquals(link.reference(), actual.reference());
      assertEquals(link.members(), actual.members());
    }
  }

  @Test
  void aNeighborGivenByPositionUsesTheSameEndAsTheTunnelSolve() {
    var site = site("std_covered");
    site.bridge.put("from", 12L);
    site.bridge.put("to", 28L);
    site.tunnelPeers.put("next", Map.of("carries", "road", "from_at", List.of(29L, 64L, 0L)));
    site.neighbors.add(
        new DesignRow(
            "urban_infrastructure",
            Tunnel.KIND,
            new Name("next"),
            StructureMembers.CARRIES.name(),
            List.of(new Name("road")),
            false,
            Map.of(
                StructureMembers.FROM_AT.name(), new DesignValue.Integers(List.of(29L, 64L, 0L)))));
    var host = site.hostProblem();
    var fit =
        assertInstanceOf(
            TypeTunnel.Fits.class, TypeTunnel.check(host, question(site, host, Set.of())));
    assertEquals(12, fit.first());
    assertEquals(28, fit.last());
    assertTrue(fit.clear().containsAll(opening(solve(site))));
    assertEquals(
        TypeTunnel.neighbors(host.element()).stream().map(link -> link.kind()).toList(),
        site.incoming.stream().map(link -> link.kind()).distinct().toList());
    assertTrue(site.incoming.stream().allMatch(link -> link.subject() == host.element()));
  }
}
