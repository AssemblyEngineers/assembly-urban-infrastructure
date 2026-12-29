package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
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
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.Fixtures;
import urban_infrastructure.HostSlots;
import urban_infrastructure.StructureMembers;

/// Places fixtures in one of three forms. Drawing places a path of their own, as points in order,
/// each at the height of the line there. Picking a structure puts the parts at a slot that its
/// solve has, the parapet before any other, and refuses one that is not solved or has no slot.
/// Picking a road puts them beside it, on both sides. The range narrows what was picked to a
/// stretch. Its stations can be pointed at on a picked road, and on a picked structure that has a
/// path of its own. A new element takes any of the three, and is given a part and, on what was
/// picked, a spacing and the road to face. A saved one keeps its form and what it writes, also a
/// slot that its structure no longer has. [PlacingInputs.Forms] says whether the ends of a stretch
/// are written as stations or as positions.
final class FixturesTool implements Tool {
  /// A part that both shipped kits have, so that a new element can be solved at once.
  private static final Name NEW_PART = new Name("lamp_single");

  /// The slot that new fixtures go to on a structure that has it: both parapets of a bridge.
  private static final String PARAPET = "parapet";

  private static final Name NEW_SIDE = new Name("both");

  /// What new fixtures on a picked element face: [#NEW_PART] has an arm to one side, which is to
  /// reach toward the roadway.
  private static final Name NEW_FACES = new Name("road");

  /// The first column from which the arm of a lamp stays off a road 7 blocks wide, which is two
  /// lanes of 3 and the line between them. So a lamp stands beside such a road or a narrower one
  /// and nothing of it over the road. A wider road has its places skipped as `in_roadway`.
  private static final long NEW_OFFSET = 5;

  /// The spacing on a picked structure or road. Left out beside a road it is 24 blocks, and a short
  /// stretch of stations may then hold no part at all.
  private static final long NEW_EVERY = 8;

  private static final Name NAME = new Name("fixtures");
  private static final Name STRUCTURE = new Name("structure");
  private static final Name ROAD = new Name("road");
  private static final Name STATIONS = new Name("stations");

  static void register(AuthoringRegistry registry) {
    registry.tool(
        new ToolDeclaration(
            NAME,
            List.of(Fixtures.KIND),
            List.of(),
            new FixturesTool(),
            List.of(
                new Pick(STRUCTURE, List.of(Bridge.KIND), 0, 1),
                new Pick(ROAD, List.of(ROAD), 0, 1)),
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

  /// What the design already writes of an element, none of which the tool can take away.
  ///
  /// @param parted whether it names its part, as every saved element does. The member is required,
  ///   so the element refuses to be asked for it
  /// @param drawn whether it has a path of its own
  /// @param carries the element that it carries, when it names one
  /// @param slotted whether it names a slot
  /// @param stationed whether it gives an end of a stretch and no path, so that only a host fits it
  /// @param forms how the ends of its stretch are written
  /// @param side the side it writes, when it writes one
  /// @param offset the offset it writes, when it writes one
  /// @param radii how many radii it writes, or -1 when it writes none
  /// @param graded whether it writes a steepest grade
  private record Saved(
      boolean parted,
      boolean drawn,
      Optional<Name> carries,
      boolean slotted,
      boolean stationed,
      PlacingInputs.Forms forms,
      OptionalInt side,
      OptionalLong offset,
      int radii,
      boolean graded) {
    static final Saved NOTHING =
        new Saved(
            false,
            false,
            Optional.empty(),
            false,
            false,
            PlacingInputs.Forms.NEW,
            OptionalInt.empty(),
            OptionalLong.empty(),
            -1,
            false);

    static Saved of(Element element) {
      boolean drawn = element.has(StructureMembers.PATH.name());
      boolean station = PlacingInputs.givesEnd(element);
      Name side = Fixtures.SIDE.name();
      Name offset = Fixtures.OFFSET.name();
      return new Saved(
          true,
          drawn,
          element.has(StructureMembers.CARRIES.name())
              ? Optional.of(element.element(StructureMembers.CARRIES.name()))
              : Optional.empty(),
          element.has(Fixtures.SLOT.name()),
          station && !drawn,
          PlacingInputs.Forms.of(element),
          element.has(side) ? OptionalInt.of(element.choice(side)) : OptionalInt.empty(),
          element.has(offset) ? OptionalLong.of(element.integer(offset)) : OptionalLong.empty(),
          PlacingInputs.radii(element),
          element.has(StructureMembers.MAX_GRADE.name()));
    }

    boolean carried() {
      return carries.isPresent();
    }

    /// Whether it can be given a path, which stands beside no `carries`, `slot` or station.
    boolean takesPath() {
      return !carried() && !slotted && !stationed && fits(side, offset);
    }

    /// Whether it can be put at a slot, which allows no side, offset, radius or steepest grade
    /// beside it. One that follows the line of what it carries keeps that form. This and
    /// [#takesRoad] are not asked of one with a path, which takes no pick at all.
    boolean takesStructure() {
      return (slotted || !carried()) && side.isEmpty() && offset.isEmpty() && radii < 0 && !graded;
    }

    /// Whether it can be put beside a road, which has no slot.
    boolean takesRoad() {
      return !slotted && radii < 0 && fits(sideBesideRoad(), offsetBesideRoad());
    }

    /// The side it has beside a road: the one it writes, and both for one that had no line and
    /// writes none.
    OptionalInt sideBesideRoad() {
      return carried() || side.isPresent() ? side : OptionalInt.of(Fixtures.SIDE_BOTH);
    }

    /// The offset it has beside a road: the one it writes, and the new one for one that had no
    /// line, writes none and does not stand on the line.
    OptionalLong offsetBesideRoad() {
      boolean onLine = sideBesideRoad().orElse(Fixtures.SIDE_CENTER) == Fixtures.SIDE_CENTER;
      return carried() || onLine || offset.isPresent() ? offset : OptionalLong.of(NEW_OFFSET);
    }

    /// Whether the solver takes the two together: no offset for parts on the line, and 1 or more
    /// for both sides of it.
    private static boolean fits(OptionalInt side, OptionalLong offset) {
      int word = side.orElse(Fixtures.SIDE_CENTER);
      if (word == Fixtures.SIDE_CENTER) {
        return offset.isEmpty();
      }
      return word != Fixtures.SIDE_BOTH || offset.orElse(0) > 0;
    }
  }

  /// One placing of an element, which holds the proposal so far. It has no points to drag.
  private static final class Placing implements Session {
    private final Saved saved;

    private List<Edit> path = List.of();

    /// The picked structure and the picked road, each of no element or one, never both of one.
    private List<Name> structure = List.of();

    private List<Name> road = List.of();

    /// The slot to write for the picked structure, empty where the element keeps the one it has.
    private Optional<Name> slot = Optional.empty();

    /// The stations of what each pick holds, as far as its element gives them.
    private List<RangeLine> structureLines = List.of();

    private List<RangeLine> roadLines = List.of();
    private Optional<PlacingInputs.Stations> stretch = Optional.empty();
    // The picked road that the stretch was given for, or none.
    private List<Name> stretched = List.of();
    private State preview = new State(List.of(), new Proposal(List.of()));

    Placing(Saved saved) {
      this.saved = saved;
    }

    @Override
    public State gesture(GestureInput input) {
      if (!saved.takesPath()
          || !structure.isEmpty()
          || !road.isEmpty()
          || !(input instanceof SequenceInput(var points))
          || !PlacingInputs.drawable(points, saved.radii())) {
        throw new ToolInputRefused();
      }
      path = List.of(PlacingInputs.path(points));
      return propose(List.of(new OverlayLine(points, OverlayStyle.PROPOSED)));
    }

    /// An empty selection takes away what that pick held. A saved element that carries something
    /// refuses it, so that previewing an untouched selection leaves it as it was opened.
    @Override
    public State pick(Name pick, List<Name> elements) {
      return take(pick, elements, List.of(), Optional.empty());
    }

    /// As [#pick], and keeps the stations of what was picked as a line. A structure that carries a
    /// road writes no line of its own, and the road's heights are not to be had from it, so it
    /// gives none.
    @Override
    public State pickElements(Name pick, List<Element> elements) {
      Name member = pick.equals(STRUCTURE) ? StructureMembers.PATH.name() : HostLine.LINE;
      List<RangeLine> line =
          elements.isEmpty()
              ? List.of()
              : PlacingInputs.stationLines(STATIONS, elements.getFirst(), member);
      return take(
          pick, elements.stream().map(Element::name).toList(), line, elements.stream().findFirst());
    }

    /// Takes a pick and the line of what it holds. A refusal leaves the session as it was.
    ///
    /// @param host the picked element, where the caller could read it
    private State take(
        Name pick, List<Name> elements, List<RangeLine> line, Optional<Element> host) {
      requirePickable(pick, elements);
      boolean ofStructure = pick.equals(STRUCTURE);
      Optional<Name> onSlot =
          ofStructure && !elements.isEmpty() ? slotFor(elements.getFirst(), host) : slot;
      List<Name> onStructure = ofStructure ? List.copyOf(elements) : structure;
      List<Name> onRoad = ofStructure ? road : List.copyOf(elements);
      List<RangeLine> lineOfRoad = ofStructure ? roadLines : line;

      // Stations of one road are not those of another.
      boolean moved =
          !ofStructure && !onRoad.isEmpty() && !stretched.isEmpty() && !stretched.equals(onRoad);
      Optional<PlacingInputs.Stations> kept = moved ? Optional.empty() : stretch;
      boolean written = !onStructure.isEmpty() || !onRoad.isEmpty();
      if (written && kept.isPresent()) {
        PlacingInputs.requirePositions(
            kept.orElseThrow(),
            saved.forms(),
            cells(lineOfRoad),
            withoutCells(onStructure, onRoad));
      }

      structure = onStructure;
      slot = onSlot;
      road = onRoad;
      structureLines = ofStructure ? line : structureLines;
      roadLines = lineOfRoad;
      stretch = kept;
      return propose(List.of());
    }

    /// The slot to write for a picked structure, empty where the element keeps the one it writes.
    /// Which slots a structure has is only in its solve, so a new element cannot go to one whose
    /// solve cannot be read.
    private Optional<Name> slotFor(Name picked, Optional<Element> host) {
      // What a saved element carries already is left as it was opened, whatever its solve says now.
      if (saved.carries().equals(Optional.of(picked))) {
        return Optional.empty();
      }
      String name = picked.text();
      if (host.isEmpty()) {
        return keptSlot(
            "The tool cannot read the slots of " + name + ". Solve it, then pick it again.");
      }
      HostSlots solved;
      try {
        solved = HostSlots.read(host.orElseThrow().dataFile(StructureMembers.SOLVED.name()));
      } catch (IllegalStateException unsolved) {
        return keptSlot(
            name + " is not solved, so its slots are unknown. Solve it, then pick it again.");
      } catch (LoweringRefusal unreadable) {
        return keptSlot(
            "The solved file of " + name + " cannot be read. Solve it again, then pick it.");
      }
      List<String> slots = solved.slots().stream().map(slot -> slot.name().text()).toList();
      if (slots.isEmpty()) {
        String instead =
            saved.slotted()
                ? "Pick a structure that has one."
                : "Draw the fixtures with a path of their own instead.";
        throw new ToolInputRefused(name + " has no slots, so no part can go to one. " + instead);
      }
      return saved.slotted() ? Optional.empty() : Optional.of(newSlot(slots));
    }

    /// A saved element that writes a slot can go to a structure whose slots are unknown, since
    /// nothing has to be chosen for it. The solve says whether the structure has that slot.
    private Optional<Name> keptSlot(String refusal) {
      if (saved.slotted()) {
        return Optional.empty();
      }
      throw new ToolInputRefused(refusal);
    }

    /// The parapet where the structure has one, else the first slot of its solve. Where the two
    /// sides of a slot are both there, the name without a side stands for them.
    private static Name newSlot(List<String> slots) {
      if (holds(slots, PARAPET)) {
        return new Name(PARAPET);
      }
      String first = slots.getFirst();
      String both = first.replaceFirst("_(left|right)$", "");
      return new Name(holds(slots, both) ? both : first);
    }

    private static boolean holds(List<String> slots, String slot) {
      return slots.contains(slot)
          || slots.contains(slot + "_left") && slots.contains(slot + "_right");
    }

    private void requirePickable(Name pick, List<Name> elements) {
      boolean ofStructure = pick.equals(STRUCTURE);
      if (!ofStructure && !pick.equals(ROAD) || elements.size() > 1) {
        throw new ToolInputRefused();
      }
      if (saved.drawn() || !path.isEmpty()) {
        throw new ToolInputRefused(
            "Fixtures with a path of their own cannot be put on a picked element.");
      }
      if (saved.carried() && elements.isEmpty()) {
        throw new ToolInputRefused(
            "The tool cannot take away what these fixtures carry. Pick another to replace it.");
      }
      if (!elements.isEmpty()) {
        requireTakes(ofStructure);
      }
    }

    /// An element of one pick can be picked where the saved element allows that form and the other
    /// pick holds nothing.
    private void requireTakes(boolean ofStructure) {
      if (ofStructure && !saved.takesStructure()) {
        throw new ToolInputRefused(
            "These fixtures write a side, offset, radius or max_grade, or follow a line, so they"
                + " cannot go to a slot.");
      }
      if (!ofStructure && !saved.takesRoad()) {
        throw new ToolInputRefused(
            "These fixtures write a slot or radius, or a side and offset that do not fit beside a"
                + " road.");
      }
      if (!(ofStructure ? road : structure).isEmpty()) {
        String other = ofStructure ? "road" : "structure";
        throw new ToolInputRefused("A " + other + " is picked already. Clear it first.");
      }
    }

    @Override
    public State range(Name range, Rational from, Rational to) {
      if (!hosted() || !range.equals(STATIONS)) {
        throw new ToolInputRefused();
      }
      var stations = PlacingInputs.stations(from, to);
      PlacingInputs.requirePositions(
          stations, saved.forms(), cells(roadLines), withoutCells(structure, road));
      stretch = Optional.of(stations);
      stretched = road;
      return propose(List.of());
    }

    private boolean hosted() {
      return saved.carried() || !structure.isEmpty() || !road.isEmpty();
    }

    /// The cell of each station of a road's line, or none where the tool does not know them. A
    /// structure's line is not used for positions, since a slot's stations are the solved bridge's.
    private static List<Position> cells(List<RangeLine> roadLine) {
      return roadLine.isEmpty() ? List.of() : roadLine.getFirst().cells();
    }

    /// Why the tool refuses stations for an end written as a position while it has no cells. An
    /// element at a slot takes no road, so it is not told to pick one.
    private String withoutCells(List<Name> onStructure, List<Name> onRoad) {
      if (saved.slotted() || !onStructure.isEmpty()) {
        return "An end of this stretch is a position, and the tool takes none from a bridge. Type"
            + " the position in the Inspector or the text.";
      }
      return PlacingInputs.withoutRoad(!onRoad.isEmpty());
    }

    /// Proposes the members that place the element, and for a new one a part and, on what was
    /// picked, a spacing. What the design writes already is left as it is.
    private State propose(List<OverlayMark> marks) {
      var edits = new ArrayList<Edit>(path);
      if (!structure.isEmpty()) {
        edits.add(Edit.word(StructureMembers.CARRIES.name(), structure.getFirst()));
        slot.ifPresent(name -> edits.add(Edit.word(Fixtures.SLOT.name(), name)));
      }
      if (!road.isEmpty()) {
        addRoad(edits);
      }
      if (!edits.isEmpty() && !saved.parted()) {
        if (hosted()) {
          edits.add(new Edit(Fixtures.EVERY.name(), Long.toString(NEW_EVERY)));
        }
        edits.add(Edit.word(Fixtures.PART.name(), NEW_PART));
        if (hosted()) {
          edits.add(Edit.word(Fixtures.FACES.name(), NEW_FACES));
        }
      }
      // Stations are kept while nothing is picked, and written once there is a host again. Those
      // given on a road are dropped when another road is picked.
      if (hosted()) {
        stretch.ifPresent(stations ->
            edits.addAll(PlacingInputs.stretch(stations, saved.forms(), cells(roadLines))));
      }
      preview =
          new State(
              List.of(),
              new Proposal(edits),
              marks,
              structure.isEmpty() ? roadLines : structureLines);
      return preview;
    }

    /// The picked road, and the side and offset of an element that takes its first line from it.
    private void addRoad(List<Edit> edits) {
      edits.add(Edit.word(StructureMembers.CARRIES.name(), road.getFirst()));
      if (saved.carried()) {
        return;
      }
      if (saved.side().isEmpty()) {
        edits.add(Edit.word(Fixtures.SIDE.name(), NEW_SIDE));
      }
      OptionalLong offset = saved.offsetBesideRoad();
      if (saved.offset().isEmpty() && offset.isPresent()) {
        edits.add(new Edit(Fixtures.OFFSET.name(), Long.toString(offset.getAsLong())));
      }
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
