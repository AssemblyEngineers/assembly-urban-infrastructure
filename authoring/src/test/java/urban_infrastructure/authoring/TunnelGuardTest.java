package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.DesignEdit;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The protection that a tunnel's solve proposes, over the site of the tunnel's solver test: a
/// level line from x 0 to 40 at y 64, clear 5 wide from y 65 to 71 in a lining one block thick.
final class TunnelGuardTest {
  private static final Name GUARD = new Name("arch_guard");

  private static final Box AROUND = new Box(new Position(-1, 62, -4), new Position(41, 74, 4));

  private static BridgeSite tunnel() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.bridge.put("clear_width", 5L);
    site.bridge.put("type", "std_bored");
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
                " The protection arch_guard covers the bore and its lining, a box of 43 by 13 by"
                    + " 9 blocks from [-1, 62, -4] to [41, 74, 4]. It stays when the tunnel is"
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
    site.builders.put(new Position(20, 68, 4), new Builder(new Name("lamp"), false));
    site.builders.put(new Position(20, 68, 5), new Builder(new Name("beyond"), false));

    var guard = (DesignEdit.GuardBox) solved(site).edits().getFirst();

    assertEquals(
        List.of("cut", "deck", "lamp", "track", "under"),
        guard.allows().stream().map(Name::text).toList());
  }

  @Test
  void asksForNoneToBeTakenOutWhereTheTunnelAsksForNone() {
    BridgeSite site = tunnel();
    site.bridge.put("guard", 1);

    Solution solution = solved(site);

    assertEquals(List.of(new DesignEdit.RemoveGuard(GUARD)), solution.edits());
    assertTrue(!solution.summary().contains("protection"), solution.summary());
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
                    + " site. Rename that element, or set guard of the tunnel to none."),
        stopped.summary());
  }

  @Test
  void theBoxIsCutToTheSite() {
    BridgeSite site = tunnel();
    site.bounds = new Box(new Position(0, 0, -3), new Position(40, 127, 63));

    var guard = (DesignEdit.GuardBox) solved(site).edits().getFirst();

    assertEquals(new Box(new Position(0, 62, -3), new Position(40, 74, 4)), guard.box());
  }

  private static Solution solved(BridgeSite site) {
    return switch (new StructureSolver(TunnelStructure::read).solve(site.problem(), null)) {
      case Solution solution -> solution;
      case Stopped stopped -> throw new AssertionError(stopped.summary());
      default -> throw new AssertionError("neither solved nor stopped");
    };
  }

  private static Stopped stopped(BridgeSite site) {
    return switch (new StructureSolver(TunnelStructure::read).solve(site.problem(), null)) {
      case Stopped stopped -> stopped;
      default -> throw new AssertionError("solved");
    };
  }
}
