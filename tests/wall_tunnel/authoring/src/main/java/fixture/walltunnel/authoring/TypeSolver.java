package fixture.walltunnel.authoring;

import earthworks.authoring.Refusal;
import fixture.walltunnel.Engine;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;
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
import org.assemblyengine.extension.api.Name;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.KeepOut;
import urban_infrastructure.authoring.SolvedWriter;
import urban_infrastructure.authoring.StructureLine;
import urban_infrastructure.authoring.StructureType;
import urban_infrastructure.authoring.TypeDeck;
import urban_infrastructure.authoring.TypeLayout;
import urban_infrastructure.authoring.TypeRequest;
import urban_infrastructure.authoring.TypeRoles;

/// Lays the tunnel's type along its line, or stops with the reason. A tunnel that carries another
/// element goes round that element's deck.
///
/// Its ground is [StandIn], with the surface at the floor of the site. The test tunnel has no solve
/// of the shared way yet.
final class TypeSolver implements Solver {
  private static final Name HOST_WIDTH = new Name("width");
  private static final int REVISION = 1;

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

  private static Outcome solve(Problem problem) {
    Element structure = problem.element();
    StructureLine line = StructureLine.read(problem);
    StructureType type =
        StructureType.read(
            problem, structure.elementOrDefault(StructureMembers.TYPE), StructureType.Kind.TUNNEL);
    KeepOut keepOut = KeepOut.read(problem);
    // A stop can name the file of a default kit only: the Engine does not give the path a design
    // wrote.
    Optional<String> kitPath =
        structure.has(StructureMembers.KIT.name())
            ? Optional.empty()
            : Optional.of(StructureMembers.DEFAULT_KIT);
    long bed = problem.bounds().min().y();
    var request =
        new TypeRequest(
            line,
            problem::lower,
            structure.kitOrDefault(StructureMembers.KIT),
            new StandIn(bed, bed),
            new TypeRoles(Engine.BODY, Engine.DECK, Engine.EDGE, Engine.LAMP),
            deck(problem),
            TypeRequest.Choices.none(),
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
            StructureMembers.inputs(Engine.TUNNEL, structure),
            null,
            layout.line(),
            layout.cells(),
            layout.carried());
    int stations = line.last() - line.first() + 1;
    String summary =
        stations
            + " stations, method: "
            + type.method()
            + ", least cover: "
            + type.minCover()
            + "."
            + line.positionsTold(structure);
    return new Solution(StructureMembers.SOLVED.name(), file, summary, List.of());
  }

  /// The deck of the element the structure carries, or none.
  static TypeDeck deck(Problem problem) {
    Element structure = problem.element();
    if (!structure.has(StructureMembers.CARRIES.name())) {
      return TypeDeck.none();
    }
    Element host = problem.named(structure.element(StructureMembers.CARRIES.name()));
    return TypeDeck.carried(host.integer(HOST_WIDTH), 1);
  }

  private static Stopped stopped(Problem problem, String reason) {
    Name member =
        problem.element().has(StructureMembers.CARRIES.name())
            ? StructureMembers.CARRIES.name()
            : StructureMembers.PATH.name();
    var subject = new StopSubject(problem.element().name(), member);
    return new Stopped(reason, List.of(new Stop(reason, problem.bounds(), subject)));
  }
}
