package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import earthworks.authoring.NaturalGround;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Conduit;
import urban_infrastructure.authoring.check.CheckBore;

final class ConduitCoverTest {
  /// A bored conduit 60 long under level ground, that a road crosses at station 30.
  private static BridgeSite sewerUnderARoad() {
    var site = new BridgeSite();
    site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(60, 64, 0)));
    site.bridge.put("type", "std_sewer");
    // A size of its own draws no section of the kit.
    site.bridge.put("clear_width", 3L);
    site.ground = (_, _) -> 75;
    TunnelCoverTest.crossing(site, 75);
    TunnelCoverTest.standing(site, 75);
    return site;
  }

  /// The cover that stands over a bored column counts over a dry cave too, although the road makes
  /// the column one that asks for its ground.
  @Test
  void aBoredConduitUnderARoadSolvesOverADryCave() {
    BridgeSite site = sewerUnderARoad();
    for (long x = 20; x <= 40; x++) {
      for (long z = -5; z <= 5; z++) {
        for (long y = 70; y <= 72; y++) {
          site.blocks.put(new Position(x, y, z), "minecraft:air");
        }
      }
    }

    Outcome outcome =
        new StructureSolver(Conduit.KIND, ConduitStructure::read).solve(site.problem(), null);

    assertTrue(outcome instanceof Solution, outcome.toString());
  }

  /// An earthwork that fits the conduit reads this from its formation and keeps the passage empty.
  @Test
  void theFormationKeepsThePassageOpenButNotItsLining() throws IOException {
    var solution =
        (Solution)
            new StructureSolver(Conduit.KIND, ConduitStructure::read)
                .solve(sewerUnderARoad().problem(), null);

    List<Formation.Claim> open =
        Formation.decode(solution.others().getFirst().data()).claims().stream()
            .filter(claim -> claim.x() == 10 && claim.keptOpen())
            .toList();

    assertEquals(
        Set.of(-1, 0, 1), open.stream().map(Formation.Claim::z).collect(Collectors.toSet()));
    assertTrue(open.stream().allMatch(claim -> claim.fromY() == 65), open.toString());
  }

  @Test
  void theCheckIsToldThatTheColumnsOfABoredStationAreBored() {
    BridgeSite site = sewerUnderARoad();
    var problem = site.problem();
    StructureRecord record = StructureRecord.open(problem);
    var before = HostBlocks.over(problem, record.before());
    var design = ConduitStructure.read(problem, before);
    var context = new StructureContext(problem, before, NaturalGround.read(problem), design);
    TypeLayout layout = design.lay();
    var lowered = (Lowered) problem.lower(design.forms(layout, layout.cells()));
    design.requireSite(context.withHostBlocks(layout), record, layout, lowered);
    var changes = StructureChanges.of(context, record, lowered, Set.of());

    List<CheckBore.Covered> covered =
        StructureSolver.request(context, record, layout, lowered, changes)
            .bore()
            .orElseThrow()
            .covered();

    assertFalse(covered.isEmpty());
    assertTrue(covered.stream().allMatch(CheckBore.Covered::bored), covered.toString());
  }
}
