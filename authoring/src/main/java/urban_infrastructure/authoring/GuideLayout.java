package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntToLongFunction;
import urban_infrastructure.Solved;

/// Works out each guide's height along its stretch, and draws the ones that are built.
final class GuideLayout {
  private final Frame frame;
  private final IntToLongFunction fromFirst;
  private final IntToLongFunction fromSecond;
  private final Clear clear;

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
    long[] ends = ends(guide, moved);
    if (ends[0] >= ends[1]) {
      return List.of();
    }
    return Frame.signs(guide.side()).stream()
        .map(sign -> run(guide, row, sign, (int) ends[0], (int) ends[1], frame.length))
        .toList();
  }

  /// The first and last structure station of a guide along the whole structure.
  private long[] ends(TypeSpec.Guide guide, Map<Ratio, Integer> moved) {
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
    long[] ends = ends(guide, moved);
    long from = ends[0];
    long to = ends[1];
    if (from >= to) {
      throw frame.stop(
          "guides",
          row,
          "to",
          "it starts at station " + from + " and ends at station " + to + " of the structure");
    }
    return run(guide, row, sign, (int) from, (int) to, frame.length);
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
    Ratio start = Ratio.of(guide.up()).plus(guide.share().times(shared));
    Ratio end = Ratio.of(guide.upEnd()).plus(guide.shareEnd().times(shared));
    boolean curved = guide.upMiddle().isPresent() || guide.shareMiddle() != null;
    Ratio middle = null;
    if (curved) {
      // Without up_middle it starts halfway between the ends, their shares included.
      Ratio written =
          guide.upMiddle().isPresent()
              ? Ratio.of(guide.upMiddle().getAsLong())
              : start.plus(end).times(Ratio.of(1, 2));
      Ratio share = guide.shareMiddle() == null ? Ratio.ZERO : guide.shareMiddle();
      middle = written.plus(share.times(shared));
    }

    var heights = new long[to - from + 1];
    for (int k = from; k <= to; k++) {
      Ratio t = Ratio.of(k - from, to - from);
      Ratio shape =
          middle == null ? start.plus(end.minus(start).times(t)) : parabola(start, middle, end, t);
      int station = frame.first + k;
      IntToLongFunction base = guide.base() == TypeSpec.Base.FIRST ? fromFirst : fromSecond;
      long height = base.applyAsLong(station) + shape.halfUp();
      if (Math.abs(height) + guide.deep() > Solved.MAX_OFFSET) {
        throw frame.stop(
            "guides", row, "up", "it reaches " + height + " blocks from the height of the line");
      }
      heights[k - from] = height;
    }
    long across = frame.outward(sign, guide.across());
    return new GuideRun(guide, sign, across, frame.first + from, frame.first + to, heights);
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
    for (int sign : Frame.signs(guide.side())) {
      var shape = new Shape();
      for (GuideRun run : runs) {
        if (run.sign() != sign) {
          continue;
        }
        for (long across : frame.across(sign, guide.across(), guide.wide())) {
          for (int s = run.from(); s <= run.to(); s++) {
            long top = run.height(s);
            shape.add(across, s, top - guide.deep() + 1, top, part);
            requireOutsideClear(row, across, s, top - guide.deep() + 1, top);
          }
        }
      }
      shape.join();
      shape.claim(
          frame.columns,
          rank,
          Frame.sided(guide.name(), guide.side(), sign),
          frame.outward(sign, guide.across()));
    }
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
