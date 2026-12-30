package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.RoleName;
import org.assemblyengine.extension.api.Scope;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;

/// A prospective bridge asks about the same crossings as the bridge built from its design.
final class BridgeTrialParityTest {
  private static final Name LANE = new Name("lane");
  private static final Name ROAD = new Name("road");

  private static BridgeSite carried(List<Position> corners, long from, long to) {
    var site = BridgeSite.straight("std_piers", 40);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    site.bridge.put("from", from);
    site.bridge.put("to", to);
    site.road.put("line", corners);
    site.road.put("width", 9L);
    return site;
  }

  @Test
  void seesTheLowerPassOfTheHostWithoutNamingItInCrosses() {
    // After the hairpin, the upper stretch crosses the first leg. The earlier station owns the
    // shared column, but the two passes have different heights.
    var site =
        carried(
            List.of(
                new Position(-20, 60, 0),
                new Position(20, 60, 0),
                new Position(20, 64, 40),
                new Position(0, 64, 40),
                new Position(0, 64, -40)),
            120,
            160);
    var design = site.design();
    var host = Host.read(design.problem(), design.problem().named(ROAD));
    var whole = host.line();
    var stretch =
        new StructureLine(
            whole.corners(),
            whole.radii(),
            whole.line(),
            whole.stations(),
            120,
            160,
            whole.source());

    var trial =
        TypeSupports.of(design.type(), design.request().along(stretch))
            .settle(
                design.problem(),
                design.world(),
                Set.of(),
                List.of(),
                false,
                Set.of(),
                Optional.empty());
    var refusal = assertInstanceOf(Supports.Answer.Refused.class, trial.answer());
    var later = TypeSupports.place(design).outcome();

    assertEquals(design.crossed(), trial.question().below());
    assertEquals(ROAD, trial.question().below().getFirst().name());
    assertTrue(trial.question().below().getFirst().cells().contains(new Position(0, 60, 0)));
    assertEquals(
        later.stops().stream().map(SupportPlacement.Stopping::rejection).toList(),
        refusal.rejections());
    assertEquals("clearance", refusal.rejections().getFirst().reason());
    assertEquals(Optional.of(ROAD), refusal.rejections().getFirst().crossed());
    assertEquals(site.stopped().stops().getFirst().box(), refusal.rejections().getFirst().box());
    assertEquals(trial.question().below(), site.trial().question().below());

    var withHost =
        TypeSupports.of(design.type(), design.request().along(stretch))
            .settle(
                design.problem(),
                design.problem().world(),
                Set.of(),
                design.crossed(),
                false,
                Set.of(),
                Optional.empty());
    assertEquals(trial.question().below(), withHost.question().below());
    assertEquals(trial.answer(), withHost.answer());

    var suppliedHost =
        TypeSupports.of(design.type(), design.request().along(stretch))
            .settle(
                design.problem(),
                design.problem().world(),
                Set.of(),
                design.crossed(),
                false,
                Set.of(),
                Optional.empty(),
                Map.of(ROAD, new TypeSupports.Supply(Set.of(), Map.of())));

    assertEquals(List.of(ROAD), suppliedHost.designOnly());
    assertEquals(trial.question().below(), suppliedHost.question().below());
    assertEquals(trial.answer(), suppliedHost.answer());
  }

  @Test
  void leavesTheApproachesOfAStraightStretchOutOfTheQuestion() {
    var site = carried(List.of(new Position(-20, 64, 0), new Position(60, 64, 0)), 20, 60);
    var trial = site.trial();

    assertEquals(List.of(), trial.question().below());
    assertInstanceOf(Supports.Answer.Placed.class, trial.answer());
    site.solved();
  }

  private static BridgeSite withTunnel(long tunnelX) {
    var site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> x <= 1 ? 55 : Math.max(40, 63 - (40 - x));
    site.tunnels.add("lane");
    site.bridge.put("crosses", List.of("lane"));
    save(site, List.of(new SolvedCell(new Position(tunnelX, 30, 0), null, SolvedExample.DECK)));
    return site;
  }

  private static void save(BridgeSite site, List<SolvedCell> cells) {
    var inputs = new SolvedInputs(LANE, SolvedExample.digest(1));
    site.laneFiles.put("solved", SolvedWriter.write(1, inputs, null, null, cells));
  }

  @Test
  void refusesAnAbutmentEvenWithRockAboveTheTunnel() {
    var site = withTunnel(0);
    var trial = site.trial();
    var rejection =
        assertInstanceOf(Supports.Answer.Refused.class, trial.answer()).rejections().getFirst();
    var stop = site.stopped().stops().getFirst();

    assertInstanceOf(Supports.Answer.Placed.class, Supports.place(trial.question()));
    assertEquals(stop.reason(), rejection.reason());
    assertEquals(stop.box(), rejection.box());
    assertEquals(0, rejection.station());
    assertEquals(Optional.of(LANE), rejection.crossed());
    assertEquals(
        Optional.of(new StopSubject(new Name("arch"), new Name("crosses"), 0)), stop.subject());
  }

  @Test
  void leavesTheTunnelUnderAnOpenSpanAlone() {
    var site = withTunnel(6);
    var trial = site.trial();

    assertInstanceOf(Supports.Answer.Placed.class, trial.answer());
    site.solved();
  }

  /// Save the tunnel's solve without applying its blocks or digging out its clear space.
  private static void crossUndugTunnel(BridgeSite site, String type, Position start, Position end) {
    var tunnel = new BridgeSite();
    tunnel.bridge.put("path", List.of(start, end));
    tunnel.bridge.put("clear_width", 5L);
    tunnel.bridge.put("type", type);
    tunnel.ground = site.ground;
    tunnel.blocks.putAll(site.blocks);
    var result = new StructureSolver(TunnelStructure::read).solve(tunnel.problem(), null);
    site.laneFiles.put("solved", assertInstanceOf(Solution.class, result).data());
    site.tunnels.add("lane");
    site.bridge.put("crosses", List.of("lane"));
  }

  @Test
  void refusesAnArchWhoseSupportWouldTakeTheUndugTunnel() {
    var site = BridgeSite.straight("std_arch", 67);
    site.ground =
        (x, _) -> Math.max(42, Math.max(63 - Math.max(0, x - 4) * 3, 63 - Math.max(0, 65 - x) * 3));
    for (int x = 20; x <= 28; x++) {
      for (int z = -12; z <= 12; z++) {
        for (int y = 43; y <= 45; y++) {
          site.blocks.put(new Position(x, y, z), "minecraft:water");
        }
      }
    }
    site.bridge.put("in_water", 1);
    crossUndugTunnel(site, "std_bored", new Position(1, 52, -2), new Position(1, 52, 28));

    var trial = site.trial();
    var stop = site.stopped().stops().getFirst();

    assertTrue(stop.reason().contains("lane is in the way"));
    var refusal = assertInstanceOf(Supports.Answer.Refused.class, trial.answer());
    assertEquals(stop.box(), refusal.rejections().getFirst().box());
    // A trial gives the placement's reason code; the solver spells it out for the builder.
    assertEquals(TypeSupports.place(site.design()).outcome().answer(), refusal);
    assertEquals("built", refusal.rejections().getFirst().reason());
    assertEquals(Optional.of(LANE), refusal.rejections().getFirst().crossed());
  }

  @Test
  void placesTheSwungGuideOverTheUndugTunnelAsTheBridgeDoes() {
    var site = BridgeSite.straight("t", 28);
    site.types =
        """
        bridge_type t {
          abutment = abutment
          guides = [
            { name = g side = both across = 2 base = soffit up = -4 from = 1/4 to = 3/4 join = steps
              part = rib }
          ]
          points = [{ guide = g at = 0 across = 6 }, { guide = g at = 1/2 }]
          supports = [
            { part = a at = 1/4 to = g side = both across = 2 long = 1 wide = 1 },
            { part = m at = 1/2 within = 3 to = g side = both across = 2 long = 1 wide = 1 },
            { part = b at = 3/4 within = 6 to = g side = both across = 2 long = 1 wide = 1 }
          ]
        }
        """;
    site.ground =
        (x, _) -> Math.max(46, Math.max(63 - Math.max(0, x - 1) * 2, 63 - Math.max(0, 26 - x) * 2));
    crossUndugTunnel(site, "std_covered", new Position(21, 51, 3), new Position(21, 51, 33));

    var trial = site.trial();
    var actual = TypeSupports.place(site.design()).outcome().answer();

    site.solved();
    assertInstanceOf(Supports.Answer.Placed.class, actual);
    assertEquals(actual, trial.answer());
  }

  private static BridgeSite beside() {
    var site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> x <= 1 ? 55 : Math.max(40, 63 - (40 - x));
    site.peers.put("lane", site.lane);
    return site;
  }

  private static TypeSupports.Settled trial(BridgeSite site, List<Position> cells) {
    var design = site.design();
    var beside = new Supports.Below(LANE, Supports.Below.Kind.BESIDE, cells);
    return TypeSupports.of(design.type(), design.request())
        .settle(
            design.problem(),
            design.world(),
            Set.of(),
            List.of(beside),
            false,
            Set.of(LANE),
            Optional.empty());
  }

  private static Role laneRole(String name, SpatialClass spatial) {
    return new Role(new RoleName("lanefixture:" + name), spatial, Scope.UNSCOPED);
  }

  private static TypeSupports.Settled laneTrial(BridgeSite site, List<Position> cells) {
    return laneTrial(site, new Supports.Below(LANE, Supports.Below.Kind.BESIDE, cells));
  }

  /// Ask from the lane's solve with its own roles, as the separate lane component does.
  private static TypeSupports.Settled laneTrial(BridgeSite site, Supports.Below below) {
    return laneTrial(site, below, Optional.empty());
  }

  /// A lane can also give its own role for markings in a solved file.
  private static TypeSupports.Settled laneTrial(
      BridgeSite site, Supports.Below below, Optional<Role> overlay) {
    site.road.put("line", site.bridge.get("path"));
    site.road.put("width", 3L);
    var problem = site.roadProblem();
    var host = Host.read(problem, problem.element());
    var type = StructureType.read(problem, new Name("std_piers"), StructureType.Kind.BRIDGE);
    var body = laneRole("body", SpatialClass.BODY);
    var deck = laneRole("deck", SpatialClass.SURFACE);
    var edge = laneRole("edge", SpatialClass.EDGE);
    var fixture = laneRole("fixture", SpatialClass.FIXTURE);
    var roles =
        overlay.isPresent()
            ? new TypeRoles(body, deck, edge, fixture, overlay.get())
            : new TypeRoles(body, deck, edge, fixture);
    var allowed = new HashSet<>(List.of(body, deck, edge, fixture));
    overlay.ifPresent(allowed::add);
    site.relaid =
        lowering -> {
          if (lowering instanceof Lowered lowered) {
            for (var cell : lowered.cells().values()) {
              cell.part().ifPresent(part -> assertTrue(allowed.contains(part.role())));
            }
          }
          return lowering;
        };
    var request =
        new TypeRequest(
                host.line(),
                problem::lower,
                TypeSite.kit(),
                Ground.level(0),
                roles,
                TypeDeck.carried(host.width(), 1))
            .keeping(new KeepOut(ROAD, List.of(), List.of()));
    var settled =
        TypeSupports.of(type, request)
            .settle(
                problem,
                problem.world(),
                host.claimed(),
                List.of(below),
                false,
                below.kind() == Supports.Below.Kind.BESIDE ? Set.of(LANE) : Set.of(),
                Optional.empty());
    // The bridge's own solve lowers with its own roles again.
    site.relaid = lowering -> lowering;
    return settled;
  }

  @Test
  void aLaneTrialSeesTheNeighborsReturnedGroundWithoutTakingItForAnObstruction() {
    var site = beside();
    var ground = new Position(8, 40, 0);
    var deck = new Position(8, 50, 8);
    site.blocks.put(ground, SolvedExample.BRICKS.block());
    site.builders.put(ground, new Builder(LANE, false));
    save(
        site,
        List.of(
            new SolvedCell(ground, SolvedExample.BRICKS, SolvedExample.GROUND),
            new SolvedCell(deck, null, SolvedExample.DECK)));
    site.bridge.put("beside", List.of("lane"));

    site.solved();
    var actual = site.trial().answer();
    var trial = laneTrial(site, List.of(deck));

    assertInstanceOf(Supports.Answer.Placed.class, actual);
    assertEquals(actual, trial.answer());
    assertEquals(List.of(deck), trial.question().below().getFirst().cells());
    assertEquals(SolvedExample.STONE, trial.question().world().block(ground).orElseThrow());
  }

  @Test
  void rejectsARoleOfTheWrongClassForOverlay() {
    var roles = TypeSite.ROLES;
    assertThrows(
        IllegalArgumentException.class,
        () ->
            new TypeRoles(
                roles.body(), roles.surface(), roles.edge(), roles.fixture(), roles.edge()));
  }

  @ParameterizedTest
  @ValueSource(strings = {"ROADWAY", "BESIDE"})
  void aLaneTrialKeepsClearOfMarkingsOffTheRoadAsTheBridgeDoes(String kind) {
    var site = beside();
    if (kind.equals("ROADWAY")) {
      site.lane.put("line", List.of(new Position(8, 49, -30), new Position(8, 49, 30)));
      site.lane.put("width", 3L);
      site.bridge.put("crosses", List.of("lane"));
    } else {
      site.bridge.put("beside", List.of("lane"));
    }
    var overlay = Optional.of(laneRole("marking", SpatialClass.OVERLAY));
    save(site, List.of());
    var unmarked = laneTrial(site, site.design().crossed().getFirst(), overlay);

    var stripes = new ArrayList<SolvedCell>();
    for (long x = 12; x <= 28; x++) {
      for (long z = -3; z <= 3; z++) {
        stripes.add(new SolvedCell(new Position(x, 58, z), null, SolvedExample.STRIPE));
      }
    }
    save(site, stripes);
    var own = TypeSupports.place(site.design()).outcome().answer();
    var trial = laneTrial(site, site.design().crossed().getFirst(), overlay);

    assertNotEquals(unmarked.answer(), trial.answer());
    assertEquals(own, trial.answer());
    assertTrue(
        trial.question().below().stream()
            .filter(below -> below.kind() != Supports.Below.Kind.ROADWAY)
            .anyMatch(below -> below.cells().contains(stripes.getFirst().at())));
  }

  @Test
  void aLaneTrialPassesOverAMarkingOnTheRoadAsTheBridgeDoes() {
    var site = beside();
    site.lane.put("line", List.of(new Position(8, 49, -30), new Position(8, 49, 30)));
    site.lane.put("width", 3L);
    site.bridge.put("crosses", List.of("lane"));
    var stripe = site.design().crossed().getFirst().cells().getFirst();
    var overlay = Optional.of(laneRole("marking", SpatialClass.OVERLAY));
    save(site, List.of(new SolvedCell(stripe, null, SolvedExample.STRIPE)));

    var own = TypeSupports.place(site.design()).outcome().answer();
    var trial = laneTrial(site, site.design().crossed().getFirst(), overlay);

    assertEquals(own, trial.answer());
    assertEquals(site.design().crossed(), trial.question().below());
  }

  @Test
  void aLaneTrialNamesTheMissingClassOfANeighborsBlock() {
    var site = beside();
    var stripe = new Position(8, 50, 8);
    save(site, List.of(new SolvedCell(stripe, null, SolvedExample.STRIPE)));

    var trial = laneTrial(site, List.of(stripe));

    var refusal = assertInstanceOf(Supports.Answer.Refused.class, trial.answer());
    var rejection = refusal.rejections().getFirst();
    assertEquals(Optional.of(LANE), rejection.crossed());
    assertTrue(rejection.reason().contains("overlay"), rejection.reason());
  }

  @Test
  void aLaneTrialNamesTheMissingClassOfACrossedRoadsBlock() {
    var site = beside();
    var stripe = new Position(8, 50, 8);
    save(site, List.of(new SolvedCell(stripe, null, SolvedExample.STRIPE)));
    var crossing = new Supports.Below(LANE, Supports.Below.Kind.ROADWAY, List.of(stripe));

    var trial = laneTrial(site, crossing);

    var refusal = assertInstanceOf(Supports.Answer.Refused.class, trial.answer());
    var rejection = refusal.rejections().getFirst();
    assertEquals(Optional.of(LANE), rejection.crossed());
    assertTrue(rejection.reason().contains("overlay"), rejection.reason());
  }

  @Test
  void distinguishesAnEmptySolvedFootprintFromAProposalWithNoSolvedFile() {
    var site = beside();
    var missing = trial(site, List.of());
    var rejection =
        assertInstanceOf(Supports.Answer.Refused.class, missing.answer()).rejections().getFirst();

    assertEquals("Cannot read the blocks of lane. Solve lane again.", rejection.reason());
    assertEquals(Optional.of(LANE), rejection.crossed());
    save(site, List.of());
    assertInstanceOf(Supports.Answer.Placed.class, trial(site, List.of()).answer());
    site.bridge.put("beside", List.of("lane"));
    site.solved();
  }

  @Test
  void refusesAStaleFootprintEvenWhenTheNeighborIsYetToBeBuilt() {
    var site = beside();
    save(site, List.of(new SolvedCell(new Position(0, 62, 0), null, SolvedExample.DECK)));

    var result = trial(site, List.of());
    var rejection =
        assertInstanceOf(Supports.Answer.Refused.class, result.answer()).rejections().getFirst();
    assertTrue(rejection.reason().contains("differ from its solved file"));
    assertEquals(Optional.of(LANE), rejection.crossed());
  }

  @Test
  void neverTakesANeighborsStairsForBearingUnderAnAbutment() {
    var site = beside();
    var blocks = List.of(new Position(0, 61, 0), new Position(0, 62, 0), new Position(0, 63, 0));
    save(site, blocks.stream().map(at -> new SolvedCell(at, null, SolvedExample.RAIL)).toList());
    site.bridge.put("beside", List.of("lane"));

    var forward = site.trial();
    var stop = site.stopped().stops().getFirst();
    for (Position at : blocks) {
      site.blocks.put(at, SolvedExample.RAIL.content().block());
      site.builders.put(at, new Builder(LANE, false));
    }
    var built = site.trial();

    var rejection =
        assertInstanceOf(Supports.Answer.Refused.class, forward.answer()).rejections().getFirst();
    assertEquals(stop.reason(), rejection.reason());
    assertEquals(stop.box(), rejection.box());
    assertEquals(forward.answer(), built.answer());
    assertEquals(stop, site.stopped().stops().getFirst());
    assertEquals(forward.question().resting(), built.question().resting());
    assertEquals(
        "minecraft:air", built.question().world().block(blocks.getLast()).orElseThrow().block());
  }

  /// The caller needs no solved file when it supplies a footprint. A named trial of the same design
  /// gives a control for the order of the entries and the actual placement.
  private static TypeSupports.Settled supplied(
      BridgeDesign design, List<Supports.Below> below, Map<Name, TypeSupports.Supply> supplies) {
    return TypeSupports.of(design.type(), design.request())
        .settle(
            design.problem(),
            design.problem().world(),
            Set.of(),
            below,
            false,
            Set.of(LANE),
            Optional.empty(),
            supplies);
  }

  @ParameterizedTest
  @ValueSource(strings = {"ROADWAY", "BUILT", "BESIDE", "WATER"})
  void namesAnUnavailableCrossingOrNeighborWithoutInventingACell(String kind) {
    var site = beside();
    var design = site.design();
    var entry = new Supports.Below(LANE, Supports.Below.Kind.valueOf(kind), List.of());
    site.hidden.add(LANE);

    var trial = supplied(design, List.of(entry), Map.of());

    assertEquals(new Supports.Answer.Unknown(LANE, Optional.empty()), trial.answer());
    assertEquals(List.of(), trial.designOnly());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void matchesAReadCrossingWhenTheDesignSuppliesEveryKnownCell(boolean wall) {
    var site = beside();
    crossRoad(site);
    var edge = new Position(0, 61, 0);
    saveRoad(site, wall ? List.of(new SolvedCell(edge, null, SolvedExample.RAIL)) : List.of());
    var design = site.design();
    var exact = site.trial();
    var surface = design.crossed().getFirst();
    var supplied =
        new TypeSupports.Supply(
            wall ? Set.of(edge) : Set.of(), wall ? Map.of(edge, SolvedExample.STAIRS) : Map.of());
    // The supplied case must skip the solved file even when the target can name it.
    site.roadFiles.clear();
    var trial = supplied(design, List.of(surface), Map.of(ROAD, supplied));

    assertEquals(List.of(), exact.designOnly());
    assertEquals(List.of(ROAD), trial.designOnly());
    assertEquals(exact.answer(), trial.answer());
    assertEquals(exact.question().below(), trial.question().below());
    if (wall) assertInstanceOf(Supports.Answer.Refused.class, trial.answer());
    else assertInstanceOf(Supports.Answer.Placed.class, trial.answer());
  }

  @Test
  void acceptsAGenerousFootprintButRefusesContradictoryAirWithItsNameAndCell() {
    var site = beside();
    var design = site.design();
    var edge = new Position(0, 61, 0);
    var entry = new Supports.Below(LANE, Supports.Below.Kind.ROADWAY, List.of());
    site.hidden.add(LANE);
    var generous = new TypeSupports.Supply(Set.of(edge), Map.of());

    var trial = supplied(design, List.of(entry), Map.of(LANE, generous));

    assertEquals(List.of(LANE), trial.designOnly());
    assertInstanceOf(Supports.Answer.Refused.class, trial.answer());
    var air = new BlockState("minecraft:air", Map.of());
    var contradiction = new TypeSupports.Supply(Set.of(edge), Map.of(edge, air));
    var error =
        assertThrows(
            IllegalArgumentException.class,
            () -> supplied(design, List.of(entry), Map.of(LANE, contradiction)));
    assertTrue(error.getMessage().contains("lane"));
    assertTrue(error.getMessage().contains("[0, 61, 0]"));
  }

  @Test
  void inWaterAllowsAFixedLegThroughTheSurfaceButNotThroughASuppliedWall() {
    var site = beside();
    site.bridge.put("type", "fixed");
    site.types =
        """
        bridge_type fixed {
          abutment = abutment
          supports = [{ part = pier at = 1/2 within = 0 long = 1 wide = 1 }]
        }
        """;
    var design = site.design();
    var surface = new Position(20, 54, 0);
    var wall = new Position(20, 52, 0);
    var water = new BlockState("minecraft:water", Map.of());
    var canal = new Supports.Below(LANE, Supports.Below.Kind.WATER, List.of(surface));
    site.hidden.add(LANE);
    var supports = TypeSupports.of(design.type(), design.request());
    var problem = design.problem();
    var open = new TypeSupports.Supply(Set.of(surface), Map.of(surface, water));
    var closed =
        new TypeSupports.Supply(
            Set.of(surface, wall), Map.of(surface, water, wall, SolvedExample.BRICKS));

    var clear =
        supports.settle(
            problem,
            problem.world(),
            Set.of(),
            List.of(canal),
            true,
            Set.of(),
            Optional.empty(),
            Map.of(LANE, open));
    var blocked =
        supports.settle(
            problem,
            problem.world(),
            Set.of(),
            List.of(canal),
            true,
            Set.of(),
            Optional.empty(),
            Map.of(LANE, closed));

    assertEquals(List.of(canal), clear.question().below());
    var placed = assertInstanceOf(Supports.Answer.Placed.class, clear.answer());
    assertEquals(20, placed.places().getFirst().station());
    assertFalse(placed.places().getFirst().leftOut());
    var blocks = new Supports.Below(LANE, Supports.Below.Kind.BLOCKS, List.of(wall));
    assertEquals(List.of(canal, blocks), blocked.question().below());
    var refusal = assertInstanceOf(Supports.Answer.Refused.class, blocked.answer());
    assertEquals("built", refusal.rejections().getFirst().reason());
    assertEquals(Optional.of(LANE), refusal.rejections().getFirst().crossed());
    assertEquals(List.of(LANE), blocked.designOnly());
  }

  @Test
  void theFullSolveRejectsAWallMissingFromTheUnbuiltDesign() {
    var site = beside();
    crossRoad(site);
    var edge = new Position(0, 61, 0);
    saveRoad(site, List.of(new SolvedCell(edge, null, SolvedExample.RAIL)));
    var design = site.design();
    var surface = design.crossed().getFirst();
    var supply = new TypeSupports.Supply(Set.of(), Map.of());

    var trial = supplied(design, List.of(surface), Map.of(ROAD, supply));

    assertInstanceOf(Supports.Answer.Placed.class, trial.answer());
    assertEquals(List.of(ROAD), trial.designOnly());
    assertEquals(new Box(edge, edge), site.stopped().stops().getFirst().box());
  }

  @Test
  void aCarriedStretchCannotLookThroughAnUnnamedStructureToFindTheHost() {
    var site = carried(List.of(new Position(-20, 64, 0), new Position(60, 64, 0)), 20, 60);
    var design = site.design();
    var source = design.request().line().source().element();
    site.hidden.add(source);

    var trial =
        TypeSupports.of(design.type(), design.request())
            .settle(
                site.roadProblem(),
                site.roadProblem().world(),
                Set.of(),
                List.of(),
                false,
                Set.of(),
                Optional.empty());

    assertEquals(new Supports.Answer.Unknown(source, Optional.empty()), trial.answer());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void checksContradictoryCellsBeforeAnUnnamedCrossingOrCarriedSource(boolean carriedSource) {
    var site = carried(List.of(new Position(-20, 64, 0), new Position(60, 64, 0)), 20, 60);
    var design = site.design();
    var source = design.request().line().source().element();
    var unknown = new Name("other");
    site.hidden.add(carriedSource ? source : unknown);
    var missing = new Supports.Below(unknown, Supports.Below.Kind.BESIDE, List.of());
    var crossing = new Supports.Below(LANE, Supports.Below.Kind.ROADWAY, List.of());
    var at = new Position(0, 61, 0);
    var contradiction =
        new TypeSupports.Supply(Set.of(at), Map.of(at, new BlockState("minecraft:air", Map.of())));
    var problem = carriedSource ? site.roadProblem() : design.problem();
    var supports = TypeSupports.of(design.type(), design.request());

    var error =
        assertThrows(
            IllegalArgumentException.class,
            () ->
                supports.settle(
                    problem,
                    problem.world(),
                    Set.of(),
                    List.of(missing, crossing),
                    false,
                    Set.of(unknown),
                    Optional.empty(),
                    Map.of(LANE, contradiction)));

    assertTrue(error.getMessage().contains("lane"));
    assertTrue(error.getMessage().contains("[0, 61, 0]"));
  }

  @Test
  void aStandingWallOutsideTheDesignCannotBearEvenWhenItLooksLikeNaturalStone() {
    var site = beside();
    crossRoad(site);
    saveRoad(site, List.of());
    var design = site.design();
    var surface = design.crossed().getFirst();
    var wall = new Position(0, 61, 0);
    for (int height = 59; height <= 61; height++) {
      var at = new Position(0, height, 0);
      site.blocks.put(at, "minecraft:stone");
      site.builders.put(at, new Builder(ROAD, false));
    }
    var supply = new TypeSupports.Supply(Set.of(), Map.of());

    var trial = supplied(design, List.of(surface), Map.of(ROAD, supply));

    var world = trial.question().world();
    assertEquals("minecraft:stone", world.block(wall).orElseThrow().block());
    assertFalse(world.bears(wall));
    assertFalse(world.firm(wall));
    assertFalse(world.natural(wall));
    assertFalse(trial.question().resting().contains(wall));
    assertInstanceOf(Supports.Answer.Refused.class, trial.answer());
    assertEquals(List.of(ROAD), trial.designOnly());
  }

  @Test
  void aSuppliedNeighborCanBarAnAbutmentWithoutAFile() {
    var site = beside();
    var design = site.design();
    var edge = new Position(0, 61, 0);
    var neighbor = new Supports.Below(LANE, Supports.Below.Kind.BESIDE, List.of());
    site.hidden.add(LANE);
    var supply = new TypeSupports.Supply(Set.of(edge), Map.of(edge, SolvedExample.STAIRS));

    var trial = supplied(design, List.of(neighbor), Map.of(LANE, supply));

    assertEquals(List.of(LANE), trial.designOnly());
    var refusal = assertInstanceOf(Supports.Answer.Refused.class, trial.answer());
    assertEquals(Optional.of(LANE), refusal.rejections().getFirst().crossed());
    assertEquals(List.of(edge), trial.question().below().getFirst().cells());
    assertEquals("minecraft:air", trial.question().world().block(edge).orElseThrow().block());
  }

  @Test
  void overlaysSuppliedCrossingsOverNeighborsAndRoadwaysOverStructures() {
    var site = beside();
    var design = site.design();
    var tunnel = new Name("tube");
    var at = new Position(5, 40, 0);
    var air = new BlockState("minecraft:air", Map.of());
    var beside = new Supports.Below(LANE, Supports.Below.Kind.BESIDE, List.of());
    var road = new Supports.Below(ROAD, Supports.Below.Kind.ROADWAY, List.of());
    var built = new Supports.Below(tunnel, Supports.Below.Kind.BUILT, List.of());
    site.hidden.addAll(List.of(ROAD, LANE, tunnel));

    var trial =
        supplied(
            design,
            List.of(road, beside, built),
            Map.of(
                ROAD, new TypeSupports.Supply(Set.of(), Map.of(at, air)),
                LANE, new TypeSupports.Supply(Set.of(), Map.of(at, SolvedExample.STONE)),
                tunnel, new TypeSupports.Supply(Set.of(), Map.of(at, SolvedExample.BRICKS))));

    assertEquals(List.of(ROAD, LANE, tunnel), trial.designOnly());
    assertEquals(air, trial.question().world().block(at).orElseThrow());
  }

  private static void crossRoad(BridgeSite site) {
    site.road.put("line", List.of(new Position(0, 20, 40), new Position(40, 20, 40)));
    site.road.put("width", 1L);
    site.bridge.put("crosses", List.of("road"));
  }

  private static void saveRoad(BridgeSite site, List<SolvedCell> cells) {
    var inputs = new SolvedInputs(ROAD, SolvedExample.digest(1));
    site.roadFiles.put("solved", SolvedWriter.write(1, inputs, null, null, cells));
  }

  @Test
  void refusesAnUnreadableCrossingRatherThanAssumingItsEdgesAreEmpty() {
    var site = beside();
    crossRoad(site);
    missingCrossing(site);
    site.roadFiles.put("solved", java.nio.ByteBuffer.wrap(new byte[] {1}));
    missingCrossing(site);
  }

  private static void missingCrossing(BridgeSite site) {
    var refusal = assertInstanceOf(Supports.Answer.Refused.class, site.trial().answer());
    var rejection = refusal.rejections().getFirst();
    assertEquals(Optional.of(ROAD), rejection.crossed());
    assertTrue(rejection.reason().contains("Cannot read the blocks of road"));
  }

  @Test
  void seesTheCrossedRoadsEdgeBeforeItIsBuilt() {
    var site = beside();
    crossRoad(site);
    var edge = new Position(0, 61, 0);
    saveRoad(site, List.of(new SolvedCell(edge, null, SolvedExample.RAIL)));

    var trial = site.trial();
    var refusal = assertInstanceOf(Supports.Answer.Refused.class, trial.answer());
    var rejection = refusal.rejections().getFirst();
    var stop = site.stopped().stops().getFirst();
    assertEquals(site.design().crossed(), trial.question().below());
    assertEquals(SolvedExample.STAIRS, trial.question().world().block(edge).orElseThrow());
    assertEquals(Optional.of(ROAD), rejection.crossed());
    assertEquals(stop.box(), rejection.box());
    assertEquals(stop.reason(), rejection.reason());
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void checksCrossingsBeforeNeighborsAndTheirCellsInSolvedOrder(boolean tunnel) {
    var site = beside();
    var first = new Position(0, 61, 0);
    var second = new Position(0, 62, 0);
    var overlap = new Position(5, 40, 0);
    save(
        site,
        List.of(
            new SolvedCell(second, null, SolvedExample.RAIL),
            new SolvedCell(first, null, SolvedExample.RAIL),
            new SolvedCell(overlap, SolvedExample.BRICKS, SolvedExample.GROUND)));
    crossRoad(site);
    if (tunnel) site.tunnels.add("road");
    saveRoad(
        site,
        List.of(
            new SolvedCell(overlap, SolvedExample.STONE, null),
            new SolvedCell(new Position(8, 30, 40), null, SolvedExample.DECK)));
    site.bridge.put("beside", List.of("lane"));
    var design = site.design();
    var reversed = new Supports.Below(LANE, Supports.Below.Kind.BESIDE, List.of(second, first));

    var result =
        TypeSupports.of(design.type(), design.request())
            .settle(
                design.problem(),
                design.world(),
                Set.of(),
                List.of(reversed, design.crossed().getFirst()),
                false,
                Set.of(LANE),
                Optional.empty());
    var rejection =
        assertInstanceOf(Supports.Answer.Refused.class, result.answer()).rejections().getFirst();
    var stop = site.stopped().stops().getFirst();

    assertEquals(design.crossed(), result.question().below());
    // The crossing clears the very cell where the neighbor gives back stone.
    assertEquals(
        "minecraft:air", StructureBlocks.block(design.world(), overlap).orElseThrow().block());
    assertEquals("minecraft:air", result.question().world().block(overlap).orElseThrow().block());
    assertEquals(new Box(first, first), rejection.box());
    assertEquals(stop.box(), rejection.box());
    assertEquals(stop.reason(), rejection.reason());
  }

  @Test
  void seesClearedCellsReturnedGroundAndWaterLeftByTheNeighbor() {
    var site = beside();
    var cleared = new Position(4, 40, 0);
    var ground = new Position(5, 40, 0);
    var wet = new Position(6, 40, 0);
    var waterlogged =
        Part.of(
            SolvedExample.RAIL.role(),
            SolvedExample.RAIL.tag(),
            new BlockState("minecraft:stone_brick_stairs", Map.of("waterlogged", "true")));
    save(
        site,
        List.of(
            new SolvedCell(cleared, SolvedExample.BRICKS, null),
            new SolvedCell(ground, SolvedExample.BRICKS, SolvedExample.GROUND),
            new SolvedCell(wet, null, waterlogged)));
    site.bridge.put("beside", List.of("lane"));
    site.blocks.put(ground, "minecraft:bricks");

    var question = site.trial().question();

    assertEquals(List.of(wet), question.below().getFirst().cells());
    assertEquals("minecraft:air", question.world().block(cleared).orElseThrow().block());
    assertEquals("minecraft:stone", question.world().block(ground).orElseThrow().block());
    assertEquals("minecraft:water", question.world().block(wet).orElseThrow().block());
  }

  @Test
  void refusesStairsAtTheAbutmentBeforeAndAfterTheyAreBuilt() {
    var site = beside();
    var at = new Position(0, 62, 0);
    save(site, List.of(new SolvedCell(at, null, SolvedExample.RAIL)));
    site.bridge.put("beside", List.of("lane"));

    var forward = site.trial();
    var stop = site.stopped().stops().getFirst();
    site.blocks.put(at, SolvedExample.RAIL.content().block());
    site.builders.put(at, new Builder(LANE, false));
    var built = site.trial();

    var rejection =
        assertInstanceOf(Supports.Answer.Refused.class, forward.answer()).rejections().getFirst();
    assertEquals(stop.reason(), rejection.reason());
    assertEquals(new Box(at, at), rejection.box());
    assertEquals(0, rejection.station());
    assertEquals(Optional.of(LANE), rejection.crossed());
    assertEquals(forward.answer(), built.answer());
    assertEquals(stop, site.stopped().stops().getFirst());
  }

  @Test
  void sharesAFullBlockAtTheAbutmentBeforeAndAfterTheNeighborIsBuilt() {
    var site = beside();
    var at = new Position(0, 62, 0);
    save(site, List.of(new SolvedCell(at, null, SolvedExample.DECK)));
    site.bridge.put("beside", List.of("lane"));

    var forward = site.trial();
    site.solved();
    site.blocks.put(at, SolvedExample.DECK.content().block());
    site.builders.put(at, new Builder(LANE, false));
    var built = site.trial();

    assertInstanceOf(Supports.Answer.Placed.class, forward.answer());
    assertEquals(forward.answer(), built.answer());
    site.solved();
  }

  @Test
  void refusesAnUnnamedBuiltBridgeWhereTheAbutmentWouldTakeItsCell() {
    var site = beside();
    var at = new Position(0, 62, 0);
    site.blocks.put(at, "minecraft:bricks");
    site.builders.put(at, new Builder(LANE, false));

    var trial = site.trial();
    var stop = site.stopped().stops().getFirst();

    var refusal = assertInstanceOf(Supports.Answer.Refused.class, trial.answer());
    var rejection = refusal.rejections().getFirst();
    assertEquals("unnamed", rejection.reason());
    assertEquals(new Box(at, at), rejection.box());
    assertEquals(stop.box(), rejection.box());
    assertEquals(0, rejection.station());
  }

  @Test
  void passesOverAnUnnamedBuiltNeighborOnlyWhereNoSupportTakesItsCell() {
    var site = beside();
    var at = new Position(6, 52, 0);
    site.blocks.put(at, "minecraft:bricks");
    site.builders.put(at, new Builder(LANE, false));

    var result = site.trial();

    assertInstanceOf(Supports.Answer.Placed.class, result.answer());
    site.solved();
  }

  @Test
  void refusesAnUnlistedNeighborBeforeReadingItsFile() {
    var design = beside().design();
    var beside = new Supports.Below(LANE, Supports.Below.Kind.BESIDE, List.of());

    var result =
        TypeSupports.of(design.type(), design.request())
            .settle(
                design.problem(),
                design.world(),
                Set.of(),
                List.of(beside),
                false,
                Set.of(),
                Optional.empty());

    var refusal = assertInstanceOf(Supports.Answer.Refused.class, result.answer());
    assertEquals(Optional.of(LANE), refusal.rejections().getFirst().crossed());
    assertTrue(refusal.rejections().getFirst().reason().contains("lane"));
  }

  @Test
  void reportsTheFirstUnexplainedBuilderEvenWhereItsBlockLooksLikeGround() {
    var site = beside();
    var first = new Position(6, 52, 0);
    var second = new Position(7, 51, 0);
    site.blocks.put(first, "minecraft:stone");
    site.blocks.put(second, "minecraft:bricks");
    site.builders.put(second, new Builder(new Name("another"), false));
    site.builders.put(first, new Builder(new Name("stranger"), false));

    var trial = site.trial();

    assertEquals(new Supports.Answer.Unknown(new Name("stranger"), first), trial.answer());
  }

  @Test
  void aNamedCandidateSeesWhatWasThereBeforeItsOwnBlock() {
    var site = beside();
    var at = new Position(6, 52, 0);
    var before = site.trial();
    site.blocks.put(at, "minecraft:bricks");
    site.builders.put(at, new Builder(new Name("span"), false));
    site.firstBlocks.put(at, new BlockState("minecraft:air", Map.of()));
    var trial = candidateTrial(site);

    assertEquals(before.answer(), trial.answer());
    assertEquals("minecraft:air", trial.question().world().block(at).orElseThrow().block());
  }

  private static TypeSupports.Settled candidateTrial(BridgeSite site) {
    var design = site.design();
    return TypeSupports.of(design.type(), design.request())
        .settle(
            design.problem(),
            design.world(),
            Set.of(),
            List.of(),
            false,
            Set.of(),
            Optional.of(new Name("span")));
  }

  @Test
  void unrecordedCandidateStoneNeitherHoldsTheDeckNorCoversAnObstruction() {
    var site = beside();
    var column = new Position(6, 0, 0);
    long low = site.design().asked().ungapped().get(column);
    var stone = new Position(6, low - 1, 0);
    var obstruction = new Position(6, low - 2, 0);
    site.blocks.put(stone, "minecraft:stone");
    site.builders.put(stone, new Builder(new Name("span"), false));
    site.blocks.put(obstruction, "minecraft:bricks");

    var trial = candidateTrial(site);

    assertTrue(trial.question().world().owned(stone));
    assertFalse(trial.question().resting().contains(column));
    var refusal = assertInstanceOf(Supports.Answer.Refused.class, trial.answer());
    assertTrue(refusal.rejections().stream().anyMatch(stop -> stop.reason().equals("unnamed")));
  }

  @Test
  void readsTheOriginalBlockOfACandidateDeckCellIncludedByTheLayout() {
    var site = beside();
    var deck = new Position(6, 64, 0);
    site.blocks.put(deck, "minecraft:bricks");
    site.builders.put(deck, new Builder(new Name("span"), false));
    site.firstBlocks.put(deck, new BlockState("minecraft:air", Map.of()));

    var trial = candidateTrial(site);

    assertInstanceOf(Supports.Answer.Placed.class, trial.answer());
    assertFalse(trial.question().world().owned(deck));
    assertEquals("minecraft:air", trial.question().world().block(deck).orElseThrow().block());
  }

  @Test
  void requiresBothTheBuilderAndItsCell() {
    var at = new Position(6, 52, 0);

    assertThrows(NullPointerException.class, () -> new Supports.Answer.Unknown(null, at));
    assertThrows(
        NullPointerException.class, () -> new Supports.Answer.Unknown(LANE, (Position) null));
  }
}
