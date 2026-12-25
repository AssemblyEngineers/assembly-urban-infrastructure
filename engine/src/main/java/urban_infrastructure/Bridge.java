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
import org.assemblyengine.extension.api.RoleDeclaration;
import org.assemblyengine.extension.api.RoleName;
import org.assemblyengine.extension.api.Scope;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Lowerer;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.read.Facet;
import org.assemblyengine.extension.api.read.Read;
import org.assemblyengine.extension.api.report.Report;
import org.assemblyengine.extension.api.report.ReportContributor;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// The kind `bridge`: a structure with a deck on supports, along a path of its own or under the
/// line of an element it carries. The README's "Bridges" says what it builds.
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

  /// The ground the bridge asks of an earthwork that fits it, in Earthworks' format. The solve that
  /// writes `solved` writes it too.
  public static final Member FORMATION = Member.solvedDataFile(new Name("formation"));

  /// The widest deck a bridge takes, its own or a host's. The check of a deck for steps costs the
  /// cube of its width.
  public static final int WIDEST = 33;

  /// The kit of a bridge that names none.
  public static final String DEFAULT_KIT = "urban_infrastructure:kits/plain_stone.aekit";

  /// What carries: piers, bents, legs, footings, caps, beams and every other part that holds.
  public static final Role BODY = role("body", SpatialClass.BODY);

  /// The top of a deck the bridge builds itself.
  public static final Role SURFACE = role("surface", SpatialClass.SURFACE);

  /// The parapets and curbs of a deck.
  public static final Role EDGE = role("edge", SpatialClass.EDGE);

  /// Markings on a deck.
  public static final Role OVERLAY = role("overlay", SpatialClass.OVERLAY);

  /// Lamps and the other parts that stand in slots.
  public static final Role FIXTURE = role("fixture", SpatialClass.FIXTURE);

  /// Ground that the bridge puts back where it took it before. It is the only `EARTH` of a bridge
  /// and it yields, so an earthwork's own ground wins where the two differ.
  public static final Role GROUND = role("ground", SpatialClass.EARTH);

  /// The roles a solved file of this kind places its parts in, one for each class.
  public static final List<Role> ROLES = roles();

  private static final Name REPORT = new Name("bridge");

  private Bridge() {}

  /// What a bridge is solved from: what every structure is, and each element it crosses. The solver
  /// and the lowerer both call this.
  ///
  /// @param structure an element of the kind `bridge`
  public static SolvedInputs inputs(Element structure) {
    SolvedInputs inputs = StructureMembers.inputs(KIND, structure);
    Name crosses = CROSSES.name();
    if (structure.has(crosses)) {
      for (int i = 0; i < structure.count(crosses); i++) {
        inputs.with(crosses, i, structure.digestOf(crosses, i));
      }
    }
    return inputs;
  }

  static void register(Registry registry) {
    declare(registry, "body", BODY);
    declare(registry, "surface", SURFACE);
    declare(registry, "edge", EDGE);
    declare(registry, "overlay", OVERLAY);
    declare(registry, "fixture", FIXTURE);
    declare(registry, "ground", GROUND);
    registry.elementKind(kind());
    registry.report(new ReportDeclaration(KIND, REPORT, new Counts()));
  }

  private static ElementKind kind() {
    List<Declaration> declarations =
        StructureMembers.declarations(DEFAULT_KIT, StructureMembers.BRIDGE_TYPE);
    addOwn(declarations);
    List<Read> reads = new ArrayList<Read>();
    reads.add(StructureMembers.CARRIED);
    reads.add(StructureMembers.TYPED);
    reads.add(new Read.OfDigest(CROSSES.name()));
    List<Member> members = StructureMembers.members(declarations);
    members.add(FORMATION);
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
                    "Elements the bridge passes over. No support stands on their roadways, and the"
                        + " height over them stays clear.")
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

  private static Role role(String name, SpatialClass spatial) {
    return new Role(new RoleName("urban_infrastructure:" + name), spatial, Scope.UNSCOPED);
  }

  private static void declare(Registry registry, String name, Role role) {
    registry.role(new RoleDeclaration(new Name(name), role.spatialClass(), Scope.UNSCOPED));
  }

  private static List<Role> roles() {
    List<Role> roles = new ArrayList<Role>();
    roles.add(BODY);
    roles.add(SURFACE);
    roles.add(EDGE);
    roles.add(OVERLAY);
    roles.add(FIXTURE);
    roles.add(GROUND);
    return roles;
  }

  /// What the solver saved. [StructureForms#lower] reads a file with no formation, so the lowerer
  /// reads it here.
  private static Solved solved(Element structure) throws LoweringRefusal {
    ByteBuffer file = StructureMembers.solvedFile(structure);
    return Solved.read(file, ROLES, inputs(structure), formation(structure));
  }

  static ByteBuffer formation(Element structure) throws LoweringRefusal {
    try {
      return structure.dataFile(FORMATION.name());
    } catch (IllegalStateException unsolved) {
      throw new LoweringRefusal("missing_solution");
    }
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
        supports(solved(structure).line().supports(), report);
      } catch (LoweringRefusal unsolved) {
        // The plan calls this after the lowerer read the same file, so there is nothing to refuse.
        return new Report.Obj(report);
      }
      taken(planned, replaced, report);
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

    /// Counts two things among the cells the plan writes for the bridge: those that held something
    /// other than air, and those that held water and hold none after. A waterlogged block keeps the
    /// water of its cell, so that cell is not one of the second. A facet gives no way to walk its
    /// cells, so each cell of its bounds is asked for.
    private static void taken(Facet planned, Facet replaced, TreeMap<String, Report> report) {
      long removed = 0;
      long water = 0;
      if (!replaced.isEmpty()) {
        Box box = replaced.bounds();
        for (long x = box.min().x(); x <= box.max().x(); x++) {
          for (long z = box.min().z(); z <= box.max().z(); z++) {
            for (long y = box.min().y(); y <= box.max().y(); y++) {
              Position at = new Position(x, y, z);
              if (!replaced.sets(at)) {
                continue;
              }
              BlockState was = replaced.content(at);
              if (!air(was.block())) {
                removed++;
              }
              if (holdsWater(was) && !(planned.sets(at) && holdsWater(planned.content(at)))) {
                water++;
              }
            }
          }
        }
      }
      report.put("blocks_removed", new Report.Int(removed));
      report.put("water_replaced", new Report.Int(water));
    }

    private static boolean air(String block) {
      return block.equals("minecraft:air")
          || block.equals("minecraft:cave_air")
          || block.equals("minecraft:void_air");
    }

    /// Whether a block is water, a column or a plant that is always water, or waterlogged.
    private static boolean holdsWater(BlockState state) {
      String block = state.block();
      return block.equals("minecraft:water")
          || block.equals("minecraft:bubble_column")
          || block.equals("minecraft:kelp")
          || block.equals("minecraft:kelp_plant")
          || block.equals("minecraft:seagrass")
          || block.equals("minecraft:tall_seagrass")
          || state.property("waterlogged", "false").equals("true");
    }
  }
}
