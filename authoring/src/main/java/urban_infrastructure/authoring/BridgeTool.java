package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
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
    return new Placing(Saved.NOTHING);
  }

  @Override
  public Session begin(Element element) {
    return new Placing(Saved.of(element));
  }

  /// What the design already writes of a bridge, none of which the tool can take away.
  ///
  /// @param unsized whether the bridge has nothing that draws its own deck
  /// @param drawn whether it has a path of its own, so that it can carry nothing
  /// @param carried whether it names what it carries, so that it has no path to draw
  /// @param stationed whether it has a station and no path, so that only a road fits it
  /// @param crossed what it passes over, none of which it can carry
  /// @param radii how many radii it writes, or -1 when it writes none
  private record Saved(
      boolean unsized,
      boolean drawn,
      boolean carried,
      boolean stationed,
      List<Name> crossed,
      int radii) {
    static final Saved NOTHING = new Saved(true, false, false, false, List.of(), -1);

    static Saved of(Element element) {
      boolean unsized =
          !element.has(Bridge.WIDTH.name()) && !element.has(StructureMembers.SECTION.name());
      boolean drawn = element.has(StructureMembers.PATH.name());
      boolean station =
          element.has(StructureMembers.FROM.name()) || element.has(StructureMembers.TO.name());
      Name crosses = Bridge.CROSSES.name();
      var crossed =
          IntStream.range(0, element.has(crosses) ? element.count(crosses) : 0)
              .mapToObj(i -> element.element(crosses, i))
              .toList();
      Name radius = StructureMembers.RADIUS.name();
      return new Saved(
          unsized,
          drawn,
          element.has(StructureMembers.CARRIES.name()),
          station && !drawn,
          crossed,
          element.has(radius) ? element.integers(radius).size() : -1);
    }

    /// Whether `carries` can stand beside what is written: it allows no path, width, section or
    /// radius.
    boolean takesRoad() {
      return carried || !drawn && unsized && radii < 0;
    }
  }

  /// One placing of a bridge, which holds the proposal so far. It has no points to drag.
  private static final class Placing implements Session {
    private final Saved saved;

    private List<Edit> path = List.of();
    private List<Edit> road = List.of();
    private List<Edit> stretch = List.of();
    private State preview = new State(List.of(), new Proposal(List.of()));

    Placing(Saved saved) {
      this.saved = saved;
    }

    @Override
    public State gesture(GestureInput input) {
      if (saved.carried()
          || saved.stationed()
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
    /// refuses it, so that previewing an untouched selection leaves it as it was opened. A bridge
    /// that writes what `carries` does not allow beside it takes no road, and no bridge takes a
    /// road that it crosses.
    @Override
    public State pick(Name pick, List<Name> elements) {
      if (!saved.takesRoad()
          || !path.isEmpty()
          || !pick.equals(ROAD)
          || elements.size() > 1
          || saved.carried() && elements.isEmpty()
          || !elements.isEmpty() && saved.crossed().contains(elements.getFirst())) {
        throw new ToolInputRefused();
      }
      if (elements.isEmpty()) {
        road = List.of();
      } else {
        road = List.of(Edit.word(StructureMembers.CARRIES.name(), elements.getFirst()));
      }
      return propose(List.of());
    }

    @Override
    public State range(Name range, Rational from, Rational to) {
      if (!onRoad() || !range.equals(STATIONS) || !span(from, to)) {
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
      // Studio holds typed stations for the whole session and goes on showing them, so they are
      // kept while the pick is empty and written once there is a road again.
      if (onRoad()) edits.addAll(stretch);
      if (saved.unsized() && !path.isEmpty()) {
        edits.add(new Edit(Bridge.WIDTH.name(), Long.toString(NEW_WIDTH)));
      }
      preview = new State(List.of(), new Proposal(edits), marks);
      return preview;
    }

    private boolean onRoad() {
      return saved.carried() || !road.isEmpty();
    }

    /// Whether the points can be a path: at least two, no two in a row in one column, and as many
    /// inner corners as the design has radii for.
    private boolean drawable(List<Position> points) {
      if (points.size() < 2
          || points.size() > LaidLine.MAX_CORNERS
          || saved.radii() >= 0 && saved.radii() != points.size() - 2) {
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
