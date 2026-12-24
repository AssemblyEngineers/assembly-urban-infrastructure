package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import earthworks.authoring.Formation;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.SolvedMember;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;

final class BridgeFormationTest {
  /// The rows of a solution's formation, by x.
  private static Map<Integer, List<Formation.Row>> rows(Solution solution) {
    SolvedMember member = solution.others().getFirst();
    assertEquals("formation", member.member().text());
    var rows = new TreeMap<Integer, List<Formation.Row>>();
    for (Formation.Row row : Formation.decode(member.data()).rows()) {
      rows.computeIfAbsent(row.x(), _ -> new java.util.ArrayList<>()).add(row);
    }
    return rows;
  }

  private static List<String> heights(List<Formation.Row> rows) {
    return rows.stream()
        .map(row -> row.z() + " at " + row.topY() + " clear " + row.clearAbove())
        .toList();
  }

  @Test
  void asksForTheAbutmentsAndTheGroundOfEachSupportAndNothingUnderASpan() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> x <= 0 || x >= 40 ? 70 : 40;

    var rows = rows(site.solved());

    assertEquals(
        List.of("-1 at 63 clear 9", "0 at 63 clear 9", "1 at 63 clear 9"), heights(rows.get(0)));
    assertEquals(heights(rows.get(0)), heights(rows.get(40)));
    assertEquals(
        "[0, 7, 8, 9, 10, 15, 16, 17, 18, 22, 23, 24, 25, 30, 31, 32, 33, 40]",
        rows.keySet().toString());
    // Over a footing the air is kept up to the soffit, which is at 64.
    assertEquals(
        List.of("-1 at 40 clear 23", "0 at 40 clear 23", "1 at 40 clear 23", "2 at 40 clear 23"),
        heights(rows.get(10)));
  }

  /// A valley with the spur of a hill, which rises 1 in 2 toward the low z and stands `over` blocks
  /// over the deck beside its left edge, from x 40 to 50.
  private static BridgeSite besideASpur(long over) {
    BridgeSite site = BridgeSite.straight("std_bents", 91);
    site.bridge.put("width", 5L);
    site.ground =
        (x, z) -> {
          long base = x <= 1 || x >= 90 ? 63 : Math.max(54, 63 - Math.min(x - 1, 90 - x));
          long spur =
              Math.round(64 + over + 0.5 * (-3 - z) - Math.max(0, Math.abs(x - 45) - 5) * 0.5);
          return Math.min(90, Math.max(base, spur));
        };
    // Soil over rock.
    for (long x = -3; x <= 94; x++) {
      for (long z = -12; z <= 6; z++) {
        for (long y = 50; y <= site.ground.applyAsLong(x, z); y++) {
          site.blocks.put(new Position(x, y, z), "minecraft:dirt");
        }
      }
    }
    return site;
  }

  @Test
  void holdsTheTopOfAHillThatStandsOverTheSoffitBesideTheDeck() {
    var rows = rows(besideASpur(5).solved()).get(45);

    // The column beside the deck, at z -3, is held where the hill stands. The deck's left edge at
    // z -2 has the hill over its soffit too, and is asked nothing of.
    assertEquals("-3 at 69 clear 0", heights(rows).getFirst());
    assertEquals(List.of(), rows.stream().filter(row -> row.z() == -2).toList());
  }

  @Test
  void asksNothingOfAColumnWhoseHillReachesTheTopOfTheDeclaredBox() {
    var rows = rows(besideASpur(9).solved()).get(45);

    assertEquals(List.of(), rows.stream().filter(row -> row.z() <= -2).toList());
  }

  @Test
  void givesAnAbutmentsColumnTheHeightOfTheDeckThereOnAClimbOnASlant() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 72, 40)));
    site.road.put("width", 5L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");
    site.bridge.put("from", 5L);
    site.bridge.put("to", 28L);

    var rows = rows(site.solved()).get(1);

    // The deck of this column is at 64, at the station before the first of the stretch.
    assertEquals(List.of("3 at 63 clear 9", "4 at 64 clear 9"), heights(rows));
  }

  @Test
  void zzprobe() {
    for (int over : new int[] {1, 3, 5, 9}) {
      BridgeSite site = BridgeSite.straight("std_bents", 91);
      site.bridge.put("width", 5L);
      site.ground =
          (x, z) -> {
            long base = x <= 1 || x >= 90 ? 63 : Math.max(54, 63 - Math.min(x - 1, 90 - x));
            long spur =
                Math.round(64 + over + 0.5 * (-3 - z) - Math.max(0, Math.abs(x - 45) - 5) * 0.5);
            return Math.min(90, Math.max(base, spur));
          };
      // Soil over rock.
      for (long x = -3; x <= 94; x++) {
        for (long z = -12; z <= 6; z++) {
          for (long y = 50; y <= site.ground.applyAsLong(x, z); y++) {
            site.blocks.put(new Position(x, y, z), "minecraft:dirt");
          }
        }
      }
      try {
        var solution = site.solved();
        System.out.println("PROBE " + over + " " + solution.summary());
        rows(solution)
            .forEach((x, r) -> {
              if (x > 35 && x < 56) System.out.println("PROBE " + x + " " + heights(r));
            });
      } catch (AssertionError e) {
        System.out.println("PROBE " + over + " " + e.getMessage());
      }
    }
  }

  @Test
  void facesEachAbutmentTowardTheSpanAndNothingElse() {
    BridgeSite site = BridgeSite.straight("std_piers", 40);
    site.ground = (x, _) -> x <= 0 || x >= 40 ? 70 : 40;

    var faced =
        Formation.decode(site.solved().others().getFirst().data()).rows().stream()
            .filter(row -> row.faceMask() != 0)
            .map(row -> row.x() + "," + row.z() + " " + row.faceMask())
            .toList();

    // East is 2 and west is 1.
    assertEquals(List.of("0,-1 2", "0,0 2", "0,1 2", "40,-1 1", "40,0 1", "40,1 1"), faced);
  }

  @Test
  void claimsEveryCellThatItFills() {
    BridgeSite site = BridgeSite.straight("std_piers", 40).valley(40);
    Solution solution = site.solved();
    Solved solved = site.accept(solution);
    site.build(solved);

    var claimed =
        Formation.decode(solution.others().getFirst().data()).claims().stream()
            .flatMap(claim ->
                IntStream.rangeClosed(claim.fromY(), claim.toY())
                    .mapToObj(y -> new Position(claim.x(), y, claim.z())))
            .collect(Collectors.toSet());

    assertEquals(site.changes().keySet(), claimed);
  }

  @Test
  void holdsTheGroundUnderACarriedDeckButInTheColumnsThatItsElementHolds() {
    BridgeSite site = BridgeSite.straight("std_bents", 40).valley(40);
    site.road.put("line", List.of(new Position(0, 64, 0), new Position(40, 64, 0)));
    site.road.put("width", 7L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");

    var alone = rows(site.solved());
    var held = Formation.builder();
    for (int z = -3; z <= 3; z++) {
      held.column(13, z, 63, 9);
    }
    // A road that claims cells of its own has a formation of the newest version.
    held.hold(13, 0, 64, 64, new BlockState("minecraft:air", Map.of()));
    var file = new ByteArrayOutputStream();
    assertDoesNotThrow(() -> held.writeTo(file));
    site.roadFiles.put("formation", ByteBuffer.wrap(file.toByteArray()));
    var beside = rows(site.solved());

    assertEquals("[-4, -3, -2, -1, 1, 2, 3, 4]", across(alone.get(13)).toString());
    assertEquals("[-4, 4]", across(beside.get(13)).toString());
    assertEquals(alone.get(14), beside.get(14));
  }

  @Test
  void givesAClimbingPathTheSameRowsFromEitherEnd() {
    BridgeSite up = BridgeSite.straight("std_bents", 60);
    // A mound under the highest support, taller than the deck's lower end.
    up.ground = (x, _) -> x <= 0 ? 63 : x >= 60 ? 73 : x >= 45 && x <= 52 ? 67 : 40;
    up.bridge.put("path", List.of(new Position(0, 64, 0), new Position(60, 74, 0)));
    var from = rows(up.solved());

    up.bridge.put("path", List.of(new Position(60, 74, 0), new Position(0, 64, 0)));

    assertEquals(from, rows(up.solved()));
  }

  @Test
  void holdsSoilAsGroundAndKeepsTheRowOfAnAbutmentThatAFootingReachesInto() {
    // A beam rests on a bearing at each end, whose footing shares columns with the abutment.
    BridgeSite site = BridgeSite.straight("std_beam", 14);
    for (long z = -3; z <= 3; z++) {
      for (long x = -3; x <= 17; x++) {
        site.blocks.put(new Position(x, 41, z), "minecraft:dirt");
      }
    }

    var rows = rows(site.solved());

    assertEquals(
        List.of("-1 at 63 clear 9", "0 at 63 clear 9", "1 at 63 clear 9", "2 at 41 clear 22"),
        heights(rows.get(0)));
    assertEquals(
        List.of("-1 at 41 clear 22", "0 at 41 clear 22", "1 at 41 clear 22", "2 at 41 clear 22"),
        heights(rows.get(1)));
  }

  private static List<Integer> across(List<Formation.Row> rows) {
    return rows.stream().map(Formation.Row::z).toList();
  }
}
