package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Tunnel;

/// Where the portals of a tunnel stand and what its formation asks outside them, over the stand-in
/// site of the bridge tests. The line is level at y 64, heading +x, from x 0 to 40. The bore is 5
/// wide and 7 high in one layer of lining, so it is clear from y 65 to 71, its roof is at y 72 and
/// 73, and a station has the cover it needs where the ground reaches y 75.
final class TunnelPortalSolveTest {
  private static final long END = 40;

  /// Ground that is level with the line before the tenth station and high from there on.
  private static BridgeSite cliff() {
    BridgeSite site = tunnel("std_bored");
    site.ground = (x, _) -> x < 10 ? 64 : 90;
    return site;
  }

  private static BridgeSite tunnel(String type) {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(END, 64, 0)));
    site.bridge.put("clear_width", 5L);
    site.bridge.put("type", type);
    site.ground = (_, _) -> 90;
    return site;
  }

  static String type(String name, String more) {
    return """

    tunnel_type %s {
      %s
      lining = [ { part = lining }, { part = lining where = roof }, { part = invert where = floor } ]
    }
    """
        .formatted(name, more);
  }

  @Test
  void aBoredEndIsLeftToTheApproachUpToTheCover() {
    BridgeSite site = cliff();

    Solution solution = solved(site);

    assertTrue(
        solution
            .summary()
            .contains(
                "The near portal stands at station 10 of the line, with 10 stations left to the"
                    + " approach. The far end, at station 40 of the line, faces ground and gets no"
                    + " portal."),
        solution.summary());
    assertTrue(solution.summary().contains("31 blocks long."), solution.summary());
    site.build(accept(site, solution));
    assertTrue(site.changes().keySet().stream().allMatch(at -> at.x() >= 9));
    // The headwall reaches three blocks past the lining and two over the roof.
    assertTrue(part(site, new Position(10, 75, 6)));
    assertTrue(part(site, new Position(10, 70, -6)));
    assertTrue(site.changes().keySet().stream().noneMatch(at -> at.x() == 9 && part(site, at)));
  }

  @Test
  void onlyTheOpenEndTakesAStationFromTheRibsAndLights() {
    BridgeSite site = cliff();

    Solved solved = accept(site, solved(site));
    Map<Position, String> cells = LaidCells.of(solved.line().sweep(), END + 1);

    assertEquals("BODY test:lining", cells.get(new Position(10, 68, 3)));
    assertEquals("BODY test:tunnel_rib", cells.get(new Position(11, 68, 3)));
    assertEquals("BODY test:tunnel_rib", cells.get(new Position(40, 68, 3)));
    assertEquals("BODY test:lining", cells.get(new Position(10, 72, 0)));
    assertEquals("BODY test:lamp_light", cells.get(new Position(40, 72, 0)));
  }

  @Test
  void theStationStaysOnceTheApproachIsCut() {
    List<List<Position>> paths =
        List.of(
            List.of(new Position(0, 64, 0), new Position(END, 64, 0)),
            List.of(new Position(0, 64, 0), new Position(END, 64, 14)),
            List.of(new Position(0, 64, 0), new Position(20, 64, 0), new Position(END, 64, 20)));
    for (List<Position> path : paths) {
      BridgeSite site = tunnel("std_bored");
      site.bridge.put("path", path);
      site.ground = (x, _) -> Math.clamp(64 + x, 64, 90);
      // The approach is cut by an earthwork that fits the tunnel.
      site.namers.put("fits", List.of(new Name("land")));
      Solution first = solved(site);
      assertTrue(first.summary().contains("The near portal stands at station"), first.summary());
      var open = TunnelCoverTest.kept(formation(first));
      assertTrue(open.stream().noneMatch(at -> at.x() == 0));
      site.build(accept(site, first));
      cut(site, formation(first));
      Map<Position, String> built = site.changes();

      Solution second = solved(site);

      assertEquals(first.summary(), second.summary());
      assertEquals(asked(first), asked(second));
      site.build(accept(site, second));
      var differ = new java.util.ArrayList<Position>(site.changes().keySet());
      differ.removeIf(at -> site.changes().get(at).equals(built.get(at)));
      assertEquals(List.of(), differ, path + " " + site.changes().size() + " " + built.size());
    }
  }

  @Test
  void aThinStationBesideTheMouthIsPartOfTheApproach() {
    BridgeSite site = cliff();
    site.ground = (x, _) -> x < 10 ? 64 : x == 14 ? 74 : 90;

    Solution solution = solved(site);

    assertTrue(
        solution.summary().contains("The near portal stands at station 15 of the line"),
        solution.summary());
  }

  @Test
  void theFormationAsksForTheFloorOutsideAndKeepsTheHillBehind() {
    BridgeSite site = tunnel("std_bored");
    site.ground = (x, _) -> Math.min(90, 64 + x);

    Formation.Decoded asked = formation(solved(site));

    Set<Formation.Row> outside =
        asked.rows().stream().filter(row -> row.x() < 11).collect(Collectors.toSet());
    assertTrue(!outside.isEmpty());
    assertTrue(outside.stream().allMatch(row -> row.topY() == 64));
    assertTrue(outside.stream().allMatch(row -> row.z() >= -6 && row.z() <= 6));
    // The portal is 13 wide, and the hill behind it stays with a face on every side.
    Set<Formation.Row> portal =
        asked.rows().stream().filter(row -> row.x() == 11).collect(Collectors.toSet());
    assertEquals(13, portal.size());
    assertTrue(portal.stream().allMatch(row -> row.topY() == 75 && row.faceMask() == 15));
  }

  @Test
  void aSlantedMouthKeepsTheGroundOverItsStair() {
    BridgeSite site = tunnel("std_bored");
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(END, 64, 14)));
    site.ground = (x, _) -> Math.clamp(64 + x, 64, 90);
    Solution solution = solved(site);

    site.build(accept(site, solution));

    // No column that the tunnel stands in above its floor is asked down to the floor.
    Set<Position> built =
        site.changes().keySet().stream()
            .filter(at -> at.y() > 64 && part(site, at))
            .map(at -> new Position(at.x(), 0, at.z()))
            .collect(Collectors.toSet());
    for (Formation.Row row : formation(solution).rows()) {
      assertTrue(row.topY() > 64 || !built.contains(new Position(row.x(), 0, row.z())), "" + row);
    }
    // Nor is one close behind the portal, which would leave a strip cut away there.
    for (Formation.Row row : formation(solution).rows()) {
      int out = row.x() < END / 2 ? -1 : 1;
      for (int back = 1; row.topY() == 64 && back <= 4; back++) {
        Position before = new Position(row.x() + out * back, 0, row.z());
        assertFalse(built.contains(before), "a strip behind the portal at " + row);
      }
    }
  }

  @Test
  void theApproachIsAskedForWhereTheGroundLiesUnderTheFloor() {
    for (String type : List.of("std_bored", "std_covered")) {
      BridgeSite site = tunnel(type);
      site.ground = (x, _) -> x < 10 && type.equals("std_bored") ? 61 : x < 0 ? 61 : 90;

      Formation.Decoded asked = formation(solved(site));

      long outside = type.equals("std_bored") ? 3 : -1;
      assertTrue(
          asked.rows().stream()
              .anyMatch(row -> row.x() == outside && row.z() == 0 && row.topY() == 64),
          type + " " + asked.rows());
    }
  }

  @Test
  void onlyNaturalGroundAheadMakesAnEndFaceGround() {
    for (var ahead : List.of("minecraft:cobblestone", "minecraft:dirt")) {
      BridgeSite site = tunnel("std_covered");
      site.ground = (_, _) -> 64;
      site.put(new Position(-1, 65, 0), new BlockState(ahead, Map.of()));

      String summary = solved(site).summary();

      assertEquals(
          ahead.equals("minecraft:cobblestone"),
          summary.contains("The near portal stands at station 0"),
          summary);
    }
  }

  @Test
  void aCarriedRoadIsAnsweredForOverTheApproachToo() {
    BridgeSite site = cliff();
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(END, 64, 0)));
    site.road.put("width", 5L);
    site.bridge.remove("path");
    site.bridge.remove("clear_width");
    site.bridge.put("carries", "road");

    Solved solved = accept(site, solved(site));

    for (long x : new long[] {0, 5, 20, END}) {
      var deck = new Position(x, 64, 0);
      assertTrue(
          solved.carried().stream().anyMatch(box -> HostLine.contains(box, deck)),
          x + " " + solved.carried());
    }
  }

  /// The clear space just past a mouth is the earthwork's to empty, so sand that lies on the hill
  /// there keeps what holds it.
  @Test
  void aHillOfSandBeforeAMouthLeavesItsSandOnSomething() {
    for (boolean carries : new boolean[] {false, true}) {
      for (long run : new long[] {1, 2}) {
        for (long deep = 1; deep <= 4; deep++) {
          BridgeSite site = tunnel("std_bored");
          if (carries) {
            carried(site);
          }
          site.ground = (x, _) -> Math.clamp(64 + x / run, 64, 90);
          sanded(site, deep);

          solved(site);
        }
      }
    }
  }

  /// A slanted mouth keeps ground over part of the way in, and the tunnel empties under it only
  /// where it takes no sand and leaves none on nothing. The deepest sand here reaches into the way
  /// in itself.
  @Test
  void aHillOfSandOverASlantedMouthLeavesItsSandOnSomething() {
    for (long deep = 1; deep <= 14; deep++) {
      BridgeSite site = slanted();
      sanded(site, deep);

      solved(site);
    }
  }

  @Test
  void somebodysBlockUnderTheGroundKeptOverASlantedMouthStops() {
    BridgeSite site = slanted();
    site.blocks.put(new Position(12, 68, 2), "minecraft:oak_planks");

    assertStops(site, "runs into the minecraft:oak_planks at [12, 68, 2]", "path");
  }

  /// A torch beside the road just before the mouth stands in the clear space, whether it was there
  /// before the first solve or was set after the build.
  @Test
  void aTorchBesideAStraightMouthStaysAndChangesNothing() {
    var at = new Position(9, 65, 2);
    var torch = new BlockState("minecraft:torch", Map.of());
    BridgeSite bare = cliff();
    Solution before = solved(bare);
    bare.build(accept(bare, before));
    Solution after = solved(bare);
    BridgeSite site = cliff();
    site.put(at, torch);

    Solution first = solved(site);
    assertEquals(before.data(), first.data());
    site.build(accept(site, first));
    assertEquals(torch.block(), site.now(at).block());

    BridgeSite later = cliff();
    later.build(accept(later, solved(later)));
    later.put(at, torch);
    Solution second = solved(later);
    assertEquals(after.data(), second.data());
    assertEquals(asked(before), asked(second));
    later.build(accept(later, second));
    assertEquals(torch.block(), later.now(at).block());
  }

  /// A clear width wider than the carried road reaches over what stands along that road, and the
  /// tunnel leaves it outside its portal.
  @Test
  void aFenceAlongACarriedRoadBeforeAMouthStays() {
    for (long width : new long[] {7, 9}) {
      BridgeSite site = cliff();
      carried(site);
      site.bridge.put("clear_width", width);
      var fence = new java.util.ArrayList<Position>();
      for (long x = 0; x < 9; x++) {
        fence.add(new Position(x, 65, -3));
        fence.add(new Position(x, 65, 3));
      }
      fence.forEach(at -> site.blocks.put(at, "minecraft:oak_fence"));

      site.build(accept(site, solved(site)));

      for (Position at : fence) {
        assertEquals("minecraft:oak_fence", site.now(at).block(), width + " " + at);
      }
    }
  }

  /// Where a line climbs into its hill, the floor asked for a column can stand as high as the foot
  /// of the way in over it, and that block is the earthwork's as well.
  @Test
  void aFloorAskedUnderAClimbingMouthIsNotEmptied() {
    BridgeSite site = tunnel("std_bored");
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(48, 70, 2)));
    site.bridge.put("clear_width", 6L);
    site.ground = (x, _) -> x < 14 ? 56 : Math.clamp(66 + 12 * (x - 14), 66, 95);
    var at = new Position(12, 66, 1);
    site.blocks.put(at, "minecraft:stone");

    site.build(accept(site, solved(site)));

    assertEquals("minecraft:stone", site.now(at).block());
  }

  @Test
  void aTreeInTheWayInIsLeftToTheEarthwork() {
    BridgeSite site = cliff();
    for (long y = 65; y <= 78; y++) {
      site.blocks.put(new Position(7, y, 0), "minecraft:oak_log");
    }
    site.blocks.put(new Position(7, 79, 0), "minecraft:oak_leaves");

    Solution solution = solved(site);

    assertFalse(solution.summary().contains("Trees felled"), solution.summary());
    site.build(accept(site, solution));
    assertEquals("minecraft:oak_log", site.now(new Position(7, 65, 0)).block());
  }

  @Test
  void aCarriedRoadOverLowerGroundOutsideThePortalsIsTold() {
    for (long ground : new long[] {63, 62}) {
      BridgeSite site = cliff();
      carried(site);
      site.ground = (x, _) -> x < 10 ? ground : 90;

      String told = solved(site).summary();

      String over =
          "The road is over lower ground at stations 0 to 9. An earthwork that lists the tunnel in"
              + " fits fills under the deck there";
      assertEquals(ground < 63, told.contains(over), told);
    }
  }

  @Test
  void aHeadwallThatIsNarrowLowOrOpenOverItsMouthFailsItsRow() {
    BridgeSite whole = cliff();
    String headwall = "portal_walls";
    assertTrue(solved(whole).summary().contains("31 blocks long."));
    // The lining reaches 3 to each side and 9 over the line, and the headwall 3 and 2 further.
    List<Position> missing =
        List.of(
            new Position(10, 68, -6),
            new Position(10, 68, 6),
            new Position(10, 75, 0),
            new Position(10, 74, 0));
    for (Position at : missing) {
      BridgeSite site = cliff();
      site.relaid = lowered -> without(lowered, at);

      var stopped =
          (Stopped) new StructureSolver(TunnelStructure::read).solve(site.problem(), null);
      assertTrue(stopped.summary().contains(headwall), at + " " + stopped.summary());
    }
  }

  @Test
  void leavesTheHostsBlocksButKeepsItsClearsAndOpenCellsInTheBore() throws IOException {
    BridgeSite site = tunnel("std_bored");
    carried(site);
    var stone = new BlockState("minecraft:stone", Map.of());
    var road = Formation.builder();
    road.hold(20, 0, 64, 66, stone);
    road.clear(21, 0, 65, 65, stone);
    road.hold(22, 0, 65, 65, stone).keepOpen(22, 0, 65, 65);
    road.hold(23, 0, 65, 65, stone).spill(23, 0, 65, 65);
    road.hold(24, 0, 65, 65, stone).seal(24, 0, 65, 65);
    road.hold(25, 0, 78, 78, stone);
    var bytes = new ByteArrayOutputStream();
    road.writeTo(bytes);
    site.roadFiles.put("formation", ByteBuffer.wrap(bytes.toByteArray()));

    Solution solution = solved(site);

    var claims = Formation.decode(solution.others().getFirst().data()).claims();
    for (int x = 20; x <= 24; x++) {
      int column = x;
      boolean taken =
          claims.stream()
              .anyMatch(claim ->
                  claim.x() == column
                      && claim.z() == 0
                      && claim.fromY() <= 65
                      && claim.toY() >= 65);
      assertEquals(x >= 21 && x <= 23, taken, "column " + x);
    }
    assertFalse(
        claims.stream()
            .anyMatch(claim ->
                claim.x() == 20 && claim.z() == 0 && claim.fromY() <= 66 && claim.toY() >= 66));
  }

  @Test
  void asksForMarkedClearsWhenTheRoadHoldsTheWholeOpening() throws IOException {
    BridgeSite site = tunnel("std_bored");
    carried(site);
    var stone = new BlockState("minecraft:stone", Map.of());
    var old = new ByteArrayOutputStream();
    Formation.builder().hold(20, 0, 65, 71, stone).writeTo(old);
    assertEquals(3, old.toByteArray()[4]);
    site.roadFiles.put("formation", ByteBuffer.wrap(old.toByteArray()));

    assertStops(site, "holds blocks up to [20, 71, 0]", "type");
    assertStops(
        site,
        "If the road only clears these cells, solve it again with a version of its extension that"
            + " marks cleared cells",
        "type");

    var updated = new ByteArrayOutputStream();
    Formation.builder().clear(20, 0, 65, 71, stone).writeTo(updated);
    assertEquals(4, updated.toByteArray()[4]);
    site.roadFiles.put("formation", ByteBuffer.wrap(updated.toByteArray()));
    solved(site);
  }

  @Test
  void stopsAtASignTooHighAboveARaisedWalk() throws IOException {
    BridgeSite site = tunnel("std_bored");
    carried(site);
    var stone = new BlockState("minecraft:stone", Map.of());
    var bytes = new ByteArrayOutputStream();
    Formation.builder().hold(20, 0, 64, 65, stone).hold(20, 0, 70, 70, stone).writeTo(bytes);
    site.roadFiles.put("formation", ByteBuffer.wrap(bytes.toByteArray()));

    assertStops(site, "holds blocks up to [20, 70, 0]", "type");
  }

  @Test
  void measuresHeadroomAboveTheSignOverARaisedWalk() throws IOException {
    BridgeSite site = tunnel("std_bored");
    carried(site);
    var stone = new BlockState("minecraft:stone", Map.of());
    var road = Formation.builder();
    road.hold(20, 0, 64, 65, stone);
    road.hold(20, 0, 67, 67, stone);
    road.clear(21, 0, 65, 65, stone);
    var bytes = new ByteArrayOutputStream();
    road.writeTo(bytes);
    site.roadFiles.put("formation", ByteBuffer.wrap(bytes.toByteArray()));

    Solution solution = solved(site);

    var claims = Formation.decode(solution.others().getFirst().data()).claims();
    assertTrue(
        claims.stream()
            .anyMatch(claim ->
                claim.x() == 20 && claim.z() == 0 && claim.fromY() == 66 && claim.toY() == 66));
  }

  /// Gives the tunnel the line of a road 5 wide to carry, in place of its own path.
  private static void carried(BridgeSite site) {
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(END, 64, 0)));
    site.road.put("width", 5L);
    site.bridge.remove("path");
    site.bridge.remove("clear_width");
    site.bridge.put("carries", "road");
  }

  /// A tunnel whose near mouth stands on a slant in a hill that rises along its line.
  private static BridgeSite slanted() {
    BridgeSite site = tunnel("std_bored");
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(END, 64, 14)));
    site.ground = (x, _) -> Math.clamp(64 + x, 64, 90);
    return site;
  }

  private static void sanded(BridgeSite site, long deep) {
    for (long x = -20; x <= 60; x++) {
      for (long z = -25; z <= 40; z++) {
        long top = site.ground.applyAsLong(x, z);
        for (long y = top; y > top - deep; y--) {
          site.blocks.put(new Position(x, y, z), "minecraft:sand");
        }
      }
    }
  }

  private static Lowering without(Lowering lowering, Position at) {
    var lowered = (Lowered) lowering;
    var cells = new java.util.LinkedHashMap<>(lowered.cells());
    cells.remove(at);
    return new Lowered(cells, lowered.slots());
  }

  @Test
  void aLineThatNeverHasTheCoverStops() {
    BridgeSite site = tunnel("std_bored");
    site.ground = (_, _) -> 73;

    assertStops(site, "has 0 blocks of ground over its lining at station 0", "path");
  }

  @Test
  void thinCoverFurtherInStillStops() {
    BridgeSite site = cliff();
    site.ground = (x, _) -> x < 10 ? 64 : x == 30 ? 74 : 90;

    assertStops(site, "has 1 block of ground over its lining at station 20", "path");
  }

  @Test
  void anEndThatFacesGroundGetsNoPortal() {
    BridgeSite site = tunnel("std_bored");

    Solution solution = solved(site);

    assertTrue(
        solution
            .summary()
            .contains(
                "The near end, at station 0 of the line, faces ground and gets no portal. The far"
                    + " end, at station 40 of the line, faces ground and gets no portal."),
        solution.summary());
    site.build(accept(site, solution));
    assertTrue(!part(site, new Position(0, 75, 6)));
  }

  /// The cutting of the road is rock at the first solve and air at the next, and the portals must
  /// not come with it. So the road decides, whatever stands before the ends.
  @Test
  void aRoadThatRunsOnPutsAPortalAtEachEndBeforeItsCuttingIsBuilt() {
    for (String type : List.of("std_covered", "std_bored")) {
      BridgeSite site = runningOn(type);
      Solution before = solved(site);
      assertTrue(
          before.summary().contains("The near portal stands at station 12 of the line."),
          before.summary());
      assertTrue(
          before.summary().contains("The far portal stands at station 28 of the line."),
          before.summary());

      BridgeSite cut = runningOn(type);
      emptied(cut, 0, 11);
      emptied(cut, 29, END);
      Solution after = solved(cut);

      assertEquals(before.summary(), after.summary());
      site.build(accept(site, before));
      cut.build(accept(cut, after));
      assertEquals(parts(site), parts(cut));
      assertTrue(parts(site).stream().anyMatch(at -> at.x() == 12 && at.z() == 6));
    }
  }

  /// Where the road ends with the tunnel, nothing leads on, and the ground decides.
  @Test
  void aRoadThatEndsInTheHillGetsNoPortalThere() {
    BridgeSite site = runningOn("std_covered");
    site.bridge.remove("to");

    Solution solution = solved(site);

    assertTrue(
        solution.summary().contains("The near portal stands at station 12 of the line."),
        solution.summary());
    assertTrue(
        solution.summary().contains("The far end, at station 40 of the line, faces ground"),
        solution.summary());
  }

  /// Two tunnels end to end are one bore, and stay one when the neighbor's clear space is built.
  @Test
  void anEndWhereAnotherTunnelGoesOnGetsNoPortal() {
    for (boolean built : new boolean[] {false, true}) {
      for (boolean position : new boolean[] {false, true}) {
        BridgeSite site = runningOn("std_covered");
        site.tunnelPeers.put("next", next(position));
        if (built) {
          emptied(site, 29, 40);
        }

        Solution solution = solved(site);

        assertTrue(
            solution.summary().contains("The near portal stands at station 12 of the line."),
            solution.summary());
        assertTrue(
            solution.summary().contains("The far end, at station 28 of the line, gets no portal"),
            solution.summary());
      }
    }
  }

  @Test
  void aTunnelFurtherOnOrOfAnotherRoadLeavesThePortal() {
    for (var change : Map.<String, Object>of("from", 30L, "carries", "lane").entrySet()) {
      BridgeSite site = runningOn("std_covered");
      Map<String, Object> next = next(false);
      next.put(change.getKey(), change.getValue());
      site.tunnelPeers.put("next", next);

      assertTrue(
          solved(site).summary().contains("The far portal stands at station 28 of the line."),
          change.toString());
    }
  }

  /// Its blocks stand until the plan of this solve is applied, so no portal can be built there yet.
  @Test
  void aNeighborThatIsTakenOutStillTakesTheRoadOn() {
    BridgeSite site = runningOn("std_covered");
    Map<String, Object> next = next(false);
    next.put("remove", 1);
    site.tunnelPeers.put("next", next);

    Solution solution = solved(site);

    assertTrue(
        solution.summary().contains("The far end, at station 28 of the line, gets no portal"),
        solution.summary());
  }

  /// The neighbor's own solve refuses each of these, so it takes the road nowhere.
  @Test
  void aNeighborWhoseEndsCannotBeReadLeavesThePortal() {
    for (Map<String, Object> ends :
        List.<Map<String, Object>>of(
            Map.of("from_at", List.of(29L, 64L)),
            Map.of("from_at", List.of(29L, 64L, 17L)),
            Map.of("from", 29L, "from_at", List.of(29L, 64L, 0L)),
            Map.of("from", 29L, "to", 41L),
            Map.of("from", 29L, "to", 29L),
            Map.of("from", -1L))) {
      BridgeSite site = runningOn("std_covered");
      Map<String, Object> next = next(false);
      next.remove("from");
      next.putAll(ends);
      site.tunnelPeers.put("next", next);

      String summary = solved(site).summary();

      assertTrue(
          summary.contains("The near portal stands at station 12 of the line."), ends + summary);
      assertTrue(
          summary.contains("The far portal stands at station 28 of the line."), ends + summary);
    }
  }

  /// The other tunnel goes by this one's design, so it is this one that says where it is built.
  @Test
  void aBoredTunnelThatStartsFurtherOnSaysSoBesideAnother() {
    for (boolean beside : new boolean[] {true, false}) {
      BridgeSite site = runningOn("std_bored");
      if (beside) {
        Map<String, Object> next = next(false);
        next.put("from", 4L);
        next.put("to", 11L);
        site.tunnelPeers.put("next", next);
      }
      for (long x = 12; x <= 15; x++) {
        for (long y = 65; y <= site.bounds.max().y(); y++) {
          for (long z = site.bounds.min().z(); z <= site.bounds.max().z(); z++) {
            site.blocks.put(new Position(x, y, z), "minecraft:air");
          }
        }
      }

      String summary = solved(site).summary();

      assertTrue(summary.contains("left to the approach"), summary);
      assertEquals(
          beside,
          summary.contains(
              "By the design another tunnel meets it at station 11, but it is built only from"
                  + " station 16."),
          summary);
    }
  }

  /// The same at the far end.
  @Test
  void aBoredTunnelThatEndsEarlierSaysSoBesideAnother() {
    BridgeSite site = runningOn("std_bored");
    site.tunnelPeers.put("next", next(false));
    for (long x = 25; x <= 28; x++) {
      for (long y = 65; y <= site.bounds.max().y(); y++) {
        for (long z = site.bounds.min().z(); z <= site.bounds.max().z(); z++) {
          site.blocks.put(new Position(x, y, z), "minecraft:air");
        }
      }
    }

    String summary = solved(site).summary();

    assertTrue(
        summary.contains(
            "another tunnel meets it at station 29, but it is built only up to station 24."),
        summary);
  }

  /// The near end goes by the last station of the tunnel before it.
  @Test
  void aTunnelThatComesUpToTheNearEndTakesItsPortal() {
    for (var ends :
        Map.<Map<String, Object>, Boolean>of(
                Map.of("from", 4L, "to", 11L), true,
                Map.of("from", 4L, "to", 10L), false,
                Map.of("from", 4L, "to_at", List.of(11L, 64L, 1L)), true,
                Map.of("from_at", List.of(4L, 64L, 1L), "to_at", List.of(10L, 64L, 1L)), false)
            .entrySet()) {
      BridgeSite site = runningOn("std_covered");
      Map<String, Object> before = next(false);
      before.remove("from");
      before.remove("to");
      before.putAll(ends.getKey());
      site.tunnelPeers.put("before", before);

      String summary = solved(site).summary();

      assertTrue(
          summary.contains(
              ends.getValue()
                  ? "The near end, at station 12 of the line, gets no portal"
                  : "The near portal stands at station 12 of the line."),
          ends + summary);
      assertTrue(summary.contains("The far portal stands at station 28 of the line."), summary);
    }
  }

  /// One station of the road past the end is enough for it to run on.
  @Test
  void aRoadThatRunsOnForOneStationPutsAPortalInTheHill() {
    BridgeSite site = runningOn("std_covered");
    site.bridge.put("to", 39L);

    String summary = solved(site).summary();

    assertTrue(summary.contains("The far portal stands at station 39 of the line."), summary);
  }

  /// A tunnel that takes the road on from station 29.
  private static Map<String, Object> next(boolean position) {
    var next = new java.util.HashMap<String, Object>();
    next.put("carries", "road");
    if (position) {
      next.put("from_at", List.of(29L, 64L, 1L));
    } else {
      next.put("from", 29L);
    }
    return next;
  }

  private static void emptied(BridgeSite site, long from, long to) {
    for (long x = from; x <= to; x++) {
      for (long y = 65; y <= 71; y++) {
        for (long z = -2; z <= 2; z++) {
          site.blocks.put(new Position(x, y, z), "minecraft:air");
        }
      }
    }
  }

  /// A tunnel over a part of its road, with both ends deep in the hill.
  private static BridgeSite runningOn(String type) {
    BridgeSite site = tunnel(type);
    carried(site);
    site.bridge.put("from", 12L);
    site.bridge.put("to", 28L);
    return site;
  }

  private static Set<Position> parts(BridgeSite site) {
    return site.changes().keySet().stream()
        .filter(at -> part(site, at))
        .collect(Collectors.toSet());
  }

  @Test
  void anEndThatOpensIntoAirGetsAPortal() {
    BridgeSite site = tunnel("std_bored");
    site.ground = (x, _) -> x < 0 ? 64 : 90;

    Solution solution = solved(site);

    assertTrue(
        solution.summary().contains("The near portal stands at station 0 of the line."),
        solution.summary());
    site.build(accept(site, solution));
    assertTrue(part(site, new Position(0, 75, 6)));
  }

  @Test
  void aFlushTypeSaysWhereTheMouthIsAndBuildsNothingMore() {
    BridgeSite site = cliff();
    site.types += type("flush_ends", "portal_form = flush");
    site.bridge.put("type", "flush_ends");

    Solution solution = solved(site);

    assertTrue(
        solution
            .summary()
            .contains(
                "The near mouth is at station 10 of the line, with 10 stations left to the"
                    + " approach."),
        solution.summary());
    site.build(accept(site, solution));
    assertTrue(site.changes().keySet().stream().allMatch(at -> Math.abs(at.z()) <= 3));
  }

  @Test
  void aCollarStandsOneStationOutOfTheGround() {
    BridgeSite site = cliff();
    site.types += type("ringed", "portal_form = collar");
    site.bridge.put("type", "ringed");

    Solution solution = solved(site);

    assertTrue(
        solution
            .summary()
            .contains(
                "The near portal stands at station 9 of the line, with 9 stations left to the"
                    + " approach."),
        solution.summary());
    assertTrue(solution.summary().contains("32 blocks long."), solution.summary());
  }

  @Test
  void aCoveredEndIsTheEndOfTheLine() {
    BridgeSite site = tunnel("std_covered");
    site.ground = (_, _) -> 64;

    Solution solution = solved(site);

    assertTrue(
        solution
            .summary()
            .contains(
                "The near portal stands at station 0 of the line. The far portal stands at station"
                    + " 40 of the line."),
        solution.summary());
  }

  @Test
  void aBlockWhereTheHeadwallGoesStops() {
    BridgeSite site = cliff();
    site.blocks.put(new Position(10, 68, 5), "minecraft:oak_planks");

    assertStops(site, "runs into the minecraft:oak_planks at [10, 68, 5]", "path");
  }

  @Test
  void aPortalOverAnAirPocketFoundsItsWallOnTheGroundBelow() {
    BridgeSite site = cliff();
    for (long y = 58; y <= 63; y++) {
      site.blocks.put(new Position(10, y, 5), "minecraft:air");
    }

    site.build(accept(site, solved(site)));

    for (long y = 58; y <= 63; y++) {
      assertTrue(part(site, new Position(10, y, 5)), "at " + y);
    }
  }

  /// Whether a plan of the solve writes a block of the tunnel in a cell.
  private static boolean part(BridgeSite site, Position at) {
    return site.changes().getOrDefault(at, "minecraft:air").startsWith("test:");
  }

  /// Takes down every column of the rows to the height that each asks, as an earthwork does where
  /// the ground stands higher.
  static void cut(BridgeSite site, Formation.Decoded asked) {
    for (Formation.Row row : asked.rows()) {
      for (long y = 100; y > row.topY(); y--) {
        var at = new Position(row.x(), y, row.z());
        String block = site.now(at).block();
        if (!block.equals("minecraft:air") && !block.startsWith("test:")) {
          site.put(at, new BlockState("minecraft:air", Map.of()));
        }
      }
    }
  }

  static Formation.Decoded formation(Solution solution) {
    return Formation.decode(solution.others().getFirst().data());
  }

  private static String asked(Solution solution) {
    Formation.Decoded asked = formation(solution);
    return asked.rows() + " " + TunnelCoverTest.kept(asked).stream().sorted().toList();
  }

  static Solution solved(BridgeSite site) {
    return switch (new StructureSolver(TunnelStructure::read).solve(site.problem(), null)) {
      case Solution solution -> solution;
      case Stopped stopped -> throw new AssertionError(stopped.summary());
      default -> throw new AssertionError("neither solved nor stopped");
    };
  }

  private static void assertStops(BridgeSite site, String words, String member) {
    var stopped = (Stopped) new StructureSolver(TunnelStructure::read).solve(site.problem(), null);
    assertTrue(stopped.summary().contains(words), stopped.summary());
    assertEquals(
        member,
        stopped.stops().getFirst().subject().orElseThrow().member().text(),
        stopped.summary());
  }

  /// Takes a solve as an editor does: its solved files and its store are the tunnel's from now on.
  static Solved accept(BridgeSite site, Solution solution) {
    ByteBuffer formation = solution.others().getFirst().data();
    Solved solved;
    try {
      solved =
          Solved.read(
              solution.data(),
              StructureRoles.ALL,
              Tunnel.inputs(site.problem().element()),
              formation);
    } catch (LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
    site.files.put("solved", solution.data());
    site.files.put("formation", formation);
    for (var store : solution.storeFiles()) {
      site.stores.put(store.name().filename(), store.data());
    }
    return solved;
  }
}
