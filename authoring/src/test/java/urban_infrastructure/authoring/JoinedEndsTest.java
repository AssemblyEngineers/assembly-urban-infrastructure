package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedSlotPoint;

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
    return new JoinedEnds(request(corners, lower, bored, otherTunnel));
  }

  private static TypeRequest request(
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
    var joint = new TypeRequest.Joint(0, LOW, last, lower, otherTunnel, bored, "bridge other");
    return request.beside(List.of(joint));
  }

  /// The blocks of the stretches that the sweep still has cells for. The stand-in Engine gives only
  /// the places of a sweep with a slot.
  static List<Position> section(TypeRequest request, TypeLayout layout) {
    var walk = Walk.of(request.line(), request.lower(), request.roles());
    var blocks = new ArrayList<Position>();
    for (int station = request.line().first(); station <= request.line().last(); station++) {
      for (var part : LaidCells.sections(layout.line().sweep().keys(), station)) {
        blocks.addAll(walk.stretch(part.across(), station));
      }
    }
    return blocks;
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

  /// Nothing that a tunnel lays or empties lies in a column of the tunnel beside it: no section, no
  /// Nothing that a tunnel lays or empties lies in a column of the tunnel beside it: no section, no
  /// block, no slot or place of one, and no clear space. The slot here lies three cells out from
  /// the wall it follows, so that it could reach over the joint from a column that stays.
  @Test
  void aTunnelAsksForNothingInTheColumnsOfTheNextOne() {
    var type = covered("{ name = wall follows = wall across = 3 }");
    for (long turn = 0; turn <= 50; turn++) {
      for (boolean lower : new boolean[] {true, false}) {
        TypeRequest request = request(List.of(at(0, 0), at(50, turn)), lower, true, true);
        var joined = new JoinedEnds(request);
        TypeLayout layout = TypeLayout.lay(type, request);
        var sweep = layout.line().sweep();
        var found = new ArrayList<String>();
        section(request, layout).stream()
            .filter(joined::theirs)
            .forEach(at -> found.add("section " + at));
        layout.cells().stream()
            .map(SolvedCell::at)
            .filter(joined::theirs)
            .forEach(at -> found.add("cell " + at));
        layout.line().pointLists().stream()
            .flatMap(List::stream)
            .map(SolvedSlotPoint::at)
            .filter(joined::theirs)
            .forEach(at -> found.add("place " + at));
        layout.clear().stream().filter(joined::theirs).forEach(at -> found.add("clear " + at));
        // The Engine lays a slot from each cell of the section that the slot follows.
        var walk = Walk.of(request.line(), request.lower(), request.roles());
        for (var slot : sweep.slots()) {
          for (int station = 0; station < walk.centre().size(); station++) {
            for (var section : LaidCells.sections(sweep.keys(), station)) {
              Position at = walk.beside(section.across(), slot.across(), station);
              if (section.name().equals(slot.follows()) && joined.theirs(at)) {
                found.add("slot " + at);
              }
            }
          }
        }

        assertEquals(List.of(), found.stream().limit(5).toList(), turn + " " + lower);
      }
    }
  }

  /// Beside a bridge a tunnel takes up columns past its end, and empties them too.
  @Test
  void aTunnelClearsTheColumnsThatItTakesUpPastItsEnd() {
    var type = covered("{ name = wall follows = wall across = -1 }");
    TypeRequest request = request(List.of(at(0, 0), at(50, 14)), true, true, false);

    List<Position> beside = TypeLayout.lay(type, request).clear();
    List<Position> alone = TypeLayout.lay(type, request.beside(List.of())).clear();

    assertEquals(false, alone.containsAll(beside));
  }

  /// Past its end a tunnel takes up only columns that touch what it keeps: any other would stand by
  /// itself where its neighbor went to the structure that it meets.
  @Test
  void everyColumnOfATunnelTouchesItsSection() {
    var type = covered("{ name = wall follows = wall across = -1 }");
    for (long turn = 0; turn <= 50; turn++) {
      for (boolean lower : new boolean[] {true, false}) {
        TypeRequest request = request(List.of(at(0, 0), at(50, turn)), lower, true, false);
        TypeLayout layout = TypeLayout.lay(type, request);
        var open = new HashSet<Position>();
        layout.cells().forEach(cell -> open.add(at(cell.at().x(), cell.at().z())));
        var reached = new ArrayDeque<Position>();
        section(request, layout).forEach(cell -> reached.add(at(cell.x(), cell.z())));
        reached.forEach(open::remove);
        while (!reached.isEmpty()) {
          Position next = reached.remove();
          for (Position touching :
              List.of(
                  at(next.x() - 1, next.z()),
                  at(next.x() + 1, next.z()),
                  at(next.x(), next.z() - 1),
                  at(next.x(), next.z() + 1))) {
            if (open.remove(touching)) {
              reached.add(touching);
            }
          }
        }

        assertEquals(Set.of(), open, turn + " " + lower);
      }
    }
  }

  /// Each structure asks about the columns in its own order, so the answer for a column must not
  /// depend on which were asked before it.
  @Test
  void theOrderOfTheQuestionsChangesNoAnswer() {
    for (long turn = 0; turn <= 50; turn++) {
      List<Position> corners = List.of(at(0, 0), at(50, turn));
      Position face = TypeSite.line(corners, List.of(0L, 0L)).stations().get(LOW);
      var near = new ArrayList<Position>();
      for (long x = face.x() - 20; x <= face.x() + 20; x++) {
        for (long z = face.z() - 20; z <= face.z() + 20; z++) {
          near.add(at(x, z));
        }
      }
      near.sort(
          Comparator.comparingDouble(at -> Math.hypot(at.x() - face.x(), at.z() - face.z())));
      for (boolean lower : new boolean[] {true, false}) {
        JoinedEnds nearestFirst = side(corners, lower, true, false);
        JoinedEnds farthestFirst = side(corners, lower, true, false);

        var expected = new HashMap<Position, Boolean>();
        near.forEach(at -> expected.put(at, nearestFirst.theirs(at)));

        assertEquals(
            List.of(),
            near.reversed().stream()
                .filter(at -> farthestFirst.theirs(at) != expected.get(at))
                .toList(),
            turn + " " + lower);
      }
    }
  }

  @Test
  void aTunnelAndAnArchBridgeOnASlantShareNoCell() {
    List<Position> corners = List.of(at(0, 0), at(50, 44));
    for (String tunnel : List.of("std_covered", "std_bored")) {
      var taken = new HashSet<Position>();
      laid(tunnel, StructureType.Kind.TUNNEL, request(corners, true, true, false))
          .cells()
          .forEach(cell -> taken.add(cell.at()));

      assertEquals(
          List.of(),
          laid("std_arch", StructureType.Kind.BRIDGE, request(corners, false, false, true))
              .cells()
              .stream()
              .map(SolvedCell::at)
              .filter(taken::contains)
              .toList(),
          tunnel);
    }
  }

  private static TypeLayout laid(String name, StructureType.Kind kind, TypeRequest request) {
    var library = TypeSite.problem(TypeText.read(TypeSources.library()));
    return TypeLayout.lay(StructureType.read(library, new Name(name), kind), request);
  }

  /// The covered tunnel of the library with another slot.
  private static StructureType covered(String slot) {
    String source =
        TypeSources.library().replace("{ name = wall follows = wall across = -1 }", slot);
    return StructureType.read(
        TypeSite.problem(TypeText.read(source)),
        new Name("std_covered"),
        StructureType.Kind.TUNNEL);
  }
}
