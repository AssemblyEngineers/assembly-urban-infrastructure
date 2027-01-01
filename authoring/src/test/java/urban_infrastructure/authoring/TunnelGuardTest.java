package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.DesignEdit;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Tunnel;

/// The protection that a tunnel's solve proposes, over the site of the tunnel's solver test: a
/// level line from x 0 to 40 at y 64, clear 5 wide from y 65 to 71 in a lining one block thick.
final class TunnelGuardTest {
  private static final Name GUARD = new Name("arch_guard");

  private static final Box AROUND = new Box(new Position(0, 63, -3), new Position(40, 73, 3));

  private static final int BORE = 0;

  private static final int NONE = 1;

  private static BridgeSite tunnel() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.bridge.put("clear_width", 5L);
    site.bridge.put("type", "std_bored");
    site.bridge.put("guard", BORE);
    site.ground = (_, _) -> 90;
    return site;
  }

  @Test
  void theListOfAllowedElementsHasEachOnceWithoutTheTunnel() {
    var tube = new Name("tube");

    assertEquals(
        List.of(new Name("cut"), new Name("lamps"), new Name("road")),
        TunnelGuard.allowed(
            tube,
            List.of(new Name("road"), new Name("cut"), tube),
            List.of(new Name("lamps"), new Name("road"), tube)));
  }

  @Test
  void proposesABoxAroundTheBoreAndItsLiningAndSaysSo() {
    Solution solution = solved(tunnel());

    assertEquals(
        List.of(new DesignEdit.GuardBox(GUARD, AROUND, Optional.empty(), List.of())),
        solution.edits());
    assertTrue(
        solution
            .summary()
            .contains(
                " The protection arch_guard covers the bore and its lining, a box of 41 by 11 by"
                    + " 7 blocks from [0, 63, -3] to [40, 73, 3]. It stays when the tunnel is"
                    + " deleted, and a plan then stops until it is deleted too or no longer allows"
                    + " arch."),
        solution.summary());
  }

  /// An earthwork that is fitted to the tunnel, and a lamp whose block already stands in the bore.
  @Test
  void letsThroughWhatNamesTheTunnelAndWhatStandsInTheBox() {
    BridgeSite site = tunnel();
    site.namers.put("fits", List.of(new Name("cut")));
    site.namers.put("on", List.of(new Name("track")));
    site.namers.put("carries", List.of(new Name("deck")));
    site.namers.put("crosses", List.of(new Name("under")));
    site.builders.put(new Position(20, 68, 3), new Builder(new Name("lamp"), false));
    site.builders.put(new Position(20, 68, 4), new Builder(new Name("beyond"), false));

    assertEquals(List.of("cut", "deck", "lamp", "track", "under"), allows(site));
  }

  /// Nothing of the two roads is built yet, so only the tunnel's own members name them.
  @Test
  void letsThroughTheRoadThatTheTunnelCarriesAndTheOneThatItCrosses() {
    BridgeSite site = tunnel();
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.road.put("width", 5L);
    site.lane.put("line", List.of(new Position(30, 82, -20), new Position(30, 82, 20)));
    site.lane.put("width", 1L);
    site.bridge.remove("path");
    site.bridge.remove("clear_width");
    site.bridge.put("carries", "road");
    site.bridge.put("crosses", List.of("lane"));

    assertEquals(List.of("lane", "road"), allows(site));
  }

  /// The ground is level with the line before the tenth station, so the near portal stands there,
  /// and its headwall is three blocks past the lining and two over the roof.
  @Test
  void theBoxOfATunnelWithAPortalHoldsTheBoreAndNotTheHeadwall() {
    BridgeSite site = tunnel();
    site.ground = (x, _) -> x < 10 ? 64 : 90;

    assertEquals(new Box(new Position(10, 63, -3), new Position(40, 73, 3)), box(site));
  }

  @Test
  void theBoxIsCutToTheTopAndTheSidesOfTheSite() {
    var site = new Box(new Position(0, 0, -2), new Position(8, 75, 2));

    Box box =
        TunnelGuard.box(List.of(new Position(-1, 70, -3), new Position(9, 80, 3)), Map.of(), site);

    assertEquals(new Box(new Position(0, 70, -2), new Position(8, 75, 2)), box);
  }

  @Test
  void aTunnelWithoutGuardOffersNoEditAndAsksTheEngineNothingAboutOne() {
    BridgeSite asking = tunnel();
    BridgeSite site = tunnel();
    site.bridge.remove("guard");
    solved(asking);

    Solution solution = solved(site);

    assertEquals(List.of(), solution.edits());
    assertFalse(solution.summary().contains("protection"), solution.summary());
    // The one question more of a tunnel with a protection is who built in its box, the last one.
    assertEquals(asking.asked.subList(0, asking.asked.size() - 1), site.asked);
    assertEquals(41 * 11 * 7, asking.asked.getLast().size());
    assertTrue(asking.namersAsked.contains("fits"));
    assertFalse(site.namersAsked.contains("fits"));
  }

  @Test
  void aTunnelWithoutGuardSolvesWhereAnElementHasTheNameOfAProtection() {
    BridgeSite site = tunnel();
    site.bridge.remove("guard");
    site.namers.put("fits", List.of(GUARD));
    site.builders.put(new Position(20, 68, 3), new Builder(GUARD, false));

    assertEquals(List.of(), solved(site).edits());
  }

  @Test
  void asksForNoneToBeTakenOutWhereTheTunnelAsksForNone() {
    BridgeSite site = tunnel();
    site.bridge.put("guard", NONE);

    Solution solution = solved(site);

    assertEquals(List.of(new DesignEdit.RemoveGuard(GUARD)), solution.edits());
    assertFalse(solution.summary().contains("protection"), solution.summary());
  }

  @Test
  void takesTheProtectionOutWithTheTunnelAndLeavesItWithoutGuard() {
    BridgeSite site = tunnel();
    site.bridge.put("remove", 1);

    assertEquals(List.of(new DesignEdit.RemoveGuard(GUARD)), solved(site).edits());

    site.bridge.remove("guard");
    assertEquals(List.of(), solved(site).edits());
  }

  @Test
  void stopsWhereTheNameOfTheProtectionIsThatOfAnElement() {
    BridgeSite site = tunnel();
    site.namers.put("fits", List.of(GUARD));

    Stopped stopped = stopped(site);

    assertTrue(
        stopped
            .summary()
            .contains(
                "cannot propose its protection, since arch_guard is the name of an element of the"
                    + " assembly. Rename that element, or take guard out of the tunnel."),
        stopped.summary());
  }

  private static Box box(BridgeSite site) {
    return ((DesignEdit.GuardBox) solved(site).edits().getFirst()).box();
  }

  private static List<String> allows(BridgeSite site) {
    var guard = (DesignEdit.GuardBox) solved(site).edits().getFirst();
    return guard.allows().stream().map(Name::text).toList();
  }

  private static Solution solved(BridgeSite site) {
    return switch (new StructureSolver(Tunnel.KIND, TunnelStructure::read)
        .solve(site.problem(), null)) {
      case Solution solution -> solution;
      case Stopped stopped -> throw new AssertionError(stopped.summary());
      default -> throw new AssertionError("neither solved nor stopped");
    };
  }

  private static Stopped stopped(BridgeSite site) {
    return switch (new StructureSolver(Tunnel.KIND, TunnelStructure::read)
        .solve(site.problem(), null)) {
      case Stopped stopped -> stopped;
      default -> throw new AssertionError("solved");
    };
  }
}
