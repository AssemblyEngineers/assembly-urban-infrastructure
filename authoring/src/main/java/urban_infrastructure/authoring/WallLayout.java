package urban_infrastructure.authoring;

import java.util.NavigableSet;
import java.util.OptionalLong;
import java.util.TreeSet;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;

/// A wall's own body: its top, its columns down to bearing with their batter, the courses, the
/// coping, the footing and the returns.
///
/// The line is the front of the top. The front is to the right and the thickness goes left, so the
/// top covers the offsets from `1 - thick` to 0.
final class WallLayout {
  private final Frame frame;
  private final TypeSpec.Wall wall;
  private final long[] tops;
  private final long[] feet;

  /// The parts of one solve's wall.
  private record Parts(Part wall, Part footing) {}

  private WallLayout(Frame frame) {
    this.frame = frame;
    this.wall = frame.spec.wall();
    this.tops = new long[frame.length + 1];
    this.feet = new long[frame.length + 1];
  }

  /// Sets the outermost columns of the structure, and the height of the top and of the foot at each
  /// station.
  static WallLayout of(Frame frame) {
    var layout = new WallLayout(frame);
    frame.left = 1 - layout.wall.thick();
    frame.right = 0;
    for (int k = 0; k <= frame.length; k++) {
      layout.tops[k] = layout.topAt(frame.first + k);
      layout.feet[k] = layout.footAt(frame.first + k, layout.tops[k]);
    }
    return layout;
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
    for (long across : new long[] {1, -wall.thick()}) {
      for (Position at : frame.walk.stretch(across, station)) {
        highest = Math.max(highest, frame.request.ground().surface(at.x(), at.z()));
      }
    }
    return highest - frame.base + choices.topUp().orElse(wall.topUp());
  }

  /// The lowest block of a column: directly above the lowest bearing under its stretch, or empty
  /// when a block of it has none.
  private OptionalLong bottom(long across, int station) {
    long lowest = Long.MAX_VALUE;
    for (Position at : frame.walk.stretch(across, station)) {
      OptionalLong found = frame.request.ground().bearing(at.x(), at.z());
      if (found.isEmpty()) {
        return OptionalLong.empty();
      }
      lowest = Math.min(lowest, found.getAsLong() - frame.base + 1);
    }
    return OptionalLong.of(lowest);
  }

  /// Whether the ground stands at or above the wall's top under every block of a column's stretch,
  /// so that there is no wall there.
  private boolean buried(long across, int station) {
    Ground ground = frame.request.ground();
    return frame.walk.stretch(across, station).stream()
        .allMatch(at -> ground.surface(at.x(), at.z()) - frame.base >= top(station));
  }

  /// The highest block of the column `out` blocks past the top's edge on a side with a batter: the
  /// first at whose depth the face stands that far out.
  private static long under(long top, long out, Ratio batter) {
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
          throw frame.ground("a column of the wall", station);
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
    for (int k = 0; k <= frame.length; k++) {
      body(frame.first + k, parts);
    }
    returns(true, parts);
    returns(false, parts);
  }

  private void body(int station, Parts parts) {
    long top = top(station);
    long front = reach(station, top, 1, wall.batter());
    long back = reach(station, top, -1, wall.batterBack());
    var stands = new TreeSet<Long>();
    boolean built = false;
    for (long across = frame.left - back; across <= frame.right + front; across++) {
      long high = top;
      if (across > frame.right) {
        high = under(top, across - frame.right, wall.batter());
      } else if (across < frame.left) {
        high = under(top, frame.left - across, wall.batterBack());
      }
      if (column(across, station, high, parts)) {
        built = true;
        if (high == top) {
          stands.add(across);
        }
      }
    }
    coping(station, frame.left - wall.copingOut(), frame.right + wall.copingOut(), stands);
    if (built && parts.footing() != null) {
      for (long out = 1; out <= wall.footingOut(); out++) {
        base(frame.right + front + out, station, top, parts);
        base(frame.left - back - out, station, top, parts);
      }
    }
  }

  /// Lays the coping of the offsets from one to another that are on a column that reaches the top,
  /// or at most `coping_out` beside one.
  private void coping(int station, long from, long to, NavigableSet<Long> stands) {
    if (wall.coping().isEmpty()) {
      return;
    }
    Part part = frame.structural(wall.coping().get(), PartClasses.WALL, "coping", -1, "coping");
    int above = Math.toIntExact(top(station) + 1);
    for (long across = from; across <= to; across++) {
      Long near = stands.ceiling(across - wall.copingOut());
      if (near != null && near <= across + wall.copingOut()) {
        frame.columns.claim(across, station, above, above, part, PartClasses.WALL, null);
      }
    }
  }

  /// The footing of a column beyond the foot of the wall.
  private void base(long across, int station, long top, Parts parts) {
    OptionalLong bottom = bottom(across, station);
    if (bottom.isPresent()) {
      long high = Math.min(bottom.getAsLong() + wall.footingDeep() - 1, top);
      claim(across, station, bottom.getAsLong(), high, parts.footing());
    }
  }

  /// One column of the body from a height down to its own bearing. It says whether there is one,
  /// which there is not where the ground stands at or above the wall's top.
  private boolean column(long across, int station, long high, Parts parts) {
    if (buried(across, station)) {
      return false;
    }
    OptionalLong found = bottom(across, station);
    if (found.isEmpty()) {
      throw frame.ground("a column of the wall", station);
    }
    long bottom = found.getAsLong();
    boolean stands = bottom <= high;
    if (parts.footing() != null) {
      claim(
          across,
          station,
          bottom,
          Math.min(bottom + wall.footingDeep() - 1, high),
          parts.footing());
      bottom += wall.footingDeep();
    }
    Part run = null;
    long from = bottom;
    for (long height = bottom; height <= high; height++) {
      Part part = course(station, height, parts.wall());
      if (run != null && !part.equals(run)) {
        claim(across, station, from, height - 1, run);
        from = height;
      }
      run = part;
    }
    if (run != null) {
      claim(across, station, from, high, run);
    }
    return stands;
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
  /// the wall.
  private void returns(boolean start, Parts parts) {
    long reach = frame.request.choices().returns().orElse(wall.returns());
    int end = start ? frame.first : frame.last();
    Position behind = frame.walk.cell(frame.left - 1, end);
    if (reach == 0
        || !frame.request.ground().fallsAway(behind.x(), behind.z(), frame.world(top(end)))) {
      return;
    }
    int thick = (int) Math.min(wall.thick(), frame.length + 1);
    int from = start ? frame.first : frame.last() + 1 - thick;
    for (int station = from; station < from + thick; station++) {
      var stands = new TreeSet<Long>();
      for (long across = frame.left - reach; across < frame.left; across++) {
        if (column(across, station, top(station), parts)) {
          stands.add(across);
        }
      }
      coping(station, frame.left - reach, frame.left - 1, stands);
    }
  }
}
