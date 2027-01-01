package urban_infrastructure;

import java.nio.ByteBuffer;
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
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Lowerer;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.read.Facet;
import org.assemblyengine.extension.api.read.Read;
import org.assemblyengine.extension.api.report.Report;
import org.assemblyengine.extension.api.report.ReportContributor;

/// The kind `bridge`: a structure with a deck on supports, along a path of its own or under the
/// line of an element it carries. The reference's "Bridges" says what it builds.
///
/// Its solver does all the layout and saves it. The lowerer only lays what was saved.
public final class Bridge {
  /// The kind's name, which its solved files carry.
  public static final Name KIND = new Name("bridge");

  /// The width of the deck of a bridge on its own path, in blocks, an odd number.
  public static final Member WIDTH = Member.optional(new Name("width"), Member.Type.INTEGER);

  /// The stations from one repeated support to the next, in place of the type's `every`.
  public static final Member SPAN = Member.optional(new Name("span"), Member.Type.INTEGER);

  /// The elements the bridge passes over.
  public static final Member CROSSES = Member.optional(Member.elements(new Name("crosses")));

  /// The bridges that stand beside this one and were there first: this one is solved after them and
  /// keeps its supports clear of their blocks.
  public static final Member BESIDE = Member.optional(Member.elements(new Name("beside")));

  /// Whether a leg or a footing may stand in water: `no`, the word at 0, or `yes`.
  public static final Member IN_WATER =
      Member.optional(Member.choice(new Name("in_water"), "no", "yes"));

  /// The first station of a record of [#GAPS].
  public static final Member GAP_FROM = new Member(new Name("from"), Member.Type.INTEGER);

  /// The last station of a record of [#GAPS].
  public static final Member GAP_TO = new Member(new Name("to"), Member.Type.INTEGER);

  /// The stretches of stations where the bridge builds no deck.
  public static final Member GAPS =
      Member.optional(Member.records(new Name("gaps"), GAP_FROM, GAP_TO));

  /// The largest step between two columns of the deck that share a side, 1 when left out.
  public static final Member MAX_STEP = Member.optional(new Name("max_step"), Member.Type.INTEGER);

  /// The widest deck a bridge takes, its own or a host's. The check of a deck for steps costs the
  /// cube of its width.
  public static final int WIDEST = 33;

  /// What carries: piers, bents, legs, footings, caps, beams and every other part that holds.
  public static final Role BODY = StructureRoles.BODY;

  /// The top of a deck the bridge builds itself.
  public static final Role SURFACE = StructureRoles.SURFACE;

  /// The parapets and curbs of a deck.
  public static final Role EDGE = StructureRoles.EDGE;

  /// Markings on a deck.
  public static final Role OVERLAY = StructureRoles.OVERLAY;

  /// Lamps and the other parts that stand in slots.
  public static final Role FIXTURE = StructureRoles.FIXTURE;

  /// Ground that the bridge puts back where it took it before. It is the only `EARTH` of a bridge
  /// and it yields, so an earthwork's own ground wins where the two differ.
  public static final Role GROUND = StructureRoles.GROUND;

  private static final Name REPORT = new Name("bridge");

  private Bridge() {}

  /// What a bridge is solved from: what every structure is, and each element it crosses or stands
  /// beside. The solver and the lowerer both call this.
  ///
  /// @param structure an element of the kind `bridge`
  public static SolvedInputs inputs(Element structure) {
    SolvedInputs inputs = StructureMembers.inputs(KIND, structure);
    if (StructureMembers.removed(structure)) {
      return inputs;
    }
    addEach(inputs, structure, CROSSES.name());
    addEach(inputs, structure, BESIDE.name());
    return inputs;
  }

  private static void addEach(SolvedInputs inputs, Element structure, Name member) {
    if (structure.has(member)) {
      for (int i = 0; i < structure.count(member); i++) {
        inputs.with(member, i, structure.digestOf(member, i));
      }
    }
  }

  /// The members of the kind `bridge` as it declares them, its two solved files included.
  public static List<Member> members() {
    return kind().members();
  }

  static void register(Registry registry) {
    registry.elementKind(kind());
    registry.report(new ReportDeclaration(KIND, REPORT, new Counts()));
  }

  private static ElementKind kind() {
    List<Declaration> declarations =
        StructureMembers.declarations(StructureMembers.DEFAULT_KIT, StructureMembers.BRIDGE_TYPE);
    addOwn(declarations);
    List<Read> reads = new ArrayList<Read>();
    reads.add(StructureMembers.CARRIED);
    reads.add(StructureMembers.TYPED);
    reads.add(new Read.OfDigest(CROSSES.name()));
    reads.add(new Read.OfDigest(BESIDE.name()));
    List<Member> members = StructureMembers.members(declarations);
    members.add(StructureMembers.FORMATION);
    ElementKind kind = new ElementKind(KIND, members, new ArrayList<Member>(), reads, new Lay());
    return kind.withPresentation(
        new MemberPresentation.Kind(declarations, new ArrayList<MemberPresentation.Group>()));
  }

  private static void addOwn(List<Declaration> declarations) {
    declarations.add(
        WIDTH.withPresentation(
            MemberPresentation.builder()
                .label("Width")
                .description(
                    "The width of the deck of a bridge on its own path, an odd number. A bridge that"
                        + " carries something has that element's deck.")
                .unit("blocks")
                .minimum(1)
                .maximum(WIDEST)
                .build()));
    declarations.add(
        SPAN.withPresentation(
            MemberPresentation.builder()
                .label("Span")
                .description(
                    "The stations from one repeated support to the next. Left out, the type says.")
                .unit("stations")
                .minimum(1)
                .maximum(4096)
                .build()));
    declarations.add(
        CROSSES.withPresentation(
            MemberPresentation.builder()
                .label("Crosses")
                .description(
                    "Roads and tunnels the bridge passes over. It keeps the height above each"
                        + " roadway clear and places its supports clear of each tunnel.")
                .build()));
    declarations.add(
        BESIDE.withPresentation(
            MemberPresentation.builder()
                .label("Beside")
                .description(
                    "Bridges that stand next to this one. This one is solved after them and gives"
                        + " way: its supports and footings keep clear of their blocks.")
                .build()));
    declarations.add(
        IN_WATER.withPresentation(
            MemberPresentation.builder()
                .label("Supports in water")
                .description("Whether a support may stand in water.")
                .choice("no", "No", "Supports keep out of water.")
                .choice("yes", "Yes", "A support in water goes down to the bed.")
                .defaultValue("no")
                .build()));
    addDeck(declarations);
  }

  private static void addDeck(List<Declaration> declarations) {
    declarations.add(
        GAPS.withPresentation(
                MemberPresentation.builder()
                    .label("Gaps")
                    .description(
                        "Stretches of stations where the deck is left out. A bridge that carries"
                            + " something has that element's deck.")
                    .singular("Gap")
                    .build())
            .withFields(
                GAP_FROM.withPresentation(
                    MemberPresentation.builder()
                        .label("From")
                        .description("The first station without a deck.")
                        .unit("stations")
                        .minimum(0)
                        .build()),
                GAP_TO.withPresentation(
                    MemberPresentation.builder()
                        .label("To")
                        .description("The last station without a deck.")
                        .unit("stations")
                        .minimum(0)
                        .build())));
    declarations.add(
        MAX_STEP.withPresentation(
            MemberPresentation.builder()
                .label("Largest step")
                .description(
                    "The most blocks the deck may step between two columns that share a side.")
                .unit("blocks")
                .minimum(1)
                .maximum(384)
                .defaultValue(1)
                .build()));
  }

  /// What the solver saved. [StructureForms#lower] reads a file with no formation, so the lowerer
  /// reads it here.
  private static Solved solved(Element structure) throws LoweringRefusal {
    ByteBuffer file = StructureMembers.solvedFile(structure);
    ByteBuffer formation = StructureMembers.formationFile(structure);
    return Solved.read(file, StructureRoles.ALL, inputs(structure), formation);
  }

  private static final class Lay implements Lowerer {
    @Override
    public List<Form> lower(Element structure) throws LoweringRefusal {
      return StructureForms.forms(structure, solved(structure));
    }
  }

  /// Reports how many supports stand where the type wants them, how many moved and how many were
  /// left out, how many blocks of the world the plan takes away for the bridge and how many cells
  /// of water it replaces.
  private static final class Counts implements ReportContributor {
    @Override
    public Report contribute(Element structure, Facet planned) {
      return contribute(structure, planned, planned);
    }

    @Override
    public Report contribute(Element structure, Facet planned, Facet replaced) {
      TreeMap<String, Report> report = new TreeMap<String, Report>();
      try {
        SolvedLine line = solved(structure).line();
        // A bridge that is taken out has no supports to count.
        if (line != null) {
          supports(line.supports(), report);
        }
      } catch (LoweringRefusal unsolved) {
        // The plan calls this after the lowerer read the same file, so there is nothing to refuse.
        return new Report.Obj(report);
      }
      TakenCells.count(planned, replaced, report);
      return new Report.Obj(report);
    }

    /// Counts each support once, though one with a leg on each side is saved leg by leg: it is left
    /// out when every leg is, and moved when a leg that stands was moved. A support that rests on
    /// rock, which takes every leg, stands, and is saved without saying whether it moved.
    private static void supports(List<SolvedSupport> legs, TreeMap<String, Report> report) {
      long[] counts = new long[3];
      int i = 0;
      while (i < legs.size()) {
        SolvedSupport first = legs.get(i);
        boolean stands = false;
        boolean moved = false;
        while (i < legs.size() && same(first, legs.get(i))) {
          stands =
              stands
                  || legs.get(i).outcome() != SolvedSupport.SKIPPED
                  || legs.get(i).reason().equals("on_ground");
          moved = moved || legs.get(i).outcome() == SolvedSupport.MOVED;
          i++;
        }
        counts[!stands ? SolvedSupport.SKIPPED : moved ? 1 : 0]++;
      }
      report.put("supports_placed", new Report.Int(counts[SolvedSupport.PLACED]));
      report.put("supports_moved", new Report.Int(counts[SolvedSupport.MOVED]));
      report.put("supports_skipped", new Report.Int(counts[SolvedSupport.SKIPPED]));
    }

    private static boolean same(SolvedSupport first, SolvedSupport other) {
      return first.entry() == other.entry() && first.planned() == other.planned();
    }
  }
}
