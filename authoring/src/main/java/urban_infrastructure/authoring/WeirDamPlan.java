package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;
import urban_infrastructure.Solved;
import urban_infrastructure.StructureMembers;

/// The blocks of a weir that is the spillway of a dam.
///
/// The dam leaves its opening from its water level up, so its own blocks under that are the sill,
/// and its thickness the length of the crest. The water falls down the dam's lower face into the
/// pool, over the steps that the dam's batter makes, and the weir sets the walls that stand on that
/// face. All of it comes from the two designs, so the weir can be solved before the dam or after
/// it.
///
/// `u` runs from the dam's upper face at 0 toward the lower water, and `v` across the opening.
final class WeirDamPlan {
  /// The longest crest that water gets over. The game's water runs 7 blocks from a source, and at
  /// its last it goes no further, not even down.
  static final long CREST = 6;

  /// No dam block at all, for a column past a face with no batter.
  private static final long NONE = Long.MIN_VALUE;

  private final WeirDesign design;
  private final WeirDam dam;
  private final Spillway spillway;
  private final WeirLaid laid = new WeirLaid();

  /// The way of `u` along the path's coordinate, 1 or -1.
  private final long ahead;

  /// The coordinate along the path of the dam's upper face at its top.
  private final long face;

  private final long thick;
  private final long level;
  private final long lower;
  private final Ratio down;
  private final Ratio up;
  private long before;

  private WeirDamPlan(WeirDesign design) {
    this.design = design;
    this.dam = design.dam().orElseThrow();
    this.spillway = dam.spillway();
    Position from = design.ends().from();
    Position to = design.ends().to();
    this.ahead = Long.signum(along(to) - along(from));
    this.thick = dam.type().thick();
    this.level = dam.level();
    this.lower = design.ends().lower().level();
    Spillway.Crossing crossing = dam.crossing();
    boolean front = crossing.right() == ahead;
    this.face = front ? crossing.line() - (thick - 1) * ahead : crossing.line();
    this.down = front ? dam.type().batter() : dam.type().batterBack();
    this.up = front ? dam.type().batterBack() : dam.type().batter();
  }

  private long along(Position at) {
    return spillway.alongX() ? at.x() : at.z();
  }

  private Position column(long u, long v) {
    return spillway.column(face + u * ahead, spillway.first() + v);
  }

  /// @throws earthworks.authoring.Refusal where the crest would be longer than water runs, or the
  ///   upper water does not reach it or the lower water the foot of the face
  static WeirLaid lay(WeirDesign design) {
    var plan = new WeirDamPlan(design);
    plan.drop();
    plan.told();
    return plan.laid;
  }

  private void drop() {
    long after = flat(down);
    before = flat(up);
    // A step of the batter with the upper water beside it is under that water, and no crest.
    while (before > 0 && wetBeside(-before)) {
      before--;
    }
    long length = thick + after + before;
    if (length > CREST) {
      throw design.refuse(
          StructureMembers.PATH.name(),
          "The crest of "
              + design.name()
              + " over the dam would be "
              + length
              + " blocks long, and water gets over "
              + CREST
              + " at the most. Make the dam thinner, or its water_level closer to its top.");
    }
    // The dam's coping reaches past its faces, and nothing of it may stand over the crest.
    long over = dam.type().coping().isPresent() ? dam.type().copingOut() : 0;
    for (long u = -Math.max(flat(up), over); u < thick + after; u++) {
      for (long v = 0; v < spillway.width(); v++) {
        opening(u, v);
      }
    }
    long k = 1;
    while (true) {
      boolean pool = bed(k) < lower;
      long u = thick - 1 + k;
      if (k > after) {
        for (long v = 0; v < spillway.width(); v++) {
          fall(u, v, k, pool);
        }
      }
      walls(u, k);
      if (pool) {
        break;
      }
      k++;
    }
    requireFed();
    requirePool(thick - 1 + k);
    requireClearLanding(k);
    laid.landing = k;
  }

  /// The highest block of the dam `out` columns past its top on one side, its coping not counted.
  private long height(long out, Ratio batter) {
    return batter.compareTo(Ratio.ZERO) == 0 ? NONE : WallLayout.under(dam.top(), out, batter);
  }

  /// The top block that water runs on or lands on in the dam's column `k` past its top, on the
  /// lower side: no higher than the sill.
  private long bed(long k) {
    return k == 0 ? level - 1 : Math.min(height(k, down), level - 1);
  }

  /// The columns past the dam's top on one side whose blocks reach the sill, which make the crest
  /// that much longer.
  private long flat(Ratio batter) {
    long flat = 0;
    while (flat <= CREST && height(flat + 1, batter) >= level - 1) {
      flat++;
    }
    return flat;
  }

  private void opening(long u, long v) {
    Position column = column(u, v);
    long surface = design.terrain().standing(column.x(), column.z());
    // Before the crest only the dam's coping and the steps of its batter reach, and the water under
    // the one and over the other is the lake's.
    boolean lake = u < -before && design.ends().upper().holds(design.world(), at(column, level));
    laid.empty(column, lake ? level + 1 : level, Math.max(dam.top() + 2, surface));
    boolean crest = u >= -before && u < thick + flat(down);
    if (crest) {
      laid.water(column, level, level);
      laid.crest.add(at(column, level));
    }
  }

  /// Whether the upper water stands at the dam's level past either side of the opening.
  private boolean wetBeside(long u) {
    return design.ends().upper().holds(design.world(), at(column(u, -1), level))
        || design.ends().upper().holds(design.world(), at(column(u, spillway.width()), level));
  }

  private void fall(long u, long v, long k, boolean pool) {
    Position column = column(u, v);
    long floor = pool ? lower : bed(k);
    long from = bed(k - 1) + 1;
    laid.water(column, floor + 1, from);
    long surface = design.terrain().standing(column.x(), column.z());
    laid.empty(column, floor + 1, Math.max(design.top(), surface));
  }

  /// The walls on the face beside the opening, from the dam's own blocks or the pool's surface up
  /// to a margin over the water there.
  private void walls(long u, long k) {
    long thickness = design.type().thick();
    for (long v = -thickness; v < spillway.width() + thickness; v++) {
      if (v >= 0 && v < spillway.width()) {
        continue;
      }
      Position column = column(u, v);
      long own = height(k, down);
      long bottom = Math.max(own == NONE ? lower + 1 : own + 1, lower + 1);
      long top = bed(k - 1) + 1 + design.type().margin();
      // The dam's own coping is the top of the wall where it reaches.
      if (dam.type().coping().isPresent() && k <= dam.type().copingOut()) {
        top = Math.min(top, dam.top());
      }
      laid.solid(column, bottom, top, design.parts().wall(), design.parts().coping());
    }
  }

  private void requireFed() {
    boolean fed = false;
    boolean arrives = false;
    for (long v = 0; v < spillway.width(); v++) {
      Position at = at(column(-before - 1, v), level);
      boolean wet = design.ends().upper().holds(design.world(), at);
      // A lower level than the dam holds leaves the crest dry, which is no damage.
      fed |= wet || design.ends().upper().body().isEmpty();
      if (wet) {
        laid.upstream.add(at);
      }
      arrives |= StructureWater.runsOn(design.world(), at);
    }
    // The world's water may stand lower than the dam holds, or end short of its face. Stopping
    // would lock a spillway whose lake dries out later, so the summary says it.
    if (!arrives && design.ends().upper().body().isEmpty()) {
      laid.dry = at(column(-before - 1, 0), level);
    }
    if (!fed) {
      throw design.refuse(
          StructureMembers.PATH.name(),
          "The upper water of "
              + design.name()
              + " does not reach the dam at its opening, at "
              + StructureBlocks.told(at(column(-before - 1, 0), level))
              + ". Draw the water_body up to the dam's face.");
    }
  }

  private void requirePool(long u) {
    for (long v = 0; v < spillway.width(); v++) {
      Position at = at(column(u, v), lower);
      if (!design.ends().lower().holds(design.world(), at)) {
        throw design.refuse(
            StructureMembers.PATH.name(),
            "The water that "
                + design.name()
                + " lets over comes to the foot of the dam at "
                + StructureBlocks.told(at)
                + ", where no water stands. It needs a pool there: draw the lower water up to the"
                + " dam's face, as wide as the weir.");
      }
    }
  }

  /// The landing is read from the pool's design, but the dam's footing stands on the ground of the
  /// world. Where the pool is still to be dug, the courses past the foot or the ground held over
  /// them can stand in the place of its water, even level with it, so the fall runs sideways.
  private void requireClearLanding(long landing) {
    TypeSpec.Wall wall = dam.type();
    var pool = design.ends().lower().body();
    if (pool.isEmpty() || wall.footing().isEmpty() || wall.footingOut() == 0) {
      return;
    }
    var body = pool.get();
    for (long v = 0; v < spillway.width(); v++) {
      long foot = foot(v);
      long floor = bearing(foot, v, dam.top() - wall.leastCourses());
      boolean held = !dam.facesBack() || dam.crossing().right() != ahead;
      for (long k = foot + 1; k <= foot + wall.footingOut(); k++) {
        long base = bearing(k, v, floor);
        if (base == NONE) {
          continue;
        }
        long top = Math.min(dam.top(), base + wall.footingDeep());
        Position toe = column(thick - 1 + k, v);
        if (body.covers(toe) && (top >= lower || held && groundAtWater(toe))) {
          throw blocked(body, toe);
        }
        if (k == foot + 1) {
          requireClearJoin(body, landing, foot, v, top, held);
        }
      }
    }
    requireClearBuiltLanding(body, landing);
  }

  /// The first course joins every step of the batter above its bearing, even if the toe is past the
  /// pool. Check the steps from the landing to the foot, including the ground held over them.
  private void requireClearJoin(
      WaterAt.Body pool, long landing, long foot, long v, long top, boolean held) {
    for (long k = landing; k <= foot; k++) {
      Position step = column(thick - 1 + k, v);
      if (pool.covers(step) && (top >= lower || held && groundAtWater(step))) {
        throw blocked(pool, step);
      }
    }
  }

  /// A dam already built can hide its own ground. Ask who built the blocks at the pool's surface
  /// beyond the batter, where a footing of the existing dam still stands in the way.
  private void requireClearBuiltLanding(WaterAt.Body pool, long landing) {
    var occupied = new ArrayList<Position>();
    for (long k = landing; k <= landing + dam.type().footingOut(); k++) {
      for (long v = 0; v < spillway.width(); v++) {
        Position column = column(thick - 1 + k, v);
        // Where the dam keeps under this pool, its next solve takes such a footing down.
        if (pool.covers(column) && !design.terrain().toBeDug(column.x(), column.z())) {
          occupied.add(at(column, lower));
        }
      }
    }
    if (occupied.isEmpty()) {
      return;
    }
    design
        .problem()
        .builders(occupied)
        .forEach((cell, builder) -> {
          if (builder.element().equals(dam.name())) {
            throw blocked(pool, cell);
          }
        });
  }

  /// A block over the pool, such as one under a plant, need not be ground at the water level.
  private boolean groundAtWater(Position column) {
    return !design.terrain().toBeDug(column.x(), column.z())
        && design.terrain().solid(at(column, lower));
  }

  private Refusal blocked(WaterAt.Body pool, Position column) {
    // Where the dam keeps under this pool, only the course joined from beyond it is left in the
    // way.
    String change =
        design.terrain().toBeDug(column.x(), column.z())
            ? ". Past that water body the footing bears higher than its bed and joins back into it."
                + " Draw the water body "
                + pool.name().text()
                + " out past the footing of "
                + dam.name().text()
                + "."
            : ". Dig the pool first, apply that plan, then solve the dam and its spillway.";
    return design.refuse(
        StructureMembers.PATH.name(),
        "The footing of "
            + dam.name().text()
            + " would keep water out of "
            + pool.name().text()
            + " at "
            + StructureBlocks.told(at(column, lower))
            + change);
  }

  /// Along the straight crossing, the batter reaches as far as its last step above bearing, as in
  /// [WallLayout]. The footing widens that step, or the face itself where the batter is absent.
  private long foot(long v) {
    long floor = dam.top() - dam.type().leastCourses();
    long out = 0;
    while (out < Solved.MAX_OFFSET && down.compareTo(Ratio.ZERO) > 0) {
      long next = bearing(out + 1, v, floor);
      if (next == NONE || height(out + 1, down) <= next) {
        break;
      }
      out++;
    }
    return out;
  }

  /// The bearing under a column of the dam, no higher than one block under the ground it holds.
  private long bearing(long k, long v, long floor) {
    Position column = column(thick - 1 + k, v);
    var ground = design.terrain();
    long surface = ground.surface(column.x(), column.z());
    return ground
        .bearing(column.x(), column.z(), dam.type().bearing(), Math.min(floor, surface - 1))
        .orElse(NONE);
  }

  /// Whether the dam fills a cell once it is built.
  private boolean filled(Position at) {
    long u = (along(at) - face) * ahead;
    long top = dam.top();
    if (at.y() >= level && spillway.takes(at)) {
      return false;
    }
    long over = dam.type().coping().isPresent() ? dam.type().copingOut() : -1;
    long out = u < 0 ? -u : u - (thick - 1);
    if (dam.type().coping().isPresent() && at.y() == top + 1) {
      return u >= -over && u < thick + over;
    }
    if (u >= 0 && u < thick) {
      return at.y() <= top;
    }
    return at.y() <= height(out, u < 0 ? up : down);
  }

  private static Position at(Position column, long y) {
    return new Position(column.x(), y, column.z());
  }

  private void told() {
    Position from = design.ends().from();
    Position to = design.ends().to();
    long sill = level - 1;
    laid.forward = heading();
    laid.corners =
        List.of(new Position(from.x(), sill, from.z()), new Position(to.x(), sill, to.z()));
    laid.top = design.top();
    laid.width = spillway.width();
    laid.crestLength = thick + before + flat(down);
    laid.depth = lower - 64;
    laid.dam = this::filled;
    long thickness = design.type().thick();
    long last = thick + laid.landing;
    for (long u = -flat(up) - 2; u <= last; u++) {
      for (long v = -thickness - 2; v < spillway.width() + thickness + 2; v++) {
        Position column = column(u, v);
        laid.around.add(column);
        if (u >= thick + flat(down)) {
          laid.downstream.add(column);
        }
      }
    }
  }

  private Side heading() {
    if (spillway.alongX()) {
      return ahead > 0 ? Side.EAST : Side.WEST;
    }
    return ahead > 0 ? Side.SOUTH : Side.NORTH;
  }
}
