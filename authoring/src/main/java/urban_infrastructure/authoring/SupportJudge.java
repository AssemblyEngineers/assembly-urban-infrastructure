package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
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
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// Judges one support of a row at one first station: what it would stand on, what it would stand in
/// and whether its cap is held. It lays the legs, footings and cap as `TypeLayout` does.
///
/// Stations here count from the start of the structure.
final class SupportJudge {
  /// The reasons that a repeated support can be left out for, the one to report first. Water over
  /// which a cap or a step is too low is one of them only without `in_water`: with it the water
  /// bars nothing, and the cap or the step is at fault.
  static final List<String> BARS =
      List.of("keep", "protected", "over_road", "built", "in_water", "over_water");

  /// The reasons that refuse a question where no place is free, the one to report first.
  static final List<String> FAULTS =
      List.of("built", "no_bearing", "over_water", "loose_cap", "on_ground", "turns_water");

  /// What a block of a support does to the water around it, whichever block the kit gives it.
  private static final Optional<BlockState> SOLID =
      Optional.of(new BlockState("minecraft:stone", Map.of()));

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
  /// @param obstruction the first built block in its way for `unnamed`, or the roadway cell that
  ///   barred it for `over_road`
  /// @param turned for `turns_water`, the water and the ground that it would wet
  record Barred(
      String reason,
      Optional<Name> crossed,
      boolean leaves,
      Box box,
      Optional<Position> obstruction,
      Optional<StructureWater.Turned> turned)
      implements Verdict {
    Barred(
        String reason,
        Optional<Name> crossed,
        boolean leaves,
        Box box,
        Optional<Position> obstruction) {
      this(reason, crossed, leaves, box, obstruction, Optional.empty());
    }
  }

  /// The order in which one of several built blocks is told.
  static final Comparator<Position> FIRST =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

  /// A cell of something `crosses` names.
  private record Named(long height, Supports.Below below) {}

  /// The blocks of one station on one offset, of a leg, its footing or a cap.
  ///
  /// @param stem whether they are of the column of a leg
  /// @param low the lowest bearing among them, empty when one has none
  /// @param below the highest bearing under the top of the legs, or the lowest long where none is
  private record Stretch(List<Position> blocks, boolean stem, OptionalLong low, long below) {}

  private final Supports.Question question;
  private final LegShapes shapes;
  private final SupportColumns columns;

  /// The columns as a support sees them that does not ask for rock.
  private final SupportColumns firm;

  /// Whether water bars no support: `in_water`, or true to ask what it would let stand.
  private final boolean inWater;

  /// What of the ground covers something built.
  private final SupportPlacement.Underground underground;

  private final int length;
  private final Map<Position, List<Named>> named = new HashMap<>();

  /// For each row at a fixed place, the columns that it might take, once another row asks.
  private final Map<Integer, Set<Position>> taken = new HashMap<>();

  private final Set<Position> seen = new TreeSet<>(FIRST);

  /// @param unseen the cells of the bridges beside that the judge takes to be free
  SupportJudge(
      Supports.Question question,
      LegShapes shapes,
      SupportColumns columns,
      SupportColumns firm,
      boolean inWater,
      SupportPlacement.Underground underground,
      Set<Position> unseen) {
    this.question = question;
    this.shapes = shapes;
    this.columns = columns;
    this.firm = firm;
    this.inWater = inWater;
    this.underground = underground;
    this.length = question.last() - question.first();
    for (Supports.Below below : question.below()) {
      for (Position at : below.cells()) {
        if (below.kind() == Supports.Below.Kind.BESIDE && unseen.contains(at)) {
          continue;
        }
        named.computeIfAbsent(column(at), _ -> new ArrayList<>()).add(new Named(at.y(), below));
      }
    }
  }

  /// The built cells that no name covers, from every place judged so far.
  Set<Position> unnamed() {
    return Collections.unmodifiableSet(seen);
  }

  static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  /// Whether a support of a row can stand with its first station at `from`. A fixed one whose legs
  /// might have to follow the line for another has to stand both ways, and the bearings of both are
  /// read.
  Verdict judge(Supports.Row asked, int from) {
    Supports.Row row = asked.at(from);
    List<LegShapes.Shape> legs = shapes(row, from);
    Verdict verdict = judge(row, from, legs);
    if (!(verdict instanceof Standing standing) || !mayFollow(asked, legs)) {
      return verdict;
    }
    return switch (judge(row, from, shapes.along(row.legs(), placed(row, from)))) {
      case Standing along -> {
        var bearings = new TreeMap<>(along.bearings());
        bearings.putAll(standing.bearings());
        yield new Standing(standing.footings(), bearings, standing.trees(), standing.box());
      }
      case Barred barred -> barred;
    };
  }

  private Verdict judge(Supports.Row row, int from, List<LegShapes.Shape> legs) {
    var trial = new Trial(row, from);
    var footings = new ArrayList<OptionalLong>();
    for (int i = 0; i < legs.size(); i++) {
      List<Supports.Step> steps = row.heads().isEmpty() ? List.of() : row.heads().get(i);
      footings.add(leg(trial, legs.get(i), steps));
    }
    row.cap().ifPresent(cap -> cap(trial, cap.columns(), legs));
    boolean standing = footings.stream().anyMatch(OptionalLong::isPresent);
    held(trial, standing);
    if (trial.clear()) {
      turns(trial);
    }
    return trial.verdict(footings);
  }

  /// Faults a support whose blocks would turn falling or flowing water onto dry ground. It asks
  /// about its own blocks and the structure over them, and the solve asks again about all of the
  /// plan.
  private void turns(Trial trial) {
    StructureWater.turned(
            columns::block,
            at -> trial.laid.contains(at) || decked(at) ? SOLID : columns.block(at),
            trial.laid,
            _ -> false)
        .ifPresent(trial::turns);
  }

  /// Whether a cell is as high as the lowest block of the structure in its column.
  private boolean decked(Position at) {
    Long lowest = question.lowest().get(column(at));
    return lowest != null && at.y() >= lowest;
  }

  /// The shapes of the legs of a row whose first station is `from`, as the row is there.
  List<LegShapes.Shape> shapes(Supports.Row row, int from) {
    int middle = question.first() + Places.middle(from, row.thick(), length);
    return shapes.of(
        row.legs(), row.holds(), placed(row, from), () -> row.top().applyAsLong(middle));
  }

  private static LegShapes.Placed placed(Supports.Row row, int from) {
    return new LegShapes.Placed(from, row.thick(), row.footingOut());
  }

  /// Whether the layout may make these legs of a row follow the line: it is at a fixed place, and a
  /// leg of them stands in a column that another such row might take.
  private boolean mayFollow(Supports.Row asked, List<LegShapes.Shape> legs) {
    if (!(asked.spacing() instanceof Supports.At) || !LegShapes.turned(legs)) {
      return false;
    }
    Set<Position> columns = new HashSet<>();
    legs.forEach(leg -> columns.addAll(leg.stems()));
    for (int row = 0; row < question.rows().size(); row++) {
      Supports.Row other = question.rows().get(row);
      if (other != asked
          && other.spacing() instanceof Supports.At at
          && !Collections.disjoint(columns, taken(row, other, at))) {
        return true;
      }
    }
    return false;
  }

  /// The columns that a row at a fixed place takes anywhere that it may stand, turned or along the
  /// line.
  private Set<Position> taken(int index, Supports.Row asked, Supports.At at) {
    Set<Position> columns = taken.get(index);
    if (columns == null) {
      columns = new HashSet<>();
      int wanted = (int) Places.block(Ratio.of(at.at()).times(length), length, asked.thick());
      long reach = Math.min(at.within(), length);
      int last = (int) Math.min(length + 1L - asked.thick(), wanted + reach);
      for (int from = (int) Math.max(0, wanted - reach); from <= last; from++) {
        Supports.Row row = asked.at(from);
        columns.addAll(LegShapes.columns(shapes(row, from)));
        columns.addAll(LegShapes.columns(shapes.along(row.legs(), placed(row, from))));
      }
      taken.put(index, columns);
    }
    return columns;
  }

  /// One leg: the height of its lowest level block, or empty when the ground takes it or a column
  /// has no bearing. The ground takes a leg when it reaches the leg's top under all of its own
  /// columns. Where it does so only here and there, as under the ring of a footing, the leg is
  /// built down to the rest of its bearing, and level at the highest of that.
  private OptionalLong leg(Trial trial, LegShapes.Shape leg, List<Supports.Step> steps) {
    Supports.Row row = trial.row;
    var stretches = new ArrayList<Stretch>();
    for (LegShapes.Piece piece : leg.pieces()) {
      stretches.add(trial.stretch(piece, trial.top - row.down()));
    }
    boolean bears = stretches.stream().allMatch(stretch -> stretch.low().isPresent());
    boolean taken =
        stretches.stream()
            .filter(Stretch::stem)
            .allMatch(stretch -> stretch.low().orElse(Long.MIN_VALUE) >= trial.top);
    if (bears && taken) {
      return OptionalLong.empty();
    }
    long highest = stretches.stream().mapToLong(Stretch::below).max().orElseThrow();
    long footingTop =
        highest == Long.MIN_VALUE ? trial.top : Math.min(highest + row.footingDeep(), trial.top);

    long foot = trial.top;
    for (Stretch stretch : stretches) {
      fill(trial, stretch, stretch.stem() ? trial.top : footingTop, bears);
      if (bears && stretch.stem()) {
        long bottom = stretch.low().getAsLong() + 1;
        boolean footed = row.footingDeep() > 0 && highest != Long.MIN_VALUE;
        foot = Math.min(foot, footed ? Math.max(bottom, highest + row.footingDeep() + 1) : bottom);
      }
    }
    if (bears) {
      head(trial, leg, steps, foot);
    }
    return bears ? OptionalLong.of(highest + 1) : OptionalLong.empty();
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

  /// What bars the blocks that the steps of a leg's head take beside its column. They are over
  /// roads and water as a cap is, and a cap rests on none of them.
  private void head(Trial trial, LegShapes.Shape leg, List<Supports.Step> steps, long foot) {
    long high = trial.headTop();
    for (Supports.Step step : steps) {
      long low = high - step.deep() + 1;
      for (LegShapes.Ringed ringed : shapes.ring(leg, placed(trial.row, trial.from), step, high)) {
        LegShapes.Piece piece = ringed.piece();
        long bottom = Math.max(low, overGround(trial, piece.columns(), foot));
        long[] kept = shapes.kept(piece, bottom, high, this::lowest, 0);
        if (kept[0] <= kept[1]) {
          piece
              .columns()
              .forEach(at -> {
                trial.footprint.add(column(at));
                claim(trial, at, kept[0], kept[1], true);
              });
        }
      }
      high = low - 1;
    }
  }

  /// The lowest height that a block of a step has in some columns: over the ground there, and not
  /// under the foot of its leg.
  private long overGround(Trial trial, List<Position> blocks, long foot) {
    long ground = Long.MAX_VALUE;
    boolean hangs = trial.row.bearing() == Supports.Bearing.NONE;
    for (Position block : blocks) {
      OptionalLong found =
          hangs
              ? firm.above(block.x(), block.z(), trial.read, foot - 1).bearing()
              : trial.columns().below(block.x(), block.z(), trial.read).bearing();
      if (found.isEmpty()) {
        return foot;
      }
      ground = Math.min(ground, found.getAsLong());
    }
    return Math.max(foot, ground + 1);
  }

  /// The lowest block of the structure in a column, or `Long.MAX_VALUE`.
  private long lowest(Position column) {
    return question.lowest().getOrDefault(column, Long.MAX_VALUE);
  }

  private void cap(Trial trial, Supports.Across across, List<LegShapes.Shape> legs) {
    for (long offset = across.from(); offset <= across.to(); offset++) {
      for (int k = trial.from; k <= trial.to(); k++) {
        capped(trial, question.walk().stretch(offset, question.first() + k), false);
      }
    }
    for (LegShapes.Piece piece : LegShapes.capped(legs, across)) {
      capped(trial, piece.columns(), true);
    }
  }

  /// The cells of a cap in some columns.
  ///
  /// @param underDeck whether it ends under the deck in a column of the deck, as a cap does in a
  ///   column that it has for a leg only
  private void capped(Trial trial, List<Position> blocks, boolean underDeck) {
    long deepest = trial.capTop - trial.capDeep + 1;
    // A cap over a leg that ends in the air is not cut short where the leg ends.
    Stretch stretch = trial.stretch(blocks, false, deepest - 1);
    if (stretch.low().isEmpty()) {
      stretch.blocks().forEach(at -> obstacles(trial, at, deepest, trial.capTop, true));
      return;
    }
    long bottom = Math.max(deepest, stretch.low().getAsLong() + 1);
    for (Position block : stretch.blocks()) {
      Long deck = question.lowest().get(column(block));
      long top = underDeck && deck != null ? Math.min(trial.capTop, deck - 1) : trial.capTop;
      if (bottom <= top) {
        claim(trial, block, bottom, top, true);
      }
      for (long y = bottom; y <= top; y++) {
        // Where the deck reaches into the cap, its cells are the deck's.
        if (deck == null || y < deck) {
          trial.cap.add(new Position(block.x(), y, block.z()));
        }
      }
    }
  }

  /// What bars the blocks of one column from `bottom` to `top`. A leg may stand in water when the
  /// bridge sets `in_water`, and a cap has to clear it.
  private void claim(Trial trial, Position block, long bottom, long top, boolean cap) {
    trial.low = Math.min(trial.low, bottom);
    for (long y = bottom; y <= top; y++) {
      trial.laid.add(new Position(block.x(), y, block.z()));
    }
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
    underneath(trial, block, bottom, top, cap);

    List<Named> there = named.getOrDefault(column(block), List.of());
    for (long y : read.built()) {
      if (y >= bottom && y <= top) {
        Optional<Named> owner =
            there.stream()
                .filter(one -> underground.namesColumn(one.below()) || one.height() == y)
                .findFirst();
        if (owner.isEmpty()) {
          trial.unnamed.add(new Position(block.x(), y, block.z()));
        } else {
          trial.bar("built", Optional.of(owner.get().below().name()));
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
  /// nothing built may be anywhere under the deck there, whatever height its own blocks end at. A
  /// bridge at a crossing is the exception, whether it carries a road which this one crosses or
  /// crosses the road which this one carries: the two pass each other, so its blocks bar only the
  /// heights the support fills, where `claim` looks. Under a cap, natural ground has to lie between
  /// what is built and the cap's lowest block, and a cap over something that `crosses` names passes
  /// over it as the deck does. A cap that reaches past the deck passes over what stands in the open
  /// there, as a rib does: what is built below it is in its way only where the cap takes the ground
  /// that covers it. What the cap itself takes is barred when it claims the column.
  private void underneath(Trial trial, Position block, long bottom, long top, boolean cap) {
    Position column = column(block);
    List<Named> there = named.getOrDefault(column, List.of());
    if (cap && there.stream().anyMatch(one -> underground.namesColumn(one.below()))) {
      return;
    }

    Long deck = question.lowest().get(column);
    boolean past = cap && deck == null;
    if (past && !takesGround(column, bottom, top)) {
      return;
    }

    long from = past ? bottom - 1 : deck == null ? trial.read : deck;
    List<Long> built =
        downToRock(block.x(), block.z(), from).built().stream()
            .filter(y -> deck == null || y < deck)
            .toList();
    var met = new ArrayList<Position>();
    for (long y : cap ? underground.uncovered(column, bottom, built) : built) {
      if (there.stream().noneMatch(one -> one.height() == y)) {
        met.add(new Position(block.x(), y, block.z()));
      }
    }
    met.removeAll(underground.atCrossing().apply(met));
    trial.unnamed.addAll(met);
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
            trial.bar("over_road", name, Optional.of(new Position(block.x(), height, block.z())));
          }
        }
        case WATER -> {
          if (waterBars && height >= waterFrom && height <= top) {
            water(trial, cap, name);
          }
        }
        case BUILT, BLOCKS -> {
          // A footing above a tunnel is still over its lining. A pier with no place clear
          // of the tunnel must stop, so this is a fault even for a repeated support.
          if (!cap && height <= top && underground.structures().contains(one.below().name())) {
            trial.fault("built", name);
            trial.lined = true;
          } else if (height >= bottom && height <= top) {
            trial.bar("built", name);
          }
        }
        case BESIDE -> {
          // Where the deck reaches, the cell is the deck's and not the support's.
          Long deck = question.lowest().get(column(block));
          if (height >= bottom && height <= top && (deck == null || height < deck)) {
            trial.fault("built", name, Optional.of(new Position(block.x(), height, block.z())));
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

    /// The cells that the legs, the footings and the cap set.
    final Set<Position> laid = new TreeSet<>(FIRST);

    private Optional<StructureWater.Turned> turned = Optional.empty();
    private final Set<Position> footprint = new HashSet<>();
    long low;
    private @Nullable String bar;
    private Optional<Position> obstruction = Optional.empty();
    private Optional<Name> crossed = Optional.empty();
    private @Nullable String fault;
    private Optional<Name> faulted = Optional.empty();
    private Optional<Position> faultedAt = Optional.empty();

    /// Whether a leg or a footing stands over the lining of a tunnel.
    private boolean lined;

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

    /// The height of the highest block of a head.
    long headTop() {
      return row.cap().isPresent() ? Math.min(top, capTop - capDeep) : top;
    }

    /// The columns as this support sees them.
    SupportColumns columns() {
      return row.bearing() == Supports.Bearing.ROCK ? columns : firm;
    }

    Stretch stretch(LegShapes.Piece piece, long floor) {
      return stretch(piece.columns(), piece.stem(), floor);
    }

    /// @param floor with no bearing, the height the blocks stop above
    Stretch stretch(List<Position> blocks, boolean stem, long floor) {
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
          blocks, stem, bears ? OptionalLong.of(lowest) : OptionalLong.empty(), below);
    }

    void bar(String reason, Optional<Name> name) {
      bar(reason, name, Optional.empty());
    }

    /// Keep the cell with the reason that won, even if a later column has another obstruction.
    void bar(String reason, Optional<Name> name, Optional<Position> at) {
      if (bar == null || BARS.indexOf(reason) < BARS.indexOf(bar)) {
        bar = reason;
        crossed = name;
        obstruction = at;
      }
    }

    void fault(String reason) {
      fault(reason, Optional.empty());
    }

    void fault(String reason, Optional<Name> name) {
      fault(reason, name, Optional.empty());
    }

    void fault(String reason, Optional<Name> name, Optional<Position> at) {
      if (fault == null || FAULTS.indexOf(reason) < FAULTS.indexOf(fault)) {
        fault = reason;
        faulted = name;
        faultedAt = at;
      }
    }

    /// Whether nothing bars or faults the support so far.
    boolean clear() {
      return fault == null && bar == null && unnamed.isEmpty();
    }

    void turns(StructureWater.Turned water) {
      fault("turns_water");
      turned = Optional.of(water);
    }

    Verdict verdict(List<OptionalLong> footings) {
      seen.addAll(unnamed);
      // The survey can also see the lining as a built block. That bar must not let a pier
      // disappear when the tunnel leaves it no place.
      if (lined) {
        return new Barred("built", faulted, false, box(), faultedAt);
      }
      // A bar comes before the blocks of a bridge beside, so that naming that bridge does not stop
      // a solve over a support that the bar leaves out without it.
      if (bar != null) {
        return new Barred(bar, crossed, true, box(), obstruction);
      }
      if (fault != null && fault.equals("built")) {
        return new Barred(fault, faulted, false, box(), faultedAt);
      }
      // Something built that crosses does not name bars the place, and leaves no support out.
      if (!unnamed.isEmpty()) {
        Optional<Position> first = unnamed.stream().min(FIRST);
        return new Barred("unnamed", Optional.empty(), false, around(unnamed), first);
      }
      if (fault != null) {
        return new Barred(fault, faulted, false, box(), Optional.empty(), turned);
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
