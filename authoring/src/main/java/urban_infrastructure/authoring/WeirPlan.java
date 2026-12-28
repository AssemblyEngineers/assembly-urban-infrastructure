package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.check.Tight;

/// The blocks of a weir between two waters, over its ground.
///
/// `u` runs from the upper water to the lower one, as for a lock. The sill is the first rows, one
/// block under the upper surface. The water falls at the row after it. Where the lower water starts
/// further on, a floor leads to it at the lower level, or steps down to it where it is longer than
/// water runs. Side walls go down to bearing where they stand on ground, and no lower than the
/// lower surface where they stand in its water. A head wall runs out from the crest until the upper
/// water cannot get past its end.
final class WeirPlan {
  /// The blocks that water runs past the last edge it went over.
  static final long RUN = 7;

  /// How far past the weir's own columns, to each side, the check follows the upper water.
  private static final int AROUND = 4;

  /// The columns of one row that water is sure to be in, counted toward the side that the weir
  /// steps to. Water goes straight on where it can, and steps aside only at a wall.
  private record Wet(long least, long most) {
    /// Those of a row further on, whose first column is `edge`: what is behind it has stepped
    /// aside.
    Wet ahead(long edge) {
      return new Wet(Math.max(least, edge), Math.max(most, edge));
    }

    /// The steps aside that it takes to get into such a row.
    long aside(long edge) {
      return Math.max(0, edge - most);
    }
  }

  private final WeirDesign design;
  private final WeirLaid laid = new WeirLaid();
  private final LockShape shape;
  private final long crest;
  private final long upper;
  private final long lower;
  private final Tight tight;

  /// The leftmost and rightmost `v` of a column of the weir.
  private long leftmost;

  private long rightmost;

  private WeirPlan(WeirDesign design) {
    this.design = design;
    WeirEnds ends = design.ends();
    this.shape =
        LockShape.between(
            ends.from(), ends.to(), design.type().clearWidth(), design.type().thick(), 1);
    this.crest = design.type().crest();
    this.upper = ends.upper().level();
    this.lower = ends.lower().level();
    this.tight = tight(design);
  }

  /// What holds water of the ground beside a weir: a whole block that stands, and natural ground
  /// that falls and rests on something. The check asks the same of the cells the weir leaves alone.
  static Tight tight(WeirDesign design) {
    NaturalGround natural = NaturalGround.read(design.problem());
    return new Tight(
        WallSealBlocks::seals,
        state -> {
          NaturalGround.Kind kind = natural.kindOf(state);
          return WallSealBlocks.falls(state)
              && (kind == NaturalGround.Kind.SOIL || kind == NaturalGround.Kind.ROCK);
        },
        WallSeal::bears);
  }

  /// @throws Refusal where the fall has no lower water to end in, the floor to it would be longer
  ///   than water runs, the upper water does not reach the crest, nothing bears under a column or
  ///   the head wall cannot be tied in
  static WeirLaid lay(WeirDesign design) {
    var plan = new WeirPlan(design);
    plan.drop();
    plan.head();
    plan.requireFed();
    plan.told();
    return plan.laid;
  }

  private void drop() {
    long foot = foot();
    boolean everywhere = true;
    for (long v = shape.left(foot); v <= shape.right(foot); v++) {
      everywhere &= pooled(foot, v);
    }
    // Where part of the fall's own row has no water, its floor needs a row ahead for a wall.
    long end = everywhere ? foot : Math.max(foot, crest + 1);
    List<Long> floors = floors(foot);
    long rows = Math.max(end, crest + 1);
    for (long u = 0; u < rows; u++) {
      for (long v = shape.left(u); v <= shape.right(u); v++) {
        if (u < crest) {
          sill(u, v);
        } else if (u < foot) {
          fall(u, v, floor(floors, u), true);
        } else {
          fall(u, v, lower, !pooled(u, v));
        }
      }
      walls(u);
    }
    if (rows == end) {
      crossWall(end);
    }
  }

  /// Closes the row past the last one where no lower water takes what comes to it: at its own lanes
  /// and, where a slant steps aside there, at those of the row before.
  private void crossWall(long end) {
    long from = Math.min(shape.left(end - 1), shape.left(end));
    long to = Math.max(shape.right(end - 1), shape.right(end));
    for (long v = from; v <= to; v++) {
      if (!pooled(end, v)) {
        wall(end, v);
      } else if (design.ends().lower().body().isPresent()
          && v >= shape.left(end - 1)
          && v <= shape.right(end - 1)) {
        // Water runs one block past the floor, over the first source of the lower channel.
        Position column = shape.column(end, v);
        laid.outlet.add(at(column, lower + 1));
        laid.empty(column, lower + 1, lower + 1);
      }
    }
  }

  /// The first row at or past the foot of the fall that the lower water reaches.
  private long foot() {
    for (long u = crest; u <= shape.length() + 1; u++) {
      for (long v = shape.left(u); v <= shape.right(u); v++) {
        if (pooled(u, v)) {
          return u;
        }
      }
    }
    throw design.refuse(
        StructureMembers.PATH.name(),
        "The lower water of "
            + design.name()
            + " does not lie ahead of its crest: no column from the fall to the second point holds"
            + " it. Take the second point into the lower water, or name it in lower.");
  }

  /// Whether the lower water has its surface in a column.
  private boolean pooled(long u, long v) {
    return design.ends().lower().holds(design.world(), at(shape.column(u, v), lower));
  }

  /// The height of the floor's top block in each row from the fall to the lower water: at the lower
  /// level, or in steps of one block down to it where one floor would be longer than water runs.
  private List<Long> floors(long foot) {
    long drop = upper - lower;
    long length = foot - crest;
    var treads = new ArrayList<Long>();
    if (drop == 1) {
      // The sill is at the lower level, so there is no edge to start the run again.
      long way = toPool(fed(), -1, foot);
      if (way > RUN) {
        throw unreached(foot, way);
      }
      treads.add(length);
    } else {
      treads.addAll(treads(fed().ahead(trailing(crest)), foot));
    }
    var floors = new ArrayList<Long>();
    int steps = treads.size();
    for (int step = 0; step < steps; step++) {
      for (long i = 0; i < treads.get(step); i++) {
        floors.add(lower + steps - 1 - step);
      }
    }
    laid.landing = length;
    laid.steps = steps > 1 ? steps : 0;
    return floors;
  }

  /// The rows of each step from the fall to the lower water. Water runs [#RUN] blocks from where it
  /// falls, and each step aside takes one of them as each row does. The steps are as few as will
  /// do, and alike in length where that leaves each of them short enough.
  private List<Long> treads(Wet fall, long foot) {
    long room = upper - lower - 1;
    var longest = new ArrayList<Long>();
    Wet wet = fall;
    long from = crest;
    while (toPool(wet, from, foot) > RUN) {
      long to = foot - 1;
      while (to > from && way(wet, from, to) > RUN) {
        to--;
      }
      if (to <= from || longest.size() + 1 >= room) {
        throw tooFar(foot, toPool(fall, crest, foot));
      }
      longest.add(to - from);
      wet = wet.ahead(trailing(to));
      from = to;
    }
    longest.add(foot - from);
    List<Long> alike = alike(foot - crest, longest.size());
    return runs(fall, alike, foot) ? alike : longest;
  }

  private static List<Long> alike(long length, long steps) {
    var treads = new ArrayList<Long>();
    for (long step = 0; step < steps; step++) {
      treads.add(length / steps + (step < length % steps ? 1 : 0));
    }
    return treads;
  }

  /// Whether water gets from the fall to the lower water over steps of these lengths.
  private boolean runs(Wet fall, List<Long> treads, long foot) {
    Wet wet = fall;
    long from = crest;
    for (int step = 0; step < treads.size() - 1; step++) {
      long to = from + treads.get(step);
      if (way(wet, from, to) > RUN) {
        return false;
      }
      wet = wet.ahead(trailing(to));
      from = to;
    }
    return toPool(wet, from, foot) <= RUN;
  }

  /// The blocks that water runs from a row to a later one.
  private long way(Wet wet, long from, long to) {
    return to - from + wet.aside(trailing(to));
  }

  /// The blocks that water runs from a row to a column of the lower water in the foot's row.
  private long toPool(Wet wet, long from, long foot) {
    Wet there = wet.ahead(trailing(foot));
    long nearest = Long.MAX_VALUE;
    for (long v = shape.left(foot); v <= shape.right(foot); v++) {
      if (pooled(foot, v)) {
        long column = side() * v;
        nearest =
            Math.min(nearest, Math.max(0, Math.max(column - there.most, there.least - column)));
      }
    }
    return way(wet, from, foot) + nearest;
  }

  /// Which way the weir steps: to the right, as a straight one is counted too, or to the left.
  private long side() {
    return shape.aside() < 0 ? -1 : 1;
  }

  /// The first column of a row, counted toward the side that the weir steps to.
  private long trailing(long u) {
    return side() < 0 ? -shape.right(u) : shape.left(u);
  }

  /// The columns just behind the crest in which the upper water stands, the whole first row where
  /// none does: [#requireFed] then refuses.
  private Wet fed() {
    long least = Long.MAX_VALUE;
    long most = Long.MIN_VALUE;
    for (long v = shape.left(0); v <= shape.right(0); v++) {
      if (design.ends().upper().holds(design.world(), at(shape.column(-1, v), upper))) {
        least = Math.min(least, side() * v);
        most = Math.max(most, side() * v);
      }
    }
    if (least > most) {
      return new Wet(trailing(0), side() < 0 ? -shape.left(0) : shape.right(0));
    }
    return new Wet(least, most);
  }

  private Refusal unreached(long foot, long way) {
    long aside = way - foot - 1;
    return tooLong(
        "The lower water of "
            + design.name()
            + " is 1 block under the upper one, so the water runs from the upper water to the lower"
            + " without a fall. Water runs "
            + RUN
            + " blocks from the upper water, and the way to the lower one is "
            + way
            + " blocks"
            + (aside > 0 ? ", " + aside + " of them to the side" : "")
            + ". Draw the lower water closer, or give it a lower level.");
  }

  private Refusal tooFar(long foot, long way) {
    long drop = upper - lower;
    long length = foot - crest;
    long aside = way - length;
    String starts =
        "The lower water of "
            + design.name()
            + " starts "
            + length
            + " blocks past the fall"
            + (aside > 0 ? " and " + aside + " to the side" : "")
            + ". Water runs "
            + RUN
            + " blocks past an edge"
            + (aside > 0 ? ", one of them for each step aside" : "")
            + ", and ";
    return tooLong(
        starts
            + "a drop of "
            + drop
            + " has room for "
            + (drop - 1)
            + (drop == 2 ? " step" : " steps")
            + (aside > 0 ? ", which do not reach that far" : ", which reach " + RUN * (drop - 1))
            + ". Draw the lower water closer to the crest"
            + (aside > 0 ? " or straighter ahead of it" : "")
            + ", or give it a lower level.");
  }

  private Refusal tooLong(String reason) {
    return design.refuse(StructureMembers.PATH.name(), reason);
  }

  private long floor(List<Long> floors, long u) {
    return floors.get((int) (u - crest));
  }

  private void sill(long u, long v) {
    Position column = shape.column(u, v);
    reaches(v);
    long sill = upper - 1;
    long bottom = bearing(column);
    laid.solid(column, bottom, sill, design.parts().wall(), design.parts().sill());
    laid.held.put(column, sill);
    laid.sealed.put(column, new WeirLaid.Run(bottom, sill));
    laid.empty(column, upper, Math.max(design.top(), surface(column)));
    laid.water(column, upper, upper);
    laid.crest.add(at(column, upper));
  }

  /// A column of the fall or of the floor past it, whose floor, where it has one, is at `floor`.
  private void fall(long u, long v, long floor, boolean built) {
    Position column = shape.column(u, v);
    reaches(v);
    if (built) {
      long bottom = bearing(column);
      laid.solid(column, bottom, floor, design.parts().wall(), design.parts().floor());
      laid.held.put(column, floor);
      laid.sealed.put(column, new WeirLaid.Run(bottom, floor));
    }
    // The water comes down to this row from the floor of the row before, or from the sill.
    long from = u == crest ? upper : above(u);
    laid.water(column, floor + 1, from);
    laid.empty(column, floor + 1, Math.max(design.top(), surface(column)));
  }

  /// The highest cell that water is in over the floor of the row before a row past the fall.
  private long above(long u) {
    Position before = shape.column(u - 1, shape.middle(u - 1));
    WeirLaid.Run run = laid.solid.get(before);
    return (run == null ? lower : run.top()) + 1;
  }

  private void walls(long u) {
    for (long v = shape.wallLeft(u); v <= shape.wallRight(u); v++) {
      if (v < shape.left(u) || v > shape.right(u)) {
        wall(u, v);
      }
    }
  }

  private void wall(long u, long v) {
    Position column = shape.column(u, v);
    reaches(v);
    if (laid.solid.containsKey(column)) {
      return;
    }
    // In the lower water a wall starts at the surface, which holds up nothing it needs.
    boolean stands = !pooled(u, v);
    long bottom = stands ? bearing(column) : lower + 1;
    long top = design.top();
    laid.solid(column, bottom, top, design.parts().wall(), design.parts().coping());
    if (stands) {
      laid.held.put(column, Math.max(top, surface(column)));
    }
    laid.sealed.put(column, new WeirLaid.Run(bottom, Math.min(top, upper)));
  }

  private void reaches(long v) {
    leftmost = Math.min(leftmost, v);
    rightmost = Math.max(rightmost, v);
  }

  /// Takes the head wall on each side out until the upper water cannot get past its end.
  private void head() {
    WeirEnds.Water water = design.ends().upper();
    var run =
        new HeadWall.Run(
            0,
            1,
            Math.min(shape.thick(), crest + 1),
            upper,
            at -> water.body().filter(body -> body.covers(at)).isPresent());
    var host =
        new HeadWall.Host(
            this::wall,
            at -> laid.solid.containsKey(at) ? laid.solid.get(at).bottom() : upper,
            laid.cells::containsKey,
            this::tight,
            this::untiedStop);
    for (int side : new int[] {-1, 1}) {
      HeadWall.tieIn(host, shape, design.problem().bounds(), run, side);
    }
  }

  private Refusal untiedStop(String where, List<Position> open) {
    Position first = open.getFirst();
    String reason =
        "The head wall of the weir "
            + design.name()
            + " cannot be tied in: "
            + where
            + ", water still gets past its end at "
            + StructureBlocks.told(first)
            + ". Move the weir to where the ground beside it reaches the water.";
    return new Refusal(reason, StructureBlocks.around(open)).at(path());
  }

  /// Whether water gets no further at a cell that the weir does not set. A cell that the upper
  /// water's body will fill is open, built or not.
  private boolean tight(Position at) {
    WeirEnds.Water water = design.ends().upper();
    if (water.body().isPresent() && water.holds(design.world(), at)) {
      return false;
    }
    return tight.at(cell -> StructureBlocks.block(design.world(), cell), at);
  }

  /// Every cell the crest takes water from holds the upper water or holds it back.
  private void requireFed() {
    boolean fed = false;
    for (long v = shape.left(0); v <= shape.right(0); v++) {
      Position at = at(shape.column(-1, v), upper);
      boolean wet = design.ends().upper().holds(design.world(), at);
      fed |= wet;
      if (wet) {
        laid.upstream.add(at);
      }
      if (!wet && !tight(at)) {
        throw design.refuse(
            StructureMembers.PATH.name(),
            "Beside the crest of "
                + design.name()
                + " the upper side is open at "
                + StructureBlocks.told(at)
                + ", with no water and no ground. Take the first point to the water's edge, or"
                + " widen the upper water.");
      }
    }
    if (!fed) {
      throw design.refuse(
          StructureMembers.PATH.name(),
          "The upper water of "
              + design.name()
              + " does not reach its crest: nothing at Y "
              + upper
              + " just behind the first point is water. Take the point to the water's edge.");
    }
  }

  /// The y of the lowest block of a column that stands on bearing under both beds.
  private long bearing(Position column) {
    long under = Math.min(design.ends().upper().bed(), design.ends().lower().bed()) - 2;
    OptionalLong bearing =
        design.terrain().bearing(column.x(), column.z(), design.type().bearing(), under);
    if (bearing.isEmpty()) {
      Position at = at(column, under);
      String reason =
          "Nothing bears under the weir "
              + design.name()
              + " at "
              + StructureBlocks.told(at)
              + ": it stands on "
              + (design.type().bearing() == Supports.Bearing.ROCK
                  ? "rock three blocks deep"
                  : "ground that does not fall")
              + " below Y "
              + (under + 1)
              + ". Move the weir, or give its type another bearing.";
      throw new Refusal(reason, new Box(at, at)).at(path());
    }
    return bearing.getAsLong() + 1;
  }

  private long surface(Position column) {
    return design.terrain().surface(column.x(), column.z());
  }

  private StopSubject path() {
    return new StopSubject(design.problem().element().name(), StructureMembers.PATH.name());
  }

  private static Position at(Position column, long y) {
    return new Position(column.x(), y, column.z());
  }

  /// What the solved file and the check take beside the blocks.
  private void told() {
    laid.forward = shape.forward();
    long sill = upper - 1;
    Position first = shape.column(0, shape.middle(0));
    Position last = shape.column(shape.length(), shape.aside());
    laid.corners = List.of(at(first, sill), at(last, sill));
    laid.top = design.top();
    laid.width = shape.width();
    laid.crestLength = crest;
    laid.depth = Math.min(design.ends().upper().bed(), design.ends().lower().bed()) - 64;
    long rows = crest + 2 + laid.landing;
    for (long u = -2; u <= rows; u++) {
      for (long v = leftmost - AROUND; v <= rightmost + AROUND; v++) {
        Position column = shape.column(u, v);
        laid.around.add(column);
        if (u >= crest) {
          laid.downstream.add(column);
        }
      }
    }
  }
}
