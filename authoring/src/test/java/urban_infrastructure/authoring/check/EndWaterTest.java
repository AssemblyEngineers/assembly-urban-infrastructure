package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static urban_infrastructure.authoring.check.HandBuilt.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Water at one end of a wall 3 rows thick that holds it from y 1 to y 3. The column past the end
/// of row 0, the front, is at z 0, and those of the rows behind it at z -1 and z -2.
final class EndWaterTest {
  private static List<CheckMembers.Tie> ties(int... rows) {
    var ties = new ArrayList<CheckMembers.Tie>();
    for (int row : rows) {
      ties.add(new CheckMembers.Tie(false, row, at(0, 0, -row), at(1, 0, -row)));
    }
    return ties;
  }

  /// The cells that water comes to past an end where only the named cells are open, each as its row
  /// and height.
  private static List<Position> around(List<CheckMembers.Tie> ties, String... open) {
    var cells = Set.of(open);
    return EndWater.around(ties, 3, 1, 3, at -> !cells.contains(-at.z() + "," + at.y()));
  }

  @Test
  void oneTightRowTiesAnEndAtEveryHeight() {
    assertEquals(List.of(), around(ties(0, 1, 2), "0,1", "0,2", "0,3", "2,1", "2,2", "2,3"));
    assertEquals(List.of(), around(ties(0, 1, 2), "0,1", "0,2", "1,3", "2,3"));
  }

  @Test
  void waterGoesBackRowByRow() {
    assertEquals(
        List.of(at(1, 2, -2), at(1, 2, -1), at(1, 2, 0)),
        around(ties(0, 1, 2), "0,2", "1,2", "2,2"));
  }

  @Test
  void waterGoesDownAndNeverUp() {
    // In at the top, down the middle row and out at the bottom of the back row.
    assertEquals(5, around(ties(0, 1, 2), "0,3", "1,3", "1,2", "1,1", "2,1").size());
    assertEquals(List.of(), around(ties(0, 1, 2), "0,1", "1,1", "1,2", "1,3", "2,3"));
  }

  @Test
  void anOpenRowThatTheFrontDoesNotReachStaysShut() {
    assertEquals(List.of(), around(ties(0, 1, 2), "1,1", "1,2", "2,1", "2,2"));
  }

  @Test
  void aRowWhoseColumnPastTheEndIsTheWallStopsTheWater() {
    assertEquals(List.of(), around(ties(0, 2), "0,2", "1,2", "2,2"));
  }

  @Test
  void waterComesInAtTheFirstRowThatTheWallDoesNotCover() {
    assertEquals(2, around(ties(1, 2), "1,2", "2,2").size());
  }

  @Test
  void aWallOneRowThickIsOpenWhereverACellIs() {
    assertEquals(List.of(at(1, 2, 0)), EndWater.around(ties(0), 1, 1, 3, cell -> cell.y() != 2));
  }
}
