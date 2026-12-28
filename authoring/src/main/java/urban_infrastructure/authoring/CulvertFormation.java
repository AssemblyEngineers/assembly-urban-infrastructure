package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.assemblyengine.extension.api.space.Position;

/// The ground a culvert asks of an earthwork that fits it. Each column is held by itself, with a
/// face on all four sides, so that no slope leads from it: at the ground that is there, the top of
/// its own blocks or the two blocks of roof over its barrel, whichever is highest, and under a road
/// that stands on the ground one under the deck. The clear space stays open, and the lining up to
/// the water's level seals.
///
/// Over a column of the channel of a `water_body` the earthwork is asked for an opening, and it
/// puts that water there. Elsewhere it is asked to leave the clear space as the culvert has it.
final class CulvertFormation {
  private static final Formation.Side[] SIDES = {
    Formation.Side.WEST, Formation.Side.EAST, Formation.Side.NORTH, Formation.Side.SOUTH
  };

  /// How far Earthworks' fill slope runs for a block of rise.
  private static final long RUN = 3;

  private final CulvertDesign design;
  private final CulvertPlan plan;
  private final StructureFormation formation;
  private final Map<Position, Long> onGround;
  private final Set<Position> wet;

  private CulvertFormation(CulvertDesign design, CulvertPlan plan, StructureFormation formation) {
    this.design = design;
    this.plan = plan;
    this.formation = formation;
    this.onGround = CulvertRoads.decks(design.onGround());
    this.wet = new HashSet<>(plan.wet());
  }

  static void claim(CulvertDesign design, CulvertPlan plan, StructureFormation formation) {
    var claim = new CulvertFormation(design, plan, formation);
    var tops = new TreeMap<Position, Long>(LockPlan.ORDER);
    // A coping or a footing that reaches in front of a headwall is claimed with the other writes,
    // and asks no ground there: earth up to it would lie in the channel.
    var ends = new CulvertEnds(design.course());
    plan.set().keySet().stream()
        .filter(at -> !ends.past(column(at)))
        .forEach(at -> tops.merge(column(at), at.y(), Math::max));
    plan.columns().values().forEach(at -> tops.merge(at.at(), plan.ceiling(at) + 2, Math::max));
    tops.forEach(claim::hold);
    plan.columns().values().forEach(claim::keep);
    claim.seal();
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  private void hold(Position column, long highest) {
    Long deck = onGround.get(column);
    long top = deck == null ? ground(column, highest) : deck - 1;
    int x = Math.toIntExact(column.x());
    int z = Math.toIntExact(column.z());
    int at = Math.toIntExact(top);
    for (Formation.Side side : SIDES) {
      formation.face(x, z, at, side);
    }
    formation.column(x, z, at, 0);
  }

  /// The height of a column beside a road: the ground or the culvert, and no less than the fill of
  /// the road reaches there.
  private long ground(Position column, long highest) {
    var terrain = CulvertHeadwalls.terrain(design, 0);
    long top = Math.max(highest, terrain.surface(column.x(), column.z()));
    for (Map.Entry<Position, Long> road : onGround.entrySet()) {
      long away =
          Math.max(
              Math.abs(road.getKey().x() - column.x()), Math.abs(road.getKey().z() - column.z()));
      top = Math.max(top, road.getValue() - 1 - (away + RUN - 1) / RUN);
    }
    return top;
  }

  /// The clear space of a column, from the water's level up where the channel is narrower.
  private void keep(CulvertColumn column) {
    long floor = plan.floor(column);
    long level = plan.level(column);
    long ceiling = plan.ceiling(column);
    int x = Math.toIntExact(column.at().x());
    int z = Math.toIntExact(column.at().z());
    boolean channel = wet.contains(column.at(floor + 1));
    boolean dug = design.channel().map(body -> body.water().covers(column.at())).orElse(false);
    if (channel && dug) {
      formation.opening(x, z, Math.toIntExact(floor + 1), Math.toIntExact(ceiling));
    } else {
      long from = channel ? floor + 1 : level + 1;
      formation.keepOpen(x, z, Math.toIntExact(from), Math.toIntExact(ceiling));
    }
  }

  private void seal() {
    var cells = new ArrayList<Position>();
    for (Position at : plan.set().keySet()) {
      int station = CulvertColumn.nearest(design.course().line().stations(), column(at));
      CulvertColumn in = plan.columns().get(column(at));
      long level = plan.water().levels().get(in == null ? station : in.station());
      if (at.y() <= level) {
        cells.add(at);
      }
    }
    var runs = new TreeMap<Position, TreeMap<Long, Long>>(LockPlan.ORDER);
    for (Position at : cells) {
      var column = runs.computeIfAbsent(column(at), _ -> new TreeMap<>());
      Map.Entry<Long, Long> under = column.floorEntry(at.y());
      long from = under != null && under.getValue() == at.y() - 1 ? under.getKey() : at.y();
      column.put(from, at.y());
    }
    runs.forEach((column, run) ->
        run.forEach((from, to) ->
            formation.seal(
                Math.toIntExact(column.x()),
                Math.toIntExact(column.z()),
                Math.toIntExact(from),
                Math.toIntExact(to))));
  }
}
