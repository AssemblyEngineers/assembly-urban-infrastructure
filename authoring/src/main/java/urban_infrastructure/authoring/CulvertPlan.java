package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Culvert;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureMembers;

/// Every cell of a culvert: the clear space of its barrel over the bed of the channel, the lining
/// about it on all four sides, and a headwall at each end.
///
/// @param width the clear width
/// @param height the clear height
/// @param water the water that the culvert carries
/// @param columns the columns of the clear space
/// @param set the cells that are given a block
/// @param open the clear space
/// @param wet the cells of the clear space that are under the water's level
/// @param kept the cells of the clear space whose water stays as it stands
/// @param emptied the cells of the clear space that are cleared, or are empty already
record CulvertPlan(
    long width,
    long height,
    CulvertWater water,
    Map<Position, CulvertColumn> columns,
    Map<Position, Part> set,
    List<Position> open,
    List<Position> wet,
    List<Position> kept,
    List<Position> emptied) {
  private static final long MOST_WIDE = 64;
  private static final long MOST_HIGH = 32;

  /// What the clear space is sorted into as it is laid.
  private static final class Space {
    final List<Position> open = new ArrayList<>();
    final List<Position> wet = new ArrayList<>();
    final List<Position> kept = new ArrayList<>();
    final List<Position> emptied = new ArrayList<>();
    final Map<Position, Part> benches = new LinkedHashMap<>();
  }

  long floor(CulvertColumn column) {
    return water.floors().get(column.station());
  }

  long level(CulvertColumn column) {
    return water.levels().get(column.station());
  }

  /// The highest clear cell of a column.
  long ceiling(CulvertColumn column) {
    return floor(column) + height;
  }

  static CulvertPlan lay(CulvertDesign design) {
    CulvertWater water = CulvertWater.read(design);
    requireFall(design, water.floors());
    long width = width(design, water);
    long height = height(design, water.deepest());
    var columns = joined(design.course().line(), band(design, width));
    var space = new Space();
    var plan =
        new CulvertPlan(
            width,
            height,
            water,
            columns,
            new TreeMap<>(LockPlan.ORDER),
            space.open,
            space.wet,
            space.kept,
            space.emptied);
    columns.values().forEach(column -> plan.clear(design, column, space));
    CulvertHeadwalls.lay(design, plan, space.open);
    plan.line(design);
    plan.set.putAll(space.benches);
    CulvertRoads.require(design, plan);
    return plan;
  }

  private static long width(CulvertDesign design, CulvertWater water) {
    CulvertDesign.Size size = design.size();
    long channel = water.width();
    long needed = Math.max(water.needed(), channel);
    if (size.width().isPresent() && size.width().getAsLong() < needed) {
      String why =
          size.width().getAsLong() < channel
              ? "its channel is " + channel + " wide"
              : "its channel is "
                  + channel
                  + " wide and runs beside the middle of the path, so the barrel needs "
                  + needed;
      throw design.refuse(
          Culvert.CLEAR_WIDTH.name(),
          "The clear_width of "
              + design.name()
              + " is "
              + size.width().getAsLong()
              + " and "
              + why
              + ". Write "
              + needed
              + " or more, or leave clear_width out.");
    }
    long width = Math.max(size.leastWidth(), needed);
    if (width > MOST_WIDE) {
      throw design.refuse(
          StructureMembers.PATH.name(),
          "The channel of "
              + design.name()
              + " needs a barrel "
              + width
              + " wide, and a culvert is at most "
              + MOST_WIDE
              + ".");
    }
    return width;
  }

  /// The clear height: the water and a block of air over it, which is 2 at least.
  private static long height(CulvertDesign design, long depth) {
    CulvertDesign.Size size = design.size();
    long needed = Math.max(depth + 1, 2);
    if (size.height().isPresent() && size.height().getAsLong() < needed) {
      throw design.refuse(
          Culvert.CLEAR_HEIGHT.name(),
          "The clear_height of "
              + design.name()
              + " is "
              + size.height().getAsLong()
              + ". Its water is "
              + Math.max(depth, 1)
              + " deep, and a barrel holds that and a block of air over it, so it needs "
              + needed
              + " or more.");
    }
    long height = Math.max(size.leastHeight(), needed);
    if (height > MOST_HIGH) {
      throw design.refuse(
          StructureMembers.PATH.name(),
          "The water of "
              + design.name()
              + " is "
              + depth
              + " deep, and a barrel is at most "
              + MOST_HIGH
              + " high.");
    }
    return height;
  }

  /// Refuses a bed that drops by more than a block from one station to the next, or that rises
  /// along the flow.
  private static void requireFall(CulvertDesign design, List<Long> floors) {
    long fall = floors.getFirst() - floors.getLast();
    long flow = Long.signum(fall);
    List<Position> stations = design.course().line().stations();
    for (int i = 1; i < floors.size(); i++) {
      long step = floors.get(i) - floors.get(i - 1);
      if (step == 0) {
        continue;
      }
      Position at = stations.get(i);
      String where = " at X " + at.x() + ", Z " + at.z() + ".";
      if (Math.abs(step) > 1) {
        throw design.refuse(
            StructureMembers.PATH.name(),
            "The bed under "
                + design.name()
                + " changes by "
                + Math.abs(step)
                + " blocks in one step"
                + where
                + " A culvert follows a bed that falls a block at a time.");
      }
      if (flow == 0 || Long.signum(step) == flow) {
        throw design.refuse(
            StructureMembers.PATH.name(),
            "The bed under "
                + design.name()
                + " rises along the flow"
                + where
                + " Water would stand behind it. Dig the channel so that its bed only falls.");
      }
    }
  }

  private static Map<Position, CulvertColumn> band(CulvertDesign design, long width) {
    try {
      return design.course().band(width);
    } catch (IllegalArgumentException _) {
      throw design.refuse(
          StructureMembers.PATH.name(),
          "The path of "
              + design.name()
              + " bends too sharply for a barrel "
              + width
              + " wide. Make its bends wider.");
    }
  }

  /// The band with a column added wherever two of its columns meet at a corner only, so that water
  /// passes from each to the next.
  private static Map<Position, CulvertColumn> joined(
      StructureLine line, Map<Position, CulvertColumn> band) {
    var columns = new LinkedHashMap<>(band);
    for (CulvertColumn column : band.values()) {
      for (int side : new int[] {-1, 1}) {
        Position at = column.at();
        var corner = new Position(at.x() + 1, 0, at.z() + side);
        var beside = new Position(at.x() + 1, 0, at.z());
        var across = new Position(at.x(), 0, at.z() + side);
        if (band.containsKey(corner)
            && !columns.containsKey(beside)
            && !columns.containsKey(across)) {
          int station = CulvertColumn.nearest(line.stations(), beside);
          columns.put(beside, new CulvertColumn(beside, station, column.across()));
        }
      }
    }
    return columns;
  }

  /// Sorts the clear space of a column. Water that stands there stays. A column beside the channel
  /// is built up to the water's level, so that the water keeps the channel's width.
  private void clear(CulvertDesign design, CulvertColumn column, Space space) {
    long floor = floor(column);
    long level = level(column);
    boolean channel =
        column.across() >= water.first() && column.across() <= water.last()
            || CulvertWater.holds(design, column.at(level))
            || CulvertWater.holds(design, column.at(floor + 1));
    boolean dug = design.channel().map(body -> body.water().covers(column.at())).orElse(false);
    for (long y = floor + 1; y <= floor + height; y++) {
      Position at = column.at(y);
      if (y <= level && !channel) {
        space.benches.put(at, design.wall());
        continue;
      }
      space.open.add(at);
      if (y <= level) {
        space.wet.add(at);
      }
      if (CulvertWater.holds(design, at)) {
        space.kept.add(at);
      } else if (y > level || !dug) {
        space.emptied.add(at);
      }
    }
  }

  /// Lays the floor, the roof and the walls. No wall stands past either end, where the water goes
  /// on.
  private void line(CulvertDesign design) {
    var past = new CulvertEnds(design.course());
    for (CulvertColumn column : columns.values()) {
      long floor = floor(column);
      set.put(column.at(floor), design.invert());
      set.put(column.at(floor + height + 1), design.wall());
      Position at = column.at();
      for (Position beside :
          List.of(
              new Position(at.x() - 1, 0, at.z()),
              new Position(at.x() + 1, 0, at.z()),
              new Position(at.x(), 0, at.z() - 1),
              new Position(at.x(), 0, at.z() + 1))) {
        CulvertColumn next = columns.get(beside);
        if (next != null) {
          face(design, beside, floor, floor(next));
          continue;
        }
        if (past.past(beside)) {
          continue;
        }
        for (long y = floor; y <= floor + height + 1; y++) {
          set.put(new Position(beside.x(), y, beside.z()), design.wall());
        }
      }
    }
  }

  /// Lines the face of the bed that a step leaves open beside a column, under the floor of the
  /// column that stands higher.
  private void face(CulvertDesign design, Position column, long low, long high) {
    for (long y = low + 1; y < high; y++) {
      set.put(new Position(column.x(), y, column.z()), design.invert());
    }
  }

  List<SolvedCell> solved() {
    var solved = new ArrayList<SolvedCell>();
    set.forEach((at, part) -> solved.add(new SolvedCell(at, null, part)));
    return solved;
  }

  /// The box that holds every cell of the culvert.
  Box declared(CulvertDesign design) {
    var cells = new TreeSet<Position>(LockPlan.ORDER);
    cells.addAll(set.keySet());
    cells.addAll(open);
    Box box = StructureBlocks.around(List.copyOf(cells));
    Box site = design.problem().bounds();
    return new Box(
        new Position(
            box.min().x(), Math.max(site.min().y(), StructureBlocks.WORLD_BOTTOM), box.min().z()),
        new Position(box.max().x(), site.max().y(), box.max().z()));
  }
}
