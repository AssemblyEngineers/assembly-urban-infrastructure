package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.IntToLongFunction;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedSupport;
import urban_infrastructure.authoring.check.CheckMembers;

/// The columns, caps and footings of the supports, from what each holds down to bearing.
final class SupportLayout {
  private final Frame frame;
  private final SupportPlaces places;
  private final List<GuideRun> guides;

  /// The soffit of a bridge's deck, or the top of a wall, by line station.
  private final IntToLongFunction under;

  private final List<Leg> legs = new ArrayList<>();
  private final List<SolvedSupport> report = new ArrayList<>();

  /// What the check is told of each leg.
  private final List<CheckMembers.Support> members = new ArrayList<>();

  /// The blocks at the top of each column of a leg, footing or cap that the ground takes the whole
  /// of, so that nothing is set there.
  private final List<Position> grounded = new ArrayList<>();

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

  /// Every leg as the check is told of it, those that set no block among them.
  List<CheckMembers.Support> members() {
    return members;
  }

  /// Where the ground stands for a column of a support, at the height that the column would reach.
  List<Position> grounded() {
    return grounded;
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
          tell(place, sign, Set.of(), Set.of(), List.of(), OptionalLong.empty());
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
        requireGuide(place, support);
        skip(place, sign, "no_guide");
        continue;
      }
      leg(place, support, sign, top.getAsLong(), column, footing);
    }
    if (support.cap().isPresent()) {
      cap(place, support, rank);
    }
  }

  /// Refuses a support of a bridge at a fixed place whose guide does not run there, which would
  /// leave the bridge without it.
  private void requireGuide(Placement place, TypeSpec.Support support) {
    if (support.at() != null && frame.spec.kind() == StructureType.Kind.BRIDGE) {
      throw frame.stop(
          "supports",
          place.entry(),
          "to",
          "it holds up "
              + support.to().orElseThrow().text()
              + ", which does not run at station "
              + (frame.first + place.planned()));
    }
  }

  /// Tells the check of one leg.
  ///
  /// @param foot the height a leg that ends in the air reaches down to, or empty
  private void tell(
      Placement place,
      int sign,
      Set<Position> blocks,
      Set<Position> stems,
      List<Position> heads,
      OptionalLong foot) {
    TypeSpec.Support support = frame.spec.supports().get(place.entry());
    Position at = frame.request.line().stations().get(frame.first + place.planned());
    CheckMembers.Bearing bearing = CheckMembers.Bearing.valueOf(support.bearing().name());
    long farthest = Math.max(support.across(), acrossUnder(place, support, sign));
    boolean beside = sign != 0 && farthest - support.wide() + 1 >= 1;
    members.add(
        new CheckMembers.Support(
            blocks,
            stems,
            heads,
            at,
            frame.first + place.from(),
            frame.first + place.to(),
            support.at() != null,
            beside,
            support.part().text(),
            place.entry(),
            bearing,
            foot));
  }

  /// A support's `across` where it stands, which a guide that changes across moves it from.
  private long acrossUnder(Placement place, TypeSpec.Support support, int sign) {
    int middle = places.middleOf(place) - frame.first;
    return support.across() + GuideLayout.under(frame, support, sign, middle, places.moved());
  }

  /// The heights that what a support sets stands on, under the blocks of one column at one station,
  /// or empty when some block has none. A support with no bearing ends at `floor` or on the ground
  /// above it.
  private long[] bearing(TypeSpec.Support support, long across, int station, long floor) {
    List<Position> blocks = frame.walk.stretch(across, station);
    var heights = new long[blocks.size()];
    boolean hangs = support.bearing() == Supports.Bearing.NONE;
    for (int i = 0; i < heights.length; i++) {
      Position at = blocks.get(i);
      OptionalLong found = frame.request.ground().bearing(at.x(), at.z(), support.bearing());
      if (found.isEmpty() && !hangs) {
        return new long[0];
      }
      long height = found.isPresent() ? found.getAsLong() - frame.base : floor;
      heights[i] = hangs ? Math.max(height, floor) : height;
    }
    return heights;
  }

  private static long lowest(long[] heights) {
    return Arrays.stream(heights).min().orElseThrow();
  }

  private void leg(
      Placement place, TypeSpec.Support support, int sign, long top, Part column, Part footing) {
    long across = acrossUnder(place, support, sign);
    List<Long> columns = frame.across(sign, across, support.wide());
    long out = footing == null ? 0 : support.footingOut();
    long deep = footing == null ? 0 : support.footingDeep();
    long from = Math.max(0, place.from() - out);
    long to = Math.min(frame.length, place.to() + out);
    long floor = top - support.down();

    ground(support, columns.getFirst() - out, columns.getLast() + out, from, to, top, floor);
    if (taken(support, place, columns, top)) {
      leaveToGround(place, sign, columns, top);
      return;
    }
    long highest =
        highestUnder(
            support, columns.getFirst() - out, columns.getLast() + out, from, to, top, floor);

    var blocks = new LinkedHashSet<Position>();
    var stems = new LinkedHashSet<Position>();
    var inRock = new ArrayList<Position>();
    long lowest = top;
    for (long offset = columns.getFirst() - out; offset <= columns.getLast() + out; offset++) {
      for (long k = from; k <= to; k++) {
        int station = frame.first + (int) k;
        long bottom = lowest(bearing(support, offset, station, floor)) + 1;
        lowest = Math.min(lowest, bottom);
        boolean stem = columns.contains(offset) && k >= place.from() && k <= place.to();
        if (stem && bottom > top) {
          inRock.addAll(frame.blocks(offset, station, top));
        }
        if (footing != null) {
          long footed = Math.min(highest + deep, top);
          if (!stem) {
            footed = Math.min(footed, underDeck(offset, station));
          }
          claim(offset, station, bottom, footed, footing, place.entry());
          take(blocks, offset, station, bottom, footed);
        }
        if (stem) {
          long foot = footing == null ? bottom : Math.max(bottom, highest + deep + 1);
          claim(offset, station, foot, top, column, place.entry());
          take(stems, offset, station, foot, top);
        }
      }
    }
    blocks.addAll(stems);
    legs.add(new Leg(place, sign, frame.outward(sign, across), top, blocks, inRock));
    OptionalLong foot =
        support.bearing() == Supports.Bearing.NONE
            ? OptionalLong.of(frame.world(top - support.down() + 1))
            : OptionalLong.empty();
    tell(place, sign, blocks, stems, inRock, foot);
    stand(place, support, sign, columns, lowest, top);
  }

  /// The highest height that a footing may take beside its column. In a column of the deck that is
  /// under the deck, so that no footing reaches over what runs on it.
  private long underDeck(long across, int station) {
    return frame.walk.stretch(across, station).stream()
        .mapToLong(at ->
            frame.deckFloors.getOrDefault(new Position(at.x(), 0, at.z()), Long.MAX_VALUE) - 1)
        .min()
        .orElseThrow();
  }

  /// Whether the ground reaches the top of a leg under all of its own columns, so that the leg has
  /// nothing to set. SupportPlaces left out any support with a block under it that does not bear.
  private boolean taken(TypeSpec.Support support, Placement place, List<Long> columns, long top) {
    for (long across : columns) {
      for (int k = place.from(); k <= place.to(); k++) {
        if (lowest(bearing(support, across, frame.first + k, top - support.down())) < top) {
          return false;
        }
      }
    }
    return true;
  }

  /// Leaves out a leg whose columns are all in the ground, and tells the check where their tops
  /// are.
  private void leaveToGround(Placement place, int sign, List<Long> columns, long top) {
    skip(place, sign, "on_ground");
    var heads = new ArrayList<Position>();
    for (long across : columns) {
      for (int k = place.from(); k <= place.to(); k++) {
        heads.addAll(frame.blocks(across, frame.first + k, top));
      }
    }
    tell(place, sign, Set.of(), Set.of(), heads, OptionalLong.empty());
  }

  /// Notes the columns of a rectangle where the ground reaches `top`, so that nothing of a support
  /// is set there.
  private void ground(
      TypeSpec.Support support,
      long across,
      long toAcross,
      long from,
      long to,
      long top,
      long floor) {
    for (long offset = across; offset <= toAcross; offset++) {
      for (long k = from; k <= to; k++) {
        int station = frame.first + (int) k;
        long[] found = bearing(support, offset, station, floor);
        // A leg that ends in the air asks no earthwork to keep the ground that takes it.
        if (found.length != 0
            && lowest(found) >= top
            && support.bearing() != Supports.Bearing.NONE) {
          grounded.addAll(frame.blocks(offset, station, top));
        }
      }
    }
  }

  /// The highest bearing under the top within a footing, at which the footing is level. Where the
  /// ground reaches the top, nothing is set, and that height does not count.
  private long highestUnder(
      TypeSpec.Support support,
      long across,
      long toAcross,
      long from,
      long to,
      long top,
      long floor) {
    long highest = Long.MIN_VALUE;
    for (long offset = across; offset <= toAcross; offset++) {
      for (long k = from; k <= to; k++) {
        for (long height : bearing(support, offset, frame.first + (int) k, floor)) {
          highest = height < top ? Math.max(highest, height) : highest;
        }
      }
    }
    return highest;
  }

  private void take(Set<Position> blocks, long across, int station, long bottom, long top) {
    for (long height = bottom; height <= top; height++) {
      blocks.addAll(frame.blocks(across, station, height));
    }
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
    long first = frame.left - support.capOut();
    long last = frame.right + support.capOut();
    // A cap over a leg that ends in the air is not cut short where the leg ends.
    long floor = under - support.capDeep() - 1;
    ground(support, first, last, place.from(), place.to(), under - 1, floor);
    for (long across = first; across <= last; across++) {
      for (int k = place.from(); k <= place.to(); k++) {
        int station = frame.first + k;
        long[] found = bearing(support, across, station, floor);
        if (found.length != 0) {
          claim(
              across,
              station,
              Math.max(under - support.capDeep(), lowest(found) + 1),
              under - 1,
              part,
              place.entry());
        }
      }
    }
  }
}
