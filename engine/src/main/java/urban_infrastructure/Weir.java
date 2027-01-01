package urban_infrastructure;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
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
import org.assemblyengine.extension.api.read.Read;

/// The kind `weir`: a crest that lets the water of a higher body fall to a lower one between walls.
/// The reference's "Weirs" says what it builds.
///
/// Its solver does all the layout and saves it as cells, and the lowerer lays what was saved.
public final class Weir {
  /// The kind's name, which its solved files carry.
  public static final Name KIND = new Name("weir");

  /// The `water_body` above the weir, read for its level, bed and width.
  public static final Member UPPER = Member.optional(new Name("upper"), Member.Type.ELEMENT);

  /// The `water_body` below the weir.
  public static final Member LOWER = Member.optional(new Name("lower"), Member.Type.ELEMENT);

  /// The blocks of water between the walls, in place of the type's.
  public static final Member CLEAR_WIDTH =
      Member.optional(new Name("clear_width"), Member.Type.INTEGER);

  /// The wall that holds water and that the weir is the spillway of. The dam reads the weir in
  /// turn, so the weir reads no digest of the dam: the Engine marks each stale when the other's
  /// members change.
  public static final Member DAM = Member.optional(new Name("dam"), Member.Type.ELEMENT);

  /// The type of a weir that names none.
  public static final String WEIR_TYPE = "std_weir";

  /// The kit section of a weir that names none.
  public static final String SECTION = "weir";

  private static final Name REPORT = new Name("weir");

  private Weir() {}

  /// What a weir is solved from: what every structure is, and the water bodies it names. The solver
  /// and the lowerer both call this.
  ///
  /// @param structure an element of the kind `weir`
  public static SolvedInputs inputs(Element structure) {
    SolvedInputs inputs = StructureMembers.inputs(KIND, structure);
    if (StructureMembers.removed(structure)) {
      return inputs;
    }
    if (structure.has(UPPER.name())) {
      inputs.with(UPPER.name(), structure.digestOf(UPPER.name()));
    }
    if (structure.has(LOWER.name())) {
      inputs.with(LOWER.name(), structure.digestOf(LOWER.name()));
    }
    return inputs;
  }

  /// The members of a `weir`, for what writes one, such as a solver's proposal.
  public static List<Member> members() {
    return kind().members();
  }

  static void register(Registry registry) {
    registry.elementKind(kind());
    registry.report(new ReportDeclaration(KIND, REPORT, new WeirReport()));
  }

  static ElementKind kind() {
    List<Declaration> declarations = shared();
    addOwn(declarations);
    List<Read> reads = new ArrayList<Read>();
    reads.add(StructureMembers.CARRIED);
    reads.add(StructureMembers.TYPED);
    reads.add(new Read.OfDigest(UPPER.name()));
    reads.add(new Read.OfDigest(LOWER.name()));
    List<Member> members = StructureMembers.members(declarations);
    members.add(StructureMembers.FORMATION);
    ElementKind kind = new ElementKind(KIND, members, new ArrayList<Member>(), reads, new Lay());
    return kind.withPresentation(
        new MemberPresentation.Kind(declarations, new ArrayList<MemberPresentation.Group>()));
  }

  /// The members that every structure has. A weir takes a path of its own alone, so the others of a
  /// line say that its solver refuses them.
  private static List<Declaration> shared() {
    List<Declaration> declarations = new ArrayList<Declaration>();
    for (Declaration declaration :
        StructureMembers.declarations(StructureMembers.DEFAULT_KIT, WEIR_TYPE)) {
      Name name = declaration.member().name();
      if (name.equals(StructureMembers.PATH.name())) {
        declarations.add(
            StructureMembers.PATH.withPresentation(
                facts(
                    "Path",
                    "Two points, straight: where the crest starts at the upper water, and in the"
                        + " lower water. The y picks the water only where there is more than one"
                        + " above another.")));
      } else if (name.equals(StructureMembers.SECTION.name())) {
        declarations.add(
            StructureMembers.SECTION.withPresentation(
                facts(
                    "Kit section",
                    "The section of the kit that gives the blocks of the walls, floor and sill. Left"
                        + " out, it is "
                        + SECTION
                        + ".")));
      } else if (ofACarriedLine(name)) {
        declarations.add(
            declaration
                .member()
                .withPresentation(
                    facts(label(name), "A weir has a path of its own. Leave it out.")));
      } else {
        declarations.add(declaration);
      }
    }
    return declarations;
  }

  private static String label(Name name) {
    if (name.equals(StructureMembers.RADIUS.name())) {
      return "Corner radii";
    }
    if (name.equals(StructureMembers.CARRIES.name())) {
      return "Carries";
    }
    if (name.equals(StructureMembers.MAX_GRADE.name())) {
      return "Steepest grade";
    }
    if (name.equals(StructureMembers.FROM.name()) || name.equals(StructureMembers.TO.name())) {
      return name.equals(StructureMembers.FROM.name()) ? "First station" : "Last station";
    }
    return name.equals(StructureMembers.FROM_AT.name()) ? "First position" : "Last position";
  }

  private static boolean ofACarriedLine(Name name) {
    return name.equals(StructureMembers.RADIUS.name())
        || name.equals(StructureMembers.CARRIES.name())
        || name.equals(StructureMembers.FROM.name())
        || name.equals(StructureMembers.TO.name())
        || name.equals(StructureMembers.FROM_AT.name())
        || name.equals(StructureMembers.TO_AT.name())
        || name.equals(StructureMembers.MAX_GRADE.name());
  }

  private static MemberPresentation facts(String label, String description) {
    return MemberPresentation.builder().label(label).description(description).build();
  }

  private static void addOwn(List<Declaration> declarations) {
    declarations.add(
        UPPER.withPresentation(
            facts(
                "Upper water",
                "The water_body above the weir. Left out, the water that is in the world counts.")));
    declarations.add(
        LOWER.withPresentation(
            facts(
                "Lower water",
                "The water_body below the weir. Left out, the water that is in the world counts.")));
    declarations.add(
        CLEAR_WIDTH.withPresentation(
            MemberPresentation.builder()
                .label("Clear width")
                .description("The blocks of water between the walls. Left out, the type says.")
                .unit("blocks")
                .minimum(1)
                .maximum(64)
                .build()));
    declarations.add(
        DAM.withPresentation(
            facts(
                "Dam",
                "The wall that holds water and that this weir is the spillway of. The dam leaves"
                    + " the opening for it.")));
  }

  private static final class Lay implements Lowerer {
    @Override
    public List<Form> lower(Element structure) throws LoweringRefusal {
      ByteBuffer file = StructureMembers.solvedFile(structure);
      ByteBuffer formation = StructureMembers.formationFile(structure);
      Solved solved = Solved.read(file, StructureRoles.ALL, inputs(structure), formation);
      // A weir has no slots, so the forms are those of its cells alone.
      return LockForms.forms(solved.line(), solved.cells());
    }
  }
}
