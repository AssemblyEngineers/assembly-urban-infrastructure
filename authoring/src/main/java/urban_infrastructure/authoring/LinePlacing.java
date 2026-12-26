package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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
import urban_infrastructure.StructureMembers;

/// One placing of a structure that follows a line, in one of two forms, which holds the proposal so
/// far. Drawing places a path of its own, as points in order. Picking a road makes the structure
/// carry it, and the range may then narrow it to a stretch of the road, whose stations can be
/// pointed at on the road's line. A new structure takes either form. A saved one keeps its own.
/// [PlacingInputs.Forms] says whether the ends of a stretch are written as stations or as
/// positions. It has no points to drag.
///
/// The tools of the kinds differ in what keeps a saved structure off a road and in what they give a
/// new path beside it, which [Saved] says.
final class LinePlacing implements Session {
  private static final Name ROAD = new Name("road");
  private static final Name STATIONS = new Name("stations");

  /// What the refusals of one kind's tool say of it.
  ///
  /// @param noun what the structure is called
  /// @param ownMembers the members that, written by a saved one, keep it off a road
  record Words(String noun, String ownMembers) {}

  /// What the design already writes of a structure, none of which the tool can take away.
  ///
  /// @param takesRoad whether `carries` can stand beside what is written
  /// @param carried whether it names what it carries, so that it has no path to draw
  /// @param stationed whether it gives an end of a stretch and no path, so that only a road fits it
  /// @param forms how the ends of its stretch are written
  /// @param crossed what it passes over, none of which it can carry
  /// @param radii how many radii it writes, or -1 when it writes none
  /// @param besidePath what a drawn path is given beside it
  record Saved(
      Words words,
      boolean takesRoad,
      boolean carried,
      boolean stationed,
      PlacingInputs.Forms forms,
      List<Name> crossed,
      int radii,
      List<Edit> besidePath) {
    /// A structure that the design does not have yet.
    static Saved nothing(Words words, List<Edit> besidePath) {
      return new Saved(
          words, true, false, false, PlacingInputs.Forms.NEW, List.of(), -1, besidePath);
    }

    /// A saved structure. `carries` allows no path and no radius beside it, and none of what the
    /// kind holds against it.
    ///
    /// @param free whether it writes none of the members of its own kind that `carries` does not
    ///   allow beside it
    static Saved of(
        Element element, Words words, boolean free, List<Name> crossed, List<Edit> besidePath) {
      boolean drawn = element.has(StructureMembers.PATH.name());
      boolean carried = element.has(StructureMembers.CARRIES.name());
      int radii = PlacingInputs.radii(element);
      return new Saved(
          words,
          carried || !drawn && free && radii < 0,
          carried,
          PlacingInputs.givesEnd(element) && !drawn,
          PlacingInputs.Forms.of(element),
          crossed,
          radii,
          besidePath);
    }
  }

  /// The tool of a kind: an open path, a pick of one road and a range of its stations.
  static ToolDeclaration declaration(Name name, Name kind, Tool tool) {
    return new ToolDeclaration(
        name,
        List.of(kind),
        List.of(),
        tool,
        List.of(new Pick(ROAD, List.of(ROAD), 0, 1)),
        List.of(new ToolRange(STATIONS)),
        Optional.of(new SequenceGesture(2, LaidLine.MAX_CORNERS, false)));
  }

  private final Saved saved;

  private List<Edit> path = List.of();
  private List<Edit> road = List.of();
  private Optional<PlacingInputs.Stations> stretch = Optional.empty();
  // The picked road, and the one the stretch was given for. Neither names a saved road.
  private List<Name> picked = List.of();
  private List<Name> stretched = List.of();
  private List<RangeLine> lines = List.of();
  private State preview = new State(List.of(), new Proposal(List.of()));

  LinePlacing(Saved saved) {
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

  /// An empty selection takes a new structure's road away. A structure that the design has on a
  /// road refuses it, so that previewing an untouched selection leaves it as it was opened. One
  /// that writes what `carries` does not allow beside it takes no road, and none takes a road that
  /// it crosses.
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
    String noun = saved.words().noun();
    if (!pick.equals(ROAD) || elements.size() > 1) {
      throw new ToolInputRefused();
    }
    if (!saved.takesRoad()) {
      throw new ToolInputRefused(
          "A "
              + noun
              + " with a "
              + saved.words().ownMembers()
              + " of its own cannot carry a road.");
    }
    if (!path.isEmpty()) {
      throw new ToolInputRefused("This " + noun + " has a drawn path, so it cannot carry a road.");
    }
    if (saved.carried() && elements.isEmpty()) {
      throw new ToolInputRefused(
          "The tool cannot take away what this "
              + noun
              + " carries. Pick another road to replace it.");
    }
    if (!elements.isEmpty() && saved.crossed().contains(elements.getFirst())) {
      throw new ToolInputRefused("This " + noun + " crosses that road, so it cannot carry it.");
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

  /// Proposes the members that place the structure, and beside a drawn path what its kind gives it.
  /// A structure on a road takes all that from the road.
  private State propose(List<OverlayMark> marks) {
    var edits = new ArrayList<Edit>(path);
    edits.addAll(road);
    // Stations are kept while the pick is empty, and written once their road is picked again.
    if (onRoad()) {
      stretch.ifPresent(
          stations -> edits.addAll(PlacingInputs.stretch(stations, saved.forms(), cells(lines))));
    }
    if (!path.isEmpty()) {
      edits.addAll(saved.besidePath());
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
