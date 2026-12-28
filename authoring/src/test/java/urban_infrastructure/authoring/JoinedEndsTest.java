package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Two structures that meet on one road. The first ends at station `LOW` and the second begins at
/// the next one. Every column around the joint has to be one's and not the other's.
final class JoinedEndsTest {
  private static final int LOW = 24;

  private static final List<Position> SLANT = List.of(at(0, 0), at(50, 9));

  private static Position at(long x, long z) {
    return new Position(x, 64, z);
  }

  /// One of the two structures: the first of them when `lower`.
  private static JoinedEnds side(
      List<Position> corners, boolean lower, boolean bored, boolean otherTunnel) {
    StructureLine whole = TypeSite.line(corners, corners.stream().map(_ -> 0L).toList());
    int last = whole.stations().size() - 1;
    var line =
        new StructureLine(
            whole.corners(),
            whole.radii(),
            whole.line(),
            whole.stations(),
            lower ? 0 : LOW + 1,
            lower ? LOW : last,
            TestStructure.subject("path"));
    var request =
        new TypeRequest(
            line,
            TypeSite.engine(),
            TypeSite.kit(),
            TypeCells.BED,
            TypeSite.ROLES,
            TypeDeck.carried(5, 1),
            TypeRequest.Choices.none(),
            Optional.empty());
    var joint = new TypeRequest.Joint(0, LOW, last, lower, otherTunnel, bored);
    return new JoinedEnds(request.beside(List.of(joint)));
  }

  private static List<Position> columns() {
    var columns = new ArrayList<Position>();
    for (long x = 12; x <= 36; x++) {
      for (long z = -10; z <= 18; z++) {
        columns.add(at(x, z));
      }
    }
    return columns;
  }

  /// The columns that neither or both of the two structures keep.
  private static List<Position> unshared(JoinedEnds first, JoinedEnds second) {
    return columns().stream().filter(at -> first.theirs(at) == second.theirs(at)).toList();
  }

  @Test
  void everyColumnAtAJointOnASlantIsOneStructures() {
    for (boolean firstBored : new boolean[] {false, true}) {
      for (boolean secondBored : new boolean[] {false, true}) {
        JoinedEnds first = side(SLANT, true, firstBored, secondBored);
        JoinedEnds second = side(SLANT, false, secondBored, firstBored);

        assertEquals(List.of(), unshared(first, second), firstBored + " " + secondBored);
      }
    }
  }

  @Test
  void alongAnAxisTheJointIsStraightAcrossTheLine() {
    List<Position> axis = List.of(at(0, 0), at(50, 0));
    for (boolean firstBored : new boolean[] {false, true}) {
      JoinedEnds first = side(axis, true, firstBored, !firstBored);

      assertEquals(
          List.of(),
          columns().stream().filter(at -> first.theirs(at) != at.x() > LOW).toList(),
          "bored " + firstBored);
    }
  }

  /// A tunnel's end face stays whole: beside it, on the slant, it takes columns that are nearer to
  /// the other structure's stations.
  @Test
  void aTunnelTakesTheColumnsThatItsEndReaches() {
    JoinedEnds plain = side(SLANT, true, false, false);
    JoinedEnds beside = side(SLANT, true, false, true);

    List<Position> given =
        columns().stream().filter(at -> plain.theirs(at) != beside.theirs(at)).toList();
    assertEquals(List.of(), given.stream().filter(at -> !beside.theirs(at)).toList());
    assertEquals(false, given.isEmpty());
  }
}
