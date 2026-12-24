package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.GestureInput;
import org.assemblyengine.authoring.api.OverlayLine;
import org.assemblyengine.authoring.api.OverlayStyle;
import org.assemblyengine.authoring.api.Point;
import org.assemblyengine.authoring.api.Proposal;
import org.assemblyengine.authoring.api.SequenceGesture;
import org.assemblyengine.authoring.api.SequenceInput;
import org.assemblyengine.authoring.api.Session;
import org.assemblyengine.authoring.api.State;
import org.assemblyengine.authoring.api.Tool;
import org.assemblyengine.authoring.api.ToolDeclaration;
import org.assemblyengine.authoring.api.ToolInputRefused;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.StructureMembers;

/// Draws the path of a bridge as points placed in order, each at the height of the deck there.
final class BridgeTool implements Tool {
  /// The narrowest deck that the default kit draws, which a new bridge starts with.
  private static final long NEW_WIDTH = 5;

  private static final Name NAME = new Name("bridge");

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
  }

  @Override
  public Session scratch(Name kind, Name element) {
    return new Drawing(true, false, -1);
  }

  @Override
  public Session begin(Element element) {
    boolean radius = element.has(StructureMembers.RADIUS.name());
    return new Drawing(
        !element.has(Bridge.WIDTH.name()) && !element.has(StructureMembers.SECTION.name()),
        element.has(StructureMembers.CARRIES.name()),
        radius ? element.integers(StructureMembers.RADIUS.name()).size() : -1);
  }

  /// One drawing of a path.
  private static final class Drawing implements Session {
    /// Whether the bridge needs a width before it can solve.
    private final boolean unsized;

    /// Whether the bridge carries something, and so has no path to draw.
    private final boolean carried;

    /// How many radii the design writes, or -1 when it writes none.
    private final int radii;

    private State preview = empty();

    Drawing(boolean unsized, boolean carried, int radii) {
      this.unsized = unsized;
      this.carried = carried;
      this.radii = radii;
    }

    private static State empty() {
      return new State(List.of(), new Proposal(List.of()));
    }

    @Override
    public State gesture(GestureInput input) {
      if (carried || !(input instanceof SequenceInput(var points)) || !drawable(points)) {
        throw new ToolInputRefused();
      }
      var edits = new ArrayList<Edit>();
      edits.add(
          new Edit(
              StructureMembers.PATH.name(),
              points.stream()
                  .map(at -> "[" + at.x() + "," + at.y() + "," + at.z() + "]")
                  .collect(Collectors.joining(",", "[", "]"))));
      if (unsized) {
        edits.add(new Edit(Bridge.WIDTH.name(), Long.toString(NEW_WIDTH)));
      }
      preview =
          new State(
              List.of(),
              new Proposal(edits),
              List.of(new OverlayLine(points, OverlayStyle.PROPOSED)));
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
}
