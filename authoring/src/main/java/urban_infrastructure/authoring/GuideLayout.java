package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntToLongFunction;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.Solved;
import urban_infrastructure.authoring.check.CheckMembers;

/// Works out each guide's height along its stretch, and draws the ones that are built.
final class GuideLayout {
  private final Frame frame;
  private final IntToLongFunction fromFirst;
  private final IntToLongFunction fromSecond;
  private final Clear clear;

  /// The blocks of each built run that has been drawn.
  private final Map<GuideRun, Built> drawn = new LinkedHashMap<>();

  /// One built run as it is drawn.
  ///
  /// @param cells its blocks
  /// @param crossings the stations where it is over the deck, none for a run that is beside the
  ///   deck at no station
  record Built(Set<Position> cells, List<CheckMembers.Crossing> crossings) {}

  /// The columns of a run, at each of its stations.
  ///
  /// @param own those that the guide stands in
  /// @param all those, with the ones that join it where it changes across
  /// @param reached for each station where the run is over the deck, by its place in `own`, the
  ///   first and last place of the stations that a crossing there takes in: itself, and those that
  ///   a join with it runs over
  private record Stations(
      List<Supports.Across> own, List<Supports.Across> all, Map<Integer, int[]> reached) {
    /// Whether a crossing takes in what a run has in a column at a station. The columns that the
    /// guide itself stands in where it is beside the deck are none of it.
    boolean crosses(GuideRun run, int[] ends, long across, int station) {
      int i = station - run.from();
      Supports.Across mine = own.get(i);
      return i >= ends[0]
          && i <= ends[1]
          && (!run.beside(station) || across < mine.from() || across > mine.to());
    }
  }

  /// Says whether a cell of a station is in a tunnel's clear space.
  interface Clear {
    boolean at(long across, int station, long height);
  }

  /// @param fromFirst the height that a guide of the first `base` word counts from, by line station
  /// @param fromSecond the same for the second word
  GuideLayout(Frame frame, IntToLongFunction fromFirst, IntToLongFunction fromSecond, Clear clear) {
    this.frame = frame;
    this.fromFirst = fromFirst;
    this.fromSecond = fromSecond;
    this.clear = clear;
  }

  /// The runs of every guide.
  ///
  /// @param spans the spans between the repeated supports, as structure stations
  /// @param moved how far each place where a support stands once was moved to find ground
  List<GuideRun> lay(List<long[]> spans, Map<Ratio, Integer> moved) {
    var runs = new ArrayList<GuideRun>();
    for (int i = 0; i < frame.spec.guides().size(); i++) {
      TypeSpec.Guide guide = frame.spec.guides().get(i);
      var own = new ArrayList<GuideRun>();
      for (int sign : Frame.signs(guide.side())) {
        if (guide.overSpan()) {
          for (long[] span : spans) {
            addSpan(own, guide, i, sign, span);
          }
        } else {
          own.add(whole(guide, i, sign, moved));
        }
      }
      build(guide, i, own);
      runs.addAll(own);
    }
    return runs;
  }

  /// Each run that is built, in the order they were drawn.
  Map<GuideRun, Built> drawn() {
    return drawn;
  }

  /// Claims the cells of every built guide that goes along the whole structure, with those that
  /// join its climbs, as they are where no support has moved.
  void claimBuilt() {
    for (int i = 0; i < frame.spec.guides().size(); i++) {
      build(frame.spec.guides().get(i), i, runs(i, Map.of()));
    }
  }

  /// The runs of one guide that goes along the whole structure, not drawn, or none where the moves
  /// leave it no stretch. A guide over the spans has none here, since the spans are not known until
  /// every support stands.
  ///
  /// @param row its place among the guides of the type
  /// @param moved as for [#lay]
  List<GuideRun> runs(int row, Map<Ratio, Integer> moved) {
    TypeSpec.Guide guide = frame.spec.guides().get(row);
    if (guide.overSpan()) {
      return List.of();
    }
    long[] ends = ends(frame, guide, moved);
    if (ends[0] >= ends[1]) {
      return List.of();
    }
    return Frame.signs(guide.side()).stream()
        .map(sign -> run(guide, row, sign, (int) ends[0], (int) ends[1], frame.length))
        .toList();
  }

  /// What a support's `across` takes on to stand under the guide it holds up, when its middle is at
  /// a structure station: as far as the guide's points move it there. A guide on both sides moves
  /// only the support of its own side, and one over the spans moves none, since `TypeReader`
  /// refuses a support that would have to follow it.
  ///
  /// @param sign the side of the support's leg
  /// @param moved as for [#lay]
  static long under(
      Frame frame, TypeSpec.Support support, int sign, int k, Map<Ratio, Integer> moved) {
    Optional<TypeSpec.Guide> held =
        support
            .to()
            .flatMap(frame.spec::guide)
            .filter(guide -> guide.swings() && !guide.overSpan());
    if (held.isEmpty()) {
      return 0;
    }
    TypeSpec.Guide guide = held.get();
    boolean both = guide.side() == TypeSpec.Aside.BOTH;
    long[] ends = ends(frame, guide, moved);
    if (both && sign == 0 || k < ends[0] || k > ends[1] || ends[0] >= ends[1]) {
      return 0;
    }
    int side = both ? sign : Frame.signs(guide.side()).getFirst();
    Ratio t = Ratio.of(k - ends[0], ends[1] - ends[0]);
    long shift = GuideCurve.across(guide).at(t).halfUp();
    // How far to the right the guide moves, and then what that is of the leg's own `across`.
    long right = side < 0 ? -shift : shift;
    return sign < 0 ? -right : right;
  }

  /// The first and last structure station of a guide along the whole structure.
  private static long[] ends(Frame frame, TypeSpec.Guide guide, Map<Ratio, Integer> moved) {
    long from = Places.end(guide.from(), frame.length, true);
    long to = Places.end(guide.to(), frame.length, false);
    // A built guide follows a support that was moved to find ground.
    if (guide.part().isPresent()) {
      from = Math.max(0, Math.min(from + moved.getOrDefault(guide.from(), 0), frame.length));
      to = Math.max(0, Math.min(to + moved.getOrDefault(guide.to(), 0), frame.length));
    }
    return new long[] {from, to};
  }

  private GuideRun whole(TypeSpec.Guide guide, int row, int sign, Map<Ratio, Integer> moved) {
    long[] ends = ends(frame, guide, moved);
    long from = ends[0];
    long to = ends[1];
    if (from >= to) {
      // A built guide of a bridge ends where the supports stand, which a short bridge draws
      // together.
      if (guide.part().isPresent() && frame.spec.kind() == StructureType.Kind.BRIDGE) {
        throw tooShort(guide);
      }
      throw frame.stop(
          "guides",
          row,
          "to",
          "it starts at station " + from + " and ends at station " + to + " of the structure");
    }
    return run(guide, row, sign, (int) from, (int) to, frame.length);
  }

  private Refusal tooShort(TypeSpec.Guide guide) {
    StructureLine line = frame.request.line();
    String reason =
        "The bridge "
            + line.source().element().text()
            + " is "
            + (frame.length + 1)
            + " stations long, too short for the type "
            + frame.spec.name().text()
            + ": its guide "
            + guide.name().text()
            + " would have no length.";
    return new Refusal(reason, StructureBlocks.around(line.stations())).at(line.source());
  }

  private void addSpan(List<GuideRun> runs, TypeSpec.Guide guide, int row, int sign, long[] span) {
    long length = span[1] - span[0];
    long from = span[0] + Places.end(guide.from(), length, true);
    long to = span[0] + Places.end(guide.to(), length, false);
    // A span too short to hold the guide's stretch goes without it.
    if (from < to) {
      runs.add(run(guide, row, sign, (int) from, (int) to, length));
    }
  }

  /// The run from one structure station to another, with shares of `shared`.
  private GuideRun run(TypeSpec.Guide guide, int row, int sign, int from, int to, long shared) {
    Curve curve = curve(guide, shared);
    Ratio start = curve.start();
    Ratio middle = curve.middle();
    Ratio end = curve.end();

    boolean pointed = !guide.points().isEmpty();
    GuideCurve over = pointed ? GuideCurve.height(guide, shared) : null;
    GuideCurve aside = pointed ? GuideCurve.across(guide) : null;
    var heights = new long[to - from + 1];
    var shifts = new long[to - from + 1];
    for (int k = from; k <= to; k++) {
      Ratio t = Ratio.of(k - from, to - from);
      if (aside != null) {
        shifts[k - from] = aside.at(t).halfUp();
      }
      Ratio shape =
          over != null
              ? over.at(t)
              : middle == null
                  ? start.plus(end.minus(start).times(t))
                  : parabola(start, middle, end, t);
      int station = frame.first + k;
      IntToLongFunction base = guide.base() == TypeSpec.Base.FIRST ? fromFirst : fromSecond;
      heights[k - from] = height(guide, row, base.applyAsLong(station), shape);
    }
    long across = frame.outward(sign, guide.across());
    return new GuideRun(guide, sign, across, frame.first + from, frame.first + to, heights, shifts);
  }

  /// A guide's height where its shape over its base is `shape`, rounded once.
  private long height(TypeSpec.Guide guide, int row, long base, Ratio shape) {
    long height = base + shape.halfUp();
    if (Math.abs(height) + guide.deep() > Solved.MAX_OFFSET) {
      throw frame.stop(
          "guides", row, "up", "it reaches " + height + " blocks from the height of the line");
    }
    return height;
  }

  /// The heights of a guide over its base at its start, middle and end. A guide that is straight
  /// has no middle.
  private record Curve(Ratio start, @Nullable Ratio middle, Ratio end) {}

  private static Curve curve(TypeSpec.Guide guide, long shared) {
    Ratio start = Ratio.of(guide.up()).plus(guide.share().times(shared));
    Ratio end = Ratio.of(guide.upEnd()).plus(guide.shareEnd().times(shared));
    if (guide.upMiddle().isEmpty() && guide.shareMiddle() == null) {
      return new Curve(start, null, end);
    }
    // Without up_middle it starts halfway between the ends, their shares included.
    Ratio written =
        guide.upMiddle().isPresent()
            ? Ratio.of(guide.upMiddle().getAsLong())
            : start.plus(end).times(Ratio.of(1, 2));
    Ratio share = guide.shareMiddle() == null ? Ratio.ZERO : guide.shareMiddle();
    return new Curve(start, written.plus(share.times(shared)), end);
  }

  /// A height over its base that a guide is nowhere above, with shares of `shared`: that of its
  /// higher end, and as far over that as its middle is over the straight line between its ends.
  static long peak(TypeSpec.Guide guide, long shared) {
    if (!guide.points().isEmpty()) {
      return GuideCurve.height(guide, shared).highest().halfUp();
    }
    Curve curve = curve(guide, shared);
    Ratio peak = curve.start().compareTo(curve.end()) < 0 ? curve.end() : curve.start();
    if (curve.middle() != null) {
      Ratio bulge = curve.middle().minus(curve.start().plus(curve.end()).times(Ratio.of(1, 2)));
      if (bulge.compareTo(Ratio.ZERO) > 0) {
        peak = peak.plus(bulge);
      }
    }
    return peak.halfUp();
  }

  /// `a + (4m - 3a - b)t + 2(a + b - 2m)t^2`.
  private static Ratio parabola(Ratio a, Ratio m, Ratio b, Ratio t) {
    Ratio linear = m.times(4).minus(a.times(3)).minus(b);
    Ratio square = a.plus(b).minus(m.times(2)).times(2);
    return a.plus(linear.times(t)).plus(square.times(t).times(t));
  }

  private void build(TypeSpec.Guide guide, int row, List<GuideRun> runs) {
    if (guide.part().isEmpty()) {
      return;
    }
    int rank = PartClasses.GUIDE - row;
    var part = frame.structural(guide.part().get(), rank, "guides", row, "part");
    // Two runs of one side are never at neighboring stations, so each is joined by itself.
    for (GuideRun run : runs) {
      int sign = run.sign();
      var shape = new Shape();
      Stations stations = stations(guide, run);
      List<Supports.Across> columns = stations.all();
      long leftmost = columns.stream().mapToLong(Supports.Across::from).min().orElseThrow();
      long rightmost = columns.stream().mapToLong(Supports.Across::to).max().orElseThrow();
      for (long across = leftmost; across <= rightmost; across++) {
        for (int s = run.from(); s <= run.to(); s++) {
          Supports.Across here = columns.get(s - run.from());
          if (across >= here.from() && across <= here.to()) {
            long top = run.height(s);
            shape.add(across, s, top - guide.deep() + 1, top, part);
            requireOutsideClear(row, across, s, top - guide.deep() + 1, top);
          }
        }
      }
      shape.join();
      // The cells that join the climbs of a fill must stay out of the clear space too.
      if (!stations.all().equals(stations.own())) {
        shape.forEach(
            (across, s, cells) -> requireOutsideClear(row, across, s, cells.bottom(), cells.top()));
      }
      shape.claim(frame.columns, rank, Frame.sided(guide.name(), guide.side(), sign), run::across);
      var blocks = new LinkedHashSet<Position>();
      shape.blocks(frame, blocks);
      drawn.put(
          run,
          new Built(blocks, run.everBeside() ? crossings(guide, run, stations, shape) : List.of()));
    }
  }

  /// The places where a run that is beside the deck somewhere is over it.
  private List<CheckMembers.Crossing> crossings(
      TypeSpec.Guide guide, GuideRun run, Stations stations, Shape shape) {
    var crossings = new ArrayList<CheckMembers.Crossing>();
    stations
        .reached()
        .forEach((i, ends) -> {
          int station = run.from() + i;
          Supports.Across own = stations.own().get(i);
          var stands = new LinkedHashSet<Position>();
          for (long across = own.from(); across <= own.to(); across++) {
            for (long down = 0; down < guide.deep(); down++) {
              stands.addAll(frame.blocks(across, station, run.height(station) - down));
            }
          }
          var cells = new LinkedHashSet<Position>();
          shape.blocks(frame, (across, s) -> stations.crosses(run, ends, across, s), cells);
          crossings.add(new CheckMembers.Crossing(stands, cells));
        });
    return crossings;
  }

  /// The columns of a run at each of its stations. Where it changes across from one station to the
  /// next, the one farther out, to the right at the center, also takes the columns back to the
  /// innermost one of the other, so that the two share a face. Where that would take a cell of a
  /// tunnel's clear space, or one in the way over the deck, the other takes them out to the first
  /// instead.
  private Stations stations(TypeSpec.Guide guide, GuideRun run) {
    List<Supports.Across> own = new ArrayList<>();
    for (int s = run.from(); s <= run.to(); s++) {
      List<Long> columns = frame.across(run.sign(), guide.across() + run.shift(s), guide.wide());
      own.add(new Supports.Across(columns.getFirst(), columns.getLast()));
    }

    var filled = new ArrayList<>(own);
    var reached = new TreeMap<Integer, int[]>();
    for (int i = 0; i < own.size(); i++) {
      if (!run.beside(run.from() + i)) {
        reached.put(i, new int[] {i, i});
      }
    }
    for (int i = 0; i < own.size(); i++) {
      for (int next : new int[] {i - 1, i + 1}) {
        if (next < 0 || next >= own.size() || run.shifts()[next] >= run.shifts()[i]) {
          continue;
        }
        Supports.Across far = own.get(i);
        Supports.Across back =
            run.sign() < 0
                ? new Supports.Across(far.from(), Math.max(far.to(), own.get(next).to()))
                : new Supports.Across(Math.min(far.from(), own.get(next).from()), far.to());
        Taken taken = taken(guide, run, i, next);
        var outward = new ArrayList<>(filled);
        int[] held = reachBack(outward, run, back, i, next - i);
        if (takes(run, guide.deep(), filled, outward, taken)) {
          var inward = new ArrayList<>(filled);
          int[] other = reachBack(inward, run, back, next, i - next);
          if (!takes(run, guide.deep(), filled, inward, taken)) {
            outward = inward;
            held = other;
          }
        }
        filled = outward;
        for (int over : new int[] {i, next}) {
          int[] ends = reached.get(over);
          if (ends != null) {
            ends[0] = Math.min(ends[0], held[0]);
            ends[1] = Math.max(ends[1], held[1]);
          }
        }
      }
    }
    return new Stations(own, filled, reached);
  }

  /// Says whether a cell is one that a fill should not take.
  private interface Taken {
    boolean at(long across, int station, long height);
  }

  /// The cells that a fill between two places of a run should not take: those of a tunnel's clear
  /// space, and those over the deck that are lower than the guide is at the one of the two where it
  /// is over the deck.
  private Taken taken(TypeSpec.Guide guide, GuideRun run, int one, int other) {
    long floor = Long.MAX_VALUE;
    for (int i : new int[] {one, other}) {
      if (!run.beside(run.from() + i)) {
        floor = Math.min(floor, run.height(run.from() + i) - guide.deep() + 1);
      }
    }
    long lowest = floor;
    return (across, station, height) ->
        clear.at(across, station, height)
            || frame.spec.kind() == StructureType.Kind.BRIDGE
                && across > frame.left
                && across < frame.right
                && height > frame.line(station)
                && height <= frame.line(station) + frame.spec.clearOverDeck()
                && height < lowest;
  }

  /// The columns from the leftmost to the rightmost of two.
  private static Supports.Across hull(Supports.Across one, Supports.Across other) {
    return new Supports.Across(Math.min(one.from(), other.from()), Math.max(one.to(), other.to()));
  }

  /// Whether a fill takes a cell that it should not: one of a column that `after` gives a station
  /// and `before` does not, at the station's height, or one that joins it to the stations beside it
  /// where the guide climbs there.
  private boolean takes(
      GuideRun run,
      long deep,
      List<Supports.Across> before,
      List<Supports.Across> after,
      Taken taken) {
    for (int i = 0; i < after.size(); i++) {
      Supports.Across had = before.get(i);
      for (long across = after.get(i).from(); across <= after.get(i).to(); across++) {
        if (across >= had.from() && across <= had.to()) {
          continue;
        }
        for (int j = Math.max(0, i - 1); j <= Math.min(after.size() - 1, i + 1); j++) {
          Supports.Across beside = after.get(j);
          if (across >= beside.from()
              && across <= beside.to()
              && joins(run, deep, across, i, j, taken)) {
            return true;
          }
        }
      }
    }
    return false;
  }

  /// Whether a column takes a cell that a fill should not at the higher of two places of a run,
  /// from the lowest cell of the lower one up to its own top: its own cells and the ones that join
  /// its climb. The two are neighbors, or one place.
  private boolean joins(GuideRun run, long deep, long across, int one, int other, Taken taken) {
    int higher = run.height(run.from() + one) >= run.height(run.from() + other) ? one : other;
    int lower = higher == one ? other : one;
    long bottom = run.height(run.from() + lower) - deep + 1;
    for (long height = bottom; height <= run.height(run.from() + higher); height++) {
      if (taken.at(across, run.from() + higher, height)) {
        return true;
      }
    }
    return false;
  }

  /// Gives a station of a run the columns of `back`. The lines of two neighboring columns can have
  /// the cells of one station only corner to corner, as they do on a bend or a slant. Then the
  /// stations beside it take the columns too, first the one toward `near`, until every two
  /// neighbors touch face to face. Inside a sharp corner that can be many stations.
  ///
  /// @return the first and last place in `filled` that took them
  private int[] reachBack(
      List<Supports.Across> filled, GuideRun run, Supports.Across back, int at, int near) {
    // The columns that do not touch the next one yet.
    var apart = new ArrayList<Long>();
    for (long across = back.from(); across < back.to(); across++) {
      apart.add(across);
    }
    apart.removeIf(across -> touching(across, run.from() + at, run.from() + at));

    int first = at;
    int last = at;
    boolean low = near < 0;
    while (!apart.isEmpty() && last - first < filled.size() - 1) {
      boolean down = low && first > 0 || last == filled.size() - 1;
      int added = run.from() + (down ? --first : ++last);
      int inner = down ? added + 1 : added - 1;
      apart.removeIf(across ->
          touching(across, added, added)
              || touching(across, added, inner)
              || touching(across, inner, added));
      low = !low;
    }

    for (int i = first; i <= last; i++) {
      filled.set(i, hull(filled.get(i), back));
    }
    return new int[] {first, last};
  }

  /// Whether a cell of a column at one station and a cell of the next column to the right at
  /// another share a face, or are one.
  private boolean touching(long across, int station, int other) {
    for (Position a : frame.walk.stretch(across, station)) {
      for (Position b : frame.walk.stretch(across + 1, other)) {
        if (Math.abs(a.x() - b.x()) + Math.abs(a.z() - b.z()) <= 1) {
          return true;
        }
      }
    }
    return false;
  }

  private void requireOutsideClear(int row, long across, int station, long bottom, long top) {
    for (long height = bottom; height <= top; height++) {
      if (clear.at(across, station, height)) {
        throw frame.stop(
            "guides", row, "part", "it would take a cell of the clear space at station " + station);
      }
    }
  }
}
