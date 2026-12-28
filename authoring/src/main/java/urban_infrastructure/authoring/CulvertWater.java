package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.BiPredicate;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Culvert;
import urban_infrastructure.StructureMembers;

/// The water that a culvert carries: what its `channel` says of itself, or what the world holds
/// across the path at its two ends and under the middle of it.
///
/// @param width how wide the channel is
/// @param first how far across the path the channel's first column is
/// @param last how far across the path the channel's last column is
/// @param floors the y of the highest block of the bed at each station
/// @param levels the y of the water at each station
record CulvertWater(long width, long first, long last, List<Long> floors, List<Long> levels) {
  /// The widest band that is searched for the banks of a channel.
  private static final long SEARCHED = 65;

  /// How far from the path the water of a channel may begin.
  private static final long NEAR = 8;

  /// The channel as one place across the path shows it.
  private record Sample(long first, long last, long level) {
    /// The width of the narrowest band about the path that holds the channel.
    long centered() {
      return Math.max(1 - 2 * first, 2 * last);
    }
  }

  /// The width of the narrowest band about the path that holds the channel.
  long needed() {
    return Math.max(1 - 2 * first, 2 * last);
  }

  long deepest() {
    long depth = 0;
    for (int i = 0; i < floors.size(); i++) {
      depth = Math.max(depth, levels.get(i) - floors.get(i));
    }
    return depth;
  }

  static CulvertWater read(CulvertDesign design) {
    return design.channel().map(body -> named(design, body)).orElseGet(() -> measured(design));
  }

  private static CulvertWater named(CulvertDesign design, CulvertDesign.Channel channel) {
    List<Position> stations = design.line().stations();
    WaterAt.Body water = channel.water();
    for (Position end : List.of(stations.getFirst(), stations.getLast())) {
      if (!water.covers(end)) {
        throw design.refuse(
            Culvert.CHANNEL.name(),
            "The path of "
                + design.name()
                + " ends at X "
                + end.x()
                + ", Z "
                + end.z()
                + ", where "
                + water.name().text()
                + " has no water. Put both ends of the path in the channel.");
      }
    }
    var floors = new ArrayList<Long>();
    var levels = new ArrayList<Long>();
    stations.forEach(_ -> {
      floors.add(water.bed());
      levels.add(water.level());
    });
    // The path may run beside the middle of its channel, so the banks are found in its footprint.
    Search search = Search.about(design);
    Sample banks =
        sample(
                search.columns(),
                stations.size() / 2,
                at -> Optional.of(water.level()).filter(_ -> water.covers(at)),
                (at, _) -> water.covers(at))
            .orElseThrow(() -> noWater(design, stations.get(stations.size() / 2)));
    return new CulvertWater(channel.width(), banks.first(), banks.last(), floors, levels);
  }

  private static CulvertWater measured(CulvertDesign design) {
    List<Position> stations = design.line().stations();
    Search search = Search.about(design);
    Sample narrowest = null;
    long reference = 0;
    for (int station : new int[] {0, stations.size() - 1, stations.size() / 2}) {
      boolean end = station == 0 || station == stations.size() - 1;
      // Under a road a dam may hide part of the channel, which would read as narrow. The water
      // there is measured only where neither end shows banks.
      if (!end && narrowest != null) {
        continue;
      }
      long height = stations.get(station).y();
      // Water under the dam that the culvert is to open says less than the water at the ends.
      Optional<Sample> found =
          sample(
              search.columns(),
              station,
              at ->
                  run(design, at, height)
                      .filter(water -> end || !covered(design, at, water.level()))
                      .map(WaterAt.Column::level),
              (at, level) -> holds(design, new Position(at.x(), level, at.z())));
      if (found.isEmpty()) {
        if (end) {
          throw noWater(design, stations.get(station));
        }
        continue;
      }
      Sample here = found.get();
      if (station == 0) {
        reference = here.level();
      }
      long half = search.width() / 2;
      boolean open = here.first() <= -half || here.last() >= half;
      if (!open && (narrowest == null || here.centered() < narrowest.centered())) {
        narrowest = here;
      }
    }
    if (narrowest == null) {
      throw design.refuse(
          StructureMembers.PATH.name(),
          "The water across the path of "
              + design.name()
              + " is more than "
              + (search.width() - 1)
              + " blocks wide at every place that was measured. A culvert serves a channel.");
    }
    return beds(design, narrowest, reference);
  }

  private static Refusal noWater(CulvertDesign design, Position end) {
    return design.refuse(
        StructureMembers.PATH.name(),
        "There is no water across the path of "
            + design.name()
            + " at its end at X "
            + end.x()
            + ", Z "
            + end.z()
            + ". Put both ends of the path in the water, or name the water_body in channel.");
  }

  /// The channel across one station, from the water nearest to the path and out to both sides at
  /// its level.
  ///
  /// @param surface the level of the water in a column, if it has water
  /// @param wet whether a column has water at a level
  private static Optional<Sample> sample(
      Map<Position, CulvertColumn> wide,
      int station,
      Function<Position, Optional<Long>> surface,
      BiPredicate<Position, Long> wet) {
    var across = new TreeMap<Long, List<Position>>();
    wide.values().stream()
        .filter(column -> Math.abs(column.station() - station) <= 1)
        .forEach(column ->
            across.computeIfAbsent(column.across(), _ -> new ArrayList<>()).add(column.at()));
    for (long step = 0; step <= 2 * NEAR; step++) {
      long start = step % 2 == 0 ? step / 2 : -(step / 2 + 1);
      Optional<Long> level =
          across.getOrDefault(start, List.of()).stream()
              .flatMap(at -> surface.apply(at).stream())
              .findFirst();
      if (level.isPresent()) {
        long first = start;
        while (wet(wet, across.get(first - 1), level.get())) {
          first--;
        }
        long last = start;
        while (wet(wet, across.get(last + 1), level.get())) {
          last++;
        }
        return Optional.of(new Sample(first, last, level.get()));
      }
    }
    return Optional.empty();
  }

  private static boolean wet(BiPredicate<Position, Long> wet, List<Position> columns, long level) {
    return columns != null && columns.stream().anyMatch(at -> wet.test(at, level));
  }

  static boolean holds(CulvertDesign design, Position at) {
    return StructureBlocks.block(design.world(), at)
        .filter(state -> SupportBlocks.WATER.contains(state.block()))
        .isPresent();
  }

  private static Optional<WaterAt.Column> run(CulvertDesign design, Position column, long near) {
    return WaterAt.column(design.world(), column.x(), column.z(), near, design.problem().bounds());
  }

  /// The bed and the level at each station, the lowest bed and the highest water of the channel's
  /// columns there. A station where the world shows none takes those of the station before it.
  private static CulvertWater beds(CulvertDesign design, Sample channel, long reference) {
    var floors = new ArrayList<Long>();
    var levels = new ArrayList<Long>();
    var band = CulvertColumn.band(design.line(), channel.centered());
    int stations = design.line().stations().size();
    long level = reference;
    for (int station = 0; station < stations; station++) {
      long floor = Long.MAX_VALUE;
      long highest = Long.MIN_VALUE;
      for (CulvertColumn column : band.values()) {
        if (column.station() != station
            || column.across() < channel.first()
            || column.across() > channel.last()) {
          continue;
        }
        Optional<WaterAt.Column> water = run(design, column.at(), level);
        if (water.isPresent()
            && Math.abs(water.get().level() - level) <= 4
            && !covered(design, column.at(), water.get().level())) {
          floor = Math.min(floor, water.get().bed());
          highest = Math.max(highest, water.get().level());
        }
      }
      if (highest != Long.MIN_VALUE) {
        level = highest;
      }
      floors.add(floor);
      levels.add(highest);
    }
    fill(floors, Long.MAX_VALUE);
    fill(levels, Long.MIN_VALUE);
    if (slants(design.line().stations())) {
      List<Long> evened = level(level(floors, Math::min), Math::max);
      floors.clear();
      floors.addAll(evened);
    }
    long width = channel.last() - channel.first() + 1;
    return new CulvertWater(width, channel.first(), channel.last(), floors, levels);
  }

  /// Whether something lies on the water of a column, as a dam does where it was built into the top
  /// of a channel. Such water says nothing of the channel.
  private static boolean covered(CulvertDesign design, Position column, long level) {
    return StructureBlocks.block(design.world(), new Position(column.x(), level + 1, column.z()))
        .filter(state -> !StructureWater.air(state) && !SupportBlocks.WATER.contains(state.block()))
        .isPresent();
  }

  /// The columns about a path that are searched for water, as wide as its bends leave room for.
  private record Search(Map<Position, CulvertColumn> columns, long width) {
    static Search about(CulvertDesign design) {
      // A band of 1 has no sides to find banks in, so 3 is the narrowest that says anything.
      for (long width = SEARCHED; width >= 3; width -= width > 9 ? 8 : 2) {
        try {
          return new Search(CulvertColumn.band(design.line(), width), width);
        } catch (IllegalArgumentException _) {
          // A bend too sharp for a band this wide. A narrower one is searched.
        }
      }
      throw design.refuse(
          StructureMembers.PATH.name(),
          "The path of "
              + design.name()
              + " bends too sharply for the channel across it to be measured. Make its bends"
              + " wider.");
    }
  }

  private static boolean slants(List<Position> stations) {
    Position first = stations.getFirst();
    return stations.stream().anyMatch(at -> at.x() != first.x())
        && stations.stream().anyMatch(at -> at.z() != first.z());
  }

  /// Each value with its neighbors taken into it. Across a slanting or a bending path the columns
  /// of a station are not square to the channel, so a step of the bed can show at a station, be
  /// gone at the next and show again. The lowest of each three and then the highest of each three
  /// of those takes out a rise that is one or two stations long and leaves every step where it is.
  private static List<Long> level(List<Long> values, BinaryOperator<Long> of) {
    var taken = new ArrayList<Long>();
    for (int i = 0; i < values.size(); i++) {
      Long value = values.get(i);
      if (i > 0) {
        value = of.apply(value, values.get(i - 1));
      }
      if (i + 1 < values.size()) {
        value = of.apply(value, values.get(i + 1));
      }
      taken.add(value);
    }
    return taken;
  }

  /// Gives each station without a value one in line with those on either side of it, so that a bed
  /// that falls under a dam falls a block at a time. Stations before the first value take that one,
  /// as those after the last take the last.
  private static void fill(List<Long> values, long none) {
    int before = -1;
    for (int i = 0; i <= values.size(); i++) {
      if (i < values.size() && values.get(i) == none) {
        continue;
      }
      long high = i < values.size() ? values.get(i) : before < 0 ? 0 : values.get(before);
      long low = before < 0 ? high : values.get(before);
      long gap = i - before;
      for (int j = before + 1; j < i; j++) {
        values.set(j, low + Math.floorDiv(2 * (high - low) * (j - before) + gap, 2 * gap));
      }
      before = i;
    }
  }
}
