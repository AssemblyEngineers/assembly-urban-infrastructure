package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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
import org.assemblyengine.authoring.api.RangeLine;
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
import urban_infrastructure.StructureMembers;

/// Places a bridge in one of two forms. Drawing places a path of its own, as points in order, each
/// at the height of the deck there. Picking a road makes the bridge carry it, and the range may
/// then narrow it to a stretch of the road, whose stations can be pointed at on the road's line. A
/// new bridge takes either form. A saved one keeps its own. [PlacingInputs.Forms] says whether the
/// ends of a stretch are written as stations or as positions.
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
  /// @param stationed whether it gives an end of a stretch and no path, so that only a road fits it
  /// @param forms how the ends of its stretch are written
  /// @param crossed what it passes over, none of which it can carry
  /// @param radii how many radii it writes, or -1 when it writes none
  private record Saved(
      boolean unsized,
      boolean drawn,
      boolean carried,
      boolean stationed,
      PlacingInputs.Forms forms,
      List<Name> crossed,
      int radii) {
    static final Saved NOTHING =
        new Saved(true, false, false, false, PlacingInputs.Forms.NEW, List.of(), -1);

    static Saved of(Element element) {
      boolean unsized =
          !element.has(Bridge.WIDTH.name()) && !element.has(StructureMembers.SECTION.name());
      boolean drawn = element.has(StructureMembers.PATH.name());
      boolean station = PlacingInputs.givesEnd(element);
      Name crosses = Bridge.CROSSES.name();
      var crossed =
          IntStream.range(0, element.has(crosses) ? element.count(crosses) : 0)
              .mapToObj(i -> element.element(crosses, i))
              .toList();
      return new Saved(
          unsized,
          drawn,
          element.has(StructureMembers.CARRIES.name()),
          station && !drawn,
          PlacingInputs.Forms.of(element),
          crossed,
          PlacingInputs.radii(element));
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
    private Optional<PlacingInputs.Stations> stretch = Optional.empty();
    // The picked road, and the one the stretch was given for. Neither names a saved road.
    private List<Name> picked = List.of();
    private List<Name> stretched = List.of();
    private List<RangeLine> lines = List.of();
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
          || !PlacingInputs.drawable(points, saved.radii())) {
        throw new ToolInputRefused();
      }
      path = List.of(PlacingInputs.path(points));
      return propose(List.of(new OverlayLine(points, OverlayStyle.PROPOSED)));
    }

    /// An empty selection takes a new bridge's road away. A bridge that the design has on a road
    /// refuses it, so that previewing an untouched selection leaves it as it was opened. A bridge
    /// that writes what `carries` does not allow beside it takes no road, and no bridge takes a
    /// road that it crosses.
    @Override
    public State pick(Name pick, List<Name> elements) {
      return take(pick, elements, List.of());
    }

    /// As [#pick], and gives the stations of the picked road as a line.
    @Override
    public State pickElements(Name pick, List<Element> elements) {
      List<RangeLine> line =
          elements.isEmpty()
              ? List.of()
              : PlacingInputs.stationLines(STATIONS, elements.getFirst(), HostLine.LINE);
      return take(pick, elements.stream().map(Element::name).toList(), line);
    }

    /// Takes a pick and the line of what it holds. A refusal leaves the session as it was.
    private State take(Name pick, List<Name> elements, List<RangeLine> line) {
      requirePickable(pick, elements);
      // Stations of one road are not those of another.
      boolean moved = !elements.isEmpty() && !stretched.isEmpty() && !stretched.equals(elements);
      Optional<PlacingInputs.Stations> kept = moved ? Optional.empty() : stretch;
      if (!elements.isEmpty() && kept.isPresent()) {
        PlacingInputs.requirePositions(
            kept.orElseThrow(), saved.forms(), cells(line), PlacingInputs.withoutRoad(true));
      }
      road =
          elements.isEmpty()
              ? List.of()
              : List.of(Edit.word(StructureMembers.CARRIES.name(), elements.getFirst()));
      picked = List.copyOf(elements);
      lines = line;
      stretch = kept;
      return propose(List.of());
    }

    private void requirePickable(Name pick, List<Name> elements) {
      if (!pick.equals(ROAD) || elements.size() > 1) {
        throw new ToolInputRefused();
      }
      if (!saved.takesRoad()) {
        throw new ToolInputRefused(
            "A bridge with a path, width, section or radius of its own cannot carry a road.");
      }
      if (!path.isEmpty()) {
        throw new ToolInputRefused("This bridge has a drawn path, so it cannot carry a road.");
      }
      if (saved.carried() && elements.isEmpty()) {
        throw new ToolInputRefused(
            "The tool cannot take away what this bridge carries. Pick another road to replace it.");
      }
      if (!elements.isEmpty() && saved.crossed().contains(elements.getFirst())) {
        throw new ToolInputRefused("This bridge crosses that road, so it cannot carry it.");
      }
    }

    @Override
    public State range(Name range, Rational from, Rational to) {
      if (!onRoad() || !range.equals(STATIONS)) {
        throw new ToolInputRefused();
      }
      var stations = PlacingInputs.stations(from, to);
      PlacingInputs.requirePositions(
          stations, saved.forms(), cells(lines), PlacingInputs.withoutRoad(!road.isEmpty()));
      stretch = Optional.of(stations);
      stretched = picked;
      return propose(List.of());
    }

    /// Proposes the members that place the bridge, and a width for a path that would have no deck.
    /// A bridge on a road has the road's deck, and the solver refuses a width beside `carries`.
    private State propose(List<OverlayMark> marks) {
      var edits = new ArrayList<Edit>(path);
      edits.addAll(road);
      // Stations are kept while the pick is empty, and written once their road is picked again.
      if (onRoad()) {
        stretch.ifPresent(
            stations -> edits.addAll(PlacingInputs.stretch(stations, saved.forms(), cells(lines))));
      }
      if (saved.unsized() && !path.isEmpty()) {
        edits.add(new Edit(Bridge.WIDTH.name(), Long.toString(NEW_WIDTH)));
      }
      preview = new State(List.of(), new Proposal(edits), marks, lines);
      return preview;
    }

    private boolean onRoad() {
      return saved.carried() || !road.isEmpty();
    }

    /// The cell of each station of a road's line, or none where the tool does not know them.
    private static List<Position> cells(List<RangeLine> line) {
      return line.isEmpty() ? List.of() : line.getFirst().cells();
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
