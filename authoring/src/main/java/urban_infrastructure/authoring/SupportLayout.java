package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.function.IntToLongFunction;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedSupport;

/// The columns, caps and footings of the supports, from what each holds down to bearing.
final class SupportLayout {
  private final Frame frame;
  private final SupportPlaces places;
  private final List<GuideRun> guides;

  /// The soffit of a bridge's deck, or the top of a wall, by line station.
  private final IntToLongFunction under;

  private final List<Leg> legs = new ArrayList<>();
  private final List<SolvedSupport> report = new ArrayList<>();

  SupportLayout(Frame frame, SupportPlaces places, List<GuideRun> guides, IntToLongFunction under) {
    this.frame = frame;
    this.places = places;
    this.guides = guides;
    this.under = under;
  }

  List<Leg> legs() {
    return legs;
  }

  /// Where each support was placed or left out, in the structure's stations.
  List<Placement> placements() {
    return places.all();
  }

  /// What became of each support, for the solved file.
  List<SolvedSupport> report() {
    return report;
  }

  void lay() {
    for (Placement place : places.all()) {
      TypeSpec.Support support = frame.spec.supports().get(place.entry());
      if (place.leftOut()) {
        for (int sign : Frame.signs(support.side())) {
          skip(place, sign, place.reason());
        }
      } else {
        build(place, support);
      }
    }
  }

  private void skip(Placement place, int sign, String reason) {
    TypeSpec.Support support = frame.spec.supports().get(place.entry());
    report.add(
        SolvedSupport.skipped(
            place.entry(),
            support.part().text(),
            frame.first + place.planned(),
            side(sign),
            reason));
  }

  private static int side(int sign) {
    return sign == 0 ? SolvedSupport.CENTER : (sign < 0 ? SolvedSupport.LEFT : SolvedSupport.RIGHT);
  }

  /// The height of the highest cell of a leg's column when the support's middle is at a line
  /// station, or empty when the guide it holds up is not there.
  ///
  /// @param under the soffit of a bridge's deck, or the top of a wall, by line station
  /// @param guides the runs of the guides
  static OptionalLong top(
      Frame frame,
      TypeSpec.Support support,
      int sign,
      int middle,
      IntToLongFunction under,
      List<GuideRun> guides) {
    long rise = Ratio.of(support.rise()).plus(support.shareRise().times(frame.length)).halfUp();
    if (support.to().isPresent()) {
      var name = support.to().get();
      var run =
          guides.stream()
              .filter(g -> g.spec().name().equals(name))
              .filter(g -> g.sign() == sign || g.spec().side() != TypeSpec.Aside.BOTH)
              .filter(g -> g.runsAt(middle))
              .findFirst()
              .or(() ->
                  guides.stream()
                      .filter(g -> g.spec().name().equals(name) && g.runsAt(middle))
                      .findFirst());
      if (run.isEmpty()) {
        return OptionalLong.empty();
      }
      long height = run.get().height(middle);
      // With no rise it ends directly under the guide's lowest cell.
      return OptionalLong.of(support.hasRise() ? height + rise : height - run.get().spec().deep());
    }
    if (frame.spec.kind() == StructureType.Kind.WALL) {
      return OptionalLong.of(under.applyAsLong(middle) + rise);
    }
    if (support.hasRise()) {
      return OptionalLong.of(frame.line(middle) + rise);
    }
    long cap = support.cap().isPresent() ? support.capDeep() : 0;
    return OptionalLong.of(under.applyAsLong(middle) - 1 - cap);
  }

  private void build(Placement place, TypeSpec.Support support) {
    int rank = PartClasses.SUPPORT - place.entry();
    Part column = frame.structural(support.part(), rank, "supports", place.entry(), "part");
    Part footing =
        support.footing().isEmpty()
            ? null
            : frame.structural(support.footing().get(), rank, "supports", place.entry(), "footing");

    for (int sign : Frame.signs(support.side())) {
      OptionalLong top = top(frame, support, sign, places.middleOf(place), under, guides);
      if (top.isEmpty()) {
        skip(place, sign, "no_guide");
        continue;
      }
      leg(place, support, sign, top.getAsLong(), column, footing);
    }
    if (support.cap().isPresent()) {
      cap(place, support, rank);
    }
  }

  /// The blocks under a leg or its footing: the heights of bearing under one column at one station,
  /// the lowest and the highest, or empty when some block has none.
  private long[] bearing(long across, int station) {
    long low = Long.MAX_VALUE;
    long high = Long.MIN_VALUE;
    for (Position at : frame.walk.stretch(across, station)) {
      OptionalLong found = frame.request.ground().bearing(at.x(), at.z());
      if (found.isEmpty()) {
        return new long[0];
      }
      long height = found.getAsLong() - frame.base;
      low = Math.min(low, height);
      high = Math.max(high, height);
    }
    return new long[] {low, high};
  }

  private void leg(
      Placement place, TypeSpec.Support support, int sign, long top, Part column, Part footing) {
    List<Long> columns = frame.across(sign, support.across(), support.wide());
    long out = footing == null ? 0 : support.footingOut();
    long deep = footing == null ? 0 : support.footingDeep();
    long from = Math.max(0, place.from() - out);
    long to = Math.min(frame.length, place.to() + out);

    // SupportPlaces left out any support with a block under it that does not bear.
    long highest = Long.MIN_VALUE;
    for (long across = columns.getFirst() - out; across <= columns.getLast() + out; across++) {
      for (long k = from; k <= to; k++) {
        highest = Math.max(highest, bearing(across, frame.first + (int) k)[1]);
      }
    }
    // A leg whose top is not above its bearing sets nothing.
    if (top <= highest) {
      skip(place, sign, "on_ground");
      return;
    }

    long lowest = top;
    for (long across = columns.getFirst() - out; across <= columns.getLast() + out; across++) {
      for (long k = from; k <= to; k++) {
        int station = frame.first + (int) k;
        long bottom = bearing(across, station)[0] + 1;
        lowest = Math.min(lowest, bottom);
        boolean stem = columns.contains(across) && k >= place.from() && k <= place.to();
        if (footing != null) {
          claim(across, station, bottom, Math.min(highest + deep, top), footing, place.entry());
        }
        if (stem) {
          long foot = footing == null ? bottom : highest + deep + 1;
          claim(across, station, foot, top, column, place.entry());
        }
      }
    }
    legs.add(new Leg(place, sign, frame.outward(sign, support.across()), top));
    stand(place, support, sign, columns, lowest, top);
  }

  private void claim(long across, int station, long bottom, long top, Part part, int entry) {
    if (bottom <= top) {
      frame.columns.claim(
          across,
          station,
          Math.toIntExact(bottom),
          Math.toIntExact(top),
          part,
          PartClasses.SUPPORT - entry,
          null);
    }
  }

  private void stand(
      Placement place,
      TypeSpec.Support support,
      int sign,
      List<Long> columns,
      long bottom,
      long top) {
    long capped = top + (support.cap().isPresent() ? support.capDeep() : 0);
    report.add(
        SolvedSupport.standing(
            place.entry(),
            support.part().text(),
            frame.first + place.planned(),
            side(sign),
            place.reason(),
            new int[] {frame.first + place.from(), frame.first + place.to()},
            new int[] {Math.toIntExact(columns.getFirst()), Math.toIntExact(columns.getLast())},
            new int[] {
              Math.toIntExact(frame.world(bottom)), Math.toIntExact(frame.world(capped))
            }));
  }

  /// A beam across the whole deck, directly under the soffit.
  private void cap(Placement place, TypeSpec.Support support, int rank) {
    Part column = frame.structural(support.cap().get(), rank, "supports", place.entry(), "cap");
    Part part = Part.of(column.role(), PartClasses.capTag(rank), column.content());
    long under = this.under.applyAsLong(places.middleOf(place));
    for (long across = frame.left - support.capOut();
        across <= frame.right + support.capOut();
        across++) {
      for (int k = place.from(); k <= place.to(); k++) {
        int station = frame.first + k;
        long[] found = bearing(across, station);
        if (found.length != 0) {
          claim(
              across,
              station,
              Math.max(under - support.capDeep(), found[0] + 1),
              under - 1,
              part,
              place.entry());
        }
      }
    }
  }
}
