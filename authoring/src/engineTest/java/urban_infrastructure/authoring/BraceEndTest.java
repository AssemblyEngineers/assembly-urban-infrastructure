package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.EngineSite.at;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import earthworks.authoring.Refusal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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
/// Each type should lay out on straight slants, on bends and on climbing hosts, with both ends of
/// every line sharing a face with a block of the structure or of the host's deck, and with every
/// block of the structure joined through faces to the deck, since the Engine lets nothing float. On
/// a slant a patch of a footing can share no face with the rest, which the Engine holds as long as
/// it rests on natural ground.
final class BraceEndTest {
  /// The highest block of natural ground, which is level.
  private static final long GROUND = 70;

  private static final List<String> TYPES =
      List.of(
          "std_piers",
          "std_bents",
          "std_flared",
          "std_beam",
          "std_arch",
          "std_truss",
          "std_suspension",
          "covered_bridge",
          "cable_stayed_fan");

  /// Types of a site's own built as the fan is, under names no rule could know: one tower pair on a
  /// wider plan, and two pairs. The second has no footings, which on a level slant can leave a
  /// patch that no run of faces joins to the rest, with braces or without.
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
              { brace = hanger joint = hanger_joint from = mast from_across = -1 to = lip reach = 1/8 },
              { brace = hanger joint = hanger_joint from = mast from_across = -1 to = lip reach = -1/8 },
              { brace = hanger joint = hanger_joint from = mast from_across = -1 to = lip reach = 3/8 },
              { brace = hanger joint = hanger_joint from = mast from_across = -1 to = lip reach = -3/8 },
              { brace = crossbeam joint = crossbeam_joint from = mast to = mast to_side = opposite }
            ]
          }
          """,
          """
          bridge_type two_towers {
            max_span = 4096
            abutment = anchorage
            guides = [{ name = lip side = both across = 1 part = beam }]
            supports = [
              { name = mast part = tower at = 1/4 side = both across = 2 rise = 6 share_rise = 1/6 long = 2 },
              { name = other part = tower at = 3/4 side = both across = 2 rise = 6 share_rise = 1/6 long = 2 }
            ]
            braces = [
              { brace = hanger joint = hanger_joint from = mast from_across = -1 to = lip reach = 1/8 },
              { brace = hanger joint = hanger_joint from = mast from_across = -1 to = lip reach = -1/8 },
              { brace = hanger joint = hanger_joint from = other from_across = -1 to = lip reach = 1/8 },
              { brace = hanger joint = hanger_joint from = other from_across = -1 to = lip reach = -1/8 }
            ]
          }
          """);

  private static final int[][] DIRECTIONS = {
    {1, 0}, {0, 1}, {-1, 0}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}, {2, 1}, {1, 2}, {-2, 1},
    {-1, 2}, {2, -1}, {1, -2}, {-2, -1}, {-1, -2}, {3, 1}, {1, 3}, {-3, 1}, {5, 3}, {-3, -5}
  };

  static List<StructureLine> slants() {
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
  static List<StructureLine> climbs(int grade) {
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

  static List<StructureLine> bends() {
    var lines = new ArrayList<StructureLine>();
    for (long radius : new long[] {20, 40, 60, 90}) {
      lines.add(EngineSite.turn(radius, 1));
      lines.add(EngineSite.turn(radius, -1));
    }
    lines.add(EngineSite.line(List.of(at(0, 100, 0), at(60, 100, 60)), List.of(0L, 0L)));
    return lines;
  }

  /// The type as it is written, but for a `max_span` that lets it span any of the lines.
  static String type(String name) {
    return EngineSite.builtIn(name).replaceAll("max_span = \\d+", "max_span = 4096");
  }

  /// What became of a type on a line: why it stopped, or the ends of its braces that share a face
  /// with nothing and the blocks that are apart from the host's deck.
  record Tried(
      Optional<String> stop, List<Position> loose, Set<Position> apart, Set<Position> host) {}

  static Tried tried(String name, StructureLine line) {
    return triedSource(type(name), line);
  }

  private static Tried triedSource(String source, StructureLine line) {
    TypeLayout layout;
    try {
      layout = EngineSite.lay(source, BRIDGE, line, TypeDeck.carried(5, 1), Ground.level(GROUND));
    } catch (Refusal refused) {
      return new Tried(Optional.of(refused.getMessage()), List.of(), Set.of(), Set.of());
    }
    Set<Position> host = EngineSite.hostDeck(line, 5, 1);
    var cells = EngineSite.lowered(layout.forms()).cells();
    Set<Position> footing =
        cells.entrySet().stream()
            .filter(cell -> cell.getValue().state().block().equals("test:footing"))
            .map(Map.Entry::getKey)
            .collect(Collectors.toSet());
    return new Tried(
        Optional.empty(), loose(layout, host), apart(cells.keySet(), footing, host), host);
  }

  /// The blocks of a structure that no run of blocks sharing faces leads to from the host's deck,
  /// but for footing that a run of footing joins to a block of it on natural ground.
  private static Set<Position> apart(
      Set<Position> structure, Set<Position> footing, Set<Position> host) {
    var left = new HashSet<>(structure);
    reach(left, host);
    var resting = new ArrayList<Position>();
    for (Position block : left) {
      var under = new Position(block.x(), block.y() - 1, block.z());
      if (footing.contains(block) && under.y() <= GROUND && !structure.contains(under)) {
        resting.add(block);
      }
    }
    var unheld = new HashSet<>(left);
    unheld.retainAll(footing);
    var held = new HashSet<>(unheld);
    reach(unheld, resting);
    held.removeAll(unheld);
    left.removeAll(held);
    return left;
  }

  /// Takes from `left` the blocks of it that runs of faces lead to from any of `from`.
  private static void reach(Set<Position> left, Collection<Position> from) {
    var reached = new ArrayDeque<>(from);
    left.removeAll(from);
    while (!reached.isEmpty()) {
      for (Position next : EngineSite.beside(reached.pop())) {
        if (left.remove(next)) {
          reached.push(next);
        }
      }
    }
  }

  /// The blocks of the two ends of every line that the braces of a sweep lay, read through slots,
  /// all in one lowering.
  private static List<Position[]> ends(Form.Sweep sweep) {
    var probes = new ArrayList<Slot>();
    for (Brace brace : sweep.braces()) {
      for (Brace.End end : List.of(brace.from(), brace.to())) {
        probes.add(
            new Slot(
                new Name("end_" + probes.size()),
                end.across(),
                end.up(),
                1,
                Optional.of(end.section())));
      }
    }
    var probe =
        new Form.Sweep(
            sweep.path(),
            sweep.radii(),
            sweep.laying(),
            sweep.profile(),
            probes,
            sweep.keys(),
            List.of());
    var slots = EngineSite.lowered(List.of(probe)).slots();
    var ends = new ArrayList<Position[]>();
    for (int brace = 0; brace < probes.size(); brace += 2) {
      var starts = slots.get(probes.get(brace).name()).points();
      var finishes = slots.get(probes.get(brace + 1).name()).points();
      assertEquals(starts.size(), finishes.size());
      for (int i = 0; i < starts.size(); i++) {
        ends.add(new Position[] {starts.get(i).at(), finishes.get(i).at()});
      }
    }
    return ends;
  }

  /// The ends of lines, saved ones too, that share a face with no block of the host's deck, none
  /// that something other than their own line and its joints sets, and none of their own that
  /// shares a face with the deck. A chord that a line runs through on its way to its end holds it.
  /// It also holds the layout to what it says its lines and joins are: every block of each line is
  /// set or is the host's, every line of the sweep is one of them, and each join shares a face with
  /// a line's end and with the deck or another part.
  private static List<Position> loose(TypeLayout layout, Set<Position> host) {
    var loose = new ArrayList<Position>();
    List<BraceLine> lines = layout.braceLines();
    if (lines.isEmpty()) {
      return loose;
    }
    Set<Position> all = EngineSite.lowered(layout.forms()).cells().keySet();
    requireTruthful(layout, lines, all, host);
    requireJoined(layout, lines, all, host);
    Set<Position> others = unlined(layout, lines);
    for (BraceLine line : lines) {
      Set<Position> own = taken(line);
      for (Position end : List.of(line.from().at(), line.to().at())) {
        boolean held =
            others.contains(end)
                || EngineSite.beside(end).stream()
                    .anyMatch(next ->
                        host.contains(next)
                            || others.contains(next)
                            || (all.contains(next) && !own.contains(next))
                            || (all.contains(next)
                                && EngineSite.beside(next).stream().anyMatch(host::contains)));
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
    for (Position[] laid : ends(sweep)) {
      assertTrue(ends.contains(List.of(laid)), () -> "a line of the sweep is not listed");
    }
  }

  /// A joining block is one that neither the sweep nor a line nor another saved cell has, outside
  /// the host's deck. It shares a face with the end of a line, and with the host's deck or with a
  /// part of the structure other than that line.
  private static void requireJoined(
      TypeLayout layout, List<BraceLine> lines, Set<Position> all, Set<Position> host) {
    if (layout.joins().isEmpty()) {
      return;
    }
    Set<Position> swept = bare(layout);
    for (SolvedCell join : layout.joins()) {
      assertEquals(
          1,
          layout.cells().stream().filter(cell -> cell.at().equals(join.at())).count(),
          () -> "two cells at " + join.at());
      assertFalse(swept.contains(join.at()), () -> "a join in the sweep at " + join.at());
      assertFalse(
          lines.stream().anyMatch(line -> taken(line).contains(join.at())),
          () -> "a join on a line at " + join.at());
      Set<Position> next = new HashSet<>(EngineSite.beside(join.at()));
      assertFalse(host.contains(join.at()), () -> "a join in the deck at " + join.at());
      assertTrue(
          lines.stream()
              .anyMatch(line -> {
                Set<Position> own = taken(line);
                boolean atEnd = next.contains(line.from().at()) || next.contains(line.to().at());
                return atEnd
                    && next.stream()
                        .anyMatch(
                            at -> host.contains(at) || (all.contains(at) && !own.contains(at)));
              }),
          () -> "a join that joins nothing at " + join.at());
    }
  }

  /// The blocks of the sweep without its braces.
  private static Set<Position> bare(TypeLayout layout) {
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
    return EngineSite.lowered(List.of(bare)).cells().keySet();
  }

  /// The blocks of a line and of its joints.
  private static Set<Position> taken(BraceLine line) {
    var taken = new HashSet<>(line.blocks());
    taken.addAll(line.jointBlocks());
    return taken;
  }

  /// The blocks that something other than a line or a joint sets.
  private static Set<Position> unlined(TypeLayout layout, List<BraceLine> lines) {
    var others = new HashSet<>(bare(layout));
    Set<Position> lined =
        lines.stream().flatMap(line -> taken(line).stream()).collect(Collectors.toSet());
    layout.cells().stream()
        .map(SolvedCell::at)
        .filter(at -> !lined.contains(at))
        .forEach(others::add);
    return others;
  }

  @Test
  void everyBridgeLaysOutOnBendsWithBothEndsOfEveryBraceHeld() {
    for (String name : TYPES) {
      for (StructureLine line : bends()) {
        Tried tried = tried(name, line);
        Supplier<String> told = () -> name + " " + line.corners();
        assertEquals(Optional.empty(), tried.stop(), told);
        assertEquals(List.of(), tried.loose(), told);
        assertEquals(Set.of(), tried.apart(), told);
      }
    }
  }

  @Test
  void everyBridgeLaysOutOnSlantsWithBothEndsOfEveryBraceHeld() {
    for (String name : TYPES) {
      for (StructureLine line : slants()) {
        Tried tried = tried(name, line);
        Supplier<String> told = () -> name + " " + line.corners();
        assertEquals(Optional.empty(), tried.stop(), told);
        assertEquals(List.of(), tried.loose(), told);
        assertEquals(Set.of(), tried.apart(), told);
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
        assertEquals(Set.of(), tried.apart(), told);
      }
    }
  }

  @Test
  void everyBridgeLaysOutOnClimbingHostsWithBothEndsOfEveryBraceHeld() {
    for (String name : TYPES) {
      for (int grade : new int[] {24, 12, 8, 6}) {
        for (StructureLine line : climbs(grade)) {
          Tried tried = tried(name, line);
          Supplier<String> told = () -> name + " " + line.corners();
          assertEquals(Optional.empty(), tried.stop(), told);
          assertEquals(List.of(), tried.loose(), told);
          assertEquals(Set.of(), tried.apart(), told);
        }
      }
    }
  }
}
