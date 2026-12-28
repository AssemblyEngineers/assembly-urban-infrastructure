package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.BiPredicate;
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
    Sample banks =
        sample(
                CulvertColumn.band(design.line(), SEARCHED),
                stations.size() / 2,
                at -> Optional.of(water.level()).filter(_ -> water.covers(at)),
                (at, _) -> water.covers(at))
            .orElseThrow(() -> noWater(design, stations.get(stations.size() / 2)));
    return new CulvertWater(channel.width(), banks.first(), banks.last(), floors, levels);
  }

  private static CulvertWater measured(CulvertDesign design) {
    List<Position> stations = design.line().stations();
    var wide = CulvertColumn.band(design.line(), SEARCHED);
    Sample narrowest = null;
    long reference = 0;
    for (int station : new int[] {0, stations.size() - 1, stations.size() / 2}) {
      boolean end = station == 0 || station == stations.size() - 1;
      long height = stations.get(station).y();
      Optional<Sample> found =
          sample(
              wide,
              station,
              at -> run(design, at, height).map(WaterAt.Column::level),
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
      boolean open = here.first() <= -(SEARCHED / 2) || here.last() >= SEARCHED / 2;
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
              + (SEARCHED - 1)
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
        if (water.isPresent() && Math.abs(water.get().level() - level) <= 4) {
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
    long width = channel.last() - channel.first() + 1;
    return new CulvertWater(width, channel.first(), channel.last(), floors, levels);
  }

  /// Gives each station without a value that of the one before it, and those before the first value
  /// that one.
  private static void fill(List<Long> values, long none) {
    long last = values.stream().filter(value -> value != none).findFirst().orElse(0L);
    for (int i = 0; i < values.size(); i++) {
      if (values.get(i) == none) {
        values.set(i, last);
      } else {
        last = values.get(i);
      }
    }
  }
}
