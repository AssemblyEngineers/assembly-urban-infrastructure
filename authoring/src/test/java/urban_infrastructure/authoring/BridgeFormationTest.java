package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.SolvedMember;
import org.junit.jupiter.api.Test;

final class BridgeFormationTest {
  /// The rows of a solution's formation, by x.
  private static Map<Integer, List<Formation.Row>> rows(Solution solution) {
    SolvedMember member = solution.others().getFirst();
    assertEquals("formation", member.member().text());
    var rows = new TreeMap<Integer, List<Formation.Row>>();
    for (Formation.Row row : Formation.read(member.data())) {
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
    assertEquals(
        List.of("-1 at 40 clear 0", "0 at 40 clear 0", "1 at 40 clear 0", "2 at 40 clear 0"),
        heights(rows.get(10)));
  }

  @Test
  void leavesTheColumnsUnderACarriedDeckToItsElementAwayFromTheAbutments() {
    BridgeSite site = BridgeSite.straight("std_bents", 40).valley(40);
    site.road.put(
        "line",
        List.of(
            new org.assemblyengine.extension.api.space.Position(0, 64, 0),
            new org.assemblyengine.extension.api.space.Position(40, 64, 0)));
    site.road.put("width", 7L);
    site.bridge.remove("path");
    site.bridge.remove("width");
    site.bridge.put("carries", "road");

    var rows = rows(site.solved());

    assertEquals(7, rows.get(0).size());
    assertTrue(
        rows.entrySet().stream()
            .filter(at -> at.getKey() > 0 && at.getKey() < 40)
            .flatMap(at -> at.getValue().stream())
            .allMatch(row -> Math.abs(row.z()) > 3),
        rows.toString());
  }
}
