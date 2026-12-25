package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.GestureInput;
import org.assemblyengine.authoring.api.OverlayLine;
import org.assemblyengine.authoring.api.OverlayMark;
import org.assemblyengine.authoring.api.OverlayStyle;
import org.assemblyengine.authoring.api.Pick;
import org.assemblyengine.authoring.api.Point;
import org.assemblyengine.authoring.api.Proposal;
import org.assemblyengine.authoring.api.SequenceGesture;
import org.assemblyengine.authoring.api.SequenceInput;
import org.assemblyengine.authoring.api.Session;
import org.assemblyengine.authoring.api.State;
import org.assemblyengine.authoring.api.Tool;
import org.assemblyengine.authoring.api.ToolDeclaration;
import org.assemblyengine.authoring.api.ToolInputRefused;
import org.assemblyengine.authoring.api.ToolRange;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.Solved;
import urban_infrastructure.StructureMembers;

/// The two tools that place a bridge. `bridge` draws a path of its own as points placed in order,
/// each at the height of the deck there. `bridge_on_road` picks a road for the bridge to carry and
/// the stretch of it to span. They are two because Studio gives a tool that takes drawn points no
/// way to pick an element or set stations.
final class BridgeTool implements Tool {
  /// The narrowest deck that the default kit draws, which a new bridge starts with.
  private static final long NEW_WIDTH = 5;

  private static final Name NAME = new Name("bridge");
  private static final Name ON_ROAD = new Name("bridge_on_road");
  private static final Name ROAD = new Name("road");
  private static final Name STATIONS = new Name("stations");

  static void register(AuthoringRegistry registry) {
    registry.tool(
        new ToolDeclaration(
            NAME,
            List.of(Bridge.KIND),
            List.of(),
            new BridgeTool(),
            List.of(),
            List.of(),
            Optional.of(new SequenceGesture(2, LaidLine.MAX_CORNERS, false))));
    registry.tool(
        new ToolDeclaration(
            ON_ROAD,
            List.of(Bridge.KIND),
            List.of(),
            new OnRoad(),
            List.of(new Pick(ROAD, List.of(ROAD), 1, 1)),
            List.of(new ToolRange(STATIONS))));
  }

  @Override
  public Session scratch(Name kind, Name element) {
    return new Drawing(true, false, -1);
  }

  @Override
  public Session begin(Element element) {
    boolean radius = element.has(StructureMembers.RADIUS.name());
    return new Drawing(
        unsized(element),
        element.has(StructureMembers.CARRIES.name()),
        radius ? element.integers(StructureMembers.RADIUS.name()).size() : -1);
  }

  private static boolean unsized(Element element) {
    return !element.has(Bridge.WIDTH.name()) && !element.has(StructureMembers.SECTION.name());
  }

  /// The tool that places a bridge on a road.
  private static final class OnRoad implements Tool {
    @Override
    public Session scratch(Name kind, Name element) {
      return new Carrying(true, false, false);
    }

    @Override
    public Session begin(Element element) {
      return new Carrying(
          unsized(element),
          element.has(StructureMembers.PATH.name()),
          element.has(StructureMembers.CARRIES.name()));
    }
  }

  /// What the session of either tool holds, which is the proposal so far. Neither has points to
  /// drag.
  private abstract static class Placing implements Session {
    /// Whether the bridge needs a width before it can solve.
    private final boolean unsized;

    private State preview = empty();

    Placing(boolean unsized) {
      this.unsized = unsized;
    }

    private static State empty() {
      return new State(List.of(), new Proposal(List.of()));
    }

    /// Proposes the members that place the line, and a width for a bridge that has none.
    final State propose(List<Edit> line, List<OverlayMark> marks) {
      var edits = new ArrayList<Edit>(line);
      if (unsized) {
        edits.add(new Edit(Bridge.WIDTH.name(), Long.toString(NEW_WIDTH)));
      }
      preview = new State(List.of(), new Proposal(edits), marks);
      return preview;
    }

    @Override
    public State state() {
      return preview;
    }

    @Override
    public Proposal commit() {
      return preview.proposal();
    }

    @Override
    public void cancel() {
      preview = empty();
    }

    @Override
    public State move(Name handle, int index, Point to) {
      throw new ToolInputRefused();
    }

    @Override
    public State insert(Name handle, int index, Point at) {
      throw new ToolInputRefused();
    }

    @Override
    public State remove(Name handle, int index) {
      throw new ToolInputRefused();
    }
  }

  /// One drawing of a path.
  private static final class Drawing extends Placing {
    /// Whether the bridge carries something, and so has no path to draw.
    private final boolean carried;

    /// How many radii the design writes, or -1 when it writes none.
    private final int radii;

    Drawing(boolean unsized, boolean carried, int radii) {
      super(unsized);
      this.carried = carried;
      this.radii = radii;
    }

    @Override
    public State gesture(GestureInput input) {
      if (carried || !(input instanceof SequenceInput(var points)) || !drawable(points)) {
        throw new ToolInputRefused();
      }
      Edit path =
          new Edit(
              StructureMembers.PATH.name(),
              points.stream()
                  .map(at -> "[" + at.x() + "," + at.y() + "," + at.z() + "]")
                  .collect(Collectors.joining(",", "[", "]")));
      return propose(List.of(path), List.of(new OverlayLine(points, OverlayStyle.PROPOSED)));
    }

    /// Whether the points can be a path: at least two, no two in a row in one column, and as many
    /// inner corners as the design has radii for.
    private boolean drawable(List<Position> points) {
      if (points.size() < 2
          || points.size() > LaidLine.MAX_CORNERS
          || radii >= 0 && radii != points.size() - 2) {
        return false;
      }
      for (int i = 1; i < points.size(); i++) {
        if (points.get(i).x() == points.get(i - 1).x()
            && points.get(i).z() == points.get(i - 1).z()) {
          return false;
        }
      }
      return true;
    }
  }

  /// One placing of a bridge on a road. The pick names the road, and the range may then narrow the
  /// bridge to a stretch of it. Left alone, the design's `from` and `to` stand.
  private static final class Carrying extends Placing {
    /// Whether the bridge has a path of its own, and so can carry nothing.
    private final boolean drawn;

    /// Whether the design already names what the bridge carries.
    private final boolean carried;

    private List<Edit> road = List.of();
    private List<Edit> stretch = List.of();

    Carrying(boolean unsized, boolean drawn, boolean carried) {
      super(unsized);
      this.drawn = drawn;
      this.carried = carried;
    }

    @Override
    public State pick(Name pick, List<Name> elements) {
      if (drawn || !pick.equals(ROAD) || elements.size() != 1) {
        throw new ToolInputRefused();
      }
      road = List.of(Edit.word(StructureMembers.CARRIES.name(), elements.getFirst()));
      return placed();
    }

    @Override
    public State range(Name range, Rational from, Rational to) {
      boolean onRoad = carried || !road.isEmpty();
      if (drawn || !onRoad || !range.equals(STATIONS) || !span(from, to)) {
        throw new ToolInputRefused();
      }
      stretch =
          List.of(
              new Edit(StructureMembers.FROM.name(), Long.toString(from.numerator())),
              new Edit(StructureMembers.TO.name(), Long.toString(to.numerator())));
      return placed();
    }

    /// Whether the two are whole stations of a line, the first below the last.
    private static boolean span(Rational from, Rational to) {
      return from.denominator() == 1
          && to.denominator() == 1
          && from.numerator() >= 0
          && from.numerator() < to.numerator()
          && to.numerator() < Solved.MAX_STATIONS;
    }

    private State placed() {
      var line = new ArrayList<Edit>(road);
      line.addAll(stretch);
      return propose(line, List.of());
    }
  }
}
