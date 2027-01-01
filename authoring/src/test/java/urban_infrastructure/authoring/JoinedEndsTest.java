package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.LoweringRefused;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Form;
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

  private record Road(List<Position> corners, List<Long> radii) {}

  /// A slight slant, a steep one and a tight bend that begins before the joint.
  private static final List<Road> ROADS =
      List.of(
          new Road(List.of(at(0, 0), at(50, 4)), List.of(0L, 0L)),
          new Road(List.of(at(0, 0), at(50, 44)), List.of(0L, 0L)),
          new Road(List.of(at(0, 0), at(26, 0), at(26, -40)), List.of(0L, 14L, 0L)));

  /// One of the two structures: the first of them when `lower`.
  private static JoinedEnds side(
      List<Position> corners, boolean lower, boolean bored, boolean otherTunnel) {
    return new JoinedEnds(request(corners, lower, bored, otherTunnel));
  }

  private static TypeRequest request(
      List<Position> corners, boolean lower, boolean bored, boolean otherTunnel) {
    var road = new Road(corners, corners.stream().map(_ -> 0L).toList());
    return request(road, 5, lower, bored, otherTunnel);
  }

  private static TypeRequest request(
      Road road, int width, boolean lower, boolean bored, boolean otherTunnel) {
    return request(road, width, lower, bored, otherTunnel, TypeSite.engine());
  }

  private static TypeRequest request(
      Road road,
      int width,
      boolean lower,
      boolean bored,
      boolean otherTunnel,
      Function<List<Form>, Lowering> engine) {
    StructureLine whole = TypeSite.line(road.corners(), road.radii());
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
            engine,
            TypeSite.kit(),
            TypeCells.BED,
            TypeSite.ROLES,
            TypeDeck.carried(width, 1),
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
    TypeRequest request = request(List.of(at(0, 0), at(50, 56)), false, true, false);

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
      near.sort(Comparator.comparingDouble(at -> Math.hypot(at.x() - face.x(), at.z() - face.z())));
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

  /// The site ends twelve blocks beside this road. A column near that edge is far enough from the
  /// tunnel's face that a line past the edge would be read for it, and the bridge must not stop.
  @Test
  void aColumnAtTheSitesEdgeIsStillTheBridges() {
    List<Position> corners = List.of(at(0, -500), at(60, -500));
    // As the Engine does, this one refuses a line that leaves the assembly.
    Function<List<Form>, Lowering> inside =
        forms -> {
          Lowering laid = TypeSite.engine().apply(forms);
          boolean out =
              laid instanceof Lowered lowered
                  && lowered.slots().values().stream()
                      .flatMap(slot -> slot.points().stream())
                      .anyMatch(point -> !HostLine.contains(TypeSite.BOUNDS, point.at()));
          return out ? new LoweringRefused(List.of("outside_bounds")) : laid;
        };
    var road = new Road(corners, List.of(0L, 0L));
    var bridge = new JoinedEnds(request(road, 5, false, false, true, inside));

    for (long x = LOW + 1; x <= LOW + 28; x++) {
      assertFalse(bridge.theirs(at(x, -500)), "X " + x);
      assertFalse(bridge.theirs(at(x, -511)), "X " + x);
    }
  }

  /// The lines of a wide face can reach columns that are nearest to a station well past the
  /// tunnel's end, on a slant and most of all on a bend. They are still the face's.
  @Test
  void theColumnsOfATunnelsFaceAreItsOwnOnASlantAndOnABend() {
    var roads = new ArrayList<>(ROADS);
    for (long turn = 0; turn <= 50; turn++) {
      roads.add(new Road(List.of(at(0, 0), at(50, turn)), List.of(0L, 0L)));
    }
    for (Road road : roads) {
      for (int width : new int[] {3, 5, 9, 13}) {
        for (boolean lower : new boolean[] {true, false}) {
          TypeRequest mine = request(road, width, lower, true, false);
          var tunnel = new JoinedEnds(mine);
          var bridge = new JoinedEnds(request(road, width, !lower, false, true));
          Set<Position> face = face(mine, lower ? LOW : LOW + 1, width / 2 + 4);
          String which = road.corners() + " " + width + " " + lower;

          assertEquals(List.of(), face.stream().filter(tunnel::theirs).toList(), which);
          assertEquals(List.of(), face.stream().filter(at -> !bridge.theirs(at)).toList(), which);
        }
      }
    }
  }

  /// The columns of the face that a tunnel this far to either side of its line has at its end
  /// station, with those that no single line reaches.
  private static Set<Position> face(TypeRequest request, int station, int side) {
    var walk = Walk.of(request.line(), request.lower(), request.roles());
    return TunnelFace.columns(walk, station, station == LOW ? 1 : -1, 0, 0, -side, side).keySet();
  }

  @Test
  void aTunnelAndAnArchBridgeShareNoCell() {
    String source = TypeSources.library();
    String portal = "  portal = portal\n";
    for (String library :
        List.of(
            source,
            source.replace(portal, portal + "  portal_form = collar\n"),
            source.replace(portal, "  portal_form = flush\n"))) {
      var types = TypeSite.problem(TypeText.read(library));
      for (Road road : ROADS) {
        for (int width : new int[] {5, 13}) {
          for (boolean lower : new boolean[] {true, false}) {
            var bridge = request(road, width, !lower, false, true);
            var other = laid(types, "std_arch", StructureType.Kind.BRIDGE, bridge);
            for (String tunnel : List.of("std_covered", "std_bored")) {
              var mine = request(road, width, lower, true, false);
              assertEquals(
                  List.of(),
                  shared(laid(types, tunnel, StructureType.Kind.TUNNEL, mine), other),
                  road.corners() + " " + width + " " + lower + " " + tunnel);
            }
          }
        }
      }
    }
  }

  private static List<Position> shared(TypeLayout first, TypeLayout second) {
    var taken = new HashSet<Position>();
    first.cells().forEach(cell -> taken.add(cell.at()));
    return second.cells().stream().map(SolvedCell::at).filter(taken::contains).toList();
  }

  private static TypeLayout laid(
      Problem types, String name, StructureType.Kind kind, TypeRequest request) {
    return TypeLayout.lay(StructureType.read(types, new Name(name), kind), request);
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
