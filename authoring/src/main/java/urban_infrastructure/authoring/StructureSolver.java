package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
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
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureForms;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.check.CheckReport;
import urban_infrastructure.authoring.check.StructureCheck;

/// Lays a bridge out, or stops with the reason. It never writes part of an answer.
///
/// The design is read over the ground as it was before the bridge, which [StructureRecord] keeps. A
/// carried stretch that lies on the ground has nothing to bridge: it is laid as any other, and the
/// review says so. [Supports] places every support, [TypeLayout] lays the type over the ground that
/// the places give, [StructureChanges] plans what is cleared and what is given back, and the
/// independent [check][StructureCheck] looks at the finished cells. Only a bridge that passes is
/// written.
final class StructureSolver implements Solver {
  private static final int REVISION = 1;

  /// The lowest height of an overworld. The API gives a solver no way to ask for the world's.
  static final long WORLD_BOTTOM = -64;

  /// How long an abutment is, in stations.
  private static final int ABUTMENT = 1;

  @Override
  public Outcome solve(Problem problem, Job job) {
    try {
      StructureRecord record = StructureRecord.open(problem);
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

  private static Outcome solve(BridgeDesign design, StructureRecord record) {
    Problem problem = design.problem();
    StructureLine line = design.line();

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
    line.requireDeckSteps(layout.deck(lowered), design.request().choices().maxStep());
    Optional<Refusal> met = design.keepOut().met(lowered.cells().keySet());
    if (met.isPresent()) {
      return met.get().stopped();
    }

    BridgeCheck.requireAbutmentsOffRoads(design, lowered);
    // Which cells the plan empties does not depend on where its water is, and it has to be known
    // for that. A record of its own takes what this finds.
    StructureChanges dry =
        StructureChanges.of(design, StructureRecord.open(problem), lowered, Set.of());
    StructureWater.Water water =
        StructureWater.of(
            at -> BridgeCheck.block(design, at), record, lowered, dry.cells(), Map.of());
    List<SolvedCell> laid = StructureWater.with(layout.cells(), water.wet());
    if (!water.wet().isEmpty()) {
      // The same forms with these cells on top, which lower as the ones without them did.
      lowered = (Lowered) problem.lower(StructureForms.forms(layout.line().sweep(), laid));
    }
    StructureChanges changes = StructureChanges.of(design, record, lowered, water.flooded());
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
    var held = new HashSet<>(question.grounded());
    held.addAll(placed.rested());
    ByteBuffer formation =
        BridgeFormation.of(
            design, lowered, layout.grounded(), borne(design, question, held), record);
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
        BridgeWords.summary(design, placed, layout, changes.trees(), question.grounded(), report),
        file,
        formation,
        record.encode(file));
  }

  /// The columns, at height 0, in which natural ground is directly under the lowest block of the
  /// deck and of what hangs from it. A gap changes nothing here, since the ground is where it is
  /// with the deck or without.
  private static Set<Position> resting(BridgeDesign design, Map<Position, Long> ungapped) {
    return ungapped.entrySet().stream()
        .filter(column ->
            grounded(
                design,
                new Position(column.getKey().x(), column.getValue() - 1, column.getKey().z())))
        .map(Map.Entry::getKey)
        .collect(Collectors.toSet());
  }

  /// The stations, counted from the first, at which the deck lies directly on natural ground: every
  /// one of its columns rests on it. The walk of a carried stretch reaches past its ends, where it
  /// has no deck to hold.
  private static Set<Integer> lying(
      BridgeDesign design,
      Supports.Walked walk,
      Map<Position, Long> ungapped,
      Set<Position> resting) {
    StructureLine line = design.line();
    SupportRows asked = design.asked();
    var lying = new HashSet<Integer>();
    for (int station = line.first(); station <= line.last(); station++) {
      int at = station;
      if (LongStream.rangeClosed(asked.left(), asked.right())
          .boxed()
          .flatMap(across -> walk.stretch(across, at).stream())
          .map(column -> new Position(column.x(), 0, column.z()))
          .allMatch(column -> resting.contains(column) || !ungapped.containsKey(column))) {
        lying.add(station - line.first());
      }
    }
    return lying;
  }

  /// The columns in which the ground holds the deck: those of the deck that rest on it, at each
  /// station the ground holds. A column of a gap is none.
  private static Set<Position> borne(
      BridgeDesign design, Supports.Question question, Set<Integer> held) {
    SupportRows asked = design.asked();
    var borne = new HashSet<Position>();
    for (int station : held) {
      for (long across = asked.left(); across <= asked.right(); across++) {
        for (Position at : question.walk().stretch(across, question.first() + station)) {
          var column = new Position(at.x(), 0, at.z());
          if (question.resting().contains(column) && !asked.gapped(at)) {
            borne.add(column);
          }
        }
      }
    }
    return borne;
  }

  private static boolean grounded(BridgeDesign design, Position at) {
    NaturalGround.Kind kind =
        BridgeCheck.block(design, at).map(design.ground()::kindOf).orElse(NaturalGround.Kind.NONE);
    return kind == NaturalGround.Kind.ROCK || kind == NaturalGround.Kind.SOIL;
  }

  private static Supports.Question question(BridgeDesign design) {
    StructureLine line = design.line();
    SupportRows asked = design.asked();
    Supports.Walked walk = Supports.walked(line, design.problem()::lower, design.request().roles());
    Map<Position, Long> ungapped = asked.ungapped();
    Set<Position> resting = resting(design, ungapped);
    return new Supports.Question(
        walk,
        line.first(),
        line.last(),
        asked.rows(),
        design.type().spec().maxSpan(),
        design.request().choices().span(),
        design.type().spec().abutments().atStart() ? ABUTMENT : 0,
        design.type().spec().abutments().atEnd() ? ABUTMENT : 0,
        asked.lowest(),
        asked.highest(),
        design.clearOverRoad(),
        design.clearOverWater(),
        design.inWater(),
        design.crossed(),
        design.keepOut(),
        // The world is that before the bridge, so nothing in it is the bridge's own. What the
        // carried element has built of its deck is the site's too, and in no support's way.
        SupportWorld.of(design.world(), design.ground(), design::builtByHost, WORLD_BOTTOM),
        lying(design, walk, ungapped, resting),
        resting);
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
