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
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Lowerer;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.read.Read;

/// The kind `conduit`: a small lined passage underground, such as a sewer, a service tunnel or a
/// drain, which joins the other conduits that it meets. Its solver is in the authoring part, and
/// the lowerer here returns what that solver saved.
public final class Conduit {
  /// The kind of a conduit.
  public static final Name KIND = new Name("conduit");

  /// The stations of the line that a shaft goes up from to the ground, each counted from 0.
  public static final Member SHAFTS = Member.optional(Member.integers(new Name("shafts")));

  /// Whether the conduit is a drain, which never rises along its path: `no` or `yes`.
  public static final Member DRAIN = Member.optional(Member.choice(new Name("drain"), "no", "yes"));

  private Conduit() {}

  /// What a solved file of a conduit is bound to. The other conduits of the site are read by its
  /// solver, and the Engine records those reads itself.
  public static SolvedInputs inputs(Element structure) {
    SolvedInputs inputs = StructureMembers.inputs(KIND, structure);
    if (StructureMembers.removed(structure)) {
      return inputs;
    }
    Name crosses = Tunnel.CROSSES.name();
    if (structure.has(crosses)) {
      for (int i = 0; i < structure.count(crosses); i++) {
        inputs.with(crosses, i, structure.digestOf(crosses, i));
      }
    }
    return inputs;
  }

  /// The members of the kind, in the order the Engine holds them.
  public static List<Member> members() {
    return kind().members();
  }

  static void register(Registry registry) {
    registry.elementKind(kind());
  }

  private static ElementKind kind() {
    List<Declaration> declarations =
        StructureMembers.declarations(StructureMembers.DEFAULT_KIT, StructureMembers.CONDUIT_TYPE);
    addOwn(declarations);
    List<Read> reads = new ArrayList<Read>();
    reads.add(StructureMembers.CARRIED);
    reads.add(StructureMembers.TYPED);
    reads.add(new Read.OfDigest(Tunnel.CROSSES.name()));
    List<Member> members = StructureMembers.members(declarations);
    members.add(StructureMembers.FORMATION);
    ElementKind kind = new ElementKind(KIND, members, new ArrayList<Member>(), reads, new Lay());
    return kind.withPresentation(
        new MemberPresentation.Kind(declarations, new ArrayList<MemberPresentation.Group>()));
  }

  private static void addOwn(List<Declaration> declarations) {
    declarations.add(
        Tunnel.CLEAR_WIDTH.withPresentation(
            MemberPresentation.builder()
                .label("Clear width")
                .description("The width that stays clear. Left out, the type says.")
                .unit("blocks")
                .minimum(1)
                .maximum(65)
                .build()));
    declarations.add(
        Tunnel.MIN_COVER.withPresentation(
            MemberPresentation.builder()
                .label("Least cover")
                .description("The least natural ground over the lining. Left out, the type says.")
                .unit("blocks")
                .minimum(2)
                .maximum(384)
                .build()));
    declarations.add(
        Tunnel.CROSSES.withPresentation(
            MemberPresentation.builder()
                .label("Crosses")
                .description(
                    "Elements the conduit passes under. Their blocks above it do not stop it, and"
                        + " none of theirs may be in it.")
                .build()));
    declarations.add(
        SHAFTS.withPresentation(
            MemberPresentation.builder()
                .label("Shafts")
                .description(
                    "The stations of the line that a shaft goes up from to the ground, counted from"
                        + " 0.")
                .unit("stations")
                .minimum(0)
                .maximum(Solved.MAX_STATIONS - 1)
                .build()));
    declarations.add(
        DRAIN.withPresentation(
            MemberPresentation.builder()
                .label("Drain")
                .description("Whether it carries water, and so never rises along its path.")
                .choice("no", "No", "It may rise and fall.")
                .choice("yes", "Yes", "It falls or stays level along its path.")
                .defaultValue("no")
                .build()));
  }

  private static final class Lay implements Lowerer {
    @Override
    public List<Form> lower(Element structure) throws LoweringRefusal {
      ByteBuffer file = StructureMembers.solvedFile(structure);
      ByteBuffer formation = StructureMembers.formationFile(structure);
      Solved solved = Solved.read(file, StructureRoles.ALL, inputs(structure), formation);
      return StructureForms.forms(structure, solved);
    }
  }
}
