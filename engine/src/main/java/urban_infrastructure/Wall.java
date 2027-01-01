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
import org.assemblyengine.extension.api.Role;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Lowerer;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.read.Read;

/// The kind `wall`: a structure that follows a line and holds something back or keeps something
/// out, along a path of its own or under the line of an element it carries. The reference's "Walls"
/// says what it builds.
///
/// Its solver does all the layout and saves it. The lowerer only lays what was saved.
public final class Wall {
  /// The kind's name, which its solved files carry.
  public static final Name KIND = new Name("wall");

  /// What holds: the wall, its footing and its courses.
  public static final Role BODY = StructureRoles.BODY;

  /// A surface that is walked on.
  public static final Role SURFACE = StructureRoles.SURFACE;

  /// Parapets and curbs.
  public static final Role EDGE = StructureRoles.EDGE;

  /// Lamps and the other parts that stand in slots.
  public static final Role FIXTURE = StructureRoles.FIXTURE;

  /// How far the wall turns back at each end where the ground behind falls away, in place of the
  /// type's.
  public static final Member RETURNS = Member.optional(new Name("returns"), Member.Type.INTEGER);

  /// What the top follows, in place of the type's: `crest`, the word at 0, or `line`.
  public static final Member TOP = Member.optional(Member.choice(new Name("top"), "crest", "line"));

  /// The blocks the top stands above the ground beside it, in place of the type's.
  public static final Member TOP_UP = Member.optional(new Name("top_up"), Member.Type.INTEGER);

  /// The height of the top above the line, in place of the type's.
  public static final Member TOP_HEIGHT =
      Member.optional(new Name("top_height"), Member.Type.INTEGER);

  /// Whether the wall holds ground at its back, in place of the type's: `none`, the word at 0, or
  /// `back`.
  public static final Member FACES =
      Member.optional(Member.choice(new Name("faces"), "none", "back"));

  /// Whether the wall holds water, in place of the type's: `nothing`, the word at 0, or `water`.
  public static final Member HOLDS =
      Member.optional(Member.choice(new Name("holds"), "nothing", "water"));

  /// The height of the highest block of water that a wall that holds water must hold, the block
  /// under its coping when left out.
  public static final Member WATER_LEVEL =
      Member.optional(new Name("water_level"), Member.Type.INTEGER);

  /// The largest step between the tops of two neighboring stations, 1 when left out.
  public static final Member MAX_STEP = Member.optional(new Name("max_step"), Member.Type.INTEGER);

  private static final Name REPORT = new Name("wall");

  private Wall() {}

  /// What a wall is solved from: what every structure is. The solver and the lowerer both call
  /// this.
  ///
  /// @param structure an element of the kind `wall`
  public static SolvedInputs inputs(Element structure) {
    return StructureMembers.inputs(KIND, structure);
  }

  /// The members of the kind `wall` as it declares them, its two solved files included.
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
    List<Member> members = StructureMembers.members(declarations);
    members.add(StructureMembers.FORMATION);
    ElementKind kind = new ElementKind(KIND, members, new ArrayList<Member>(), reads, new Lay());
    return kind.withPresentation(
        new MemberPresentation.Kind(declarations, new ArrayList<MemberPresentation.Group>()));
  }

  /// The members that every structure has, with `section` described as a wall takes it: its solver
  /// does not read it.
  private static List<Declaration> shared() {
    List<Declaration> declarations = new ArrayList<Declaration>();
    for (Declaration declaration :
        StructureMembers.declarations(StructureMembers.DEFAULT_KIT, StructureMembers.WALL_TYPE)) {
      declarations.add(
          declaration.member().name().equals(StructureMembers.SECTION.name())
              ? StructureMembers.SECTION.withPresentation(
                  MemberPresentation.builder()
                      .label("Kit section")
                      .description("A wall does not read it: its type gives its cross-section.")
                      .build())
              : declaration);
    }
    return declarations;
  }

  private static void addOwn(List<Declaration> declarations) {
    declarations.add(
        RETURNS.withPresentation(
            MemberPresentation.builder()
                .label("Returns")
                .description(
                    "How far the wall turns back at an end where the ground behind falls away. 0 is"
                        + " never. Left out, the type says.")
                .unit("blocks")
                .minimum(0)
                .maximum(64)
                .build()));
    declarations.add(
        TOP.withPresentation(
            MemberPresentation.builder()
                .label("Top follows")
                .description("What the height of the top follows. Left out, the type says.")
                .choice("crest", "Ground", "The highest natural ground beside the wall.")
                .choice("line", "Line", "The height of the wall's line.")
                .build()));
    declarations.add(
        TOP_UP.withPresentation(
            MemberPresentation.builder()
                .label("Above the ground")
                .description(
                    "How far the top is above the ground beside it, for a top that follows the"
                        + " ground. Left out, the type says.")
                .unit("blocks")
                .minimum(0)
                .maximum(384)
                .build()));
    declarations.add(
        TOP_HEIGHT.withPresentation(
            MemberPresentation.builder()
                .label("Height above the line")
                .description(
                    "Sets the top from the line and wins over the others. Left out, the type says.")
                .unit("blocks")
                .minimum(1)
                .maximum(384)
                .build()));
    declarations.add(
        FACES.withPresentation(
            MemberPresentation.builder()
                .label("Holds ground")
                .description("Whether the wall holds ground. Left out, the type says.")
                .choice("none", "No", "It stands free.")
                .choice("back", "At its back", "The earthwork beside it slopes away from its back.")
                .build()));
    declarations.add(
        HOLDS.withPresentation(
            MemberPresentation.builder()
                .label("Holds water")
                .description(
                    "Whether the wall holds water, as a quay or a dam does. Left out, the type says.")
                .choice("nothing", "No", "It holds no water back.")
                .choice("water", "Yes", "It seals, and both its ends tie into ground that holds.")
                .build()));
    declarations.add(
        WATER_LEVEL.withPresentation(
            MemberPresentation.builder()
                .label("Water level")
                .description(
                    "The Y of the highest block of water the wall holds. Left out, it is the block"
                        + " under the coping.")
                .build()));
    declarations.add(
        MAX_STEP.withPresentation(
            MemberPresentation.builder()
                .label("Largest step")
                .description("The most blocks the top may step between two neighboring stations.")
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
}
