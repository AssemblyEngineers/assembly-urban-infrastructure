package urban_infrastructure.authoring.check;

import static urban_infrastructure.authoring.check.CheckCells.up;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.Position;

/// How water would get past one end of a wall that holds water. The column past the end of each row
/// of the wall is judged as water would move there: in from the front, back row by row, and down,
/// never up. The end is tied where the water cannot get to the last row at or under the level. A
/// row whose column past the end is the wall's own stops the water, as the wall does.
public final class EndWater {
  private static final Comparator<Position> BY_HEIGHT =
      Comparator.comparingLong(Position::y)
          .thenComparingLong(Position::x)
          .thenComparingLong(Position::z);

  private EndWater() {}

  /// The cells past an end that the water comes to on its way behind the wall, none where the end
  /// is tied.
  ///
  /// @param ties the ties of one end
  /// @param rows the rows of the wall, of which row 0 is its front
  /// @param bottom the lowest height that is judged
  /// @param level the height of the highest block of water
  /// @param tight whether water gets no further at a cell
  /// @return the cells by height, then x, then z
  public static List<Position> around(
      List<CheckMembers.Tie> ties, int rows, long bottom, long level, Predicate<Position> tight) {
    var columns = new TreeMap<Integer, Position>();
    ties.forEach(tie -> columns.put(tie.row(), tie.beyond()));
    if (columns.isEmpty()) {
      return List.of();
    }

    var reached = new TreeSet<>(BY_HEIGHT);
    var next = new ArrayList<Step>();
    int front = columns.firstKey();
    for (long y = bottom; y <= level; y++) {
      next.add(new Step(front, y));
    }
    boolean behind = false;
    for (int i = 0; i < next.size(); i++) {
      Step step = next.get(i);
      Position column = columns.get(step.row());
      if (column == null || step.y() < bottom) {
        continue;
      }
      Position at = up(column, step.y());
      if (tight.test(at) || !reached.add(at)) {
        continue;
      }
      behind |= step.row() == rows - 1;
      next.add(new Step(step.row() + 1, step.y()));
      next.add(new Step(step.row(), step.y() - 1));
    }
    return behind ? List.copyOf(reached) : List.of();
  }

  /// A row of the wall and a height that the water may come to.
  private record Step(int row, long y) {}
}
