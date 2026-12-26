package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.TunnelCoverTest.accept;
import static urban_infrastructure.authoring.TunnelCoverTest.asked;
import static urban_infrastructure.authoring.TunnelCoverTest.crossing;
import static urban_infrastructure.authoring.TunnelCoverTest.either;
import static urban_infrastructure.authoring.TunnelCoverTest.formation;
import static urban_infrastructure.authoring.TunnelCoverTest.standing;
import static urban_infrastructure.authoring.TunnelCoverTest.tunnel;

import earthworks.authoring.Formation;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Plants of two blocks in the way of a covered tunnel, over the histories that its line can have:
/// each design is solved and built, with a stand-in for the earthwork or without it, and solved
/// again with nothing changed. The line starts level at y 64 from x 0 to 40, clear from y 65 to 71,
/// with its roof at y 72 and 73.
final class TunnelPlantTest {
  private static final long END = 40;

  private static final BlockState AIR = new BlockState("minecraft:air", Map.of());

  private static final BlockState STONE = new BlockState("minecraft:stone", Map.of());

  private static final String NO_COVER = "of ground over its lining";

  private static final Set<String> TALL = Set.of("minecraft:tall_grass", "minecraft:large_fern");

  @Test
  void aLineRaisedOverAPlantThatItGaveUpSolvesAgain() {
    for (String type : List.of("std_covered", "both")) {
      for (long up = 1; up <= 2; up++) {
        for (long z : List.of(0L, -3L, 2L)) {
          var fitted = new Fitted(either(tunnel(type, 72)));
          fitted.plant(20, z, "tall_grass");
          String told = type + " up " + up + " z " + z;
          fitted.change(told);
          fitted.line(0, END, 64 + up, 0);
          fitted.change(told + " raised");
          fitted.line(0, END, 64, 0);
          fitted.change(told + " back");
        }
      }
    }
  }

  @Test
  void aTunnelThatGaveUpAPlantIsShortenedAndMovedFarAway() {
    for (String type : List.of("std_covered", "both")) {
      for (boolean earthwork : List.of(true, false)) {
        for (String plant : List.of("tall_grass", "large_fern")) {
          var fitted = new Fitted(either(tunnel(type, 72)));
          fitted.earthwork = earthwork;
          fitted.plant(36, 0, plant);
          String told = type + " " + plant + (earthwork ? "" : " alone");
          fitted.change(told);
          fitted.line(0, 10, 64, 0);
          fitted.change(told + " shorter");
          fitted.line(0, END, 64, 0);
          fitted.change(told + " longer");
          fitted.line(0, END, 64, 40);
          fitted.change(told + " far");
          fitted.line(0, END, 40, 0);
          fitted.change(told + " deep");
          fitted.line(0, 20, 64, 0);
          fitted.change(told + " home");
        }
      }
    }
  }

  /// An earthwork takes no plant into an opening of which the tunnel claims a part as a plant.
  @Test
  void aPlantPartlyInTheClearSpaceIsGivenUpWholeWithItsLineEitherWay() {
    // The plant stands at the top of the clear space and in the roof, and in the floor and at the
    // bottom of the clear space.
    for (long surface : List.of(70L, 63L)) {
      var fitted = new Fitted(tunnel("std_covered", surface));
      fitted.plant(20, 0, "tall_grass");
      Formation.Decoded claimed = fitted.change("surface " + surface);

      assertEquals("minecraft:air", original(claimed, 20, surface + 1, 0), "" + surface);
      assertEquals("minecraft:air", original(claimed, 20, surface + 2, 0), "" + surface);

      fitted.line(0, END, 64, 40);
      fitted.change("away from " + surface);
      assertEquals("minecraft:air", fitted.site.block(20, surface + 1, 0), "" + surface);
      assertEquals("minecraft:air", fitted.site.block(20, surface + 2, 0), "" + surface);
    }
  }

  @Test
  void aPlantThatARaisedLinePutsPartlyInTheClearSpaceIsGivenUp() {
    var fitted = new Fitted(tunnel("std_covered", 70));
    fitted.plant(20, 0, "large_fern");
    fitted.line(0, END, 63, 0);
    Formation.Decoded before = fitted.change("in the roof");
    assertEquals("minecraft:large_fern", original(before, 20, 71, 0));

    fitted.line(0, END, 64, 0);
    Formation.Decoded raised = fitted.change("raised");
    assertEquals("minecraft:air", original(raised, 20, 71, 0));
    assertEquals("minecraft:air", original(raised, 20, 72, 0));
  }

  @Test
  void aPlantInTheClearSpaceOrInTheWallsComesBackWhole() {
    for (long z : List.of(0L, 3L)) {
      var fitted = new Fitted(tunnel("std_covered", 67));
      fitted.plant(20, z, "tall_grass");
      fitted.change("z " + z);

      fitted.line(0, END, 64, 40);
      fitted.change("away, z " + z);
      assertEquals("minecraft:tall_grass", fitted.site.block(20, 68, z), "z " + z);
      assertEquals("minecraft:tall_grass", fitted.site.block(20, 69, z), "z " + z);
    }
  }

  /// A box that stands on tall grass takes the upper half with its floor, and an earthwork fills
  /// the ground under the box, the lower half with it.
  @Test
  void aPlantUnderTheFloorIsGivenUpToTheGroundThatFillsItsLowerHalf() {
    var fitted = new Fitted(tunnel("std_covered", 72));
    for (long z = -3; z <= 3; z++) {
      fitted.plant(20, z, "tall_grass");
    }
    fitted.line(0, END, 75, 0);
    Formation.Decoded claimed = fitted.change("on the plants");
    for (long z = -3; z <= 3; z++) {
      assertTrue(fitted.site.block(20, 74, z).startsWith("test:"), "" + z);
      assertEquals("minecraft:stone", fitted.site.block(20, 73, z), "" + z);
      assertEquals("minecraft:air", original(claimed, 20, 73, z), "" + z);
    }
    fitted.line(0, END, 76, 0);
    fitted.change("raised");
    fitted.line(0, END, 75, 40);
    fitted.change("moved away");
  }

  /// A plant of two blocks at every height around a box whose line is raised, lowered, shortened,
  /// moved and taken away, with the earthwork run after a change or left out.
  @Test
  void randomHistoriesLeaveNoHalfPlantAndSolveAgain() {
    var random = new Random(220);
    int changes = 0;
    int stops = 0;
    for (int history = 0; history < 24; history++) {
      long surface = 72;
      var fitted = new Fitted(either(tunnel(random.nextBoolean() ? "std_covered" : "both", 72)));
      for (long x = 1; x < END; x += 2) {
        for (long z = -4; z <= 4; z++) {
          if (random.nextInt(5) == 0) {
            fitted.plant(x, z, random.nextBoolean() ? "tall_grass" : "large_fern");
          }
        }
      }
      long y = surface + 2 - random.nextInt(13);
      long from = 0;
      long to = END;
      long z = 0;
      var told = new StringBuilder("history " + history + ": y " + y);
      fitted.line(from, to, y, z);
      fitted.change(told.toString());
      for (int step = 0; step < 6; step++) {
        long[] last = {from, to, y, z};
        switch (random.nextInt(8)) {
          case 0, 1 -> y += 1 + random.nextInt(3);
          case 2, 3 -> y -= 1 + random.nextInt(3);
          case 4 -> {
            from = random.nextInt(3) * 6L;
            to = END - random.nextInt(3) * 7L;
          }
          case 5 -> z += random.nextInt(5) - 2;
          case 6 -> y -= 8 + random.nextInt(8);
          default -> z = z < 20 ? 40 : 0;
        }
        y = Math.max(30, Math.min(surface + 3, y));
        fitted.earthwork = random.nextInt(4) > 0;
        told.append(", then x ").append(from).append(" to ").append(to).append(" y ").append(y);
        told.append(" z ").append(z).append(fitted.earthwork ? "" : " alone");
        fitted.line(from, to, y, z);
        changes++;
        if (!fitted.changes(told.toString())) {
          stops++;
          from = last[0];
          to = last[1];
          y = last[2];
          z = last[3];
          fitted.line(from, to, y, z);
        }
      }
      fitted.line(0, END, 64, -40);
      fitted.earthwork = true;
      fitted.change(told + ", then away");
    }
    assertTrue(stops * 10 < changes, stops + " of " + changes + " changes stopped");
  }

  /// Under a road whose surface completes the cover, a column asks nothing. The check counts the
  /// ground that an earthwork put on its roof as the solver does: over a plant that was given up,
  /// and over a space that a lowered line left.
  @Test
  void aColumnThatARoadCompletesIsJudgedAsTheSolverJudgesIt() {
    var planted = new Fitted(tunnel("std_covered", 72));
    for (long z = -3; z <= 3; z++) {
      planted.plant(30, z, "tall_grass");
    }
    crossing(planted.site, 76);
    standing(planted.site, 76);
    planted.site.bridge.put("min_cover", 3L);
    planted.solveTwice("over a plant");

    var lowered = new Fitted(tunnel("std_covered", 72));
    lowered.line(0, END, 65, 0);
    crossing(lowered.site, 77);
    standing(lowered.site, 77);
    lowered.site.bridge.put("min_cover", 3L);
    lowered.solveTwice("over the ground");
    lowered.line(0, END, 64, 0);
    lowered.solveTwice("lowered");
  }

  private static String original(Formation.Decoded formation, long x, long y, long z) {
    return formation.claims().stream()
        .filter(claim -> claim.x() == x && claim.z() == z)
        .filter(claim -> claim.fromY() <= y && y <= claim.toY())
        .map(claim -> claim.original().block())
        .findFirst()
        .orElse("no claim");
  }

  /// A tunnel on a site with plants, and the stand-in for the earthwork that fits it.
  private static final class Fitted {
    final BridgeSite site;

    boolean earthwork = true;

    /// Whether the earthwork holds ground for a design that has since been changed without it.
    private boolean leftBehind;

    /// The cells that the earthwork holds its ground in.
    private final Set<Position> filled = new LinkedHashSet<>();

    /// The columns that had a plant, by the cell of its lower half.
    private final List<Position> planted = new ArrayList<>();

    Fitted(BridgeSite site) {
      this.site = site;
    }

    void plant(long x, long z, String name) {
      var lower = new Position(x, site.ground.applyAsLong(x, z) + 1, z);
      var upper = new Position(x, lower.y() + 1, z);
      site.plants.put(lower, new BlockState("minecraft:" + name, Map.of("half", "lower")));
      site.plants.put(upper, new BlockState("minecraft:" + name, Map.of("half", "upper")));
      planted.add(lower);
    }

    void line(long from, long to, long y, long z) {
      site.bridge.put("path", List.of(new Position(from, y, z), new Position(to, y, z)));
    }

    /// Takes a change of the design, which has to solve, and gives what it claims at the end.
    Formation.Decoded change(String told) {
      return change(told, true);
    }

    private Formation.Decoded change(String told, boolean settles) {
      Outcome outcome = solve();
      if (outcome instanceof Stopped stopped) {
        throw new AssertionError(told + ": " + stopped.summary());
      }
      return taken((Solution) outcome, told, settles);
    }

    /// Solves, builds, runs the earthwork and solves again, which has to solve too.
    void solveTwice(String told) {
      change(told, false);
    }

    /// Takes a change of the design where it solves. One that stops may only lack cover, where
    /// ground that the line has left still lies over a space.
    boolean changes(String told) {
      Outcome outcome = solve();
      if (outcome instanceof Stopped stopped) {
        assertTrue(stopped.summary().contains(NO_COVER), told + ": " + stopped.summary());
        return false;
      }
      taken((Solution) outcome, told, true);
      return true;
    }

    private Outcome solve() {
      return new StructureSolver(TunnelStructure::read).solve(site.problem(), null);
    }

    /// Builds a solve, runs the earthwork, and solves and builds twice more with nothing changed.
    private Formation.Decoded taken(Solution first, String told, boolean settles) {
      // Ground that the earthwork left from an earlier line is ground to the next solve, and goes
      // when the earthwork runs, so the solve after that asks for its cover again. That is older
      // than the plants. Ground ahead of an end also takes its portal away until then, and this
      // stand-in names no builder, so the solve does not stop for it as it would on a site.
      boolean stale = earthwork && (leftBehind || aheadOfAnEnd());
      leftBehind = !earthwork && !filled.isEmpty();
      build(first, told);
      Solution last = first;
      for (int again = 1; again <= 2; again++) {
        Outcome outcome = solve();
        if (outcome instanceof Stopped stopped) {
          // A line lowered without its earthwork leaves a space under the ground that the earthwork
          // put, which the next solve finds as it would find a cave. That is older than the plants.
          assertTrue(
              !earthwork && !filled.isEmpty() && stopped.summary().contains(NO_COVER),
              told + ", solve " + again + " again: " + stopped.summary());
          break;
        }
        var next = (Solution) outcome;
        if (settles && (again > 1 || !stale)) {
          assertEquals(asked(last), asked(next), told + ", solve " + again + " again");
        }
        last = next;
        build(last, told);
      }
      return formation(last);
    }

    /// Whether ground that the earthwork holds stands in the two blocks ahead of an end.
    private boolean aheadOfAnEnd() {
      List<?> path = (List<?>) site.bridge.get("path");
      var start = (Position) path.getFirst();
      var end = (Position) path.getLast();
      return filled.stream()
          .anyMatch(at ->
              at.z() == start.z()
                  && (at.y() == start.y() + 1 || at.y() == start.y() + 2)
                  && (at.x() < start.x() && at.x() >= start.x() - 2
                      || at.x() > end.x() && at.x() <= end.x() + 2));
    }

    private void build(Solution solution, String told) {
      site.build(accept(site, solution));
      requireWhole(told);
      if (earthwork) {
        fill(formation(solution));
        requireWhole(told + ", after the earthwork");
      }
    }

    /// Puts ground in the air and in place of the plants from the height that each row asks down to
    /// the box, but for the openings, cuts the ground that lies over that height and over the first
    /// ground, and takes back the ground that no row asks for now.
    private void fill(Formation.Decoded asked) {
      for (Position at : filled) {
        if (site.now(at).equals(STONE)) {
          site.put(at, AIR);
        }
      }
      filled.clear();
      var open = new HashSet<Position>();
      for (Formation.Opening opening : asked.openings()) {
        for (long y = opening.fromY(); y <= opening.toY(); y++) {
          open.add(new Position(opening.x(), y, opening.z()));
        }
      }
      for (Formation.Row row : asked.rows()) {
        long first = Math.max(row.topY(), site.ground.applyAsLong(row.x(), row.z()));
        for (long y = first + 1; y < first + 30; y++) {
          var at = new Position(row.x(), y, row.z());
          if (site.now(at).equals(STONE)) {
            site.put(at, AIR);
          }
        }
        for (long y = row.topY(); y > 25; y--) {
          var at = new Position(row.x(), y, row.z());
          if (site.now(at).block().startsWith("test:")) {
            continue;
          }
          if (open.contains(at)) {
            continue;
          }
          if (TALL.contains(site.now(at).block())) {
            long other = site.now(at).property("half", "").equals("lower") ? y + 1 : y - 1;
            site.put(new Position(row.x(), other, row.z()), AIR);
            site.put(at, AIR);
          }
          if (site.now(at).equals(AIR)) {
            site.put(at, STONE);
            filled.add(at);
          }
        }
      }
    }

    private void requireWhole(String told) {
      for (Position lower : planted) {
        for (long y = lower.y() - 1; y <= lower.y() + 2; y++) {
          var at = new Position(lower.x(), y, lower.z());
          BlockState there = site.now(at);
          if (!TALL.contains(there.block())) {
            continue;
          }
          boolean isLower = there.property("half", "").equals("lower");
          var other = new Position(at.x(), isLower ? y + 1 : y - 1, at.z());
          assertEquals(there.block(), site.now(other).block(), told + ": half a plant at " + at);
        }
      }
    }
  }
}
