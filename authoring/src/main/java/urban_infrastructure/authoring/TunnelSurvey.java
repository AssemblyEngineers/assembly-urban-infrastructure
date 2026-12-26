package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import earthworks.authoring.VanillaTraits;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.check.CheckBore;

/// What the ground around a laid tunnel is, read station by station: the builds that are in its
/// way, the voids it runs through and the ground over its lining. The stations are those of the
/// line, and a column of the tunnel belongs to the one nearest to it.
final class TunnelSurvey {
  private static final String LAVA = "minecraft:lava";

  private static final Comparator<Position> ORDER =
      Comparator.comparingLong(Position::x).thenComparingLong(Position::z);

  private final StructureContext context;
  private final StructureRecord record;
  private final StructureLine line;

  /// The cells that the tunnel sets or keeps empty, without the carried deck.
  private final List<Position> cells;

  /// The lowest and the highest of them in each column, by the column at height 0.
  private final Map<Position, long[]> columns = new TreeMap<>(ORDER);

  private final Map<Position, Integer> stations;

  /// The blocks of each crossed roadway's surface, built or not.
  private final Set<Position> planned = new HashSet<>();

  private final List<Supports.Below> roads;

  private final Set<Position> grown = new HashSet<>();

  TunnelSurvey(
      StructureContext context,
      StructureRecord record,
      List<Supports.Below> roads,
      List<Position> bore,
      Lowered lowered) {
    this.context = context;
    this.record = record;
    this.line = context.design().line();
    this.cells =
        Stream.concat(
                lowered.cells().entrySet().stream()
                    .filter(cell -> cell.getValue().part().isPresent())
                    .map(Map.Entry::getKey),
                bore.stream())
            .filter(at -> !context.carried().contains(at))
            .sorted(ORDER.thenComparingLong(Position::y))
            .toList();
    for (Position at : cells) {
      columns.merge(
          column(at),
          new long[] {at.y(), at.y()},
          (one, other) -> new long[] {Math.min(one[0], other[0]), Math.max(one[1], other[1])});
    }
    this.stations = HostLine.firstStations(line.stations(), line.first(), line.last());
    this.roads = roads;
    roads.forEach(road -> planned.addAll(road.cells()));
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  /// Stops where a crossed roadway runs through the tunnel or under it, built or not, and at a
  /// block that somebody built in a cell that the tunnel takes. What stands above the lining is
  /// left alone, whatever it is.
  ///
  /// @throws Refusal at the first such block, in order of x, then z, then y
  void requireClear(String subject) {
    for (Supports.Below road : roads) {
      for (Position at : road.cells()) {
        long[] tunnel = columns.get(column(at));
        if (tunnel != null && at.y() <= tunnel[1]) {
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
    for (Position at : cells) {
      Optional<BlockState> there = context.block(at);
      if (there.filter(state -> built(at, state)).isPresent()) {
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
                    : " Where it is ground on this site, list it in extra_natural of settings"
                        + " earthworks."),
            at);
      }
    }
  }

  /// Stops where the tunnel runs through a void for more stations in a row than `most`. A station
  /// is in a void when a cell of the tunnel there was air or held a liquid.
  ///
  /// @throws Refusal naming the first void that is longer
  void requireShortVoids(String subject, long most, String type) {
    var open = new boolean[line.stations().size()];
    for (Position at : cells) {
      if (context.block(at).filter(state -> empty(state.block())).isPresent()) {
        open[station(column(at))] = true;
      }
    }
    int from = -1;
    for (int station = line.first(); station <= line.last() + 1; station++) {
      boolean inVoid = station <= line.last() && open[station];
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
    return new Refusal(reason, StructureBlocks.around(stretch)).at(line.source());
  }

  /// The cover over the lining at each station of the stretch: the least, over the columns of that
  /// station, of what lies over the tunnel's highest cell there.
  ///
  /// @param least the cover that the tunnel needs
  TunnelProfile profile(long least) {
    int length = line.last() - line.first() + 1;
    var cover = new long[length];
    var at = new Position[length];
    var under = new String[length];
    Arrays.fill(cover, Long.MAX_VALUE);
    for (Map.Entry<Position, long[]> column : columns.entrySet()) {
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
  /// any other block that is not solid and the top of the site end the count.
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
    // Over a run that ends at a road's surface lies nothing that cut it short.
    if (planned.contains(new Position(roof.x(), end - 1, roof.z()))) {
      return new Cover(longest, null);
    }
    Optional<BlockState> cut = context.block(first);
    if (cut.filter(CheckBore::loose).isPresent()) {
      boolean sky = y > top() && solid < end;
      return new Cover(longest, sky ? TunnelProfile.SKY : TunnelProfile.CAVE);
    }
    return new Cover(longest, cut.map(BlockState::block).orElse(null));
  }

  private int station(Position column) {
    return HostLine.nearest(column, stations);
  }

  private long top() {
    return context.problem().bounds().max().y();
  }

  private static boolean liquid(String block) {
    return SupportBlocks.WATER.contains(block) || block.equals(LAVA);
  }

  private static boolean empty(String block) {
    return SupportBlocks.AIR.contains(block) || liquid(block);
  }

  /// Whether somebody built a block: it is no air, liquid or natural block, or it is a log of a
  /// trunk that no grown leaf touches.
  private boolean built(Position at, BlockState state) {
    String block = state.block();
    if (empty(block)) {
      return false;
    }
    if (VanillaTraits.logs().contains(block)) {
      // A tree that an earlier solve felled no longer has its leaves. The record shows that the
      // tunnel took it, so it grew.
      if (grown.contains(at) || record.original(at).isPresent()) {
        return false;
      }
      if (StructureClearing.grew(context, record, at)) {
        grown.add(at);
        return false;
      }
      return true;
    }
    return !context.natural().test(block);
  }

  /// The cover of one column and what lies over it.
  private record Cover(long blocks, String under) {}

  private Refusal refuse(String reason, Position at) {
    return new Refusal(reason, new Box(at, at)).at(line.source());
  }
}
