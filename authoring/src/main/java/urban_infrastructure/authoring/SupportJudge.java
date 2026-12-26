package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.LongStream;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// Judges one support of a row at one first station: what it would stand on, what it would stand in
/// and whether its cap is held. It lays the legs, footings and cap as `TypeLayout` does.
///
/// Stations here count from the start of the structure.
final class SupportJudge {
  /// The reasons that a repeated support can be left out for, the one to report first. Water over
  /// which a cap is too low is one of them only without `in_water`: with it the water bars nothing,
  /// and the cap is at fault.
  static final List<String> BARS =
      List.of("keep", "protected", "over_road", "built", "in_water", "over_water");

  /// The reasons that refuse a question where no place is free, the one to report first.
  static final List<String> FAULTS = List.of("no_bearing", "over_water", "loose_cap", "on_ground");

  /// What a place comes to.
  sealed interface Verdict {}

  /// The support can stand there.
  ///
  /// @param footings as in [Supports.Place]
  /// @param bearings the bearing of every column it was judged on, by the column at height 0: rock
  ///   or firm ground as its row asks, and none for a column that ends in the air
  /// @param trees the parts of trees among its blocks
  /// @param box the box around its blocks
  record Standing(
      List<OptionalLong> footings, Map<Position, Long> bearings, List<Position> trees, Box box)
      implements Verdict {}

  /// The support cannot stand there.
  ///
  /// @param leaves whether a repeated support can be left out for it
  /// @param built the first of the built blocks in its way, for the reason `unnamed`
  record Barred(
      String reason, Optional<Name> crossed, boolean leaves, Box box, Optional<Position> built)
      implements Verdict {}

  /// The order in which one of several built blocks is told.
  static final Comparator<Position> FIRST =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

  /// A cell of something `crosses` names.
  private record Named(long height, Supports.Below below) {}

  /// The blocks of one station's stretch on one offset.
  ///
  /// @param low the lowest bearing among them, empty when one has none
  /// @param below the highest bearing under the top of the legs, or the lowest long where none is
  private record Stretch(
      long across, int station, List<Position> blocks, OptionalLong low, long below) {}

  private final Supports.Question question;
  private final SupportColumns columns;

  /// The columns as a support sees them that does not ask for rock.
  private final SupportColumns firm;

  /// Whether water bars no support: `in_water`, or true to ask what it would let stand.
  private final boolean inWater;

  /// What of the ground covers something built.
  private final SupportPlacement.Underground underground;

  private final int length;
  private final Map<Position, List<Named>> named = new HashMap<>();

  SupportJudge(
      Supports.Question question,
      SupportColumns columns,
      SupportColumns firm,
      boolean inWater,
      SupportPlacement.Underground underground) {
    this.question = question;
    this.columns = columns;
    this.firm = firm;
    this.inWater = inWater;
    this.underground = underground;
    this.length = question.last() - question.first();
    for (Supports.Below below : question.below()) {
      for (Position at : below.cells()) {
        named.computeIfAbsent(column(at), _ -> new ArrayList<>()).add(new Named(at.y(), below));
      }
    }
  }

  static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  /// Whether a support of a row can stand with its first station at `from`.
  Verdict judge(Supports.Row asked, int from) {
    Supports.Row row = asked.at(from);
    var trial = new Trial(row, from);
    var footings = new ArrayList<OptionalLong>();
    for (Supports.Across leg : row.legs()) {
      footings.add(leg(trial, leg));
    }
    row.cap().ifPresent(cap -> cap(trial, cap.columns()));
    boolean standing = footings.stream().anyMatch(OptionalLong::isPresent);
    held(trial, standing);
    return trial.verdict(footings);
  }

  /// One leg: the height of its lowest level block, or empty when the ground takes it or a column
  /// has no bearing. The ground takes a leg when it reaches the leg's top under all of its own
  /// columns. Where it does so only here and there, as under the ring of a footing, the leg is
  /// built down to the rest of its bearing, and level at the highest of that.
  private OptionalLong leg(Trial trial, Supports.Across leg) {
    Supports.Row row = trial.row;
    long out = row.footingOut();
    int first = (int) Math.max(0, trial.from - out);
    int last = (int) Math.min(length, trial.to() + out);
    var stretches = new ArrayList<Stretch>();
    for (long across = leg.from() - out; across <= leg.to() + out; across++) {
      for (int k = first; k <= last; k++) {
        stretches.add(trial.stretch(across, k, trial.top - row.down()));
      }
    }
    boolean bears = stretches.stream().allMatch(stretch -> stretch.low().isPresent());
    boolean taken =
        stretches.stream()
            .filter(stretch -> stem(trial, leg, stretch))
            .allMatch(stretch -> stretch.low().orElse(Long.MIN_VALUE) >= trial.top);
    if (bears && taken) {
      return OptionalLong.empty();
    }
    long highest = stretches.stream().mapToLong(Stretch::below).max().orElseThrow();
    long footingTop =
        highest == Long.MIN_VALUE ? trial.top : Math.min(highest + row.footingDeep(), trial.top);

    for (Stretch stretch : stretches) {
      fill(trial, stretch, stem(trial, leg, stretch) ? trial.top : footingTop, bears);
    }
    return bears ? OptionalLong.of(highest + 1) : OptionalLong.empty();
  }

  /// Whether a stretch is of the column of a leg, not of the footing alone.
  private static boolean stem(Trial trial, Supports.Across leg, Stretch stretch) {
    return stretch.across() >= leg.from()
        && stretch.across() <= leg.to()
        && stretch.station() >= trial.from
        && stretch.station() <= trial.to();
  }

  /// What one stretch of a leg sets, from the bearing of its station to `top`, and what bars it. A
  /// leg with a column that nothing bears in stands nowhere, so only what is in its way is left.
  private void fill(Trial trial, Stretch stretch, long top, boolean bears) {
    // With no bearing the leg has no end, so whatever is under its top is in its way.
    long bottom = stretch.low().isPresent() ? stretch.low().getAsLong() + 1 : Long.MIN_VALUE;
    if (bottom > top) {
      return;
    }
    for (Position block : stretch.blocks()) {
      if (!bears) {
        obstacles(trial, block, bottom, top, false);
        continue;
      }
      claim(trial, block, bottom, top, false);
      if (top == trial.top) {
        trial.heads.add(column(block));
      }
    }
  }

  private void cap(Trial trial, Supports.Across across) {
    for (long offset = across.from(); offset <= across.to(); offset++) {
      for (int k = trial.from; k <= trial.to(); k++) {
        long deepest = trial.capTop - trial.capDeep + 1;
        // A cap over a leg that ends in the air is not cut short where the leg ends.
        Stretch stretch = trial.stretch(offset, k, deepest - 1);
        if (stretch.low().isEmpty()) {
          stretch.blocks().forEach(at -> obstacles(trial, at, deepest, trial.capTop, true));
          continue;
        }
        long bottom = Math.max(deepest, stretch.low().getAsLong() + 1);
        for (Position block : stretch.blocks()) {
          if (bottom <= trial.capTop) {
            claim(trial, block, bottom, trial.capTop, true);
          }
          Long deck = question.lowest().get(column(block));
          for (long y = bottom; y <= trial.capTop; y++) {
            // Where the deck reaches into the cap, its cells are the deck's.
            if (deck == null || y < deck) {
              trial.cap.add(new Position(block.x(), y, block.z()));
            }
          }
        }
      }
    }
  }

  /// What bars the blocks of one column from `bottom` to `top`. A leg may stand in water when the
  /// bridge sets `in_water`, and a cap has to clear it.
  private void claim(Trial trial, Position block, long bottom, long top, boolean cap) {
    trial.low = Math.min(trial.low, bottom);
    SupportColumns.Column read =
        trial.row.bearing() == Supports.Bearing.NONE
            ? firm.above(block.x(), block.z(), trial.read, bottom - 1)
            : trial.columns().below(block.x(), block.z(), trial.read, bottom);
    obstacles(trial, block, bottom, top, cap);

    long waterFrom = cap ? bottom - question.clearOverWater() : bottom;
    if ((cap || !inWater) && within(read.water(), waterFrom, top)) {
      water(trial, cap, Optional.empty());
    }
    if (!cap) {
      endsOverWater(trial, block, bottom, top, read);
    }
    underneath(trial, block, bottom, cap);

    List<Named> there = named.getOrDefault(column(block), List.of());
    for (long y : read.built()) {
      if (y >= bottom && y <= top) {
        if (there.isEmpty()) {
          trial.unnamed.add(new Position(block.x(), y, block.z()));
        } else {
          trial.bar("built", Optional.of(there.getFirst().below().name()));
        }
      }
    }
    read.trees().stream()
        .filter(y -> y >= bottom && y <= top)
        .forEach(y -> trial.trees.add(new Position(block.x(), y, block.z())));
  }

  /// What is built under one column of a support or of its cap and is in its way. The column is
  /// looked at here because it may be beside the deck, in a gap of it or over a road that `crosses`
  /// names, where the look under the deck says nothing. A leg or a footing stands in its column, so
  /// nothing built may be anywhere under the deck there, whatever height its own blocks end at.
  /// Under a cap, natural ground has to lie between what is built and the cap's lowest block, and a
  /// cap over something that `crosses` names passes over it as the deck does. A cap that reaches
  /// past the deck passes over what stands in the open there, as a rib does: what is built below it
  /// is in its way only where the cap takes the ground that covers it. What the cap itself takes is
  /// barred when it claims the column.
  private void underneath(Trial trial, Position block, long bottom, boolean cap) {
    Position column = column(block);
    List<Named> there = named.getOrDefault(column, List.of());
    if (cap && !there.isEmpty()) {
      return;
    }

    Long deck = question.lowest().get(column);
    boolean past = cap && deck == null;
    if (past && !takesGround(column, bottom, trial.capTop)) {
      return;
    }

    long from = past ? bottom - 1 : deck == null ? trial.read : deck;
    List<Long> built =
        downToRock(block.x(), block.z(), from).built().stream()
            .filter(y -> deck == null || y < deck)
            .toList();
    for (long y : cap ? underground.uncovered(column, bottom, built) : built) {
      if (there.stream().noneMatch(one -> one.height() == y)) {
        trial.unnamed.add(new Position(block.x(), y, block.z()));
      }
    }
  }

  /// Whether one of the blocks from `bottom` to `top` in a column is natural ground.
  private boolean takesGround(Position column, long bottom, long top) {
    return LongStream.rangeClosed(bottom, top)
        .anyMatch(y -> underground.ground().test(new Position(column.x(), y, column.z())));
  }

  /// A column as the look under the deck reads it.
  private SupportColumns.Column downToRock(long x, long z, long from) {
    try {
      return columns.below(x, z, from);
    } catch (SupportColumns.Uncaptured rockless) {
      return firm.under(x, z, from);
    }
  }

  /// A leg that ends in the air keeps the clear height over water, as it does over a road. One that
  /// goes into the water is held only to `in_water`.
  private void endsOverWater(
      Trial trial, Position block, long bottom, long top, SupportColumns.Column read) {
    if (trial.row.bearing() == Supports.Bearing.NONE
        && bottom == trial.top - trial.row.down() + 1
        && !within(read.water(), bottom, top)
        && firm.overWater(new Position(block.x(), bottom, block.z()), question.clearOverWater())) {
      trial.bar("over_water", Optional.empty());
    }
  }

  /// The boxes and the named things that bar the blocks of one column, which need no read of it.
  private void obstacles(Trial trial, Position block, long bottom, long top, boolean cap) {
    boxes(trial, block, bottom, top);
    boolean waterBars = cap || !inWater;
    long waterFrom = cap ? bottom - question.clearOverWater() : bottom;
    for (Named one : named.getOrDefault(column(block), List.of())) {
      long height = one.height();
      Optional<Name> name = Optional.of(one.below().name());
      switch (one.below().kind()) {
        case ROADWAY -> {
          // What rests on the road stands in it, also where the clear height is 0.
          if (bottom <= height + Math.max(question.clearOverRoad(), 1) && top >= height) {
            trial.bar("over_road", name);
          }
        }
        case WATER -> {
          if (waterBars && height >= waterFrom && height <= top) {
            water(trial, cap, name);
          }
        }
        case BUILT -> {
          if (height >= bottom && height <= top) {
            trial.bar("built", name);
          }
        }
      }
    }
  }

  /// Water in the way of a leg, or too close under a cap.
  private void water(Trial trial, boolean cap, Optional<Name> name) {
    if (cap && inWater) {
      trial.fault("over_water", name);
    } else {
      trial.bar(cap ? "over_water" : "in_water", name);
    }
  }

  /// The box around some cells.
  static Box around(Collection<Position> cells) {
    long minX = Long.MAX_VALUE;
    long minY = Long.MAX_VALUE;
    long minZ = Long.MAX_VALUE;
    long maxX = Long.MIN_VALUE;
    long maxY = Long.MIN_VALUE;
    long maxZ = Long.MIN_VALUE;
    for (Position at : cells) {
      minX = Math.min(minX, at.x());
      minY = Math.min(minY, at.y());
      minZ = Math.min(minZ, at.z());
      maxX = Math.max(maxX, at.x());
      maxY = Math.max(maxY, at.y());
      maxZ = Math.max(maxZ, at.z());
    }
    return new Box(new Position(minX, minY, minZ), new Position(maxX, maxY, maxZ));
  }

  private static boolean within(List<Long> heights, long bottom, long top) {
    return heights.stream().anyMatch(y -> y >= bottom && y <= top);
  }

  private void boxes(Trial trial, Position block, long bottom, long top) {
    KeepOut keepOut = question.keepOut();
    if (keepOut.keep().stream().anyMatch(box -> meets(box, block, bottom, top))) {
      trial.bar("keep", Optional.empty());
    }
    if (keepOut.protections().stream().anyMatch(box -> meets(box, block, bottom, top))) {
      trial.bar("protected", Optional.empty());
    }
  }

  private static boolean meets(Box box, Position block, long bottom, long top) {
    return block.x() >= box.min().x()
        && block.x() <= box.max().x()
        && block.z() >= box.min().z()
        && block.z() <= box.max().z()
        && bottom <= box.max().y()
        && top >= box.min().y();
  }

  /// Refuses a cap with a piece that nothing holds. A piece is held by a leg under it or by the
  /// structure on it. Where the ground takes every leg, each piece has to lie on rock under the
  /// structure, or the support is none. With no cap either, a repeated support is none, so that it
  /// stands elsewhere, and one at a fixed place is held by the ground.
  private void held(Trial trial, boolean standing) {
    if (!standing && trial.cap.isEmpty()) {
      if (!(trial.row.spacing() instanceof Supports.At)) {
        trial.fault("on_ground");
      }
      return;
    }
    var seen = new HashSet<Position>();
    for (Position start : trial.cap) {
      if (!seen.add(start)) {
        continue;
      }
      List<Position> piece = piece(trial.cap, start, seen);
      boolean carried = piece.stream().anyMatch(this::carried);
      if (standing) {
        boolean head =
            piece.stream()
                .anyMatch(at -> at.y() <= trial.top + 1 && trial.heads.contains(column(at)));
        if (!head && !carried) {
          trial.fault("loose_cap");
        }
      } else if (!carried || piece.stream().noneMatch(at -> rests(trial, at))) {
        trial.fault("on_ground");
      }
    }
  }

  /// The cells of a cap that faces join to `start`.
  private static List<Position> piece(Set<Position> cap, Position start, Set<Position> seen) {
    var piece = new ArrayList<Position>(List.of(start));
    for (int i = 0; i < piece.size(); i++) {
      Position at = piece.get(i);
      for (Position next :
          List.of(
              new Position(at.x() - 1, at.y(), at.z()),
              new Position(at.x() + 1, at.y(), at.z()),
              new Position(at.x(), at.y() - 1, at.z()),
              new Position(at.x(), at.y() + 1, at.z()),
              new Position(at.x(), at.y(), at.z() - 1),
              new Position(at.x(), at.y(), at.z() + 1))) {
        if (cap.contains(next) && seen.add(next)) {
          piece.add(next);
        }
      }
    }
    return piece;
  }

  /// Whether the structure is directly on a cell of a cap.
  private boolean carried(Position at) {
    Long lowest = question.lowest().get(column(at));
    return lowest != null && lowest == at.y() + 1;
  }

  private static boolean rests(Trial trial, Position at) {
    Long bearing = trial.bearings.get(column(at));
    return bearing != null && bearing == at.y() - 1;
  }

  /// One judgment as it is made.
  private final class Trial {
    final Supports.Row row;
    final int from;

    /// The station of the support's middle.
    final int middle;

    final long top;
    final long capTop;
    final long capDeep;

    /// The height the columns are read from.
    final long read;

    final Map<Position, Long> bearings = new TreeMap<>();
    final Set<Position> trees = new TreeSet<>();

    /// What was built where the support would stand, that `crosses` does not name.
    final Set<Position> unnamed = new TreeSet<>();

    final Set<Position> heads = new HashSet<>();
    final Set<Position> cap = new TreeSet<>();
    private final Set<Position> footprint = new HashSet<>();
    long low;
    private String bar;
    private Optional<Name> crossed = Optional.empty();
    private String fault;
    private Optional<Name> faulted = Optional.empty();

    Trial(Supports.Row row, int from) {
      this.row = row;
      this.from = from;
      this.middle = question.first() + Places.middle(from, row.thick(), length);
      this.top = row.top().applyAsLong(middle);
      this.capTop = row.cap().map(cap -> cap.top().applyAsLong(middle)).orElse(top);
      this.capDeep = row.cap().map(Supports.Cap::deep).orElse(0L);
      this.read = Math.max(top, capTop);
      this.low = read;
    }

    int to() {
      return from + row.thick() - 1;
    }

    /// The columns as this support sees them.
    SupportColumns columns() {
      return row.bearing() == Supports.Bearing.ROCK ? columns : firm;
    }

    /// @param floor with no bearing, the height the blocks stop above
    Stretch stretch(long across, int station, long floor) {
      List<Position> blocks = question.walk().stretch(across, question.first() + station);
      long lowest = Long.MAX_VALUE;
      long below = Long.MIN_VALUE;
      boolean bears = true;
      for (Position block : blocks) {
        footprint.add(column(block));
        boolean hangs = row.bearing() == Supports.Bearing.NONE;
        OptionalLong found =
            hangs
                ? firm.above(block.x(), block.z(), read, floor).bearing()
                : columns().below(block.x(), block.z(), read).bearing();
        if (hangs && found.isEmpty()) {
          found = OptionalLong.of(floor);
        } else if (found.isPresent()) {
          bearings.put(column(block), found.getAsLong());
        }
        if (found.isEmpty()) {
          fault("no_bearing");
          bears = false;
          continue;
        }
        lowest = Math.min(lowest, found.getAsLong());
        if (found.getAsLong() < top) {
          below = Math.max(below, found.getAsLong());
        }
      }
      return new Stretch(
          across, station, blocks, bears ? OptionalLong.of(lowest) : OptionalLong.empty(), below);
    }

    void bar(String reason, Optional<Name> name) {
      if (bar == null || BARS.indexOf(reason) < BARS.indexOf(bar)) {
        bar = reason;
        crossed = name;
      }
    }

    void fault(String reason) {
      fault(reason, Optional.empty());
    }

    void fault(String reason, Optional<Name> name) {
      if (fault == null || FAULTS.indexOf(reason) < FAULTS.indexOf(fault)) {
        fault = reason;
        faulted = name;
      }
    }

    Verdict verdict(List<OptionalLong> footings) {
      if (bar != null) {
        return new Barred(bar, crossed, true, box(), Optional.empty());
      }
      // Something built that crosses does not name bars the place, and leaves no support out.
      if (!unnamed.isEmpty()) {
        Optional<Position> first = unnamed.stream().min(FIRST);
        return new Barred("unnamed", Optional.empty(), false, around(unnamed), first);
      }
      if (fault != null) {
        return new Barred(fault, faulted, false, box(), Optional.empty());
      }
      return new Standing(footings, bearings, List.copyOf(trees), box());
    }

    /// The box around the columns of the support, from the lowest block it would set to the
    /// highest.
    private Box box() {
      long minX = Long.MAX_VALUE;
      long minZ = Long.MAX_VALUE;
      long maxX = Long.MIN_VALUE;
      long maxZ = Long.MIN_VALUE;
      for (Position at : footprint) {
        minX = Math.min(minX, at.x());
        minZ = Math.min(minZ, at.z());
        maxX = Math.max(maxX, at.x());
        maxZ = Math.max(maxZ, at.z());
      }
      return new Box(new Position(minX, Math.min(low, read), minZ), new Position(maxX, read, maxZ));
    }
  }
}
