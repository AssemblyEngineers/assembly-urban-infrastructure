package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.EngineSite.at;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Slot;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedCell;

/// Where the braces of the built-in bridges end beside a carried deck, over the Engine's lowering.
/// Each type should lay out on straight slants and on bends, with both ends of every line sharing a
/// face with a block of the structure or of the host's deck. The arch does not everywhere, and its
/// test says where.
final class BraceEndTest {
  private static final List<String> TYPES =
      List.of(
          "std_piers",
          "std_bents",
          "std_beam",
          "std_arch",
          "std_truss",
          "std_suspension",
          "covered_bridge",
          "cable_stayed_fan");

  /// Types of a site's own built as the fan is, under names no rule could know: one tower pair on a
  /// wider plan, and two pairs.
  private static final List<String> OWN =
      List.of(
          """
          bridge_type renamed {
            max_span = 4096
            abutment = anchorage
            guides = [{ name = lip side = both across = 1 part = beam }]
            supports = [
              { name = mast part = tower at = 1/2 side = both across = 2 rise = 6 share_rise = 1/5 long = 2 footing = footing }
            ]
            braces = [
              { brace = hanger from = mast from_across = -1 to = lip reach = 1/8 },
              { brace = hanger from = mast from_across = -1 to = lip reach = -1/8 },
              { brace = hanger from = mast from_across = -1 to = lip reach = 3/8 },
              { brace = hanger from = mast from_across = -1 to = lip reach = -3/8 },
              { brace = crossbeam from = mast to = mast to_side = opposite }
            ]
          }
          """,
          """
          bridge_type two_towers {
            max_span = 4096
            abutment = anchorage
            guides = [{ name = lip side = both across = 1 part = beam }]
            supports = [
              { name = mast part = tower at = 1/4 side = both across = 2 rise = 6 share_rise = 1/6 long = 2 footing = footing },
              { name = other part = tower at = 3/4 side = both across = 2 rise = 6 share_rise = 1/6 long = 2 footing = footing }
            ]
            braces = [
              { brace = hanger from = mast from_across = -1 to = lip reach = 1/8 },
              { brace = hanger from = mast from_across = -1 to = lip reach = -1/8 },
              { brace = hanger from = other from_across = -1 to = lip reach = 1/8 },
              { brace = hanger from = other from_across = -1 to = lip reach = -1/8 }
            ]
          }
          """);

  private static final int[][] DIRECTIONS = {
    {1, 0}, {0, 1}, {-1, 0}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}, {2, 1}, {1, 2}, {-2, 1},
    {-1, 2}, {2, -1}, {1, -2}, {-2, -1}, {-1, -2}, {3, 1}, {1, 3}, {-3, 1}, {5, 3}, {-3, -5}
  };

  private static List<StructureLine> slants() {
    var lines = new ArrayList<StructureLine>();
    for (int[] direction : DIRECTIONS) {
      for (int length : new int[] {14, 21, 30, 41, 60, 61}) {
        int longer = Math.max(Math.abs(direction[0]), Math.abs(direction[1]));
        lines.add(
            EngineSite.straight(
                Math.round((double) length * direction[0] / longer),
                0,
                Math.round((double) length * direction[1] / longer)));
      }
    }
    return lines;
  }

  /// Straight lines that climb 1 block in `grade`, some along an axis and most on a slant.
  private static List<StructureLine> climbs(int grade) {
    var lines = new ArrayList<StructureLine>();
    int[][] directions = {
      {1, 0}, {0, -1}, {1, 1}, {-1, 1}, {2, 1}, {1, 2}, {-2, 1}, {2, -1}, {-1, -2}, {3, 1}, {-3, 1},
      {5, 3}, {-3, -5}
    };
    for (int[] direction : directions) {
      int longer = Math.max(Math.abs(direction[0]), Math.abs(direction[1]));
      for (int length : new int[] {30, 41, 60, 85}) {
        lines.add(
            EngineSite.straight(
                Math.round((double) length * direction[0] / longer),
                length / grade,
                Math.round((double) length * direction[1] / longer)));
      }
    }
    return lines;
  }

  private static List<StructureLine> bends() {
    var lines = new ArrayList<StructureLine>();
    for (long radius : new long[] {20, 40, 60, 90}) {
      lines.add(EngineSite.turn(radius, 1));
      lines.add(EngineSite.turn(radius, -1));
    }
    lines.add(EngineSite.line(List.of(at(0, 100, 0), at(60, 100, 60)), List.of(0L, 0L)));
    return lines;
  }

  /// The type as it is written, but for a `max_span` that lets it span any of the lines.
  private static String type(String name) {
    return EngineSite.builtIn(name).replaceAll("max_span = \\d+", "max_span = 4096");
  }

  /// What became of a type on a line: why it stopped, or the ends of its braces that share a face
  /// with nothing.
  private record Tried(Optional<String> stop, List<Position> loose, Set<Position> host) {}

  private static Tried tried(String name, StructureLine line) {
    return triedSource(type(name), line);
  }

  private static Tried triedSource(String source, StructureLine line) {
    TypeLayout layout;
    try {
      layout = EngineSite.lay(source, BRIDGE, line, TypeDeck.carried(5, 1), Ground.level(70));
    } catch (Refusal refused) {
      return new Tried(Optional.of(refused.getMessage()), List.of(), Set.of());
    }
    Set<Position> host = EngineSite.hostDeck(line, 5, 1);
    return new Tried(Optional.empty(), loose(layout, host), host);
  }

  /// The blocks of the two ends of every line of a brace.
  private static List<Position[]> ends(Form.Sweep sweep, Brace brace) {
    var from =
        new Slot(
            new Name("from_end"),
            brace.from().across(),
            brace.from().up(),
            1,
            Optional.of(brace.from().section()));
    var to =
        new Slot(
            new Name("to_end"),
            brace.to().across(),
            brace.to().up(),
            1,
            Optional.of(brace.to().section()));
    var probe =
        new Form.Sweep(
            sweep.path(),
            sweep.radii(),
            sweep.laying(),
            sweep.profile(),
            List.of(from, to),
            sweep.keys(),
            List.of());
    var slots = EngineSite.lowered(List.of(probe)).slots();
    var starts = slots.get(from.name()).points();
    var finishes = slots.get(to.name()).points();
    assertEquals(starts.size(), finishes.size());
    var ends = new ArrayList<Position[]>(starts.size());
    for (int i = 0; i < starts.size(); i++) {
      ends.add(new Position[] {starts.get(i).at(), finishes.get(i).at()});
    }
    return ends;
  }

  /// The ends of lines, saved ones too, that share a face with no block of the host's deck and none
  /// of the structure outside their own line. It also holds the layout to what it says its lines
  /// are: every block of each is set or is the host's, and every line of the sweep is one of them.
  private static List<Position> loose(TypeLayout layout, Set<Position> host) {
    var loose = new ArrayList<Position>();
    List<BraceLine> lines = layout.braceLines();
    if (lines.isEmpty()) {
      return loose;
    }
    Set<Position> all = EngineSite.lowered(layout.forms()).cells().keySet();
    requireTruthful(layout, lines, all, host);
    Set<Position> others = unlined(layout, lines);
    for (BraceLine line : lines) {
      var own = new HashSet<>(line.blocks());
      for (Position end : List.of(line.from().at(), line.to().at())) {
        boolean held =
            others.contains(end)
                || EngineSite.beside(end).stream()
                    .anyMatch(
                        next -> host.contains(next) || (all.contains(next) && !own.contains(next)));
        if (!held) {
          loose.add(end);
        }
      }
    }
    return loose;
  }

  private static void requireTruthful(
      TypeLayout layout, List<BraceLine> lines, Set<Position> all, Set<Position> host) {
    var ends = new HashSet<List<Position>>();
    for (BraceLine line : lines) {
      ends.add(List.of(line.from().at(), line.to().at()));
      for (Position block : line.blocks()) {
        assertTrue(all.contains(block) || host.contains(block), () -> "no block at " + block);
      }
    }
    Form.Sweep sweep = layout.line().sweep();
    for (Brace brace : sweep.braces()) {
      for (Position[] laid : ends(sweep, brace)) {
        assertTrue(ends.contains(List.of(laid)), () -> "a line of the sweep is not listed");
      }
    }
  }

  /// The blocks that something other than a line sets.
  private static Set<Position> unlined(TypeLayout layout, List<BraceLine> lines) {
    Form.Sweep sweep = layout.line().sweep();
    var bare =
        new Form.Sweep(
            sweep.path(),
            sweep.radii(),
            sweep.laying(),
            sweep.profile(),
            sweep.slots(),
            sweep.keys(),
            List.of());
    var others = new HashSet<>(EngineSite.lowered(List.of(bare)).cells().keySet());
    Set<Position> lined =
        lines.stream().flatMap(line -> line.blocks().stream()).collect(Collectors.toSet());
    layout.cells().stream()
        .map(SolvedCell::at)
        .filter(at -> !lined.contains(at))
        .forEach(others::add);
    return others;
  }

  /// Every type but the arch, whose gap on slants its own test holds.
  private static List<String> allButTheArch() {
    return TYPES.stream().filter(name -> !name.equals("std_arch")).toList();
  }

  @Test
  void everyBridgeLaysOutOnBendsWithBothEndsOfEveryBraceHeld() {
    for (String name : TYPES) {
      for (StructureLine line : bends()) {
        Tried tried = tried(name, line);
        Supplier<String> told = () -> name + " " + line.corners();
        assertEquals(Optional.empty(), tried.stop(), told);
        assertEquals(List.of(), tried.loose(), told);
      }
    }
  }

  @Test
  void everyBridgeButTheArchLaysOutOnSlantsWithBothEndsOfEveryBraceHeld() {
    for (String name : allButTheArch()) {
      for (StructureLine line : slants()) {
        Tried tried = tried(name, line);
        Supplier<String> told = () -> name + " " + line.corners();
        assertEquals(Optional.empty(), tried.stop(), told);
        assertEquals(List.of(), tried.loose(), told);
      }
    }
  }

  @Test
  void aSitesOwnTypesBuiltAsTheFanIsLayOutOnSlantsAndBendsWithBothEndsOfEveryBraceHeld() {
    var lines = new ArrayList<>(slants());
    lines.addAll(bends());
    for (String source : OWN) {
      for (StructureLine line : lines) {
        Tried tried = triedSource(source, line);
        Supplier<String> told = () -> source.lines().findFirst().orElseThrow() + line.corners();
        assertEquals(Optional.empty(), tried.stop(), told);
        assertEquals(List.of(), tried.loose(), told);
      }
    }
  }

  /// Not met everywhere. Where the host's deck is cut off at the start of a slant, the top of the
  /// arch's first post can stand outside the deck's columns and still touch the deck along an edge
  /// only. It is not in a column of the deck, so it does not move. This holds the number of lines,
  /// so that whatever changes it is noticed.
  @Test
  void theArchLaysOutOnSlantsAndItsFirstPostsTouchTheDeckAlongAnEdge() {
    int held = 0;
    for (StructureLine line : slants()) {
      Tried tried = tried("std_arch", line);
      assertEquals(Optional.empty(), tried.stop(), () -> line.corners().toString());
      for (Position end : tried.loose()) {
        assertTrue(touchesAlongAnEdge(end, tried.host()), () -> line.corners() + " " + end);
      }
      held += tried.loose().isEmpty() ? 1 : 0;
    }
    assertEquals(116, held);
  }

  private static boolean touchesAlongAnEdge(Position end, Set<Position> host) {
    return host.stream()
        .anyMatch(block ->
            block.y() == end.y()
                && Math.abs(block.x() - end.x()) == 1
                && Math.abs(block.z() - end.z()) == 1);
  }

  /// Not met: the level crossbeam of the arch and of the truss runs from under one side to under
  /// the other, and where the host climbs across it, on a slant, it meets the lower side's deck. So
  /// the two tests above say nothing about a climbing host. This holds the number of the 52 lines
  /// that still lay out at 1 in 24, 1 in 12 and 1 in 8.
  @Test
  void theArchAndTheTrussStopOnManyClimbingHosts() {
    for (String name : List.of("std_arch", "std_truss")) {
      var laid = new ArrayList<Integer>();
      for (int grade : new int[] {24, 12, 8}) {
        int count = 0;
        for (StructureLine line : climbs(grade)) {
          Tried tried = tried(name, line);
          if (tried.stop().isEmpty()) {
            count++;
          } else {
            String why = tried.stop().get();
            assertTrue(why.contains("which is the deck of the host"), why);
          }
        }
        laid.add(count);
      }
      assertEquals(List.of(35, 29, 13), laid, name);
    }
  }
}
