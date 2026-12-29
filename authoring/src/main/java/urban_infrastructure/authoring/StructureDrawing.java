package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedSupport;

/// The parts of a [SolvedDrawing] that any kind of structure can take from here: its line with the
/// ground under it, its supports and the clear heights over roads and water. A kind adds the tracks
/// and lines that are its own. Nothing here decides anything of the structure.
///
/// The blocks are those of the world that the solve reads the ground from. The ground is read in
/// one column at each station, from the line down, inside the box the solve declares. Some of those
/// cells are read for nothing else, so a change to one of them makes the solve stale.
///
/// A gap is a stretch of stations where the structure has no deck. No clear height is given there.
final class StructureDrawing {
  private static final Comparator<Position> COLUMN_ORDER =
      Comparator.comparingLong(Position::x).thenComparingLong(Position::z);

  private final StructureLine line;
  private final List<TypeRequest.Gap> gaps;
  private final SnapshotWorld world;
  private final NaturalGround ground;
  private final Box declared;
  private final Predicate<String> natural;

  /// The station of the stretch that each column belongs to.
  private final ToIntFunction<Position> station;

  StructureDrawing(
      StructureLine line,
      List<TypeRequest.Gap> gaps,
      SnapshotWorld world,
      NaturalGround ground,
      Box declared) {
    this.line = line;
    this.gaps = gaps;
    this.world = world;
    this.ground = ground;
    this.declared = declared;
    this.natural = SupportWorld.naturalBlocks(ground);
    this.station = stationOfColumns(line, gaps);
  }

  /// With gaps a column belongs to the station that [Abreast] says, as the layout and the check of
  /// the deck have it, and else to the nearest one.
  private static ToIntFunction<Position> stationOfColumns(
      StructureLine line, List<TypeRequest.Gap> gaps) {
    if (gaps.isEmpty()) {
      Map<Position, Integer> stations =
          HostLine.firstStations(line.stations(), line.first(), line.last());
      return column -> HostLine.nearest(column, stations);
    }
    var abreast =
        new Abreast(line.corners(), line.radii(), line.stations(), line.first(), line.last());
    return abreast::station;
  }

  /// The drawing of the structure's stretch with these entries.
  SolvedDrawing drawing(
      List<SolvedDrawing.Track> tracks,
      List<SolvedDrawing.Mark> marks,
      List<SolvedDrawing.Band> bands,
      List<SolvedDrawing.Line> lines) {
    return new SolvedDrawing(
        line.first(),
        line.stations().subList(line.first(), line.last() + 1),
        tracks,
        marks,
        bands,
        lines);
  }

  boolean gapped(int at) {
    return gaps.stream().anyMatch(gap -> at >= gap.from() && at <= gap.to());
  }

  /// A track with a height for each station of the stretch, as `height` gives it.
  SolvedDrawing.Track track(String kind, IntFunction<OptionalLong> height) {
    var heights = new ArrayList<OptionalLong>();
    for (int at = line.first(); at <= line.last(); at++) {
      heights.add(height.apply(at));
    }
    return new SolvedDrawing.Track(kind, heights);
  }

  // The ground

  /// The highest rock or soil from the line down in the column of each station. Where the ground
  /// reaches over the line, this is the line's height.
  SolvedDrawing.Track ground() {
    return track("ground", at -> under(line.stations().get(at)));
  }

  private OptionalLong under(Position top) {
    for (long y = top.y(); y >= declared.min().y(); y--) {
      Optional<BlockState> there = block(top.x(), y, top.z());
      if (there.isEmpty()) {
        break;
      }
      if (firm(there.get())) {
        return OptionalLong.of(y);
      }
    }
    return OptionalLong.empty();
  }

  private Optional<BlockState> block(long x, long y, long z) {
    return StructureBlocks.block(world, new Position(x, y, z));
  }

  private boolean firm(BlockState state) {
    NaturalGround.Kind kind = ground.kindOf(state);
    return kind == NaturalGround.Kind.ROCK || kind == NaturalGround.Kind.SOIL;
  }

  // Supports

  /// A mark for each leg. A support that was moved stands at the station that `moved` gives, which
  /// is the one that the summary of its solve names.
  List<SolvedDrawing.Mark> supports(
      Supports.Question question,
      List<SolvedSupport> supports,
      ToIntFunction<SolvedSupport> moved) {
    var shapes = new LegShapes(question.walk(), question.first(), question.last(), question.deck());
    return supports.stream()
        .map(support -> {
          int at =
              support.outcome() == SolvedSupport.MOVED
                  ? moved.applyAsInt(support)
                  : support.planned();
          return mark(question, shapes, at, support);
        })
        .toList();
  }

  private SolvedDrawing.Mark mark(
      Supports.Question question, LegShapes shapes, int at, SolvedSupport support) {
    Position middle = column(question, shapes, at, support);
    return new SolvedDrawing.Mark(
        "support",
        at,
        support.planned(),
        middle.x(),
        middle.z(),
        support.side(),
        support.outcome(),
        support.reason(),
        support.base(),
        support.top());
  }

  /// The column in the middle of a leg at a station, as its shape there has it: of a support that
  /// was left out, the one that it would have had where it was wanted, with the guide over it where
  /// the other supports leave it. The station's own where the line beside the path cannot be laid,
  /// which only a support that was left out can meet.
  private Position column(
      Supports.Question question, LegShapes shapes, int at, SolvedSupport support) {
    Position own = line.stations().get(at);
    Supports.Row row = question.rows().get(support.entry());
    int from = at - line.first() - (row.thick() - 1) / 2;
    try {
      Supports.Row there = row.at(from);
      var place = new LegShapes.Placed(from, row.thick(), there.footingOut());
      List<LegShapes.Shape> legs =
          shapes.of(there.legs(), there.holds(), place, () -> there.top().applyAsLong(at));
      LegShapes.Shape leg = legs.get(support.side() == SolvedSupport.RIGHT ? legs.size() - 1 : 0);
      long across = Math.floorDiv(leg.offsets().from() + leg.offsets().to(), 2);
      return leg.pieces().stream()
          .filter(piece -> piece.across() == across && piece.station() == at - line.first())
          .map(piece -> piece.columns().get(piece.columns().size() / 2))
          .findFirst()
          .orElse(own);
    } catch (Refusal unlaid) {
      return own;
    }
  }

  // Roads and water

  /// The surface of one thing in one column and the blocks that are clear over it.
  record Crossing(long surface, long clear) {
    /// The one with less room, and of two alike the higher surface.
    private Crossing tighter(Crossing other) {
      boolean less = other.clear < clear || other.clear == clear && other.surface > surface;
      return less ? other : this;
    }
  }

  /// The clear heights over roads, in each column that has a block of the structure or of the deck
  /// it carries over one, which is up to the lowest such block, as the check of the clear height
  /// counts it. A road at the height of the line or over it passes the structure another way.
  ///
  /// @param asked the clear height that the solve asked for over a road
  /// @param carried the blocks of the deck that the structure carries along its stretch, none where
  ///   it has its own
  /// @param width how many blocks the structure's deck is wide
  List<SolvedDrawing.Band> roads(
      List<Supports.Below> roads, long asked, Lowered lowered, Set<Position> carried, long width) {
    Map<Position, TreeSet<Long>> blocks = blocks(lowered, carried);
    var bands = new ArrayList<SolvedDrawing.Band>();
    for (Supports.Below road : roads) {
      var under = new TreeMap<Position, Crossing>(COLUMN_ORDER);
      for (Position at : road.cells()) {
        var column = new Position(at.x(), 0, at.z());
        TreeSet<Long> here = blocks.get(column);
        Long over = here == null ? null : here.higher(at.y());
        if (over != null && at.y() < line.stations().get(station.applyAsInt(column)).y()) {
          under.merge(column, new Crossing(at.y(), over - at.y() - 1), Crossing::tighter);
        }
      }
      bands.addAll(bands("road", Optional.of(road.name()), asked, under, width));
    }
    return bands;
  }

  /// The heights of the blocks that the structure sets and of those of the carried deck, by the
  /// column at height 0.
  private static Map<Position, TreeSet<Long>> blocks(Lowered lowered, Set<Position> carried) {
    var blocks = new HashMap<Position, TreeSet<Long>>();
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().isPresent()) {
            add(blocks, at);
          }
        });
    carried.forEach(at -> add(blocks, at));
    return blocks;
  }

  private static void add(Map<Position, TreeSet<Long>> blocks, Position at) {
    var column = new Position(at.x(), 0, at.z());
    blocks.computeIfAbsent(column, _ -> new TreeSet<>()).add(at.y());
  }

  /// The clear heights over the water that shows under the structure.
  ///
  /// @param lowest the blocks that water is looked for under, as the check of the clear height has
  ///   them. A column can be given more than once, and its least room counts
  /// @param asked the clear height that the solve asked for over water
  /// @param width how many blocks the structure's deck is wide
  List<SolvedDrawing.Band> water(List<Position> lowest, long asked, long width) {
    var water = new TreeMap<Position, Crossing>(COLUMN_ORDER);
    for (Position under : lowest) {
      var column = new Position(under.x(), 0, under.z());
      OptionalLong surface = waterSurface(column, under.y());
      if (surface.isPresent()) {
        long y = surface.getAsLong();
        water.merge(column, new Crossing(y, under.y() - y - 1), Crossing::tighter);
      }
    }
    return bands("water", Optional.empty(), asked, water, width);
  }

  /// The water that a column shows from under the structure, at any depth: none where ground or
  /// something built lies over it. A built block that holds water counts where it is the first
  /// block down, as it does for the check.
  private OptionalLong waterSurface(Position column, long low) {
    boolean bare = true;
    for (long y = low - 1; y >= declared.min().y(); y--) {
      Optional<BlockState> block = block(column.x(), y, column.z());
      if (block.isEmpty()) {
        break;
      }
      BlockState there = block.get();
      if (SupportBlocks.AIR.contains(there.block())) {
        continue;
      }
      boolean grown = natural.test(there.block());
      if (SupportBlocks.WATER.contains(there.block())
          || (grown || bare) && SupportBlocks.holdsWater(there)) {
        return OptionalLong.of(y);
      }
      bare = false;
      if (!grown || firm(there)) {
        break;
      }
    }
    return OptionalLong.empty();
  }

  /// A band for each pass of a thing under the structure, from the columns that have it below. A
  /// column in a gap gives none, and the two sides of a gap are never one pass.
  private List<SolvedDrawing.Band> bands(
      String kind, Optional<Name> name, long asked, Map<Position, Crossing> below, long width) {
    // By how many gaps end before the column's station.
    var runs = new TreeMap<Long, Map<Position, Crossing>>();
    below.forEach((column, crossing) -> {
      int at = station.applyAsInt(column);
      if (!gapped(at)) {
        long run = gaps.stream().filter(gap -> gap.to() < at).count();
        runs.computeIfAbsent(run, _ -> new HashMap<>()).put(column, crossing);
      }
    });

    var bands = new ArrayList<SolvedDrawing.Band>();
    for (Map<Position, Crossing> run : runs.values()) {
      for (Pass pass : passes(run, station, width)) {
        Crossing least = pass.least();
        bands.add(
            new SolvedDrawing.Band(
                kind, name, pass.first(), pass.last(), least.surface(), asked, least.clear()));
      }
    }
    return bands;
  }

  /// The stations that one thing below passes under at once, and its column with the least room.
  record Pass(int first, int last, Crossing least) {}

  /// The passes of a thing under the structure, from the columns that have it below. Two columns
  /// are of one group when they touch, at a side or a corner, and their stations are no further
  /// apart than the deck is wide, so that two legs of a path that come near each other stay apart.
  /// Groups whose stations overlap or follow on each other are one pass: a thing between two
  /// crossbeams has columns on both sides that do not touch.
  static List<Pass> passes(
      Map<Position, Crossing> below, ToIntFunction<Position> station, long width) {
    var left = new TreeMap<Position, Crossing>(COLUMN_ORDER);
    left.putAll(below);
    var passes = new ArrayList<Pass>();
    while (!left.isEmpty()) {
      Position start = left.firstKey();
      Crossing least = requireNonNull(left.remove(start));
      int first = station.applyAsInt(start);
      int last = first;
      var open = new ArrayDeque<Position>(List.of(start));
      while (!open.isEmpty()) {
        Position at = open.pop();
        int here = station.applyAsInt(at);
        for (Position next : around(at)) {
          if (left.containsKey(next) && Math.abs(station.applyAsInt(next) - here) <= width) {
            least = least.tighter(requireNonNull(left.remove(next)));
            first = Math.min(first, station.applyAsInt(next));
            last = Math.max(last, station.applyAsInt(next));
            open.push(next);
          }
        }
      }
      passes.add(new Pass(first, last, least));
    }
    return joined(passes);
  }

  private static List<Pass> joined(List<Pass> groups) {
    var joined = new ArrayList<Pass>();
    for (Pass group : groups.stream().sorted(Comparator.comparingInt(Pass::first)).toList()) {
      Pass before = joined.isEmpty() ? null : joined.getLast();
      if (before != null && group.first() <= before.last() + 1) {
        joined.set(
            joined.size() - 1,
            new Pass(
                before.first(),
                Math.max(before.last(), group.last()),
                before.least().tighter(group.least())));
      } else {
        joined.add(group);
      }
    }
    return joined;
  }

  /// The eight columns that touch one.
  private static List<Position> around(Position column) {
    var around = new ArrayList<Position>(8);
    for (long x = -1; x <= 1; x++) {
      for (long z = -1; z <= 1; z++) {
        if (x != 0 || z != 0) {
          around.add(new Position(column.x() + x, column.y(), column.z() + z));
        }
      }
    }
    return around;
  }
}
