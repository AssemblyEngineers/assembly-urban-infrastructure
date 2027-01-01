package urban_infrastructure;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.ElementKind;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.MemberPresentation;
import org.assemblyengine.extension.api.MemberPresentation.Declaration;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Registry;
import org.assemblyengine.extension.api.ReportDeclaration;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Lowerer;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.read.Facet;
import org.assemblyengine.extension.api.read.Read;
import org.assemblyengine.extension.api.report.Report;
import org.assemblyengine.extension.api.report.ReportContributor;

/// The kind `fixtures`: a part of a kit, such as a lamp, a pylon or a bollard, placed along a line
/// or at the places of a slot of a structure. The reference's "Fixtures" says what it builds.
///
/// Its solver does all the placing and saves it. The lowerer only lays the saved cells.
public final class Fixtures {
  /// The kind's name, which its solved files carry.
  public static final Name KIND = new Name("fixtures");

  /// The slot of the element in `carries` at whose places the parts stand.
  public static final Member SLOT =
      Member.optional(Member.openName(new Name("slot"), new Name("slot")));

  /// The part of the kit that is placed.
  public static final Member PART = Member.openName(new Name("part"), new Name("part"));

  /// The stations from one part to the next, counted from the start of the line.
  public static final Member EVERY = Member.optional(new Name("every"), Member.Type.INTEGER);

  /// The side of the line the parts stand on: the words of [#SIDE_LEFT] to [#SIDE_CENTER].
  public static final Member SIDE =
      Member.optional(Member.choice(new Name("side"), "left", "right", "both", "center"));

  /// How many blocks beside the line the parts stand.
  public static final Member OFFSET = Member.optional(new Name("offset"), Member.Type.INTEGER);

  /// The kit's role for a run of blocks between neighboring parts, such as a wire.
  public static final Member LINK =
      Member.optional(Member.openName(new Name("link"), new Name("role")));

  /// What the parts face: the words of [#FACES_ROAD] and [#FACES_LINE].
  public static final Member FACES =
      Member.optional(Member.choice(new Name("faces"), "road", "line"));

  /// The value of [#FACES] for `road`: parts that reach to a side face the roadway.
  public static final int FACES_ROAD = 0;

  /// The value of [#FACES] for `line`: parts face the way the line runs. This is the default except
  /// at a slot of a host with a roadway.
  public static final int FACES_LINE = 1;

  /// How far from a place a roadway may be to count when parts face the road, across the line and
  /// as much higher or lower.
  public static final Member ROAD_WITHIN =
      Member.optional(new Name("road_within"), Member.Type.INTEGER);

  /// The farthest [#ROAD_WITHIN] that may be written.
  public static final int MAX_ROAD_WITHIN = 64;

  /// What [#ROAD_WITHIN] is when left out.
  public static final int DEFAULT_ROAD_WITHIN = 8;

  /// The value of [#SIDE] for `left`.
  public static final int SIDE_LEFT = 0;

  /// The value of [#SIDE] for `right`.
  public static final int SIDE_RIGHT = 1;

  /// The value of [#SIDE] for `both`.
  public static final int SIDE_BOTH = 2;

  /// The value of [#SIDE] for `center`, which it is when left out.
  public static final int SIDE_CENTER = 3;

  /// The spacing along a line when `every` is left out.
  public static final int DEFAULT_EVERY = 24;

  /// The tag of the cells of a placed part, by which the check tells parts from runs.
  public static final String PART_TAG = "part";

  /// The tag of the cells of a run.
  public static final String LINK_TAG = "link";

  /// In the solved file, the entry of a support record that says what became of a part's place.
  public static final int PART_ENTRY = 0;

  /// The entry of a record for a run that was left out, at the station of its first part.
  public static final int RUN_ENTRY = 1;

  private static final Name REPORT = new Name("fixtures");

  private Fixtures() {}

  /// What fixtures are solved from: their own members, the element they carry and the bytes of
  /// their kit, the default kit included. The solver and the lowerer both call this.
  ///
  /// @param fixtures an element of the kind `fixtures`
  public static SolvedInputs inputs(Element fixtures) {
    var inputs = new SolvedInputs(KIND, fixtures.digest());
    if (StructureMembers.removed(fixtures)) {
      return inputs;
    }
    Name carries = StructureMembers.CARRIES.name();
    if (fixtures.has(carries)) {
      inputs.with(carries, fixtures.digestOf(carries));
    }
    Name kit = StructureMembers.KIT.name();
    return inputs.with(kit, fixtures.dataFileDigest(kit));
  }

  /// The members of the kind `fixtures` as it declares them, its two solved files included.
  public static List<Member> members() {
    return kind().members();
  }

  static void register(Registry registry) {
    registry.elementKind(kind());
    registry.report(new ReportDeclaration(KIND, REPORT, new Counts()));
  }

  static ElementKind kind() {
    var declarations = new ArrayList<Declaration>();
    StructureMembers.addLine(declarations);
    addSlot(declarations);
    StructureMembers.addLimits(declarations);
    StructureMembers.addKit(declarations, StructureMembers.DEFAULT_KIT);
    addPlacing(declarations);
    StructureMembers.addRemove(declarations);
    List<Read> reads = new ArrayList<Read>();
    reads.add(StructureMembers.CARRIED);
    ElementKind kind =
        new ElementKind(KIND, members(declarations), new ArrayList<Member>(), reads, new Lay());
    return kind.withPresentation(
        new MemberPresentation.Kind(declarations, new ArrayList<MemberPresentation.Group>()));
  }

  /// The declared members, and the formation that the solve saves beside the solved file.
  private static List<Member> members(List<Declaration> declarations) {
    List<Member> members = StructureMembers.members(declarations);
    members.add(StructureMembers.FORMATION);
    return members;
  }

  private static void addSlot(List<Declaration> declarations) {
    declarations.add(
        SLOT.withPresentation(
            StructureMembers.facts(
                    "Slot",
                    "A slot of the structure in carries, such as parapet. The parts stand at its"
                        + " places.")
                .build()));
  }

  private static void addPlacing(List<Declaration> declarations) {
    declarations.add(
        PART.withPresentation(
            StructureMembers.facts("Part", "The part of the kit that is placed.").build()));
    declarations.add(
        EVERY.withPresentation(
            StructureMembers.facts(
                    "Every",
                    "The stations from one part to the next, counted from the start of the line."
                        + " Left out, it is 24, or every place of a slot.")
                .unit("stations")
                .minimum(1)
                .maximum(Solved.MAX_STATIONS)
                .build()));
    declarations.add(
        SIDE.withPresentation(
            StructureMembers.facts("Side", "Where the parts stand, seen along the line.")
                .choice("left", "Left", "On the left of the line.")
                .choice("right", "Right", "On the right of the line.")
                .choice("both", "Both", "One on each side of the line.")
                .choice("center", "Center", "On the line.")
                .defaultValue("center")
                .build()));
    declarations.add(
        OFFSET.withPresentation(
            StructureMembers.facts("Offset", "How many blocks beside the line the parts stand.")
                .unit("blocks")
                .minimum(0)
                .maximum(Solved.MAX_OFFSET)
                .build()));
    declarations.add(
        FACES.withPresentation(
            StructureMembers.facts(
                    "Faces",
                    "Left out, parts face the road at a slot of a host with a roadway, and the"
                        + " line elsewhere. A place with no road in reach keeps its slot facing."
                        + " Writing road skips a place where no part fits the roadway.")
                .choice("road", "Road", "Toward the roadway.")
                .choice("line", "Line", "The way the line runs.")
                .build()));
    declarations.add(
        ROAD_WITHIN.withPresentation(
            StructureMembers.facts(
                    "Road within",
                    "When parts face the road, how far across the line a roadway may be to count,"
                        + " and as much higher or lower. The road of the line itself always counts.")
                .unit("blocks")
                .minimum(1)
                .maximum(MAX_ROAD_WITHIN)
                .defaultValue(DEFAULT_ROAD_WITHIN)
                .build()));
    declarations.add(
        LINK.withPresentation(
            StructureMembers.facts(
                    "Link",
                    "The kit role for a run of blocks between neighboring parts, such as a wire.")
                .build()));
  }

  private static final class Lay implements Lowerer {
    @Override
    public List<Form> lower(Element fixtures) throws LoweringRefusal {
      var forms = new ArrayList<Form>();
      StructureForms.add(forms, solved(fixtures).cells());
      return forms;
    }
  }

  private static Solved solved(Element fixtures) throws LoweringRefusal {
    return Solved.read(
        StructureMembers.solvedFile(fixtures),
        StructureRoles.ALL,
        inputs(fixtures),
        StructureMembers.formationFile(fixtures));
  }

  /// Reports how many parts were placed, how many places were skipped and how many runs were left
  /// out. The solved file says why.
  private static final class Counts implements ReportContributor {
    @Override
    public Report contribute(Element fixtures, Facet planned) {
      TreeMap<String, Report> report = new TreeMap<String, Report>();
      List<SolvedSupport> places;
      try {
        SolvedLine line = solved(fixtures).line();
        // Fixtures that are taken out, or whose host is, have no places.
        places = line == null ? List.of() : line.supports();
      } catch (LoweringRefusal unsolved) {
        // The plan calls this after the lowerer read the same file, so there is nothing to refuse.
        return new Report.Obj(report);
      }
      long placed = 0;
      long skipped = 0;
      long runs = 0;
      for (SolvedSupport place : places) {
        if (place.entry() == RUN_ENTRY) {
          runs++;
        } else if (place.outcome() == SolvedSupport.SKIPPED) {
          skipped++;
        } else {
          placed++;
        }
      }
      report.put("parts_placed", new Report.Int(placed));
      report.put("parts_skipped", new Report.Int(skipped));
      report.put("runs_left_out", new Report.Int(runs));
      return new Report.Obj(report);
    }
  }
}
