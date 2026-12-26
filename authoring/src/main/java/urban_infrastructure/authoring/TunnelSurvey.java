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
import java.util.stream.Collectors;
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
    boolean[] open = open();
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

  /// The stations where the tunnel breaks into a void: a cell of it there was air or held a liquid.
  private boolean[] open() {
    var open = new boolean[line.stations().size()];
    for (Position at : cells) {
      if (context.block(at).filter(state -> empty(state.block())).isPresent()) {
        open[station(column(at))] = true;
      }
    }
    return open;
  }

  /// The columns, at height 0, of the stations that are in a void. The air of the void over the
  /// lining there is passed over, so that the cover is what lies over the void.
  Set<Position> hollow() {
    boolean[] open = open();
    return columns.keySet().stream()
        .filter(column -> open[station(column)])
        .collect(Collectors.toSet());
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
  /// station, of the unbroken solid blocks directly over the tunnel's highest cell there, natural
  /// or built, the surface of a crossed roadway among them. A column is read up to the first block
  /// that is not solid, or the top of the site. At a station in a void the count starts over the
  /// void's air and plants.
  TunnelProfile profile() {
    int length = line.last() - line.first() + 1;
    var cover = new long[length];
    var at = new Position[length];
    var under = new String[length];
    Arrays.fill(cover, Long.MAX_VALUE);
    Set<Position> hollow = hollow();
    for (Map.Entry<Position, long[]> column : columns.entrySet()) {
      int station = station(column.getKey()) - line.first();
      var roof = new Position(column.getKey().x(), column.getValue()[1], column.getKey().z());
      long count = 0;
      String stopper = null;
      for (long y = roof.y() + 1; y <= top() && stopper == null; y++) {
        var above = new Position(roof.x(), y, roof.z());
        // A roadway's surface ends the count, since its road clears what stands over it.
        if (planned.contains(above)) {
          count++;
          break;
        }
        String block = context.block(above).map(BlockState::block).orElse("");
        boolean air = SupportBlocks.AIR.contains(block);
        if (count == 0
            && hollow.contains(column.getKey())
            && context.block(above).filter(CheckBore::loose).isPresent()) {
          continue;
        }
        if (context.block(above).filter(CheckBore::covers).isPresent()) {
          count++;
        } else if (air || block.isEmpty()) {
          break;
        } else {
          stopper = block;
        }
      }
      if (count < cover[station]) {
        cover[station] = count;
        at[station] = roof;
        under[station] = stopper;
      }
    }
    return new TunnelProfile(cover, at, under);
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

  private Refusal refuse(String reason, Position at) {
    return new Refusal(reason, new Box(at, at)).at(line.source());
  }
}
