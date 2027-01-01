package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Refusal;
import earthworks.authoring.VanillaTraits;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.authoring.check.CheckBore;

/// What the ground around a laid tunnel is, read station by station: the builds that are in its
/// way, the voids it runs through and the ground over its lining. The stations are those of the
/// line, and a column of the tunnel belongs to the one nearest to it.
final class TunnelSurvey {
  private static final String LAVA = "minecraft:lava";

  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x).thenComparingLong(Position::z);

  private final StructureContext context;
  private final @Nullable StructureRecord record;
  private final StructureLine line;

  /// The cells that the tunnel sets or keeps empty, its portals among them, without the carried
  /// deck.
  private final List<Position> all;

  /// Those of [#all] that are of the tunnel itself and not of a portal, which the ground over it
  /// and the voids are read from.
  private final List<Position> cells;

  /// The highest cell of [#all] in each column, by the column at height 0.
  private final Map<Position, Long> highest = new TreeMap<>(ORDER);

  /// The lowest and the highest of [#cells] in each column, by the column at height 0.
  private final Map<Position, long[]> columns = new TreeMap<>(ORDER);

  /// The highest block of the tunnel in each column that it stands a block in.
  private final Map<Position, Long> blocks = new TreeMap<>(ORDER);

  /// The heights of the clear cells of each column, from the lowest.
  private final Map<Position, List<Long>> clear = new TreeMap<>(ORDER);

  private final Map<Position, Integer> stations;

  /// The blocks of others that the structure takes as its own, such as those of a conduit that it
  /// joins.
  private Set<Position> accepted = Set.of();

  private String advice = "";

  /// The columns, at height 0, where no cover is measured.
  private Predicate<Position> exempt = _ -> false;

  /// The cells of each column that the last solve asked an earthwork to keep empty.
  private Map<Position, Set<Long>> opened = Map.of();

  /// The blocks of each crossed roadway's surface, built or not.
  private final Set<Position> planned = new HashSet<>();

  private final List<Supports.Below> roads;

  /// The blocks of the crossed roadways under which their element asks for ground.
  private Set<Position> onGround = Set.of();

  private final Set<Position> grown = new HashSet<>();

  TunnelSurvey(
      StructureContext context,
      StructureRecord record,
      List<Supports.Below> roads,
      List<Position> bore,
      Lowered lowered) {
    this(context, context.design().line(), record, roads, bore, lowered);
  }

  /// As [#TunnelSurvey], along a line that the design does not have yet.
  ///
  /// @param record the tunnel's history, or null for one that is asked about its cover alone
  TunnelSurvey(
      StructureContext context,
      StructureLine line,
      @Nullable StructureRecord record,
      List<Supports.Below> roads,
      List<Position> bore,
      Lowered lowered) {
    this.context = context;
    this.record = record;
    this.line = line;
    this.all =
        Stream.concat(
                lowered.cells().entrySet().stream()
                    .filter(cell -> cell.getValue().part().isPresent())
                    .map(Map.Entry::getKey),
                bore.stream())
            .filter(at -> !context.carried().contains(at))
            .sorted(ORDER.thenComparingLong(Position::y))
            .toList();
    this.cells =
        all.stream()
            .filter(at -> {
              var cell = lowered.cells().get(at);
              return cell == null || !TunnelPortals.portal(cell);
            })
            .toList();
    for (Position at : all) {
      highest.merge(column(at), at.y(), Math::max);
      var cell = lowered.cells().get(at);
      if (cell != null && cell.part().isPresent()) {
        blocks.merge(column(at), at.y(), Math::max);
      }
    }
    for (Position at : cells) {
      columns.merge(
          column(at),
          new long[] {at.y(), at.y()},
          (one, other) -> new long[] {Math.min(one[0], other[0]), Math.max(one[1], other[1])});
    }
    for (Position at : bore) {
      if (!context.carried().contains(at)) {
        clear.computeIfAbsent(column(at), _ -> new ArrayList<>()).add(at.y());
      }
    }
    clear.values().forEach(Collections::sort);
    this.stations = HostLine.firstStations(line.stations(), line.first(), line.last());
    this.roads = roads;
    roads.forEach(road -> planned.addAll(road.cells()));
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  /// The lowest and the highest cell of the tunnel in each column, by the column at height 0.
  Map<Position, long[]> columns() {
    return columns;
  }

  /// The highest block of the tunnel in each column that it stands one in, by the column at height
  /// 0.
  Map<Position, Long> blocks() {
    return blocks;
  }

  /// The columns of the tunnel and of its portals, at height 0.
  Set<Position> reached() {
    return highest.keySet();
  }

  /// The heights of the clear cells of a column, from the lowest, none where it has none.
  List<Long> clearAt(Position column) {
    return clear.getOrDefault(column, List.of());
  }

  /// The station of the stretch that a column belongs to, counted from the first.
  int stationFromFirst(Position column) {
    return station(column) - line.first();
  }

  /// Whether no cover is asked of a column.
  boolean exempted(Position column) {
    return exempt.test(column);
  }

  /// Leaves columns out of [#profile], as those of another's shaft that pass the tunnel.
  void exempt(Predicate<Position> columns) {
    exempt = columns;
  }

  /// Adds a sentence to the stop for a block that somebody built.
  void advise(String sentence) {
    advice = " " + sentence;
  }

  /// Tells which blocks of others stop nothing.
  void accept(Set<Position> blocks) {
    accepted = blocks;
  }

  /// Tells what the last solve asked an earthwork to keep empty.
  void opened(Map<Position, Set<Long>> last) {
    opened = last;
  }

  /// Tells which blocks of the crossed roadways lie on ground that their element asks for.
  void onGround(Set<Position> decks) {
    onGround = decks;
  }

  /// The trial uses only the caller's information. A missing answer matters over the laid columns,
  /// including the portals and the cells kept open outside each mouth.
  void onGround(TunnelProblem trial, List<TunnelMouth> mouths) {
    var standing = new HashSet<Position>();
    var unknown = new ArrayList<Supports.Below>();
    for (var crossing : trial.crossings()) {
      if (crossing.onGround().isPresent()) {
        StructureCrossings.addStanding(standing, crossing.below(), crossing.onGround().get());
      } else {
        unknown.add(crossing.below());
      }
    }
    if (!unknown.isEmpty()) {
      requireKnown(trial, mouths, unknown);
    }
    onGround(standing);
  }

  /// Use the survey's own station map for the tunnel. The way in belongs to the stations just
  /// outside its mouth, not to an earlier leg that happens to run near them.
  private void requireKnown(
      TunnelProblem trial, List<TunnelMouth> mouths, List<Supports.Below> unknown) {
    var overhead = new TreeMap<Position, Long>(ORDER);
    overhead.putAll(highest);
    var byColumn = new TreeMap<Position, Integer>(ORDER);
    for (TunnelMouth mouth : mouths) {
      if (mouth.entrance().isEmpty()) {
        continue;
      }
      var entrance = mouth.entrance().get();
      var range = entrance.stations();
      var nearby = HostLine.firstStations(line.stations(), range.first(), range.last());
      for (Position at : entrance.cells()) {
        var column = column(at);
        overhead.merge(column, at.y(), Math::max);
        if (!highest.containsKey(column)) {
          byColumn.computeIfAbsent(column, key -> HostLine.nearest(key, nearby));
        }
      }
    }
    int first = Integer.MAX_VALUE;
    Optional<Supports.Below> affected = Optional.empty();
    for (var crossing : unknown) {
      for (Position at : crossing.cells()) {
        var column = column(at);
        Long top = overhead.get(column);
        if (top != null && at.y() > top) {
          int station = byColumn.computeIfAbsent(column, this::station);
          if (station < first) {
            first = station;
            affected = Optional.of(crossing);
          }
        }
      }
    }
    if (affected.isPresent()) {
      var at = line.stations().get(first);
      String reason =
          "It is not known where "
              + affected.get().name().text()
              + " stands on its own ground over the tunnel, first at station "
              + first
              + ".";
      var refusal = new Refusal(reason, new Box(at, at)).at(line.source());
      throw TunnelProblem.atStation(trial, first, refusal);
    }
  }

  /// Whether the roadway whose surface is at a height in a column asks for the ground under it.
  boolean onGround(Position column, long deck) {
    return onGround.contains(new Position(column.x(), deck, column.z()));
  }

  /// The highest natural rock or soil above a height in a column, which an earthwork leaves as it
  /// is, empty where there is none.
  OptionalLong ground(Position column, long above) {
    for (long y = top(); y > above; y--) {
      var at = new Position(column.x(), y, column.z());
      if (natural(context.block(at))) {
        return OptionalLong.of(y);
      }
    }
    return OptionalLong.empty();
  }

  /// The history of the tunnel. A survey without one is asked for [#profile] alone, which reads
  /// none.
  private StructureRecord history() {
    return requireNonNull(record);
  }

  /// Whether an earthwork fills a cell over a covered column again: the tunnel built there, took
  /// the half of a plant or had the earthwork keep it empty, where air or a plant stood before, and
  /// natural ground is there now or lies over it.
  ///
  /// @param ground the highest natural rock or soil of the column
  boolean refills(Position at, long ground) {
    return filledSince(at) && (natural(history().now(at)) || at.y() < ground);
  }

  private boolean natural(Optional<BlockState> there) {
    return there
        .filter(CheckBore::covers)
        .filter(state -> context.natural().test(state.block()))
        .isPresent();
  }

  private boolean filledSince(Position at) {
    if (context.block(at).filter(CheckBore::loose).isEmpty()) {
      return false;
    }
    return history().owns(at) || opened.getOrDefault(column(at), Set.of()).contains(at.y());
  }

  /// How many solid blocks lie on each other directly over a height in a column once an earthwork
  /// fills what it can, up to the surface of a crossed roadway or the first cell that is not solid.
  long solidOver(Position column, long above, long ground) {
    long count = 0;
    for (long y = above + 1; y <= top(); y++) {
      var at = new Position(column.x(), y, column.z());
      boolean solid =
          context.block(at).filter(CheckBore::covers).isPresent() || refills(at, ground);
      if (planned.contains(at) || !solid) {
        break;
      }
      count++;
    }
    return count;
  }

  /// The height of the lowest crossed roadway's surface above a height in a column, empty where
  /// none passes over it.
  OptionalLong deckOver(Position column, long above) {
    return planned.stream()
        .filter(at -> at.x() == column.x() && at.z() == column.z() && at.y() > above)
        .mapToLong(Position::y)
        .min();
  }

  /// Stops where a crossed roadway runs through the tunnel or under it, built or not, and at a
  /// block that somebody built in a cell that the tunnel takes. What stands above the lining is
  /// left alone, whatever it is.
  ///
  /// @throws Refusal at the first such block, in order of x, then z, then y
  void requireClear(String subject) {
    for (Supports.Below road : roads) {
      for (Position at : road.cells()) {
        Long tunnel = highest.get(column(at));
        if (tunnel != null && at.y() <= tunnel) {
          throw refuse(
              subject
                  + " would not pass under "
                  + road.name().text()
                  + ": its roadway is at "
                  + StructureBlocks.told(at)
                  + ", no higher than the tunnel. crosses lets a tunnel pass under an element, not"
                  + " through it. Move the line deeper.",
              at);
        }
      }
    }
    requireUnbuilt(subject, all);
  }

  /// Stops at a block that somebody built in one of some cells.
  ///
  /// @throws Refusal at the first such block of them
  void requireUnbuilt(String subject, Iterable<Position> taken) {
    for (Position at : taken) {
      Optional<BlockState> there = context.block(at);
      if (!accepted.contains(at) && there.filter(state -> built(at, state)).isPresent()) {
        String block = there.orElseThrow().block();
        throw refuse(
            subject
                + " runs into the "
                + block
                + " at "
                + StructureBlocks.told(at)
                + ", which somebody built. Move the line or take it away."
                + (VanillaTraits.logs().contains(block)
                    ? ""
                    : " Where it is ground in this assembly, list it in extra_natural of settings"
                        + " earthworks.")
                + advice,
            at);
      }
    }
  }

  /// Stops where the tunnel runs through a void for more stations in a row than `most`. A station
  /// is in a void when a cell of the tunnel there was air or held a liquid. A covered station stops
  /// nothing, since its earthwork puts the ground beside it.
  ///
  /// @param covered whether a station, counted from the first of the stretch, is covered
  /// @throws Refusal naming the first void that is longer
  void requireShortVoids(String subject, long most, String type, IntPredicate covered) {
    var open = new boolean[line.stations().size()];
    for (Position at : cells) {
      if (context.block(at).filter(state -> empty(state.block())).isPresent()) {
        open[station(column(at))] = true;
      }
    }
    int from = -1;
    for (int station = line.first(); station <= line.last() + 1; station++) {
      boolean inVoid =
          station <= line.last() && open[station] && !covered.test(station - line.first());
      if (inVoid && from < 0) {
        from = station;
      } else if (!inVoid && from >= 0) {
        if (station - from > most) {
          throw voided(subject, from, station - 1, most, type);
        }
        from = -1;
      }
    }
  }

  /// Which covered stations, counted from the first of the stretch, have a column with nothing
  /// under the lowest cell of the tunnel.
  boolean[] unfounded(IntPredicate covered) {
    var unfounded = new boolean[line.last() - line.first() + 1];
    columns.forEach((column, ends) -> {
      var under = new Position(column.x(), ends[0] - 1, column.z());
      int station = stationFromFirst(column);
      if (covered.test(station)
          && context.block(under).filter(state -> empty(state.block())).isPresent()) {
        unfounded[station] = true;
      }
    });
    return unfounded;
  }

  private Refusal voided(String subject, int from, int to, long most, String type) {
    List<Position> stretch = line.stations().subList(from, to + 1);
    String reason =
        subject
            + " runs through a void for "
            + (to - from + 1)
            + " stations, from station "
            + (from - line.first())
            + " to "
            + (to - line.first())
            + ", and max_void of "
            + type
            + " is "
            + most
            + ". Move the line or raise max_void.";
    var refusal = new Refusal(reason, StructureBlocks.around(stretch)).at(line.source());
    return TunnelProblem.atStation(context.problem(), from, refusal);
  }

  /// The cover over the lining at each station of the stretch: the least, over the columns of that
  /// station, of what lies over the tunnel's highest cell there.
  ///
  /// @param least the cover that the tunnel needs
  TunnelProfile profile(long least) {
    int length = line.last() - line.first() + 1;
    var cover = new long[length];
    var at = new @Nullable Position[length];
    var under = new @Nullable String[length];
    Arrays.fill(cover, Long.MAX_VALUE);
    for (Map.Entry<Position, long[]> column : columns.entrySet()) {
      if (exempt.test(column.getKey())) {
        continue;
      }
      int station = station(column.getKey()) - line.first();
      var roof = new Position(column.getKey().x(), column.getValue()[1], column.getKey().z());
      Cover here = over(roof, least);
      if (here.blocks() < cover[station]) {
        cover[station] = here.blocks();
        at[station] = roof;
        under[station] = here.under();
      }
    }
    return new TunnelProfile(cover, at, under);
  }

  /// The cover over one column: the first unbroken run of at least `least` solid blocks over the
  /// cell, natural or built, or the longest run where none is that long. Air and plants, as in a
  /// dry cave, are passed over, and the count starts anew above them. The surface of a crossed
  /// roadway is the last block that counts, since its road clears what stands over it. Water, lava,
  /// any other block that is not solid and the top of the assembly end the count.
  private Cover over(Position roof, long least) {
    long count = 0;
    long longest = 0;
    // The first block over the longest run, and the highest solid block that was met.
    long end = roof.y() + 1;
    long solid = roof.y();
    long y = roof.y() + 1;
    for (; y <= top(); y++) {
      var above = new Position(roof.x(), y, roof.z());
      boolean surface = planned.contains(above);
      Optional<BlockState> there = context.block(above);
      if (surface || there.filter(CheckBore::covers).isPresent()) {
        count++;
        solid = y;
        if (count > longest) {
          longest = count;
          end = y + 1;
        }
        if (surface) {
          break;
        }
      } else if (count < least && there.filter(CheckBore::loose).isPresent()) {
        count = 0;
      } else {
        break;
      }
    }
    var first = new Position(roof.x(), end, roof.z());
    // Over a run that ends at the top of the site or at a road's surface lies nothing that cut it
    // short.
    if (end > top() || planned.contains(new Position(roof.x(), end - 1, roof.z()))) {
      return new Cover(longest, null);
    }
    Optional<BlockState> cut = context.block(first);
    if (cut.filter(CheckBore::loose).isPresent()) {
      boolean sky = y > top() && solid < end;
      return new Cover(longest, sky ? TunnelProfile.SKY : TunnelProfile.CAVE);
    }
    return new Cover(longest, cut.map(BlockState::block).orElse(null));
  }

  /// The cover of a covered column once its earthwork has run: the solid blocks that lie on each
  /// other directly over the cell, without a gap, those that the earthwork [#refills] among them.
  /// The surface of a crossed roadway is the last that counts. Nothing is passed over, since the
  /// ground over a gap would hang over the open cut.
  ///
  /// @param ground the highest natural rock or soil of the column
  Cover backfilled(Position roof, long ground) {
    long count = 0;
    for (long y = roof.y() + 1; y <= top(); y++) {
      var above = new Position(roof.x(), y, roof.z());
      if (planned.contains(above)) {
        return new Cover(count + 1, null);
      }
      Optional<BlockState> there = context.block(above);
      if (there.filter(CheckBore::covers).isEmpty() && !refills(above, ground)) {
        return new Cover(count, cut(there, y < ground));
      }
      count++;
    }
    return new Cover(count, null);
  }

  /// What a stop says lies over a covered column's solid blocks: a block, a cave where ground lies
  /// over the gap, or nothing where the gap is open above.
  private static @Nullable String cut(Optional<BlockState> there, boolean buried) {
    if (there.filter(CheckBore::loose).isPresent()) {
      return buried ? TunnelProfile.CAVE : null;
    }
    return there.map(BlockState::block).orElse(null);
  }

  private int station(Position column) {
    return HostLine.nearest(column, stations);
  }

  long top() {
    return context.problem().bounds().max().y();
  }

  private static boolean liquid(String block) {
    return SupportBlocks.WATER.contains(block) || block.equals(LAVA);
  }

  private static boolean empty(String block) {
    return SupportBlocks.AIR.contains(block) || liquid(block);
  }

  /// Whether somebody built the block at a cell, going by the world before the tunnel alone.
  static boolean builtBefore(StructureContext context, Position at, BlockState state) {
    String block = state.block();
    if (VanillaTraits.logs().contains(block)) {
      return !StructureClearing.grewBefore(context, at);
    }
    return !empty(block) && !context.natural().test(block);
  }

  /// Whether somebody built a block: it is no air, liquid or natural block, or it is a log of a
  /// trunk that no grown leaf touches.
  private boolean built(Position at, BlockState state) {
    String block = state.block();
    if (empty(block)) {
      return false;
    }
    if (VanillaTraits.logs().contains(block)) {
      // A tree that the tunnel has felled no longer has its leaves. The tunnel took it, so it grew.
      if (grown.contains(at) || history().felled(at, state)) {
        return false;
      }
      if (StructureClearing.grew(context, history(), at)) {
        grown.add(at);
        return false;
      }
      return true;
    }
    return !context.natural().test(block);
  }

  /// The cover of one column and what lies over it.
  record Cover(long blocks, @Nullable String under) {}

  private Refusal refuse(String reason, Position at) {
    return new Refusal(reason, new Box(at, at)).at(line.source());
  }
}
