package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import earthworks.authoring.Formation;
import java.util.List;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.SolvedMember;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// What fixtures ask of an earthwork that fits them.
final class FixtureFormationTest {
  private static List<String> rows(Solution solution) {
    return Formation.decode(FixtureSite.formation(solution)).rows().stream()
        .map(row -> row.x() + " " + row.z() + " " + row.topY() + " " + row.clearAbove())
        .toList();
  }

  /// Each claim as `x z fromY toY holding original`.
  private static List<String> claims(Solution solution) {
    return Formation.decode(FixtureSite.formation(solution)).claims().stream()
        .map(claim ->
            claim.x()
                + " "
                + claim.z()
                + " "
                + claim.fromY()
                + " "
                + claim.toY()
                + " "
                + claim.holding()
                + " "
                + claim.original().block().replace("minecraft:", ""))
        .toList();
  }

  @Test
  void holdsTheGroundUnderEachPartAndClaimsItsCells() {
    FixtureSite site = FixtureSite.path(48);
    site.lamps.put("part", "mast");

    Solution solution = site.solved();

    SolvedMember member = solution.others().getFirst();
    assertEquals("formation", member.member().text());
    assertEquals(List.of("0 0 40 0", "24 0 40 0", "48 0 40 0"), rows(solution));
    assertEquals(
        List.of("0 0 41 46 HELD air", "24 0 41 46 HELD air", "48 0 41 46 HELD air"),
        claims(solution));
  }

  @Test
  void holdsNoGroundUnderABuiltBlockOrUnderAnArm() {
    FixtureSite site = FixtureSite.path(48);
    site.lamps.put("part", "pylon");
    site.blocks.put(new Position(24, 40, 0), "minecraft:stone_bricks");
    site.blocks.put(new Position(48, 41, 0), "minecraft:poppy");
    // Ground under an arm holds no part, so it has no row.
    site.blocks.put(new Position(0, 42, 1), "minecraft:dirt");

    Solution solution = site.solved();

    // The arms reach a block to each side of the pylons, over their feet.
    assertEquals(List.of("0 0 40 0", "48 0 40 0"), rows(solution));
    assertEquals(
        List.of("0 -1 43 43 HELD air", "0 0 41 43 HELD air", "0 1 43 43 HELD air"),
        claims(solution).subList(0, 3));
    assertEquals(1, claims(solution).stream().filter("48 0 41 41 HELD poppy"::equals).count());
  }

  @Test
  void holdsTheGroundOfAPartThatStandsBesideABank() {
    FixtureSite site = FixtureSite.path(24);
    site.lamps.put("part", "mast");
    site.ground = (x, z) -> z > 0 ? 43 : 40;

    Solution solution = site.solved();

    assertEquals(List.of("0 0 40 0", "24 0 40 0"), rows(solution));
  }

  @Test
  void holdsNoGroundUnderAPartDugIntoABank() {
    FixtureSite site = FixtureSite.path(24);
    site.lamps.put("part", "mast");
    // A bank that rises to the south from 2 over the line, about the first place alone.
    site.ground = (x, z) -> x < 12 && z >= 0 ? 42 + Math.min(z, 1) : 40;

    Solution solution = site.solved();

    assertEquals(List.of("24 0 40 0"), rows(solution));
  }

  @Test
  void holdsAColumnWhereThePartTakesAllTheGroundOverItsFoot() {
    FixtureSite site = FixtureSite.path(24);
    site.lamps.put("part", "mast");
    site.ground = (x, z) -> x == 0 && z == 0 ? 44 : 40;

    Solution solution = site.solved();

    // The mast at 0 stands 4 deep and its top is out of the ground.
    assertEquals(List.of("0 0 40 0", "24 0 40 0"), rows(solution));
  }

  @Test
  void holdsNoColumnWhereGroundStandsOverThePart() {
    FixtureSite site = FixtureSite.path(48);
    site.ground = (x, z) -> x == 0 ? 42 : 40;
    // Far over the part, as the roof of a cave is.
    site.blocks.put(new Position(24, 60, 0), "minecraft:stone");

    Solution solution = site.solved();

    assertEquals(List.of("48 0 40 0"), rows(solution));
  }

  @Test
  void holdsNoGroundUnderAPartOnItsHost() {
    FixtureSite site = FixtureSlotTest.lamps(FixtureSlotTest.wall(List.of()), "rail");

    Solution solution = site.solved();

    assertEquals(List.of(), rows(solution));
    assertFalse(claims(solution).isEmpty());
  }
}
