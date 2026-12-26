package urban_infrastructure.authoring.check;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static urban_infrastructure.authoring.check.HandBuilt.at;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Water at one end of a wall 3 rows thick that runs along x to x 0 and holds water from y 1 to y
/// 3. Past the end the water is followed through x 1 to 4, from the front row at z 0 to the back
/// row at z -2.
final class EndWaterTest {
  private static EndWater.End end(int rows) {
    var inside = new LinkedHashSet<Position>();
    var columns = new LinkedHashMap<Position, Integer>();
    var front = new LinkedHashSet<Position>();
    var back = new LinkedHashSet<Position>();
    for (int row = 0; row < rows; row++) {
      inside.add(at(0, 0, -row));
      for (int past = 1; past <= 4; past++) {
        Position column = at(past, 0, -row);
        columns.put(column, past);
        if (row == 0) {
          front.add(column);
        }
        if (row == rows - 1) {
          back.add(column);
        }
      }
    }
    return new EndWater.End(inside, columns, front, back);
  }

  /// A cell as how far past the end it is, its row and its height.
  private static String cell(Position at) {
    return at.x() + "," + -at.z() + "," + at.y();
  }

  private static Predicate<Position> in(String... cells) {
    var set = Set.of(cells);
    return at -> set.contains(cell(at));
  }

  /// The cells that water comes to past an end where only the named cells are open.
  private static List<Position> around(String... open) {
    return EndWater.around(end(3), 1, 3, _ -> false, in(open).negate());
  }

  @Test
  void waterGoesBackRowByRow() {
    assertEquals(
        List.of(at(1, 2, -2), at(1, 2, -1), at(1, 2, 0)), around("1,0,2", "1,1,2", "1,2,2"));
  }

  @Test
  void waterGoesAlongAndSoRoundWhatStandsBesideTheEnd() {
    // One column of tight ground against the end, and the rest open.
    var post = in("1,0,2", "1,1,2", "1,2,2");

    assertEquals(9, EndWater.around(end(3), 2, 2, _ -> false, post).size());
  }

  @Test
  void waterGoesDownAndNeverUp() {
    // In at the top, down the middle row and out at the bottom of the back row.
    assertEquals(5, around("1,0,3", "1,1,3", "1,1,2", "1,1,1", "1,2,1").size());
    assertEquals(List.of(), around("1,0,1", "1,1,1", "1,1,2", "1,1,3", "1,2,3"));
  }

  @Test
  void waterDoesNotCrossACorner() {
    assertEquals(List.of(), around("1,0,2", "2,1,2", "2,2,2", "1,2,2"));
  }

  @Test
  void anOpenRowThatTheFrontDoesNotReachStaysShut() {
    assertEquals(List.of(), around("1,1,1", "1,1,2", "1,2,1", "1,2,2"));
  }

  @Test
  void waterIsNotFollowedOutOfTheColumnsPastTheEnd() {
    // The only way back is through the column five past the end.
    assertEquals(List.of(), around("4,0,2", "5,0,2", "5,1,2", "5,2,2", "4,2,2"));
  }

  @Test
  void aCellThatTheWallSetsStopsNoWater() {
    // The middle row is all the wall's own, as a return past an end is, and nothing else holds.
    var own = in("1,1,2", "2,1,2", "3,1,2", "4,1,2");
    var tight = own.or(at -> at.y() != 2);

    assertEquals(8, EndWater.around(end(3), 1, 3, own, tight).size());
  }

  @Test
  void noWaterComesInFromACellThatTheWallSets() {
    var own = in("1,0,2", "2,0,2", "3,0,2", "4,0,2");

    assertEquals(List.of(), EndWater.around(end(3), 2, 2, own, at -> at.z() == 0));
  }

  @Test
  void theCellsNearestTheWallComeFirst() {
    assertEquals(
        List.of(at(1, 2, -2), at(1, 2, -1), at(2, 2, -1), at(2, 2, 0)),
        around("2,0,2", "2,1,2", "1,1,2", "1,2,2"));
  }

  @Test
  void aWallOneRowThickIsOpenWhereverACellIs() {
    assertEquals(
        List.of(at(3, 2, 0)), EndWater.around(end(1), 1, 3, _ -> false, in("3,0,2").negate()));
  }
}
