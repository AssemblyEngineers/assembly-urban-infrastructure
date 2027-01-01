package urban_infrastructure;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.MemberPresentation;
import org.assemblyengine.extension.api.MemberPresentation.Declaration;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.read.Read;

/// The members that every kind of structure declares, whether it is a bridge, a wall or a tunnel,
/// and what its solver and its lowerer read of them. The reference's "The members of a structure"
/// says what each one means.
///
/// A component that declares such a kind requires `urban_infrastructure` and adds its own members
/// to these:
///
/// ```java
/// List<MemberPresentation.Declaration> declarations =
///     StructureMembers.declarations(
///         "urban_infrastructure:kits/plain_stone.aekit", StructureMembers.BRIDGE_TYPE);
/// declarations.add(width());
/// registry.elementKind(
///     new ElementKind(
///             new Name("my_bridge"),
///             StructureMembers.members(declarations),
///             List.of(),
///             List.of(StructureMembers.CARRIED, StructureMembers.TYPED),
///             new MyLowerer())
///         .withPresentation(new MemberPresentation.Kind(declarations, List.of())));
/// ```
///
/// Its solver saves [#inputs] with the answer, and its lowerer compares them with today's:
///
/// ```java
/// ByteBuffer file = StructureMembers.solvedFile(structure);
/// SolvedInputs inputs = StructureMembers.inputs(new Name("my_bridge"), structure);
/// Solved solved = Solved.read(file, List.of(deck, parapet), inputs, null);
/// ```
public final class StructureMembers {
  /// The corners of a line of the structure's own.
  public static final Member PATH = Member.optional(new Name("path"), Member.Type.POSITIONS);

  /// One radius for each inner corner of [#PATH].
  public static final Member RADIUS = Member.optional(new Name("radius"), Member.Type.INTEGERS);

  /// The host whose line the structure follows.
  public static final Member CARRIES = Member.optional(new Name("carries"), Member.Type.ELEMENT);

  /// The first station of the stretch of a carried line.
  public static final Member FROM = Member.optional(new Name("from"), Member.Type.INTEGER);

  /// The last station of the stretch of a carried line.
  public static final Member TO = Member.optional(new Name("to"), Member.Type.INTEGER);

  /// The first end of the stretch of a carried line as a position `[x, y, z]`, in place of [#FROM].
  /// The Engine has no member type for one position, so it is a list of three integers, and the
  /// solver refuses any other count.
  public static final Member FROM_AT = Member.optional(new Name("from_at"), Member.Type.INTEGERS);

  /// The last end of the stretch as a position, in place of [#TO], written as [#FROM_AT].
  public static final Member TO_AT = Member.optional(new Name("to_at"), Member.Type.INTEGERS);

  /// The steepest a run of the line may be, 1/6 when the design leaves it out.
  public static final Member MAX_GRADE = Member.optional(new Name("max_grade"), Member.Type.NUMBER);

  /// The limit for a structure that leaves max_grade out.
  public static final Rational DEFAULT_MAX_GRADE = new Rational(1, 6);

  /// The field of a record of [#KEEP].
  public static final Member BOX = new Member(new Name("box"), Member.Type.BOX);

  /// The boxes the structure may not touch.
  public static final Member KEEP = Member.optional(Member.records(new Name("keep"), BOX));

  /// The kit that gives the structure its blocks. Read it with [Element#kitOrDefault], since the
  /// design can leave it out.
  public static final Member KIT = Member.optional(Member.kitFile(new Name("kit")));

  /// A section of the kit. The Engine cannot look the name up, since each structure picks its kit.
  public static final Member SECTION =
      Member.optional(Member.openName(new Name("section"), new Name("section")));

  /// The structure's type, a `bridge_type`, `wall_type` or `tunnel_type` element. Name it with
  /// [Element#elementOrDefault], since the design can leave it out.
  public static final Member TYPE = Member.optional(new Name("type"), Member.Type.ELEMENT);

  /// Whether the structure is taken out of the world, `yes`, the word at 1, or stands as the design
  /// says, `no`. The solve of a structure that is taken out lays nothing and gives back what the
  /// cells of the structure held before it. A component with a solver of its own has to do the same
  /// for it, and [#inputs] then counts the structure's own members alone. See [#removed].
  public static final Member REMOVE =
      Member.optional(Member.choice(new Name("remove"), "no", "yes"));

  /// The file the solver saves its answer in. A design cannot write it.
  public static final Member SOLVED = Member.solvedDataFile(new Name("solved"));

  /// The file of the ground a structure asks of an earthwork that fits it, in Earthworks' format,
  /// which holds what the cells of the structure held before it as well. A kind that uses the
  /// shared solve of the authoring part declares it beside [#members], and the solve writes it with
  /// [#SOLVED].
  public static final Member FORMATION = Member.solvedDataFile(new Name("formation"));

  /// The kit of a structure of this component that names none.
  public static final String DEFAULT_KIT = "urban_infrastructure:kits/plain_stone.aekit";

  /// The read of the carried element, which every kind declares. It has the host solved first and
  /// lets [#inputs] take the host's digest.
  public static final Read CARRIED = new Read.OfDigest(CARRIES.name());

  /// The read of the structure's type, which every kind declares. It lets [#inputs] take the type's
  /// digest, so that editing a type makes the structures that use it stale.
  public static final Read TYPED = new Read.OfDigest(TYPE.name());

  /// The largest radius the Engine's walked path takes, 2 to the 25.
  static final long MAX_RADIUS = 33_554_432;

  /// The type of a bridge that names none, a viaduct that fits any length. The component's library
  /// has it, as it has the two other defaults.
  public static final String BRIDGE_TYPE = "std_piers";

  /// The type of a wall that names none.
  public static final String WALL_TYPE = "std_retaining";

  /// The type of a tunnel that names none.
  public static final String TUNNEL_TYPE = "std_bored";

  /// The type that a conduit without a `type` is.
  public static final String CONDUIT_TYPE = "std_sewer";

  private StructureMembers() {}

  /// The declarations of every shared member that a design can write, with what an editor shows of
  /// each. [#SOLVED] has none, so take the kind's members from [#members].
  ///
  /// @param defaultKit the kit of a structure that names none, as a library's id, a colon and a
  ///   path, such as `urban_infrastructure:kits/plain_stone.aekit`
  /// @param defaultType the name of the type of a structure that names none, such as
  ///   [#BRIDGE_TYPE]. It is an element of the assembly or of a component's library
  /// @return the declarations, in a list the caller can add the kind's own to
  public static List<Declaration> declarations(String defaultKit, String defaultType) {
    var declarations = new ArrayList<Declaration>();
    addLine(declarations);
    addLimits(declarations);
    addLook(declarations, defaultKit, defaultType);
    addRemove(declarations);
    return declarations;
  }

  /// The members of a kind of structure: one for each declaration, and then [#SOLVED].
  ///
  /// @param declarations those of [#declarations] and the kind's own
  /// @return the members, in a list the caller can add to, for a second solved file
  public static List<Member> members(List<Declaration> declarations) {
    var members = new ArrayList<Member>();
    for (Declaration declaration : declarations) {
      members.add(declaration.member());
    }
    members.add(SOLVED);
    return members;
  }

  /// The bytes of a structure's solved file.
  ///
  /// @throws LoweringRefusal with the reason `missing_solution` when nothing is solved, which the
  ///   Engine takes as a reason to run the solver
  public static ByteBuffer solvedFile(Element structure) throws LoweringRefusal {
    try {
      return structure.dataFile(SOLVED.name());
    } catch (IllegalStateException unsolved) {
      throw new LoweringRefusal("missing_solution");
    }
  }

  /// The bytes of a structure's formation file, for a kind that declares [#FORMATION].
  ///
  /// @throws LoweringRefusal with the reason `missing_solution` when nothing is solved
  public static ByteBuffer formationFile(Element structure) throws LoweringRefusal {
    try {
      return structure.dataFile(FORMATION.name());
    } catch (IllegalStateException unsolved) {
      throw new LoweringRefusal("missing_solution");
    }
  }

  /// What a structure is solved from: its own members, its type, the element it carries and the
  /// bytes of its kit, the default type and kit included. A kind that names more adds it to what
  /// this gives. The solver and the lowerer both call this, so they cannot disagree about which
  /// inputs count.
  ///
  /// A structure that is taken out is solved from its own members alone, so that a type or a kit
  /// that is broken or gone does not keep it in the world.
  ///
  /// @param kind the name of the structure's kind
  /// @param structure an element of a kind declared with these members, [#CARRIED] and [#TYPED]
  public static SolvedInputs inputs(Name kind, Element structure) {
    var inputs = new SolvedInputs(kind, structure.digest());
    if (removed(structure)) {
      return inputs;
    }
    inputs.with(TYPE.name(), structure.digestOf(TYPE.name()));
    if (structure.has(CARRIES.name())) {
      inputs.with(CARRIES.name(), structure.digestOf(CARRIES.name()));
    }
    return inputs.with(KIT.name(), structure.dataFileDigest(KIT.name()));
  }

  /// Whether the design asks for the structure to be taken out of the world.
  ///
  /// @param structure an element of a kind that declares [#REMOVE]
  public static boolean removed(Element structure) {
    return structure.has(REMOVE.name()) && structure.choice(REMOVE.name()) == 1;
  }

  /// The member that takes the structure out, which the roles of its blocks name in the take-out
  /// that [Engine] registers.
  static void addRemove(List<Declaration> declarations) {
    declarations.add(
        REMOVE.withPresentation(
            facts(
                    "Take out",
                    "Gives the ground back as it was before the structure. Set it to yes, solve,"
                        + " plan and apply, and then the element can be deleted.")
                .choice("no", "No", "The structure is built as the design says.")
                .choice("yes", "Yes", "The next solve takes the structure out of the world.")
                .defaultValue("no")
                .build()));
  }

  /// The members that say which line the structure follows.
  static void addLine(List<Declaration> declarations) {
    declarations.add(
        PATH.withPresentation(
            facts(
                    "Path",
                    "The corners of a line of its own, in order, with their heights. Give path or"
                        + " carries, not both.")
                .build()));
    declarations.add(
        RADIUS.withPresentation(
            facts(
                    "Corner radii",
                    "One radius for each inner corner of path, 0 for a sharp one. Left out, every"
                        + " corner is sharp.")
                .unit("blocks")
                .minimum(0)
                .maximum(MAX_RADIUS)
                .build()));
    declarations.add(
        CARRIES.withPresentation(
            facts(
                    "Carries",
                    "The element whose line the structure follows. Give path or carries, not both.")
                .build()));
    declarations.add(
        FROM.withPresentation(
            station(
                "First station",
                "The first station of the stretch, counted from the start of the line of carries."
                    + " Left out, it is 0.")));
    declarations.add(
        TO.withPresentation(
            station(
                "Last station",
                "The last station of the stretch, counted from the start of the line of carries."
                    + " Left out, it is the last one.")));
    declarations.add(
        FROM_AT.withPresentation(
            position(
                "First position",
                "A position [x, y, z] in place of from: the stretch starts at the station of the"
                    + " line of carries nearest to it. Give from or from_at, not both.")));
    declarations.add(
        TO_AT.withPresentation(
            position(
                "Last position",
                "A position [x, y, z] in place of to: the stretch ends at the station of the line of"
                    + " carries nearest to it. Give to or to_at, not both.")));
  }

  /// The members that say what the structure may not do.
  static void addLimits(List<Declaration> declarations) {
    declarations.add(
        MAX_GRADE.withPresentation(
            facts(
                    "Steepest grade",
                    "The most a run may rise or fall for each station. 0 is a level line.")
                .unit("blocks per station")
                .minimum(new Rational(0, 1))
                .defaultValue(DEFAULT_MAX_GRADE)
                .build()));
    declarations.add(
        KEEP.withPresentation(facts("Keep clear", "Boxes the structure may not touch.").build())
            .withFields(
                BOX.withPresentation(
                    facts("Box", "A box of cells, both corners included.").build())));
  }

  /// The members that say what the structure looks like.
  private static void addLook(
      List<Declaration> declarations, String defaultKit, String defaultType) {
    declarations.add(
        TYPE.withPresentation(
            facts("Type", "The structure type that says what the structure is made like.")
                .defaultElement(new Name(defaultType))
                .build()));
    addKit(declarations, defaultKit);
    declarations.add(
        SECTION.withPresentation(
            facts("Kit section", "The section of the kit that draws the cross-section.").build()));
  }

  static void addKit(List<Declaration> declarations, String defaultKit) {
    declarations.add(
        KIT.withPresentation(
            facts("Kit", "The kit that gives the structure its blocks.")
                .defaultDataFile(defaultKit)
                .build()));
  }

  private static MemberPresentation station(String label, String description) {
    return facts(label, description)
        .unit("stations")
        .minimum(0)
        .maximum(Solved.MAX_STATIONS - 1)
        .build();
  }

  private static MemberPresentation position(String label, String description) {
    return facts(label, description).unit("blocks").build();
  }

  static MemberPresentation.Builder facts(String label, String description) {
    return MemberPresentation.builder().label(label).description(description);
  }
}
