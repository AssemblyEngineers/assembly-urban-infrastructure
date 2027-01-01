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

/// The kind `tunnel`: a lined bore along a line under the ground, of a path of its own or under the
/// line of an element it carries. The reference's "Tunnels" says what it builds.
///
/// Its solver does all the layout and saves it: the removals of the bore, the lining and its ribs
/// as one sweep, and the slots. The lowerer only lays what was saved.
public final class Tunnel {
  /// The kind's name, which its solved files carry.
  public static final Name KIND = new Name("tunnel");

  /// The width that stays clear, in place of the type's `clear_width`.
  public static final Member CLEAR_WIDTH =
      Member.optional(new Name("clear_width"), Member.Type.INTEGER);

  /// The least ground over the lining, in place of the type's `min_cover`.
  public static final Member MIN_COVER =
      Member.optional(new Name("min_cover"), Member.Type.INTEGER);

  /// The elements the tunnel passes under.
  public static final Member CROSSES = Member.optional(Member.elements(new Name("crosses")));

  /// What the tunnel asks of a protection around its bore. With `bore` the solve proposes one and
  /// keeps it up to date, with `none` it offers to remove it, and left out it does neither.
  public static final Member GUARD =
      Member.optional(Member.choice(new Name("guard"), "bore", "none"));

  private Tunnel() {}

  /// What a tunnel is solved from: what every structure is, and each element it passes under. The
  /// solver and the lowerer both call this.
  ///
  /// @param structure an element of the kind `tunnel`
  public static SolvedInputs inputs(Element structure) {
    SolvedInputs inputs = StructureMembers.inputs(KIND, structure);
    if (StructureMembers.removed(structure)) {
      return inputs;
    }
    Name crosses = CROSSES.name();
    if (structure.has(crosses)) {
      for (int i = 0; i < structure.count(crosses); i++) {
        inputs.with(crosses, i, structure.digestOf(crosses, i));
      }
    }
    return inputs;
  }

  /// The members of the kind `tunnel` as it declares them, its two solved files included.
  public static List<Member> members() {
    return kind().members();
  }

  static void register(Registry registry) {
    registry.elementKind(kind());
  }

  private static ElementKind kind() {
    List<Declaration> declarations =
        StructureMembers.declarations(StructureMembers.DEFAULT_KIT, StructureMembers.TUNNEL_TYPE);
    addOwn(declarations);
    List<Read> reads = new ArrayList<Read>();
    reads.add(StructureMembers.CARRIED);
    reads.add(StructureMembers.TYPED);
    reads.add(new Read.OfDigest(CROSSES.name()));
    List<Member> members = StructureMembers.members(declarations);
    members.add(StructureMembers.FORMATION);
    ElementKind kind = new ElementKind(KIND, members, new ArrayList<Member>(), reads, new Lay());
    return kind.withPresentation(
        new MemberPresentation.Kind(declarations, new ArrayList<MemberPresentation.Group>()));
  }

  private static void addOwn(List<Declaration> declarations) {
    declarations.add(
        CLEAR_WIDTH.withPresentation(
            MemberPresentation.builder()
                .label("Clear width")
                .description(
                    "The width that stays clear. Left out, the type says, and a tunnel that carries"
                        + " something is as wide as its deck.")
                .unit("blocks")
                .minimum(1)
                .maximum(65)
                .build()));
    declarations.add(
        MIN_COVER.withPresentation(
            MemberPresentation.builder()
                .label("Least cover")
                .description("The least natural ground over the lining. Left out, the type says.")
                .unit("blocks")
                .minimum(2)
                .maximum(384)
                .build()));
    declarations.add(
        CROSSES.withPresentation(
            MemberPresentation.builder()
                .label("Crosses")
                .description(
                    "Elements the tunnel passes under. Their blocks above the tunnel do not stop it,"
                        + " and none of theirs may be in it.")
                .build()));
    declarations.add(
        GUARD.withPresentation(
            MemberPresentation.builder()
                .label("Protection")
                .description(
                    "A protection is one straight box, so around a long slanted or curved line it"
                        + " also takes in ground that has nothing to do with the tunnel. Left out,"
                        + " the solve neither proposes one nor removes one.")
                .choice(
                    "bore",
                    "The bore",
                    "The solve proposes a protection around the bore and its lining and keeps it up"
                        + " to date. It stays when the tunnel is deleted.")
                .choice(
                    "none",
                    "None",
                    "The solve offers to remove the protection that it proposed before.")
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
