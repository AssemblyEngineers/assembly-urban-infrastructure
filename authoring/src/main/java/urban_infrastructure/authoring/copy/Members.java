package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.extension.api.space.BlockState;
import org.jspecify.annotations.Nullable;

/// Finds the members that run along the line and takes their blocks. A member is a run of one block
/// in one column whose height at each station touches that at the one before, over at least a fifth
/// of the line. It is cut where its slope turns sharply, as a cable's does over a tower, so a web
/// that zigzags falls into pieces too short to count.
final class Members {
  /// The fewest stations of a member.
  private static final int LEAST_LENGTH = 6;

  /// The share of the line that a member runs along at least.
  private static final int SHARE = 5;

  /// The share of its stations at which a member has to be seen, the rest being hidden behind what
  /// it passes through.
  private static final int SEEN_PERCENT = 70;

  /// The most stations in a row at which a member may be hidden.
  private static final int MOST_HIDDEN = 5;

  /// The most blocks deep that a member is read.
  private static final int MOST_DEEP = 8;

  /// The share of its stations at one height at which a member is level.
  private static final int LEVEL_PERCENT = 80;

  /// Twice the least slope on each side of a sharp turn, in blocks over four stations.
  private static final int SHARP = 2;

  private static final int WINDOW = 4;

  private final Grid grid;
  private final int least;

  private Members(Grid grid) {
    this.grid = grid;
    this.least = Math.max(LEAST_LENGTH, (grid.length() + 1) / SHARE);
  }

  static List<Member> read(Grid grid) {
    var found = new Members(grid).read();
    return merged(found);
  }

  /// One column of one block: the runs of its blocks at each station.
  private record Lane(int o, String block) implements Comparable<Lane> {
    @Override
    public int compareTo(Lane other) {
      int across = Integer.compare(o, other.o);
      return across != 0 ? across : block.compareTo(other.block);
    }
  }

  private record Run(int station, int low, int high) {}

  private List<Member> read() {
    var lanes = new TreeMap<Lane, TreeMap<Integer, TreeSet<Integer>>>();
    for (Cell cell : grid.open()) {
      if (!cell.grounded()) {
        lanes
            .computeIfAbsent(new Lane(cell.at().o(), cell.block()), lane -> new TreeMap<>())
            .computeIfAbsent(cell.at().t(), station -> new TreeSet<>())
            .add(cell.at().dy());
      }
    }
    var members = new ArrayList<Member>();
    lanes.forEach((lane, heights) -> {
      for (List<Run> chain : chains(lane, heights)) {
        members.addAll(members(lane, chain));
      }
    });
    return members;
  }

  /// The runs of a lane, each joined to the run it touches at the station before.
  private List<List<Run>> chains(Lane lane, TreeMap<Integer, TreeSet<Integer>> heights) {
    var chains = new ArrayList<List<Run>>();
    heights.forEach((station, held) -> {
      var runs = runs(station, held);
      for (List<Run> chain : chains) {
        Run next = next(lane, chain.getLast(), runs);
        if (next != null) {
          chain.add(next);
          runs.remove(next);
        }
      }
      runs.forEach(run -> chains.add(new ArrayList<>(List.of(run))));
    });
    return chains;
  }

  private static List<Run> runs(int station, TreeSet<Integer> heights) {
    var runs = new ArrayList<Run>();
    int low = heights.first();
    int high = low;
    for (int height : heights.tailSet(low, false)) {
      if (height > high + 1) {
        runs.add(new Run(station, low, high));
        low = height;
      }
      high = height;
    }
    runs.add(new Run(station, low, high));
    return runs;
  }

  private @Nullable Run next(Lane lane, Run last, List<Run> runs) {
    Run best = null;
    for (Run run : runs) {
      int gap = run.station() - last.station();
      boolean touches = run.low() <= last.high() + gap && run.high() >= last.low() - gap;
      if (gap > 0
          && gap <= MOST_HIDDEN
          && touches
          && (best == null
              || Math.abs(run.high() - last.high()) < Math.abs(best.high() - last.high()))) {
        best = run;
      }
    }
    return best == null || !hidden(lane, last, best.station()) ? null : best;
  }

  /// Whether every station between two runs has some block where the member would be.
  private boolean hidden(Lane lane, Run last, int station) {
    for (int between = last.station() + 1; between < station; between++) {
      if (grid.get(between, lane.o(), last.high()) == null
          && grid.get(between, lane.o(), last.high() - 1) == null
          && grid.get(between, lane.o(), last.high() + 1) == null) {
        return false;
      }
    }
    return true;
  }

  private List<Member> members(Lane lane, List<Run> chain) {
    int first = chain.getFirst().station();
    int last = chain.getLast().station();
    if (last - first + 1 < least) {
      return List.of();
    }
    int deep = Math.min(depth(chain), MOST_DEEP);
    int[] top = leveled(profile(chain, deep));
    var members = new ArrayList<Member>();
    int from = 0;
    for (int cut : cuts(top)) {
      add(
          members,
          lane,
          chain,
          first + from,
          java.util.Arrays.copyOfRange(top, from, cut + 1),
          deep);
      from = cut;
    }
    add(
        members,
        lane,
        chain,
        first + from,
        java.util.Arrays.copyOfRange(top, from, top.length),
        deep);
    return members;
  }

  private void add(
      List<Member> members, Lane lane, List<Run> chain, int first, int[] top, int deep) {
    int last = first + top.length - 1;
    long seen =
        chain.stream().filter(run -> run.station() >= first && run.station() <= last).count();
    if (top.length < least || seen * 100 < (long) top.length * SEEN_PERCENT) {
      return;
    }
    BlockState state = state(lane, first, top);
    Member member = extended(lane, new Member(state, lane.o(), 1, first, top, deep));
    claim(lane, member);
    members.add(member);
  }

  /// The thickness of the thinnest runs that are not rare: the runs where something hangs from the
  /// member, or where it climbs, are thicker than it is.
  private static int depth(List<Run> chain) {
    var counts = new TreeMap<Integer, Integer>();
    chain.forEach(run -> counts.merge(run.high() - run.low() + 1, 1, Integer::sum));
    for (var entry : counts.entrySet()) {
      if (entry.getValue() * SHARE >= chain.size()) {
        return entry.getKey();
      }
    }
    return Tally.most(chain.stream().map(run -> run.high() - run.low() + 1).toList());
  }

  /// The height of the highest cell at each station from the first run to the last. It follows the
  /// tops of the runs, or their bottoms where those run more evenly, as under what hangs.
  private static int[] profile(List<Run> chain, int deep) {
    long tops = 0;
    long bottoms = 0;
    for (int i = 1; i < chain.size(); i++) {
      tops += Math.abs(chain.get(i).high() - chain.get(i - 1).high());
      bottoms += Math.abs(chain.get(i).low() - chain.get(i - 1).low());
    }
    boolean high = tops <= bottoms;
    int first = chain.getFirst().station();
    var top = new int[chain.getLast().station() - first + 1];
    Run before = chain.getFirst();
    for (Run run : chain) {
      int at = high ? run.high() : run.low() + deep - 1;
      int from = high ? before.high() : before.low() + deep - 1;
      int gap = run.station() - before.station();
      for (int step = 1; step <= gap; step++) {
        top[before.station() - first + step] =
            from + Math.floorDiv(2 * (at - from) * step + gap, 2 * gap);
      }
      top[run.station() - first] = at;
      before = run;
    }
    return top;
  }

  /// A profile that is at one height for nearly all its length, at that height throughout: what is
  /// left over comes from what the member passes through at its ends.
  private static int[] leveled(int[] top) {
    var heights = java.util.Arrays.stream(top).boxed().toList();
    int most = Tally.most(heights);
    if (heights.stream().filter(height -> height == most).count() * 100
        >= (long) top.length * LEVEL_PERCENT) {
      java.util.Arrays.fill(top, most);
    }
    return top;
  }

  /// The places where the slope turns sharply, one for each turn.
  private static List<Integer> cuts(int[] top) {
    var cuts = new ArrayList<Integer>();
    int i = WINDOW;
    while (i < top.length - WINDOW) {
      if (!sharp(top, i)) {
        i++;
        continue;
      }
      int best = i;
      for (; i < top.length - WINDOW && sharp(top, i); i++) {
        if (turn(top, i) > turn(top, best)) {
          best = i;
        }
      }
      cuts.add(best);
    }
    return cuts;
  }

  private static boolean sharp(int[] top, int i) {
    int before = top[i] - top[i - WINDOW];
    int after = top[i + WINDOW] - top[i];
    return (long) before * after < 0 && Math.min(Math.abs(before), Math.abs(after)) >= SHARP;
  }

  private static int turn(int[] top, int i) {
    return Math.abs(2 * top[i] - top[i - WINDOW] - top[i + WINDOW]);
  }

  private BlockState state(Lane lane, int first, int[] top) {
    var written = new ArrayList<String>();
    var states = new TreeMap<String, BlockState>();
    for (int i = 0; i < top.length; i++) {
      Cell cell = grid.get(first + i, lane.o(), top[i]);
      if (cell != null && cell.block().equals(lane.block())) {
        written.add(Turned.written(cell.kept()));
        states.put(written.getLast(), cell.kept());
      }
    }
    if (written.isEmpty()) {
      return new BlockState(lane.block(), java.util.Map.of());
    }
    return requireNonNull(states.get(Tally.most(written)));
  }

  /// A member carried on into what stands on the ground, where its block goes on at its height.
  private Member extended(Lane lane, Member member) {
    if (member.level()) {
      return through(lane, member);
    }
    int first = member.first();
    var top = new java.util.ArrayDeque<Integer>();
    for (int height : member.top()) {
      top.add(height);
    }
    while (first > 0) {
      int next = goesOn(lane, first - 1, top.getFirst());
      if (next == Integer.MIN_VALUE) {
        break;
      }
      top.addFirst(next);
      first--;
    }
    while (first + top.size() <= grid.length()) {
      int next = goesOn(lane, first + top.size(), top.getLast());
      if (next == Integer.MIN_VALUE) {
        break;
      }
      top.addLast(next);
    }
    int[] heights = top.stream().mapToInt(Integer::intValue).toArray();
    return new Member(member.state(), member.o(), 1, first, heights, member.deep());
  }

  /// The height at which a member goes on in a station past what was read of it, or the least
  /// integer where it does not.
  private int goesOn(Lane lane, int station, int height) {
    if (standsIn(lane, station, height)) {
      return height;
    }
    for (int step : new int[] {1, -1}) {
      if (standsIn(lane, station, height + step)) {
        return height + step;
      }
    }
    return Integer.MIN_VALUE;
  }

  private boolean holds(Lane lane, int station, int height) {
    Cell cell = grid.open(station, lane.o(), height);
    return cell != null && cell.block().equals(lane.block());
  }

  private boolean standsIn(Lane lane, int station, int height) {
    Cell cell = grid.open(station, lane.o(), height);
    return cell != null && cell.grounded() && cell.block().equals(lane.block());
  }

  /// A level member carried on through what hides it, to where its block shows again.
  private Member through(Lane lane, Member member) {
    int height = member.topAt(member.first());
    int first = member.first() - hidden(lane, member.first(), -1, height);
    int last = member.last() + hidden(lane, member.last(), 1, height);
    var top = new int[last - first + 1];
    java.util.Arrays.fill(top, height);
    return new Member(member.state(), member.o(), 1, first, top, member.deep());
  }

  /// How many stations past an end of a level member are filled at its height up to one where its
  /// block shows again, or up to the end of the structure where that is near.
  private int hidden(Lane lane, int end, int side, int height) {
    int found = 0;
    for (int step = 1; step <= MOST_HIDDEN + found; step++) {
      int station = end + side * step;
      if (station < 0 || station > grid.length()) {
        return step - 1;
      }
      Cell cell = grid.get(station, lane.o(), height);
      if (cell == null) {
        break;
      }
      if (cell.block().equals(lane.block())) {
        found = step;
      }
    }
    return found;
  }

  /// Takes the blocks of a member.
  private void claim(Lane lane, Member member) {
    for (int station = member.first(); station <= member.last(); station++) {
      for (int height = member.topAt(station); height >= member.bottomAt(station); height--) {
        if (holds(lane, station, height)) {
          grid.claim(new At(station, lane.o(), height));
        }
      }
    }
  }

  /// Members of one block beside each other, with one stretch and the same heights, as one.
  private static List<Member> merged(List<Member> members) {
    var sorted = new ArrayList<>(members);
    sorted.sort(
        Comparator.comparing((Member member) -> member.state().block())
            .thenComparingInt(Member::first)
            .thenComparingInt(Member::o));
    var merged = new ArrayList<Member>();
    for (Member member : sorted) {
      int at = -1;
      for (int i = 0; i < merged.size(); i++) {
        if (beside(merged.get(i), member)) {
          at = i;
          break;
        }
      }
      if (at < 0) {
        merged.add(member);
      } else {
        Member left = merged.get(at);
        merged.set(
            at,
            new Member(
                left.state(), left.o(), left.wide() + 1, left.first(), left.top(), left.deep()));
      }
    }
    return merged;
  }

  private static boolean beside(Member left, Member right) {
    if (!left.state().equals(right.state())
        || left.to() + 1 != right.o()
        || left.deep() != right.deep()
        || Math.abs(left.first() - right.first()) > 1
        || Math.abs(left.last() - right.last()) > 1) {
      return false;
    }
    for (int t = left.first(); t <= left.last(); t++) {
      if (right.runsAt(t) && Math.abs(left.topAt(t) - right.topAt(t)) > 1) {
        return false;
      }
    }
    return true;
  }
}
