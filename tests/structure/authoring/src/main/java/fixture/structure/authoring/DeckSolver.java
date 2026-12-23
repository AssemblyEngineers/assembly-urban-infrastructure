package fixture.structure.authoring;

import fixture.structure.Engine;
import java.nio.ByteBuffer;
import java.util.ArrayList;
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
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Box;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.KeepOut;
import urban_infrastructure.authoring.Refusal;
import urban_infrastructure.authoring.SolvedWriter;
import urban_infrastructure.authoring.StructureLine;

/// Saves a flat deck of the kit's role `deck` along the structure's line, or stops with the reason.
/// The deck of a structure on its own path is at the height of the line. That of a structure that
/// carries another element lies directly under the host's line, whose cells are the host's.
final class DeckSolver implements Solver {
  private static final Name DECK = new Name("deck");
  private static final int REVISION = 1;

  /// The check for steps takes longer with the cube of the width, so the width is bounded.
  private static final long MAX_WIDTH = 9;

  @Override
  public Outcome solve(Problem problem, Job job) {
    try {
      return solve(problem);
    } catch (Refusal refused) {
      return refused.stopped();
    } catch (SolvedWriter.TooLarge | SolvedWriter.Unlayable unwritable) {
      // Neither is a Refusal. The stop is at the member that gives the line.
      boolean carries = problem.element().has(StructureMembers.CARRIES.name());
      Member line = carries ? StructureMembers.CARRIES : StructureMembers.PATH;
      return stopped(problem, unwritable.getMessage(), line);
    }
  }

  private static Outcome solve(Problem problem) {
    Element structure = problem.element();
    String name = structure.name().text();
    if (structure.has(StructureMembers.SECTION.name())) {
      return stopped(
          problem,
          "The element " + name + " has a section, which is not read yet. Leave section out.",
          StructureMembers.SECTION);
    }
    long width = structure.integer(Engine.WIDTH.name());
    if (width < 1 || width > MAX_WIDTH || width % 2 == 0) {
      return stopped(
          problem,
          "The width of " + name + " is " + width + ". Use an odd width from 1 to 9.",
          Engine.WIDTH);
    }

    StructureLine line = StructureLine.read(problem);
    long half = width / 2;
    line.requireSteps(-half, half);

    Kit kit = structure.kitOrDefault(StructureMembers.KIT);
    if (!kit.hasRole(DECK)) {
      return stopped(
          problem,
          "The kit " + kit.name().text() + " has no role deck, which " + name + " is built of.",
          StructureMembers.KIT);
    }

    long drop = structure.has(StructureMembers.CARRIES.name()) ? 1 : 0;
    Part part = Part.of(Engine.DECK, "deck", kit.role(DECK));
    SolvedLine deck = Courses.lay(line, half, drop, part);

    // The Engine's own lowering gives the cells the plan will have, curves and climbs included.
    var lowering = problem.lower(List.of(deck.sweep()));
    if (lowering instanceof LoweringRefused refused) {
      String causes = String.join(", ", refused.causes());
      return stopped(
          problem, "The deck of " + name + " cannot be planned: " + causes + ".", Engine.WIDTH);
    }
    var cells = ((Lowered) lowering).cells().keySet();
    line.requireDeckSteps(cells);
    Optional<Refusal> met = KeepOut.read(problem).met(cells);
    if (met.isPresent()) {
      return met.get().stopped();
    }

    ByteBuffer file =
        SolvedWriter.write(
            REVISION,
            StructureMembers.inputs(Engine.KIND, structure),
            null,
            deck,
            new ArrayList<>());
    int stations = line.last() - line.first() + 1;
    return new Solution(
        StructureMembers.SOLVED.name(), file, stations + " stations of deck.", List.of());
  }

  private static Stopped stopped(Problem problem, String reason, Member member) {
    Box site = problem.bounds();
    var subject = new StopSubject(problem.element().name(), member.name());
    return new Stopped(reason, List.of(new Stop(reason, site, subject)));
  }
}
