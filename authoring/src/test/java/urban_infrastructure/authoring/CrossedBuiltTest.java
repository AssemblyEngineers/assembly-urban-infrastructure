package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;

/// A support never stands on what a crossed element built, in the trial and in the bridge's own
/// solve.
final class CrossedBuiltTest {
  private static final Name LANE = new Name("lane");

  /// The first cell above the ground between the banks, where a footing on it lies.
  private static final long ON_GROUND = 49;

  @ParameterizedTest
  @CsvSource({
    "surface, minecraft:stone, 3",
    "surface, minecraft:dirt, 5",
    "surface, minecraft:stone_bricks, 3",
    "edge, minecraft:stone, 5",
    "edge, minecraft:dirt, 3",
    "edge, minecraft:stone_bricks, 5",
    "body, minecraft:stone, 3",
    "body, minecraft:dirt, 5",
    "body, minecraft:stone_bricks, 3"
  })
  void aPierKeepsOffAWallOfACrossedRoad(String role, String block, int height) {
    for (boolean standing : new boolean[] {false, true}) {
      var held = wallSite(0, block);
      cross(held, wall(20, 20, 0, 49, 49 + height - 1, part(role, block)), standing);
      assertRefusedOverLane(held);

      var free = wallSite(4, block);
      cross(free, wall(20, 20, 0, 49, 49 + height - 1, part(role, block)), standing);
      var place = placed(free).places().getFirst();
      assertTrue(place.station() != 20, place.toString());
      assertEquals(List.of(OptionalLong.of(ON_GROUND)), place.footings());
      free.solved();
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void aPierInWaterKeepsOffAWallOnTheBed(boolean standing) {
    var site = fixed(0);
    site.bridge.put("in_water", 1);
    for (int x = 3; x < 38; x++) {
      for (int z = -6; z <= 6; z++) {
        for (int y = 49; y <= 54; y++) {
          site.blocks.put(new Position(x, y, z), "minecraft:water");
        }
      }
    }
    assertEquals(List.of(OptionalLong.of(ON_GROUND)), placed(site).places().getFirst().footings());

    cross(site, wall(20, 20, 0, 49, 51, SolvedExample.DECK), standing);

    assertRefusedOverLane(site);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void bentsKeepOffAWall(boolean standing) {
    var site = BridgeSite.straight("std_bents", 40);
    site.ground = (x, _) -> x <= 2 || x >= 38 ? 63 : 48;
    var bare = placed(site).places();
    var station = bare.getFirst().station();
    assertTrue(bare.getFirst().footings().contains(OptionalLong.of(ON_GROUND)), bare.toString());

    var cells = new ArrayList<SolvedCell>();
    for (int z = -3; z <= 3; z++) {
      cells.addAll(wall(station, station, z, 49, 51, SolvedExample.DECK));
    }
    cross(site, cells, standing);

    if (site.trial().answer() instanceof Supports.Answer.Refused) {
      assertRefusedOverLane(site);
      return;
    }
    for (var place : placed(site).places()) {
      assertFalse(place.footings().contains(OptionalLong.of(52)), place.toString());
    }
    site.solved();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void anAbutmentKeepsOffAWall(boolean standing) {
    var site = fixed(0);
    site.ground = (x, _) -> x <= 2 ? 58 : x >= 38 ? 63 : 48;
    placed(site);

    var cells = new ArrayList<SolvedCell>();
    for (int z = -3; z <= 3; z++) {
      cells.addAll(wall(-2, 2, z, 59, 61, SolvedExample.DECK));
    }
    cross(site, cells, standing);

    assertRefusedOverLane(site);
  }

  @Test
  void aDeckDoesNotLieOnAWall() {
    long span = placed(fixed(0)).longestSpan();
    var site = fixed(0);
    var cells = new ArrayList<SolvedCell>();
    for (int z = -1; z <= 1; z++) {
      cells.addAll(wall(10, 10, z, 49, 63, SolvedExample.DECK));
      cells.addAll(wall(30, 30, z, 49, 63, SolvedExample.DECK));
    }
    cross(site, cells, true);

    assertEquals(span, placed(site).longestSpan());
    site.solved();
  }

  @Test
  void groundThatARoadGivesBackStillBears() {
    var site = fixed(0);
    cross(site, wall(20, 20, 0, 49, 51, SolvedExample.GROUND), true);

    assertEquals(List.of(OptionalLong.of(52)), placed(site).places().getFirst().footings());
    site.solved();
  }

  /// The same site, on which a wall of this block is ground elsewhere. Stone bears as rock. Dirt
  /// bears only a support on firm ground, and so do stone bricks that the site takes for natural.
  private static BridgeSite wallSite(int within, String block) {
    var site = fixed(within);
    if (!block.equals("minecraft:stone")) {
      site.types = site.types.replace("part = pier", "bearing = ground part = pier");
      site.extraNatural.add(block);
    }
    return site;
  }

  /// One pier at the middle, which may stand that far from it.
  private static BridgeSite fixed(int within) {
    var site = BridgeSite.straight("fixed", 40);
    site.types =
        """
        bridge_type fixed {
          abutment = abutment
          supports = [{ part = pier at = 1/2 within = %d long = 1 wide = 1 }]
        }
        """
            .formatted(within);
    site.ground = (x, _) -> x <= 2 || x >= 38 ? 63 : 48;
    return site;
  }

  private static Part part(String role, String block) {
    var found =
        SolvedExample.ROLES.stream()
            .filter(one -> one.name().text().endsWith(":" + role))
            .findFirst()
            .orElseThrow();
    return Part.of(found, "w0", new BlockState(block, Map.of()));
  }

  private static List<SolvedCell> wall(int fromX, int toX, int z, int fromY, int toY, Part part) {
    var cells = new ArrayList<SolvedCell>();
    for (int x = fromX; x <= toX; x++) {
      for (int y = fromY; y <= toY; y++) {
        var expected = part == SolvedExample.GROUND ? SolvedExample.BRICKS : null;
        cells.add(new SolvedCell(new Position(x, y, z), expected, part));
      }
    }
    return cells;
  }

  /// Names a road at x 8 in `crosses`, with these blocks, which the world holds if it is built.
  private static void cross(BridgeSite site, List<SolvedCell> cells, boolean standing) {
    site.lane.put("line", List.of(new Position(8, 49, -10), new Position(8, 49, 10)));
    site.lane.put("width", 1L);
    site.bridge.put("crosses", List.of("lane"));
    var inputs = new SolvedInputs(LANE, SolvedExample.digest(1));
    site.laneFiles.put("solved", SolvedWriter.write(1, inputs, null, null, cells));
    if (standing) {
      for (var cell : cells) {
        site.blocks.put(cell.at(), cell.part().content().block());
        site.builders.put(cell.at(), new Builder(LANE, false));
      }
    }
  }

  /// The trial's answer, which the bridge's own placement has to give as well.
  private static Supports.Answer.Placed placed(BridgeSite site) {
    var placed = assertInstanceOf(Supports.Answer.Placed.class, site.trial().answer());
    assertEquals(TypeSupports.place(site.design()).outcome().answer(), placed);
    return placed;
  }

  /// The trial and the solve stop at the same cell. The solve checks its blocks after it has placed
  /// the supports, as the trial does, so the two are compared on what they refuse.
  private static void assertRefusedOverLane(BridgeSite site) {
    var refusal = assertInstanceOf(Supports.Answer.Refused.class, site.trial().answer());
    assertEquals(Optional.of(LANE), refusal.rejections().getFirst().crossed());
    var stop = site.stopped().stops().getFirst();
    assertEquals(refusal.rejections().getFirst().box(), stop.box());
    assertTrue(stop.reason().contains("lane"), stop.reason());
  }
}
