package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Optional;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweringRefused;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.SolvedMember;
import org.assemblyengine.authoring.api.Solver;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.check.CheckReport;
import urban_infrastructure.authoring.check.StructureCheck;

/// Lays a bridge out, or stops with the reason. It never writes part of an answer.
///
/// The design is read, [Supports] places every support, [TypeLayout] lays the type over the ground
/// that the places give, and the independent [check][StructureCheck] looks at the finished cells.
/// Only a bridge that passes is written.
final class BridgeSolver implements Solver {
  private static final int REVISION = 1;

  /// The lowest height of an overworld. The API gives a solver no way to ask for the world's.
  static final long WORLD_BOTTOM = -64;

  /// How long the abutment at each end is, in stations.
  private static final int ABUTMENT = 1;

  @Override
  public Outcome solve(Problem problem, Job job) {
    try {
      return solve(BridgeDesign.read(problem));
    } catch (Refusal refused) {
      return refused.stopped();
    } catch (SolvedWriter.TooLarge | SolvedWriter.Unlayable unwritable) {
      // Neither is a Refusal. The stop is at the member that gives the line.
      boolean carries = problem.element().has(StructureMembers.CARRIES.name());
      Member line = carries ? StructureMembers.CARRIES : StructureMembers.PATH;
      return stopped(problem, unwritable.getMessage(), line);
    }
  }

  private static Outcome solve(BridgeDesign design) {
    Problem problem = design.problem();
    StructureLine line = design.line();
    line.requireSteps(design.asked().left(), design.asked().right());

    Optional<Stopped> grounded = onGround(design);
    if (grounded.isPresent()) {
      return grounded.get();
    }
    Supports.Question question = question(design);
    Supports.Answer answer = Supports.place(question);
    if (answer instanceof Supports.Answer.Refused refused) {
      return BridgeWords.refused(design, refused.rejections());
    }
    var placed = (Supports.Answer.Placed) answer;
    TypeLayout layout =
        TypeLayout.lay(design.type(), design.over(Supports.ground(question, placed)));

    // The Engine's own lowering gives the cells the plan will have, curves and climbs included.
    var lowering = problem.lower(layout.forms());
    if (lowering instanceof LoweringRefused refused) {
      String reason =
          "The bridge "
              + problem.element().name().text()
              + " cannot be planned: "
              + String.join(", ", refused.causes())
              + ".";
      var stop = new Stop(reason, problem.bounds(), line.source());
      return new Stopped(reason, List.of(stop));
    }
    var lowered = (Lowered) lowering;
    line.requireDeckSteps(layout.deck(lowered));
    Optional<Refusal> met = design.keepOut().met(lowered.cells().keySet());
    if (met.isPresent()) {
      return met.get().stopped();
    }

    BridgeCheck.requireAbutmentsOffRoads(design, lowered);
    CheckReport report = StructureCheck.run(BridgeCheck.request(design, layout, lowered));
    Optional<Stopped> failed = report.stopped();
    if (failed.isPresent()) {
      return failed.get();
    }
    BridgeCheck.requireReplaceable(design, lowered);
    ByteBuffer formation = BridgeFormation.of(design, lowered);
    return solution(design, placed, layout, report, formation);
  }

  /// The stop for a stretch of a carried deck with natural ground directly under all of it, at
  /// which a bridge would set nothing.
  private static Optional<Stopped> onGround(BridgeDesign design) {
    boolean over =
        design.stretch().isEmpty()
            || !design.stretch().stream()
                .allMatch(at -> grounded(design, new Position(at.x(), at.y() - 1, at.z())));
    if (over) {
      return Optional.empty();
    }
    Element structure = design.problem().element();
    StructureLine line = design.line();
    String reason =
        "The bridge "
            + structure.name().text()
            + " has nothing to bridge: the ground reaches the deck of "
            + structure.element(StructureMembers.CARRIES.name()).text()
            + " everywhere from station "
            + line.first()
            + " to station "
            + line.last()
            + ". Set from and to around a span of it.";
    Box box = BridgeDesign.around(line.stations().subList(line.first(), line.last() + 1));
    List<Stop> stops =
        List.of(StructureMembers.FROM, StructureMembers.TO).stream()
            .map(member -> new StopSubject(structure.name(), member.name()))
            .map(subject -> new Stop(reason, box, Optional.of(subject)))
            .toList();
    return Optional.of(new Stopped(reason, stops));
  }

  private static boolean grounded(BridgeDesign design, Position at) {
    NaturalGround.Kind kind =
        BridgeCheck.block(design, at).map(design.ground()::kindOf).orElse(NaturalGround.Kind.NONE);
    return kind == NaturalGround.Kind.ROCK || kind == NaturalGround.Kind.SOIL;
  }

  private static Supports.Question question(BridgeDesign design) {
    StructureLine line = design.line();
    SupportRows asked = design.asked();
    return new Supports.Question(
        Supports.walked(line, design.problem()::lower, design.request().roles()),
        line.first(),
        line.last(),
        asked.rows(),
        design.type().spec().maxSpan(),
        design.request().choices().span(),
        ABUTMENT,
        ABUTMENT,
        asked.lowest(),
        asked.highest(),
        design.clearOverRoad(),
        design.clearOverWater(),
        design.inWater(),
        design.crossed(),
        design.keepOut(),
        SupportWorld.of(design.problem().world(), design.ground(), _ -> false, WORLD_BOTTOM));
  }

  /// The one place that writes the solved file. It and the formation are one answer.
  private static Solution solution(
      BridgeDesign design,
      Supports.Answer.Placed placed,
      TypeLayout layout,
      CheckReport report,
      ByteBuffer formation) {
    ByteBuffer file =
        SolvedWriter.write(
            REVISION,
            Bridge.inputs(design.problem().element()),
            formation,
            layout.line(),
            layout.cells(),
            layout.carried());
    return new Solution(
        StructureMembers.SOLVED.name(),
        file,
        BridgeWords.summary(design, placed, layout, report),
        List.of(),
        List.of(),
        List.of(),
        List.of(new SolvedMember(Bridge.FORMATION.name(), formation)));
  }

  private static Stopped stopped(Problem problem, String reason, Member member) {
    var subject = new StopSubject(problem.element().name(), member.name());
    return new Stopped(reason, List.of(new Stop(reason, problem.bounds(), subject)));
  }
}
