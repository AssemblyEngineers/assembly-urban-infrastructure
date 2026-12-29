package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Refusal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// A wall's own body: its top, its columns down to bearing with their batter, the courses, the
/// coping, the footing and the returns.
///
/// The line is the front of the top. The front is to the right and the thickness goes left, so the
/// top covers the offsets from `1 - thick` to 0. Every station has a column under each of those,
/// with the type's `least_courses` at the least, and as deep as the tops of the stations beside it
/// that are no further than `max_step` from its own.
///
/// Each column of blocks goes down to its own bearing. On a slant or a bend it can be in the
/// stretches of several offsets and stations, and it goes under the lowest of the heights that they
/// ask, so that it is one piece.
final class WallLayout {
  private final Frame frame;
  private final TypeSpec.Wall wall;
  private final boolean facesBack;
  private final long[] tops;
  private final long[] feet;

  /// At each station, the height that every column there goes under, so that the wall has its
  /// courses and joins the stations beside it.
  private final long[] floors;

  /// Under what a wall carries, the highest block of the wall in each column of the road, at height
  /// 0: as far under the deck there as the kind asks its top to be under the line. A road has each
  /// column at the height of its nearest station, which beside a bend or on a slant need not be a
  /// station whose stretch the column is in. Empty for a wall that carries nothing, and for one of
  /// a kind that does not ask for its top under the line.
  private final Map<Position, Long> underDeck = new HashMap<>();

  /// The columns, at height 0, that only the footing stands in: those past the foot of the wall.
  private final Set<Position> footings = new LinkedHashSet<>();

  /// The columns, at height 0, past the front of the wall that a footing was asked for.
  private final Set<Position> front = new LinkedHashSet<>();

  /// The columns, at height 0, past the front of the top that only the join fills.
  private final Set<Position> steps = new LinkedHashSet<>();

  /// The columns, at height 0, of the returns.
  private final Set<Position> turned = new LinkedHashSet<>();

  /// The returns that each column of a return is in: 1 for the one at the start, 2 for the one at
  /// the end.
  private final Map<Position, Integer> returnsOf = new HashMap<>();

  /// The lowest block that the body or a return has in each column, at height 0, that one stands
  /// in.
  private final Map<Position, Long> standing = new HashMap<>();

  /// The blocks that the columns of the body and of the returns have.
  private final Set<Position> solid = new HashSet<>();

  /// The blocks of each column, at height 0, that the body, a return or the footing stands in.
  private final Map<Position, Stack> stacks = new LinkedHashMap<>();

  /// The height of the highest coping on each column of blocks that has some.
  private final Map<Position, Long> coped = new HashMap<>();

  /// The most offsets that the wall with its footing and coping covers side by side.
  private long width;

  /// The parts of one solve's wall.
  private record Parts(Part wall, @Nullable Part footing) {}

  /// A column of the body, a step of its batter or a return, on the stretch of one offset and
  /// station, that is laid from the ground up to a height.
  private record Column(long across, int station, long high) {}

  /// The coping of one station from one offset to another, and the offsets whose columns reach the
  /// top there.
  private record Coping(int station, long from, long to, NavigableSet<Long> stands) {}

  /// A column of blocks, at height 0, and its lowest and highest block.
  private record Run(Position column, long bottom, long high) {}

  /// The steps of the batter on one side of a station: the offsets past the top's edge out to the
  /// foot, and the offset of the footing beside the foot.
  private record Side(int station, long edge, long foot, long beyond) {}

  /// What one column of blocks holds, from its lowest block to its highest, and the offset and the
  /// station that first asked for it.
  private record Stack(long across, int station, long bottom, long high) {
    Stack with(Stack other) {
      return new Stack(across, station, Math.min(bottom, other.bottom), Math.max(high, other.high));
    }
  }

  /// The four blocks beside a block, level with it.
  private static final List<Position> BESIDE =
      List.of(
          new Position(-1, 0, 0),
          new Position(1, 0, 0),
          new Position(0, 0, -1),
          new Position(0, 0, 1));

  private WallLayout(Frame frame) {
    this.frame = frame;
    this.wall = frame.spec.requiredWall();
    this.facesBack =
        frame.request.ground() instanceof WallTerrain terrain
            ? terrain.facesBack()
            : wall.facesBack();
    this.tops = new long[frame.length + 1];
    this.feet = new long[frame.length + 1];
    this.floors = new long[frame.length + 1];
  }

  /// How far the top stands over the ground it follows, 0 for a top that does not follow the
  /// ground. Ground behind an end that reaches this much under the top has not fallen away.
  static long above(TypeSpec.Wall wall, TypeRequest.Choices choices) {
    boolean fixed = choices.topHeight().isPresent() || wall.topHeight().isPresent();
    boolean line = choices.top().map("line"::equals).orElse(wall.topLine());
    return fixed || line ? 0 : choices.topUp().orElse(wall.topUp());
  }

  /// Sets the outermost columns of the structure, and the height of the top and of the foot at each
  /// station.
  static WallLayout of(Frame frame) {
    var layout = new WallLayout(frame);
    frame.left = 1 - layout.wall.thick();
    frame.right = 0;
    // A kind that asks for no top under the line is left as it asks: what it lays into the deck is
    // laid, and the check stops it.
    OptionalLong asked = frame.request.choices().topHeight();
    if (frame.request.deck() instanceof TypeDeck.Carried carried
        && asked.isPresent()
        && asked.getAsLong() < 0) {
      layout.readDeck(carried.width(), asked.getAsLong());
    }
    for (int k = 0; k <= frame.length; k++) {
      layout.tops[k] = layout.topAt(frame.first + k);
    }
    for (int k = 0; k <= frame.length; k++) {
      layout.floors[k] = layout.floorAt(k);
      layout.feet[k] = layout.footAt(frame.first + k, layout.tops[k]);
    }
    return layout;
  }

  private void readDeck(long width, long under) {
    StructureLine line = frame.request.line();
    List<Position> stations = line.stations();
    Map<Position, Integer> first = HostLine.firstStations(stations, 0, stations.size() - 1);
    // A wall wider than its road goes on by the same rule, so that its top has no step where it
    // comes out from under the deck.
    long out = wall.coping().isPresent() ? wall.copingOut() : 0;
    long left = Math.min(-(width / 2), 1 - wall.thick() - out);
    long right = Math.max(width / 2, out);
    // Under a level deck no block of the wall reaches it.
    boolean climbs = stations.stream().mapToLong(Position::y).distinct().count() > 1;
    for (Path.BandCell cell : band(line, left, right)) {
      Position at = cell.at();
      long deck = stations.get(HostLine.nearest(at, first)).y();
      underDeck.put(flat(at), deck - frame.base + under);
      if (climbs && Math.abs(cell.across()) <= width / 2) {
        // For what is not laid column by column, such as a buttress, which gives these up.
        frame.reserved.add(new Position(at.x(), deck, at.z()));
      }
    }
  }

  private List<Path.BandCell> band(StructureLine line, long left, long right) {
    try {
      return line.line().path().band(left, right);
    } catch (IllegalArgumentException unfit) {
      throw Walk.unlayable(frame.walk.fitsAt(left) ? right : left, line.corners());
    }
  }

  /// The highest block that the wall has in a column under the top of a station, not counting its
  /// coping: the station's top, but directly under the deck of what it carries where that is over
  /// the column.
  long top(Position column, int station) {
    return underDeck.getOrDefault(flat(column), top(station));
  }

  /// As [#top(Position, int)], for a column of a station that is asked for up to some height: the
  /// top, or a step of a batter below it, which only has to stay under the deck.
  private long high(Position column, int station, long asked) {
    long under = top(column, station);
    return asked == top(station) ? under : Math.min(asked, under);
  }

  /// The highest block of the wall at a line station, not counting its coping.
  long top(int station) {
    return tops[station - frame.first];
  }

  /// The lowest block of the wall's front at a line station, not counting its footing.
  long foot(int station) {
    return feet[station - frame.first];
  }

  private long topAt(int station) {
    TypeRequest.Choices choices = frame.request.choices();
    OptionalLong height = choices.topHeight().isPresent() ? choices.topHeight() : wall.topHeight();
    if (height.isPresent()) {
      return frame.line(station) + height.getAsLong();
    }
    boolean line = choices.top().map("line"::equals).orElse(wall.topLine());
    if (line) {
      return frame.line(station);
    }

    long highest = Long.MIN_VALUE;
    boolean behind = frame.request.ground() instanceof WallTerrain terrain && terrain.crestBehind();
    for (long across : behind ? new long[] {-wall.thick()} : new long[] {1, -wall.thick()}) {
      for (Position at : frame.walk.stretch(across, station)) {
        highest = Math.max(highest, frame.request.ground().surface(at.x(), at.z()));
      }
    }
    return highest - frame.base + choices.topUp().orElse(wall.topUp());
  }

  private long floorAt(int k) {
    long floor = tops[k] - wall.leastCourses();
    for (int beside : new int[] {k - 1, k + 1}) {
      // A step further than the wall may take is not joined, since the wall's kind stops there.
      if (beside >= 0
          && beside <= frame.length
          && Math.abs(tops[k] - tops[beside]) <= frame.request.choices().maxStep()) {
        floor = Math.min(floor, tops[beside] - 1);
      }
    }
    return floor;
  }

  /// How far out to either side of the line a wall turns back at its ends, 0 for never.
  long returns() {
    return frame.request.choices().returns().orElse(wall.returns());
  }

  /// The stations of the return at one end, which is as thick as the wall.
  int[] returnStations(boolean start) {
    int thick = (int) Math.min(wall.thick(), frame.length + 1);
    int from = start ? frame.first : frame.last() + 1 - thick;
    return new int[] {from, from + thick - 1};
  }

  /// The lowest block of a column that goes under the station's floor.
  private OptionalLong bottom(long across, int station) {
    return bottom(across, station, floors[station - frame.first]);
  }

  /// The lowest block of a column: directly above the lowest bearing under its stretch that lies at
  /// or under a floor, or empty when a block of it has none.
  private OptionalLong bottom(long across, int station, long floor) {
    long lowest = Long.MAX_VALUE;
    for (Position at : frame.walk.stretch(across, station)) {
      OptionalLong found = above(at, floor);
      if (found.isEmpty()) {
        return OptionalLong.empty();
      }
      lowest = Math.min(lowest, found.getAsLong());
    }
    return OptionalLong.of(lowest);
  }

  /// The lowest block of one column of blocks: directly above the bearing that lies at or under a
  /// floor, or empty when it has none.
  private OptionalLong above(Position at, long floor) {
    OptionalLong found =
        frame.request.ground().bearing(at.x(), at.z(), wall.bearing(), frame.world(floor));
    return found.isEmpty()
        ? found
        : OptionalLong.of(Math.min(found.getAsLong() - frame.base, floor) + 1);
  }

  /// The stop for a column that has to stand where nothing bears. Where something does, but not as
  /// far down as the wall has to go, the type's `least_courses` asks for too much.
  private Refusal unborne(long across, int station) {
    boolean higher =
        frame.walk.stretch(across, station).stream()
            .allMatch(at ->
                frame
                    .request
                    .ground()
                    .bearing(at.x(), at.z(), wall.bearing(), frame.world(top(station)))
                    .isPresent());
    return higher
        ? frame.stop(
            "least_courses",
            -1,
            "",
            "nothing bears far enough under the top at station "
                + station
                + " for the wall to have its "
                + wall.leastCourses()
                + " courses there")
        : frame.ground("a column of the wall", station);
  }

  /// Whether the ground stands at or above the wall's top under every block of a column's stretch,
  /// so that a step of a batter or a return has nothing to do there.
  private boolean buried(long across, int station) {
    Ground ground = frame.request.ground();
    return frame.walk.stretch(across, station).stream()
        .allMatch(at -> ground.surface(at.x(), at.z()) - frame.base >= top(station));
  }

  /// The highest block of the column `out` blocks past the top's edge on a side with a batter: the
  /// first at whose depth the face stands that far out.
  static long under(long top, long out, Ratio batter) {
    return top
        + new Ratio(batter.den().multiply(java.math.BigInteger.valueOf(-out)), batter.num())
            .floor();
  }

  /// How far the front or the back of the wall stands out from the top's edge at its foot.
  private long reach(int station, long top, int sign, Ratio batter) {
    if (batter.compareTo(Ratio.ZERO) == 0) {
      return 0;
    }
    long edge = sign > 0 ? frame.right : frame.left;
    long out = 0;
    while (out < urban_infrastructure.Solved.MAX_OFFSET) {
      OptionalLong bottom = bottom(edge + sign * (out + 1), station);
      if (bottom.isEmpty()) {
        // The face would have to stand here when the column inside it goes down as far.
        OptionalLong inside = bottom(edge + sign * out, station);
        if (inside.isPresent()
            && inside.getAsLong() <= under(top, out + 1, batter)
            && !buried(edge + sign * (out + 1), station)) {
          throw unborne(edge + sign * (out + 1), station);
        }
        break;
      }
      if (under(top, out + 1, batter) < bottom.getAsLong()) {
        break;
      }
      out++;
    }
    return out;
  }

  private long footAt(int station, long top) {
    long front = frame.right + reach(station, top, 1, wall.batter());
    long bottom = bottom(front, station).orElse(top);
    return bottom + (wall.footing().isPresent() ? wall.footingDeep() : 0);
  }

  void build() {
    var parts =
        new Parts(
            frame.structural(wall.part(), PartClasses.WALL, "part", -1, "part"),
            wall.footing()
                .map(role -> frame.structural(role, PartClasses.WALL, "footing", -1, "footing"))
                .orElse(null));
    var columns = new ArrayList<Column>();
    var copings = new ArrayList<Coping>();
    for (int k = 0; k <= frame.length; k++) {
      body(frame.first + k, columns, copings);
    }
    turnBack(true, columns, copings);
    turnBack(false, columns, copings);
    Map<Position, Long> floorsOfColumns = floorsOf(columns);
    columns.forEach(column -> lay(column, floorsOfColumns, parts));
    coping(copings);
    // Last, so that each footing knows the columns that stand beside it.
    if (parts.footing() != null) {
      widen(floorsOfColumns, parts);
    }
  }

  /// The height that each column of blocks goes under: the lowest floor of the stations whose
  /// stretches it is in.
  private Map<Position, Long> floorsOf(List<Column> columns) {
    var floorsOfColumns = new HashMap<Position, Long>();
    for (Column column : columns) {
      long floor = floors[column.station() - frame.first];
      for (Position at : frame.walk.stretch(column.across(), column.station())) {
        // The courses are counted from the column's own top, which a deck may hold lower.
        long own = top(at, column.station()) - wall.leastCourses();
        floorsOfColumns.merge(flat(at), Math.min(floor, own), Math::min);
      }
    }
    return floorsOfColumns;
  }

  private static Position flat(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  private void body(int station, List<Column> columns, List<Coping> copings) {
    long top = top(station);
    long front = reach(station, top, 1, wall.batter());
    long back = reach(station, top, -1, wall.batterBack());
    width =
        Math.max(
            width,
            wall.thick()
                + front
                + back
                + 2
                    * Math.max(
                        wall.footing().isPresent() ? wall.footingOut() : 0, wall.copingOut()));
    var stands = new TreeSet<Long>();
    for (long across = frame.left - back; across <= frame.right + front; across++) {
      long high = top;
      if (across > frame.right) {
        high = under(top, across - frame.right, wall.batter());
      } else if (across < frame.left) {
        high = under(top, frame.left - across, wall.batterBack());
      }
      if (column(across, station, high, columns) && high == top) {
        stands.add(across);
      }
    }
    copings.add(
        new Coping(station, frame.left - wall.copingOut(), frame.right + wall.copingOut(), stands));
  }

  /// Asks for one column of the body from a height down to the ground. It says whether it is asked
  /// for: a step of a batter and a return are left out where the ground stands at or above the
  /// wall's top, since there the ground is what holds.
  private boolean column(long across, int station, long high, List<Column> columns) {
    if ((across < frame.left || across > frame.right) && buried(across, station)) {
      return false;
    }
    if (bottom(across, station).isEmpty()) {
      throw unborne(across, station);
    }
    columns.add(new Column(across, station, high));
    return true;
  }

  /// Lays one column: each of its columns of blocks from its own bearing. The sweep sets a block at
  /// every block of the stretch, so it starts where all of them are above their footing, and the
  /// blocks under that are set one by one.
  private void lay(Column column, Map<Position, Long> floorsOfColumns, Parts parts) {
    var runs = new ArrayList<Run>();
    for (Position at : frame.walk.stretch(column.across(), column.station())) {
      Position flat = flat(at);
      long bottom = above(at, requireNonNull(floorsOfColumns.get(flat))).orElseThrow();
      runs.add(new Run(flat, bottom, high(flat, column.station(), column.high())));
    }
    // The sweep sets the whole stretch, so it ends at the lowest of the heights there too.
    long to = runs.stream().mapToLong(Run::high).min().orElseThrow();
    long lowest = runs.stream().mapToLong(Run::bottom).min().orElseThrow();
    long highest = runs.stream().mapToLong(Run::bottom).max().orElseThrow();
    long from =
        lowest == highest || parts.footing() == null ? highest : highest + wall.footingDeep();
    Part run = null;
    long start = from;
    for (long height = from; height <= to; height++) {
      Part part = part(column.station(), height, highest, parts);
      if (run != null && !part.equals(run)) {
        claim(column.across(), column.station(), start, height - 1, run);
        start = height;
      }
      run = part;
    }
    if (run != null) {
      claim(column.across(), column.station(), start, to, run);
    }
    for (Run own : runs) {
      for (long height = own.bottom(); height <= own.high(); height++) {
        if (height < from || height > to) {
          single(column.across(), own, height, part(column.station(), height, own.bottom(), parts));
        }
      }
      if (own.bottom() <= own.high()) {
        standing.merge(own.column(), own.bottom(), Math::min);
        stacks.merge(
            own.column(),
            new Stack(column.across(), column.station(), own.bottom(), own.high()),
            Stack::with);
        for (long height = own.bottom(); height <= own.high(); height++) {
          solid.add(new Position(own.column().x(), frame.world(height), own.column().z()));
        }
      }
    }
  }

  /// The part at a height of a column of blocks that starts at `bottom`: the footing's in the
  /// lowest of them, else that of the courses.
  private Part part(int station, long height, long bottom, Parts parts) {
    return parts.footing() != null && height < bottom + wall.footingDeep()
        ? parts.footing()
        : course(station, height, parts.wall());
  }

  /// Sets one block of a column that the sweep of its stretch does not reach.
  private void single(long across, Run run, long height, Part part) {
    frame.loose.merge(
        new Position(run.column().x(), frame.world(height), run.column().z()),
        new Spare.Held(PartClasses.WALL, across, part),
        Spare::winner);
  }

  /// Lays the coping of the offsets that are on a column that reaches the top, or at most
  /// `coping_out` beside one. A part of it that would join the wall by no face, at most by an edge,
  /// is left out, since nothing holds it.
  private void coping(List<Coping> copings) {
    if (wall.coping().isEmpty()) {
      return;
    }
    Part part =
        frame.structural(wall.coping().orElseThrow(), PartClasses.WALL, "coping", -1, "coping");
    var waiting = new ArrayList<Column>();
    for (Coping coping : copings) {
      for (long across = coping.from(); across <= coping.to(); across++) {
        Long near = coping.stands().ceiling(across - wall.copingOut());
        if (near != null && near <= across + wall.copingOut()) {
          waiting.add(new Column(across, coping.station(), top(coping.station()) + 1));
        }
      }
    }
    var held = new HashSet<Position>(solid);
    boolean joined = true;
    while (joined) {
      joined = false;
      for (var next = waiting.iterator(); next.hasNext(); ) {
        Column column = next.next();
        List<Position> blocks = copingBlocks(column);
        if (blocks.stream().anyMatch(at -> joins(held, at))) {
          layCoping(column, blocks, part);
          held.addAll(blocks);
          blocks.forEach(at -> coped.merge(flat(at), at.y() - frame.base, Math::max));
          next.remove();
          joined = true;
        }
      }
    }
  }

  /// The blocks of the coping of one column: one on each column of blocks of its stretch, over the
  /// top there.
  private List<Position> copingBlocks(Column column) {
    return frame.walk.stretch(column.across(), column.station()).stream()
        .map(at -> {
          long height = top(at, column.station()) + 1;
          return new Position(at.x(), frame.world(height), at.z());
        })
        .toList();
  }

  /// Lays the coping of one column, as a run of the sweep where it is level and block by block
  /// where a deck holds some of it lower.
  private void layCoping(Column column, List<Position> blocks, Part part) {
    if (blocks.stream().allMatch(at -> at.y() == frame.world(column.high()))) {
      claim(column.across(), column.station(), column.high(), column.high(), part);
      return;
    }
    for (Position at : blocks) {
      frame.loose.merge(at, new Spare.Held(PartClasses.WALL, column.across(), part), Spare::winner);
    }
  }

  /// Whether a block is one of some blocks or has a face on one.
  private static boolean joins(Set<Position> blocks, Position at) {
    return blocks.contains(at)
        || blocks.contains(new Position(at.x() - 1, at.y(), at.z()))
        || blocks.contains(new Position(at.x() + 1, at.y(), at.z()))
        || blocks.contains(new Position(at.x(), at.y() - 1, at.z()))
        || blocks.contains(new Position(at.x(), at.y() + 1, at.z()))
        || blocks.contains(new Position(at.x(), at.y(), at.z() - 1))
        || blocks.contains(new Position(at.x(), at.y(), at.z() + 1));
  }

  /// Lays the footing past the foot of the wall, at the front and at the back of each station, and
  /// joins it to the foot.
  private void widen(Map<Position, Long> floorsOfColumns, Parts parts) {
    var columns = new ArrayList<Column>();
    var floorsOfFootings = new HashMap<Position, Long>();
    var sides = new ArrayList<Side>();
    for (int k = 0; k <= frame.length; k++) {
      int station = frame.first + k;
      long top = top(station);
      long front = frame.right + reach(station, top, 1, wall.batter());
      long back = frame.left - reach(station, top, -1, wall.batterBack());
      sides.add(new Side(station, frame.right, front, front + 1));
      sides.add(new Side(station, frame.left, back, back - 1));
      for (long out = 1; out <= wall.footingOut(); out++) {
        base(front + out, front, station, floorsOfColumns, columns, floorsOfFootings);
        markFront(front + out, station);
        base(back - out, back, station, floorsOfColumns, columns, floorsOfFootings);
      }
    }
    // Only a wall with a footing is widened.
    Part footing = requireNonNull(parts.footing());
    columns.forEach(column -> footing(column, floorsOfFootings, footing));
    sides.forEach(side -> join(side, floorsOfColumns, floorsOfFootings, parts));
    var waiting = new ArrayDeque<>(stacks.keySet());
    settle(waiting, floorsOfColumns, parts);
    // A pocket that rises with a step of the ground can leave a new notch between two columns.
    fillPockets(parts, waiting);
    settle(waiting, floorsOfColumns, parts);
  }

  /// Bring short buried stretches of the footing up to the ground, even at the edge. Read all
  /// stretches against the original outline, then close any notches they leave.
  private void fillPockets(Parts parts, ArrayDeque<Position> raised) {
    if (straight()) {
      return;
    }

    var buried = new LinkedHashMap<Position, Long>();
    for (var entry : stacks.entrySet()) {
      Position column = entry.getKey();
      long surface = frame.request.ground().surface(column.x(), column.z()) - frame.base;
      // The ground in a column of a structure that the wall meets is what that one has left there.
      if (entry.getValue().high() < surface && !frame.joined.theirs(column)) {
        buried.put(column, surface);
      }
    }

    buried.forEach((column, surface) -> {
      if (shortStretch(column, buried) && raise(column, stacked(column), surface, parts)) {
        raised.add(column);
      }
    });
  }

  /// A buried run along the wall can open at the edge. Read both ends against the same outline,
  /// before any column comes up, so the end of a long hump cannot shorten it for the next column.
  private boolean shortStretch(Position column, Map<Position, Long> buried) {
    Stack stack = stacked(column);
    // Behind a retaining face an earthwork can cover the footing. That ground is what the wall
    // holds, and solving over it must leave the footing as it was.
    if (facesBack && stack.across() < frame.left) {
      return false;
    }
    Position along = Walk.step(frame.walk.facing(stack.station()));
    var back = new Position(-along.x(), 0, -along.z());
    Position before = neighbor(column, back);
    Position after = neighbor(column, along);
    if (buried.containsKey(before) && buried.containsKey(after)) {
      return false;
    }
    if (buried.containsKey(before)) {
      before = neighbor(before, back);
    }
    if (buried.containsKey(after)) {
      after = neighbor(after, along);
    }
    return stacks.containsKey(before)
        && stacks.containsKey(after)
        && !buried.containsKey(before)
        && !buried.containsKey(after)
        && (returnsOf.getOrDefault(before, 0) | returnsOf.getOrDefault(after, 0)) != 3;
  }

  /// A wall along a single row or column keeps its original profile.
  private boolean straight() {
    Position first = frame.walk.station(frame.first).at();
    boolean sameX = true;
    boolean sameZ = true;
    for (int station = frame.first + 1; station <= frame.last(); station++) {
      Position at = frame.walk.station(station).at();
      sameX &= at.x() == first.x();
      sameZ &= at.z() == first.z();
    }
    return sameX || sameZ;
  }

  private static Position neighbor(Position column, Position step) {
    return new Position(column.x() + step.x(), 0, column.z() + step.z());
  }

  /// Asks for the footing of a column beyond the foot of the wall, where every block of it has
  /// bearing. It is no higher than that of the column it widens, so that ground which an earthwork
  /// brings up behind a wall does not lift it.
  private void base(
      long across,
      long foot,
      int station,
      Map<Position, Long> floorsOfColumns,
      List<Column> columns,
      Map<Position, Long> floorsOfFootings) {
    long floor = floors[station - frame.first];
    for (Position at : frame.walk.stretch(foot, station)) {
      OptionalLong beside = above(at, floorsOfColumns.getOrDefault(flat(at), floor));
      if (beside.isPresent()) {
        floor = Math.min(floor, beside.getAsLong() - 1);
      }
    }
    if (bottom(across, station, floor).isEmpty()) {
      return;
    }
    columns.add(new Column(across, station, top(station)));
    for (Position at : frame.walk.stretch(across, station)) {
      floorsOfFootings.merge(flat(at), floor, Math::min);
    }
  }

  /// Lays the footing of one column, each block of it on its own bearing. On a slant a block of it
  /// can also be in a column of the wall, and there the footing comes up to that column, so that no
  /// gap is left in it.
  private void footing(Column column, Map<Position, Long> floorsOfFootings, Part footing) {
    var runs = new ArrayList<Run>();
    for (Position at : frame.walk.stretch(column.across(), column.station())) {
      Position flat = flat(at);
      long bottom = above(at, requireNonNull(floorsOfFootings.get(flat))).orElseThrow();
      long high = bottom + wall.footingDeep() - 1;
      Long body = standing.get(flat);
      if (body != null) {
        high = Math.max(high, body - 1);
      }
      runs.add(new Run(flat, bottom, Math.min(high, high(flat, column.station(), column.high()))));
    }
    long from = runs.stream().mapToLong(Run::bottom).max().orElseThrow();
    long to = runs.stream().mapToLong(Run::high).min().orElseThrow();
    claim(column.across(), column.station(), from, to, footing);
    for (Run own : runs) {
      for (long height = own.bottom(); height <= own.high(); height++) {
        if (height < from || height > to) {
          single(column.across(), own, height, footing);
        }
      }
      if (own.bottom() <= own.high()) {
        stacks.merge(
            own.column(),
            new Stack(column.across(), column.station(), own.bottom(), own.high()),
            Stack::with);
        if (!standing.containsKey(own.column())) {
          footings.add(own.column());
        }
      }
    }
  }

  /// Makes the footing and the foot of one side of a station one body: each step of the batter
  /// comes up at least as high as the footing's courses beside the foot. A step that the ground
  /// buries, or that is lower than those courses, so gets them, and no column between the wall and
  /// its footing is left lower than both. A step that was left out stays so where its bearing is
  /// higher than those courses.
  private void join(
      Side side,
      Map<Position, Long> floorsOfColumns,
      Map<Position, Long> floorsOfFootings,
      Parts parts) {
    OptionalLong courses = courses(side, floorsOfFootings);
    if (courses.isEmpty()) {
      return;
    }
    int out = Long.signum(side.foot() - side.edge());
    for (long across = side.foot(); across != side.edge(); across -= out) {
      for (Position at : frame.walk.stretch(across, side.station())) {
        Position flat = flat(at);
        long to = courses.getAsLong();
        stack(flat, across, side.station(), floorsOfColumns)
            .ifPresent(stack -> raise(flat, stack, to, parts));
      }
    }
  }

  /// Closes the slots and notches that the walk leaves where columns do not step together. On a
  /// slant or in a bend the columns of two stations, or of the wall and a return, can leave one
  /// between them that is lower than both: a slot of ground inside the foot, or a notch in the face
  /// or the top. It comes up to the lower of the two, with the coping where they have it, and no
  /// higher than the top of its own station, so a top that follows the ground still steps with it.
  /// What lies between a column of one return and a column of the other is not a slot. The ground
  /// does not come into it: a wall is solved again over what an earthwork has made around it, and
  /// has to come out the same.
  private void settle(
      ArrayDeque<Position> waiting, Map<Position, Long> floorsOfColumns, Parts parts) {
    while (!waiting.isEmpty()) {
      Position one = waiting.removeFirst();
      for (Position step : BESIDE) {
        var between = new Position(one.x() + step.x(), 0, one.z() + step.z());
        var other = new Position(between.x() + step.x(), 0, between.z() + step.z());
        if (stacks.containsKey(other) && close(between, one, other, floorsOfColumns, parts)) {
          waiting.add(between);
        }
      }
    }
  }

  /// Brings the column between two up to the lower of them. It says whether it added a block.
  private boolean close(
      Position between,
      Position one,
      Position other,
      Map<Position, Long> floorsOfColumns,
      Parts parts) {
    int of = returnsOf.getOrDefault(one, 0);
    int against = returnsOf.getOrDefault(other, 0);
    // The ground between the two returns of a short wall is what they hold, not a slot.
    if (of != 0 && against != 0 && (of & against) == 0) {
      return false;
    }
    // A column that only a slot of one return adds is part of that return.
    if ((of & against) != 0 && !standing.containsKey(between)) {
      returnsOf.merge(between, of & against, (a, b) -> a | b);
    }
    long low = Math.min(stacked(one).high(), stacked(other).high());
    Stack beside = stacked(one);
    boolean raised =
        stack(between, beside.across(), beside.station(), floorsOfColumns)
            .filter(stack -> raise(between, stack, low, parts))
            .isPresent();
    // The coping of the two goes on over it, also where it needed no block, as under a deep footing
    // that fills it.
    Stack up = stacks.get(between);
    boolean capped =
        up != null
            && up.high() >= Math.min(low, top(between, up.station()))
            && up.high() <= low
            && copedOnTop(one)
            && copedOnTop(other)
            && coped.getOrDefault(between, Long.MIN_VALUE) <= up.high();
    if (capped) {
      // Capped only where the column has a stack.
      cope(between, requireNonNull(up));
    }
    return raised || capped;
  }

  /// What a column holds that already has a stack.
  private Stack stacked(Position column) {
    return requireNonNull(stacks.get(column));
  }

  /// Whether the coping of a column lies on the column, not only over it from beside.
  private boolean copedOnTop(Position column) {
    Long height = coped.get(column);
    return height != null && height == stacked(column).high() + 1;
  }

  /// What a column holds. Where it holds nothing, an empty stack of it from its bearing, or none
  /// where nothing bears: a step that the ground buries was not held to having bearing.
  private Optional<Stack> stack(
      Position column, long across, int station, Map<Position, Long> floorsOfColumns) {
    Stack held = stacks.get(column);
    if (held != null) {
      return Optional.of(held);
    }
    long floor = floorsOfColumns.getOrDefault(column, floors[station - frame.first]);
    OptionalLong bottom = above(column, floor);
    // Ground that has come up since the wall was last solved, as where an earthwork has filled in
    // behind it, does not lift a column that the wall had then. A changed wall remembers none.
    OptionalLong had =
        frame.request.ground() instanceof WallTerrain terrain
            ? terrain.written(column.x(), column.z())
            : OptionalLong.empty();
    if (bottom.isPresent()
        && had.isPresent()
        && frame.world(bottom.getAsLong()) > had.getAsLong()) {
      bottom = above(column, had.getAsLong() - frame.base - 1);
    }
    return bottom.isEmpty()
        ? Optional.empty()
        : Optional.of(new Stack(across, station, bottom.getAsLong(), bottom.getAsLong() - 1));
  }

  /// Lays the coping on a column.
  private void cope(Position column, Stack stack) {
    Part part =
        frame.structural(wall.coping().orElseThrow(), PartClasses.WALL, "coping", -1, "coping");
    frame.loose.merge(
        new Position(column.x(), frame.world(stack.high() + 1), column.z()),
        new Spare.Held(PartClasses.CLOSING, stack.across(), part),
        Spare::winner);
    coped.put(column, stack.high() + 1);
  }

  /// The highest block of the footing's courses beside the foot of one side, not counting how far
  /// it comes up to a column of the wall on a slant. Empty where no footing is laid there.
  private OptionalLong courses(Side side, Map<Position, Long> floorsOfFootings) {
    return frame.walk.stretch(side.beyond(), side.station()).stream()
        .filter(at -> floorsOfFootings.containsKey(flat(at)))
        .mapToLong(at -> {
          long bottom = above(at, requireNonNull(floorsOfFootings.get(flat(at)))).orElseThrow();
          return Math.min(bottom + wall.footingDeep() - 1, top(at, side.station()));
        })
        .max();
  }

  /// Fills one column of blocks from what `stack` says it has up to a height, or to what a deck
  /// leaves under it. It says whether it added a block.
  private boolean raise(Position column, Stack stack, long asked, Parts parts) {
    long to = Math.min(asked, top(column, stack.station()));
    if (to <= stack.high()) {
      return false;
    }
    for (long height = Math.max(stack.bottom(), stack.high() + 1); height <= to; height++) {
      var at = new Position(column.x(), frame.world(height), column.z());
      Part part = part(stack.station(), height, stack.bottom(), parts);
      frame.loose.merge(
          at, new Spare.Held(PartClasses.CLOSING, stack.across(), part), Spare::winner);
      solid.add(at);
    }
    stacks.put(column, new Stack(stack.across(), stack.station(), stack.bottom(), to));
    if (!footings.contains(column)) {
      if (!standing.containsKey(column) && stack.across() > frame.right) {
        steps.add(column);
      }
      standing.merge(column, stack.bottom(), Math::min);
    }
    return true;
  }

  /// Notes the columns of a station that are an offset past the front of the wall.
  private void markFront(long across, int station) {
    for (Position at : frame.walk.stretch(across, station)) {
      front.add(flat(at));
    }
  }

  /// Those of the footings that are past the front of the wall.
  List<Position> toes() {
    return front.stream().filter(footings::contains).toList();
  }

  /// The columns, at height 0, past the front of the top that only the join fills: the steps of the
  /// batter that the ground buries, and the slots it closes between them.
  Set<Position> steps() {
    return steps;
  }

  /// The columns, at height 0, of the returns.
  Set<Position> returnColumns() {
    return turned;
  }

  /// The columns, at height 0, that the wall itself stands in: those of its body, its returns and
  /// its footing, not those that only an overhanging coping is over.
  Set<Position> columns() {
    var columns = new LinkedHashSet<Position>(standing.keySet());
    columns.addAll(footings);
    return columns;
  }

  /// The most offsets that the wall with its footing and coping covers side by side.
  long width() {
    return width;
  }

  /// The part of the body at a height: that of the last course whose band holds it.
  private Part course(int station, long height, Part body) {
    Part part = body;
    for (int i = 0; i < wall.courses().size(); i++) {
      TypeSpec.Course course = wall.courses().get(i);
      long counted = course.fromFoot() ? height - foot(station) : top(station) - height;
      long past = counted - course.offset();
      if (past < 0) {
        continue;
      }
      long within = course.every() == 0 ? past : past % course.every();
      if (within < course.deep()) {
        part = frame.structural(course.part(), PartClasses.WALL, "courses", i, "part");
      }
    }
    return part;
  }

  private void claim(long across, int station, long bottom, long top, Part part) {
    if (bottom <= top) {
      frame.columns.claim(
          across,
          station,
          Math.toIntExact(bottom),
          Math.toIntExact(top),
          part,
          PartClasses.WALL,
          null);
    }
  }

  /// Turns the wall back at an end where the ground behind it falls away. A return is as thick as
  /// the wall. Where a structure that the wall meets stands behind the end, there is none, and what
  /// that one has dug there is not read.
  private void turnBack(boolean start, List<Column> columns, List<Coping> copings) {
    long reach = returns();
    int end = start ? frame.first : frame.last();
    Position behind = frame.walk.cell(frame.left - 1, end);
    if (reach == 0
        || frame.joined.theirs(behind)
        || !frame.request.ground().fallsAway(behind.x(), behind.z(), frame.world(top(end)))) {
      return;
    }
    int[] stations = returnStations(start);
    for (int station = stations[0]; station <= stations[1]; station++) {
      var stands = new TreeSet<Long>();
      for (long across = frame.left - reach; across < frame.left; across++) {
        if (column(across, station, top(station), columns)) {
          stands.add(across);
          for (Position at : frame.walk.stretch(across, station)) {
            turned.add(flat(at));
            returnsOf.merge(flat(at), start ? 1 : 2, (a, b) -> a | b);
          }
        }
      }
      copings.add(new Coping(station, frame.left - reach, frame.left - 1, stands));
    }
  }
}
