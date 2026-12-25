package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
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
import org.assemblyengine.authoring.api.StoreFile;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureForms;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.check.CheckReport;
import urban_infrastructure.authoring.check.StructureCheck;

/// Lays a bridge out, or stops with the reason. It never writes part of an answer.
///
/// The design is read over the ground as it was before the bridge, which [BridgeRecord] keeps.
/// [Supports] places every support, [TypeLayout] lays the type over the ground that the places
/// give, [BridgeChanges] plans what is cleared and what is given back, and the independent
/// [check][StructureCheck] looks at the finished cells. Only a bridge that passes is written.
final class BridgeSolver implements Solver {
  private static final int REVISION = 1;

  /// The lowest height of an overworld. The API gives a solver no way to ask for the world's.
  static final long WORLD_BOTTOM = -64;

  /// How long the abutment at each end is, in stations.
  private static final int ABUTMENT = 1;

  @Override
  public Outcome solve(Problem problem, Job job) {
    try {
      BridgeRecord record = BridgeRecord.open(problem);
      return solve(BridgeDesign.read(problem, record.before()), record);
    } catch (Refusal refused) {
      return refused.stopped();
    } catch (SolvedWriter.TooLarge | SolvedWriter.Unlayable unwritable) {
      // Neither is a Refusal. The stop is at the member that gives the line.
      boolean carries = problem.element().has(StructureMembers.CARRIES.name());
      Member line = carries ? StructureMembers.CARRIES : StructureMembers.PATH;
      return stopped(problem, unwritable.getMessage(), line);
    }
  }

  private static Outcome solve(BridgeDesign design, BridgeRecord record) {
    Problem problem = design.problem();
    StructureLine line = design.line();

    Optional<Stopped> grounded = onGround(design);
    if (grounded.isPresent()) {
      return grounded.get();
    }
    Supports.Question question = question(design);
    var placement = new SupportPlacement(question);
    Supports.Answer answer = placement.answer();
    List<SupportPlacement.Stopping> stops = placement.stops();
    if (!stops.isEmpty()) {
      return BridgeWords.refused(design, stops, placement.widest());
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
    // Which cells the plan empties does not depend on where its water is, and it has to be known
    // for that. A record of its own takes what this finds.
    BridgeChanges dry = BridgeChanges.of(design, BridgeRecord.open(problem), lowered, Set.of());
    BridgeWater.Water water =
        BridgeWater.of(at -> BridgeCheck.block(design, at), record, lowered, dry.cells(), Map.of());
    List<SolvedCell> laid = BridgeWater.with(layout.cells(), water.wet());
    if (!water.wet().isEmpty()) {
      // The same forms with these cells on top, which lower as the ones without them did.
      lowered = (Lowered) problem.lower(StructureForms.forms(layout.line().sweep(), laid));
    }
    BridgeChanges changes = BridgeChanges.of(design, record, lowered, water.flooded());
    // Before the check, which finds the same cells and does not say what to change.
    BridgeCheck.requireReplaceable(design, lowered, water.strays());
    water.spill().ifPresent(spill -> BridgeCheck.refuseSpill(design, spill));
    CheckReport report =
        StructureCheck.run(
            BridgeCheck.request(design, record, layout, lowered, changes), layout.members());
    Optional<Stopped> failed = report.stopped();
    if (failed.isPresent()) {
      return failed.get();
    }
    ByteBuffer formation = BridgeFormation.of(design, lowered, layout.grounded(), record);
    var cells = new ArrayList<SolvedCell>(laid);
    cells.addAll(changes.cells());
    ByteBuffer file =
        SolvedWriter.write(
            REVISION,
            Bridge.inputs(problem.element()),
            formation,
            layout.line(),
            cells,
            layout.carried());
    return solution(
        BridgeWords.summary(design, placed, layout, changes.trees(), report),
        file,
        formation,
        record.encode(file));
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
    Name first = written(structure, StructureMembers.FROM, StructureMembers.FROM_AT);
    Name last = written(structure, StructureMembers.TO, StructureMembers.TO_AT);
    String reason =
        "The bridge "
            + structure.name().text()
            + " has nothing to bridge: the ground reaches the deck of "
            + structure.element(StructureMembers.CARRIES.name()).text()
            + " everywhere from station "
            + line.first()
            + " to station "
            + line.last()
            + ". Set "
            + first.text()
            + " and "
            + last.text()
            + " around a span of it.";
    Box box = BridgeDesign.around(line.stations().subList(line.first(), line.last() + 1));
    List<Stop> stops =
        Stream.of(first, last)
            .map(member -> new StopSubject(structure.name(), member))
            .map(subject -> new Stop(reason, box, Optional.of(subject)))
            .toList();
    return Optional.of(new Stopped(reason, stops));
  }

  /// The member that gives an end of the stretch: the position where the design writes one, and the
  /// station otherwise.
  private static Name written(Element structure, Member station, Member position) {
    return structure.has(position.name()) ? position.name() : station.name();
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
        // The world is that before the bridge, so nothing in it is the bridge's own. What the
        // carried element has built of its deck is the site's too, and in no support's way.
        SupportWorld.of(design.world(), design.ground(), design::builtByHost, WORLD_BOTTOM));
  }

  /// One answer: the solved file, the formation beside it and the store that is bound to the file.
  private static Solution solution(
      String summary, ByteBuffer file, ByteBuffer formation, StoreFile store) {
    return new Solution(
        StructureMembers.SOLVED.name(),
        file,
        summary,
        List.of(),
        List.of(store),
        List.of(),
        List.of(new SolvedMember(Bridge.FORMATION.name(), formation)));
  }

  private static Stopped stopped(Problem problem, String reason, Member member) {
    var subject = new StopSubject(problem.element().name(), member.name());
    return new Stopped(reason, List.of(new Stop(reason, problem.bounds(), subject)));
  }
}
