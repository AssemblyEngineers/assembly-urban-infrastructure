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

/// The kind `culvert`: a short lined passage that lets water through an embankment, with a headwall
/// at each end. The reference's "Culverts" says what it builds.
///
/// Its path runs along the water. Its solver does all the layout and saves it, and the lowerer lays
/// the saved cells. The line in the solved file is not laid.
public final class Culvert {
  /// The kind's name, which its solved files carry.
  public static final Name KIND = new Name("culvert");

  /// The `water_body` the culvert serves, read for its level, bed, width and line.
  public static final Member CHANNEL = Member.optional(new Name("channel"), Member.Type.ELEMENT);

  /// The fewest blocks between the barrel's walls, in place of the type's.
  public static final Member CLEAR_WIDTH =
      Member.optional(new Name("clear_width"), Member.Type.INTEGER);

  /// The fewest blocks from the barrel's floor to its roof, in place of the type's.
  public static final Member CLEAR_HEIGHT =
      Member.optional(new Name("clear_height"), Member.Type.INTEGER);

  /// The roads over the culvert, whose decks the ground over the barrel stays under.
  public static final Member CROSSES = Member.optional(Member.elements(new Name("crosses")));

  /// The `wall_type` of the two headwalls.
  public static final Member HEADWALL = Member.optional(new Name("headwall"), Member.Type.ELEMENT);

  /// The type of a culvert that names none.
  public static final String CULVERT_TYPE = "std_culvert";

  /// The wall type of the headwalls of a culvert that names none.
  public static final String HEADWALL_TYPE = "std_headwall";

  /// The kit section of a culvert that names none.
  public static final String SECTION = "culvert";

  private static final Name REPORT = new Name("culvert");

  private Culvert() {}

  /// What a culvert is solved from: what every structure is, its headwalls' type, the water body it
  /// names and the roads it names. The solver and the lowerer both call this.
  ///
  /// @param structure an element of the kind `culvert`
  public static SolvedInputs inputs(Element structure) {
    SolvedInputs inputs = StructureMembers.inputs(KIND, structure);
    if (StructureMembers.removed(structure)) {
      return inputs;
    }
    inputs.with(HEADWALL.name(), structure.digestOf(HEADWALL.name()));
    if (structure.has(CHANNEL.name())) {
      inputs.with(CHANNEL.name(), structure.digestOf(CHANNEL.name()));
    }
    Name crosses = CROSSES.name();
    if (structure.has(crosses)) {
      for (int i = 0; i < structure.count(crosses); i++) {
        inputs.with(crosses, i, structure.digestOf(crosses, i));
      }
    }
    return inputs;
  }

  /// The members of a `culvert`, for what writes one, such as a solver's proposal.
  public static List<Member> members() {
    return kind().members();
  }

  static void register(Registry registry) {
    registry.elementKind(kind());
    registry.report(new ReportDeclaration(KIND, REPORT, new TakenCells()));
  }

  static ElementKind kind() {
    List<Declaration> declarations = shared();
    addOwn(declarations);
    List<Read> reads = new ArrayList<Read>();
    reads.add(StructureMembers.CARRIED);
    reads.add(StructureMembers.TYPED);
    reads.add(new Read.OfDigest(HEADWALL.name()));
    reads.add(new Read.OfDigest(CHANNEL.name()));
    reads.add(new Read.OfDigest(CROSSES.name()));
    List<Member> members = StructureMembers.members(declarations);
    members.add(StructureMembers.FORMATION);
    ElementKind kind = new ElementKind(KIND, members, new ArrayList<Member>(), reads, new Lay());
    return kind.withPresentation(
        new MemberPresentation.Kind(declarations, new ArrayList<MemberPresentation.Group>()));
  }

  /// The members that every structure has. A culvert takes a path of its own alone, so the others
  /// of a carried line say that its solver refuses them.
  private static List<Declaration> shared() {
    List<Declaration> declarations = new ArrayList<Declaration>();
    for (Declaration declaration :
        StructureMembers.declarations(StructureMembers.DEFAULT_KIT, CULVERT_TYPE)) {
      Name name = declaration.member().name();
      if (name.equals(StructureMembers.PATH.name())) {
        declarations.add(
            StructureMembers.PATH.withPresentation(
                facts(
                    "Path",
                    "The line of the barrel, along the water, from headwall to headwall. The floor"
                        + " comes from the water, and the y picks the water only where there is more"
                        + " than one above another.")));
      } else if (name.equals(StructureMembers.SECTION.name())) {
        declarations.add(
            StructureMembers.SECTION.withPresentation(
                facts(
                    "Kit section",
                    "The section of the kit that gives the blocks of the floor, walls and roof."
                        + " Left out, it is "
                        + SECTION
                        + ".")));
      } else if (name.equals(StructureMembers.CARRIES.name())) {
        declarations.add(ownLineOnly(declaration, "Carries"));
      } else if (name.equals(StructureMembers.FROM.name())) {
        declarations.add(ownLineOnly(declaration, "First station"));
      } else if (name.equals(StructureMembers.TO.name())) {
        declarations.add(ownLineOnly(declaration, "Last station"));
      } else if (name.equals(StructureMembers.FROM_AT.name())) {
        declarations.add(ownLineOnly(declaration, "First position"));
      } else if (name.equals(StructureMembers.TO_AT.name())) {
        declarations.add(ownLineOnly(declaration, "Last position"));
      } else if (name.equals(StructureMembers.MAX_GRADE.name())) {
        declarations.add(ownLineOnly(declaration, "Steepest grade"));
      } else {
        declarations.add(declaration);
      }
    }
    return declarations;
  }

  private static Declaration ownLineOnly(Declaration declaration, String label) {
    return declaration
        .member()
        .withPresentation(facts(label, "A culvert has a path of its own. Leave it out."));
  }

  private static MemberPresentation facts(String label, String description) {
    return MemberPresentation.builder().label(label).description(description).build();
  }

  private static void addOwn(List<Declaration> declarations) {
    declarations.add(
        CHANNEL.withPresentation(
            facts(
                "Channel",
                "The water_body the culvert serves. Left out, the water that is in the world across"
                    + " the path counts.")));
    declarations.add(
        CROSSES.withPresentation(
            facts(
                "Roads over it", "The roads whose decks the ground over the barrel stays under.")));
    declarations.add(
        HEADWALL.withPresentation(
            MemberPresentation.builder()
                .label("Headwalls")
                .description("The wall_type of the walls at the two ends.")
                .defaultElement(new Name(HEADWALL_TYPE))
                .build()));
    declarations.add(
        CLEAR_WIDTH.withPresentation(
            MemberPresentation.builder()
                .label("Least clear width")
                .description("The fewest blocks between the walls. Left out, the type says.")
                .unit("blocks")
                .minimum(1)
                .maximum(64)
                .build()));
    declarations.add(
        CLEAR_HEIGHT.withPresentation(
            MemberPresentation.builder()
                .label("Least clear height")
                .description("The fewest blocks from floor to roof. Left out, the type says.")
                .unit("blocks")
                .minimum(2)
                .maximum(32)
                .build()));
  }

  /// The forms of the cells that a culvert sets and clears.
  public static List<Form> forms(List<SolvedCell> cells) {
    List<Form> forms = new ArrayList<Form>();
    StructureForms.add(forms, cells);
    return forms;
  }

  private static final class Lay implements Lowerer {
    @Override
    public List<Form> lower(Element structure) throws LoweringRefusal {
      ByteBuffer file = StructureMembers.solvedFile(structure);
      ByteBuffer formation = StructureMembers.formationFile(structure);
      Solved solved = Solved.read(file, StructureRoles.ALL, inputs(structure), formation);
      return forms(solved.cells());
    }
  }
}
