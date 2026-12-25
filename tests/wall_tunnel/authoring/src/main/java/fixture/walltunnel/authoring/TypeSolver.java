package fixture.walltunnel.authoring;

import earthworks.authoring.Refusal;
import fixture.walltunnel.Engine;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweringRefused;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Solver;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.Ground;
import urban_infrastructure.authoring.KeepOut;
import urban_infrastructure.authoring.SolvedWriter;
import urban_infrastructure.authoring.StructureLine;
import urban_infrastructure.authoring.StructureType;
import urban_infrastructure.authoring.TypeDeck;
import urban_infrastructure.authoring.TypeLayout;
import urban_infrastructure.authoring.TypeRequest;
import urban_infrastructure.authoring.TypeRoles;

/// Lays the structure's type along its line, or stops with the reason. A tunnel that carries
/// another element goes round that element's deck. A wall has none.
///
/// The ground is a stand-in: it bears at the floor of the site, its surface is at `ground`, and it
/// falls away behind both ends, so that a wall turns back as far as its type says.
final class TypeSolver implements Solver {
  private static final Name HOST_WIDTH = new Name("width");
  private static final int REVISION = 1;

  private final StructureType.Kind kind;
  private final Name name;

  TypeSolver(StructureType.Kind kind, Name name) {
    this.kind = kind;
    this.name = name;
  }

  @Override
  public Outcome solve(Problem problem, Job job) {
    try {
      return solve(problem);
    } catch (Refusal refused) {
      return refused.stopped();
    } catch (SolvedWriter.TooLarge | SolvedWriter.Unlayable unwritable) {
      return stopped(problem, unwritable.getMessage());
    }
  }

  private Outcome solve(Problem problem) {
    Element structure = problem.element();
    StructureLine line = StructureLine.read(problem);
    StructureType type =
        StructureType.read(problem, structure.elementOrDefault(StructureMembers.TYPE), kind);
    KeepOut keepOut = KeepOut.read(problem);
    // A stop can name the file of a default kit only: the Engine does not give the path a design
    // wrote.
    Optional<String> kitPath =
        structure.has(StructureMembers.KIT.name())
            ? Optional.empty()
            : Optional.of("urban_infrastructure:kits/plain_stone.aekit");
    var request =
        new TypeRequest(
            line,
            problem::lower,
            structure.kitOrDefault(StructureMembers.KIT),
            ground(problem),
            new TypeRoles(Engine.BODY, Engine.DECK, Engine.EDGE, Engine.LAMP),
            deck(problem),
            choices(structure),
            kitPath);
    TypeLayout layout = TypeLayout.lay(type, request.keeping(keepOut));

    var lowering = problem.lower(layout.forms());
    if (lowering instanceof LoweringRefused refused) {
      String causes = String.join(", ", refused.causes());
      return stopped(problem, "The structure cannot be planned: " + causes + ".");
    }
    Optional<Refusal> met = keepOut.met(((Lowered) lowering).cells().keySet());
    if (met.isPresent()) {
      return met.get().stopped();
    }

    ByteBuffer file =
        SolvedWriter.write(
            REVISION,
            StructureMembers.inputs(name, structure),
            null,
            layout.line(),
            layout.cells(),
            layout.carried());
    int stations = line.last() - line.first() + 1;
    String summary = stations + " stations, " + read(type) + line.positionsTold(structure);
    return new Solution(StructureMembers.SOLVED.name(), file, summary, List.of());
  }

  /// What a kind reads of the type beside its layout.
  private String read(StructureType type) {
    return kind == StructureType.Kind.WALL
        ? "faces back: " + type.facesBack() + ", holds water: " + type.holdsWater() + "."
        : "method: " + type.method() + ", least cover: " + type.minCover() + ".";
  }

  /// Whether a wall writes a member that only walls declare.
  private boolean writes(Element structure, Member member) {
    return kind == StructureType.Kind.WALL && structure.has(member.name());
  }

  private Ground ground(Problem problem) {
    Element structure = problem.element();
    long bed = problem.bounds().min().y();
    boolean given = writes(structure, Engine.GROUND);
    return new StandIn(bed, given ? structure.integer(Engine.GROUND.name()) : bed);
  }

  private static TypeDeck deck(Problem problem) {
    Element structure = problem.element();
    if (!structure.has(StructureMembers.CARRIES.name())) {
      return TypeDeck.none();
    }
    Element host = problem.named(structure.element(StructureMembers.CARRIES.name()));
    return TypeDeck.carried(host.integer(HOST_WIDTH), 1);
  }

  private TypeRequest.Choices choices(Element structure) {
    var none = TypeRequest.Choices.none();
    if (!writes(structure, Engine.TOP)) {
      return none;
    }
    String top = Engine.TOP.choices().get(structure.choice(Engine.TOP.name()));
    return new TypeRequest.Choices(
        OptionalLong.empty(),
        Optional.of(top),
        none.topUp(),
        none.topHeight(),
        none.returns(),
        none.lining());
  }

  private static Stopped stopped(Problem problem, String reason) {
    Name member =
        problem.element().has(StructureMembers.CARRIES.name())
            ? StructureMembers.CARRIES.name()
            : StructureMembers.PATH.name();
    var subject = new StopSubject(problem.element().name(), member);
    return new Stopped(reason, List.of(new Stop(reason, problem.bounds(), subject)));
  }

  /// @param bed the height every column bears at
  /// @param height the height of the surface
  private record StandIn(long bed, long height) implements Ground {
    @Override
    public OptionalLong bearing(long x, long z) {
      return OptionalLong.of(bed);
    }

    @Override
    public long surface(long x, long z) {
      return height;
    }

    @Override
    public Stand stand(SupportPlace place) {
      return Stand.here();
    }

    @Override
    public int abutment(boolean atStart) {
      return 1;
    }

    @Override
    public boolean fallsAway(long x, long z, long top) {
      return true;
    }
  }
}
