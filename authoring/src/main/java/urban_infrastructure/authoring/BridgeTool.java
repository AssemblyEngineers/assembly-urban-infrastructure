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

/// Places a bridge in one of two forms. Drawing places a path of its own, as points in order, each
/// at the height of the deck there. Picking a road makes the bridge carry it, and the range may
/// then narrow it to a stretch of the road. A new bridge takes either form. A saved one keeps its
/// own.
final class BridgeTool implements Tool {
  /// The narrowest deck that the default kit draws, which a new bridge on its own path starts with.
  private static final long NEW_WIDTH = 5;

  private static final Name NAME = new Name("bridge");
  private static final Name ROAD = new Name("road");
  private static final Name STATIONS = new Name("stations");

  static void register(AuthoringRegistry registry) {
    registry.tool(
        new ToolDeclaration(
            NAME,
            List.of(Bridge.KIND),
            List.of(),
            new BridgeTool(),
            List.of(new Pick(ROAD, List.of(ROAD), 0, 1)),
            List.of(new ToolRange(STATIONS)),
            Optional.of(new SequenceGesture(2, LaidLine.MAX_CORNERS, false))));
  }

  @Override
  public Session scratch(Name kind, Name element) {
    return new Placing(true, false, false, -1);
  }

  @Override
  public Session begin(Element element) {
    boolean unsized =
        !element.has(Bridge.WIDTH.name()) && !element.has(StructureMembers.SECTION.name());
    boolean radius = element.has(StructureMembers.RADIUS.name());
    return new Placing(
        unsized,
        element.has(StructureMembers.PATH.name()),
        element.has(StructureMembers.CARRIES.name()),
        radius ? element.integers(StructureMembers.RADIUS.name()).size() : -1);
  }

  /// One placing of a bridge, which holds the proposal so far. It has no points to drag.
  private static final class Placing implements Session {
    /// Whether the bridge has nothing that draws its own deck.
    private final boolean unsized;

    /// Whether the design gives the bridge a path of its own, so that it can carry nothing.
    private final boolean drawn;

    /// Whether the design names what the bridge carries, so that it has no path to draw.
    private final boolean carried;

    /// How many radii the design writes, or -1 when it writes none.
    private final int radii;

    private List<Edit> path = List.of();
    private List<Edit> road = List.of();
    private List<Edit> stretch = List.of();
    private State preview = new State(List.of(), new Proposal(List.of()));

    Placing(boolean unsized, boolean drawn, boolean carried, int radii) {
      this.unsized = unsized;
      this.drawn = drawn;
      this.carried = carried;
      this.radii = radii;
    }

    @Override
    public State gesture(GestureInput input) {
      if (carried
          || !road.isEmpty()
          || !(input instanceof SequenceInput(var points))
          || !drawable(points)) {
        throw new ToolInputRefused();
      }
      path =
          List.of(
              new Edit(
                  StructureMembers.PATH.name(),
                  points.stream()
                      .map(at -> "[" + at.x() + "," + at.y() + "," + at.z() + "]")
                      .collect(Collectors.joining(",", "[", "]"))));
      return propose(List.of(new OverlayLine(points, OverlayStyle.PROPOSED)));
    }

    /// An empty selection takes a new bridge's road away. A bridge that the design has on a road
    /// refuses it, so that previewing an untouched selection leaves it as it was opened.
    @Override
    public State pick(Name pick, List<Name> elements) {
      if (drawn
          || !path.isEmpty()
          || !pick.equals(ROAD)
          || elements.size() > 1
          || carried && elements.isEmpty()) {
        throw new ToolInputRefused();
      }
      if (elements.isEmpty()) {
        road = List.of();
        stretch = List.of();
      } else {
        road = List.of(Edit.word(StructureMembers.CARRIES.name(), elements.getFirst()));
      }
      return propose(List.of());
    }

    @Override
    public State range(Name range, Rational from, Rational to) {
      boolean onRoad = carried || !road.isEmpty();
      if (!onRoad || !range.equals(STATIONS) || !span(from, to)) {
        throw new ToolInputRefused();
      }
      stretch =
          List.of(
              new Edit(StructureMembers.FROM.name(), Long.toString(from.numerator())),
              new Edit(StructureMembers.TO.name(), Long.toString(to.numerator())));
      return propose(List.of());
    }

    /// Proposes the members that place the bridge, and a width for a path that would have no deck.
    /// A bridge on a road has the road's deck, and the solver refuses a width beside `carries`.
    private State propose(List<OverlayMark> marks) {
      var edits = new ArrayList<Edit>(path);
      edits.addAll(road);
      edits.addAll(stretch);
      if (unsized && !path.isEmpty()) {
        edits.add(new Edit(Bridge.WIDTH.name(), Long.toString(NEW_WIDTH)));
      }
      preview = new State(List.of(), new Proposal(edits), marks);
      return preview;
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

    /// Whether the two are whole stations of a line, the first below the last.
    private static boolean span(Rational from, Rational to) {
      return from.denominator() == 1
          && to.denominator() == 1
          && from.numerator() >= 0
          && from.numerator() < to.numerator()
          && to.numerator() < Solved.MAX_STATIONS;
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
      preview = new State(List.of(), new Proposal(List.of()));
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
}
