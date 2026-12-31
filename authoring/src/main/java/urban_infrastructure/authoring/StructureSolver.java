package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Formation;
import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.DesignEdit;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweringRefused;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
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
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.authoring.check.CheckReport;
import urban_infrastructure.authoring.check.CheckRequest;
import urban_infrastructure.authoring.check.CheckWorld;
import urban_infrastructure.authoring.check.StructureCheck;

/// Lays a structure of one kind out, or stops with the reason. It never writes part of an answer.
/// [StructureDesign] says where the kinds differ, and a kind registers its solver so:
///
/// ```java
/// registry.solver(
///     new SolverDeclaration(
///         new Name("wall"), List.of(WALL), new StructureSolver(WALL, Wall::read)));
/// ```
///
/// The design is read over the ground as it was before the structure, which [StructureRecord] keeps
/// in the structure's store. The type is laid out and lowered, held to the keep boxes and to the
/// kind's own refusals, given its water, and [StructureChanges] plans what is cleared and what is
/// given back. The independent [check][StructureCheck] then looks at the finished cells. Only a
/// structure that passes is written, with its formation.
///
/// A structure that the design [takes out][StructureMembers#REMOVE] is none of this: nothing is
/// laid, and every cell that the record holds is given back as it was before the structure. Neither
/// the design of the kind nor the carried element is read, so that a structure whose type or kit is
/// broken or gone can still be taken out. A structure that stands and carries an element which is
/// taken out stops.
///
/// Where the element carries another, the solve itself works out that element's deck and keeps the
/// structure off it, so that no kind can leave it out. A cell of that deck that the element holds
/// in its formation reads as its block and as no ground, whether it is built yet or not.
///
/// A kind solved here declares [StructureMembers#FORMATION] beside [StructureMembers#members], and
/// its lowerer reads its solved file with that formation. The solve puts ground back where the
/// structure built before, so the lowerer's roles for `Solved.read` include one of class `EARTH`,
/// and for a kind that water runs through, one of class `ENVELOPE` with running water.
public final class StructureSolver implements Solver {
  static final int REVISION = 1;

  private static final Part OPEN_WATER =
      Part.of(StructureRoles.WATERWAY, "water", new BlockState("minecraft:air", Map.of()));

  private final Optional<Name> kind;

  private final BiFunction<Problem, SnapshotWorld, ? extends StructureDesign> read;

  /// Whether every structure of the kind has a waterway, so that its design is read over the record
  /// that knows that.
  private final boolean runsWater;

  /// A solver of one kind, which takes a structure out without reading its design.
  ///
  /// @param kind the name of the kind
  /// @param read reads the design of the solve's target over the world as it was before it, and
  ///   throws `earthworks.authoring.Refusal` where the design cannot be built
  public StructureSolver(
      Name kind, BiFunction<Problem, SnapshotWorld, ? extends StructureDesign> read) {
    this(
        Optional.of(Objects.requireNonNull(kind, "a solver needs the name of its kind")),
        read,
        false);
  }

  /// A solver of one kind that it does not name. To take a structure out it reads the design, for
  /// the [inputs][StructureDesign#inputs] that the solved file is bound to, so a design that cannot
  /// be read keeps the structure in the world.
  ///
  /// @param read as in the other constructor
  public StructureSolver(BiFunction<Problem, SnapshotWorld, ? extends StructureDesign> read) {
    this(Optional.empty(), read, false);
  }

  private StructureSolver(
      Optional<Name> kind,
      BiFunction<Problem, SnapshotWorld, ? extends StructureDesign> read,
      boolean runsWater) {
    this.kind = kind;
    this.read = Objects.requireNonNull(read, "a solver needs the design of its kind");
    this.runsWater = runsWater;
  }

  /// A solver of a kind whose every structure has a waterway, such as a weir. Its design reads the
  /// water as it stood before the structure also where the structure's own water runs there now.
  static StructureSolver ofRunningWater(
      Name kind, BiFunction<Problem, SnapshotWorld, ? extends StructureDesign> read) {
    return new StructureSolver(Optional.of(kind), read, true);
  }

  @Override
  public Outcome solve(Problem problem, Job job) {
    var followers = new Followers(problem);
    while (true) {
      var met = new Followers.Met();
      Outcome outcome = attempt(followers, met);
      // A block of an element that follows or leaves may be what stopped the solve. A follower's
      // may also stand where a plan that was not built gives ground back, which a solve that passes
      // it by forgets. Such an element gives its blocks up, so the solve is made again without
      // them.
      boolean stoppedAtOne = outcome instanceof Stopped stopped && followers.passes(met, stopped);
      if (!stoppedAtOne && !followers.find(met.followerBlocks) && !followers.find(met.owed())) {
        return outcome;
      }
    }
  }

  /// Solves once, and tells `met` where it has been.
  private Outcome attempt(Followers followers, Followers.Met met) {
    Problem problem = followers.seen();
    try {
      if (TakeOut.removed(problem.element())) {
        return new TakeOut(kind, takenOutInputs(problem), problem).solve(followers, met);
      }
      if (TakeOut.carriesRemoved(problem)) {
        return carriesRemoved(problem);
      }
      StructureRecord record =
          runsWater
              ? StructureRecord.ofRunningWater(
                  problem,
                  List.of(),
                  true,
                  kind.filter(urban_infrastructure.Weir.KIND::equals).isPresent())
              : StructureRecord.open(
                  problem,
                  List.of(),
                  kind.filter(urban_infrastructure.Wall.KIND::equals).isPresent());
      SnapshotWorld before = HostBlocks.over(problem, record.before());
      StructureDesign design =
          given(read.apply(problem, before), "the function that reads the design");
      if (followers.giveWay(design.givesWayTo())) {
        return attempt(followers, met);
      }
      // Nothing but a reason asks these two, so a solve that passes would never come to them.
      given(design.word(), "StructureDesign.word()");
      given(design.line(), "StructureDesign.line()");
      before = design.survey(before);
      var context = new StructureContext(problem, before, NaturalGround.read(problem), design);
      if (design.prepare(context)) {
        context = new StructureContext(problem, before, context.ground(), design);
      }
      if (!design.replaces().isEmpty() || design.runsWater()) {
        record = record(problem, design);
      }
      met.problem = problem;
      met.replaces = design.replaces();
      met.design = design;
      met.ground = design.takesFromFollowers() ? context.ground() : null;
      Outcome outcome = laid(context, record, followers, met);
      met.followerBlocks = design.followerBlocksMet();
      if (outcome instanceof Stopped stopped
          && design.setApart()
          && !(laid(context, record(problem, design), followers, new Followers.Met())
              instanceof Stopped)) {
        return design.atJoint(stopped);
      }
      return outcome;
    } catch (Refusal refused) {
      return refused.stopped();
    } catch (SolvedWriter.TooLarge | SolvedWriter.Unlayable unwritable) {
      // Neither is a Refusal. The stop is at the member that gives the line.
      boolean carries = problem.element().has(StructureMembers.CARRIES.name());
      Member line = carries ? StructureMembers.CARRIES : StructureMembers.PATH;
      return stopped(problem, requireNonNull(unwritable.getMessage()), line);
    }
  }

  /// What the solved file of a structure that is taken out is bound to.
  private SolvedInputs takenOutInputs(Problem problem) {
    if (kind.isPresent()) {
      return StructureMembers.inputs(kind.get(), problem.element());
    }
    StructureDesign design =
        given(read.apply(problem, problem.world()), "the function that reads the design");
    return given(design.inputs(), "StructureDesign.inputs()");
  }

  private Stopped carriesRemoved(Problem problem) {
    Element structure = problem.element();
    String word = kind.map(Name::text).orElse("structure");
    String name = structure.name().text();
    String reason =
        "The "
            + word
            + " "
            + name
            + " carries "
            + structure.element(StructureMembers.CARRIES.name()).text()
            + ", which is taken out of the world. Take "
            + name
            + " out too, with `"
            + StructureMembers.REMOVE.name().text()
            + " = yes`.";
    return stopped(problem, reason, StructureMembers.CARRIES);
  }

  /// A new record of the element, for a design that has been read.
  private static StructureRecord record(Problem problem, StructureDesign design) {
    return design.runsWater()
        ? StructureRecord.ofRunningWater(
            problem, design.replaces(), design.hasWaterway(), design instanceof WeirStructure)
        : StructureRecord.open(problem, design.replaces(), design instanceof WallStructure);
  }

  /// What a kind's design answered. A null deeper in would not say which method gave it.
  private static <T> T given(T answer, String asked) {
    return Objects.requireNonNull(answer, () -> asked + " gave null");
  }

  /// [#solve], with a refusal as the stop that it is.
  private static Outcome laid(
      StructureContext context, StructureRecord record, Followers followers, Followers.Met met) {
    try {
      return solve(context, record, followers, met);
    } catch (Refusal refused) {
      return refused.stopped();
    }
  }

  /// The checks can stop at any stage. Only the full solve writes a checked layout.
  private sealed interface CheckResult permits Failed, Checked {}

  private record Failed(Stopped stop) implements CheckResult {}

  private record Checked(
      StructureContext context,
      StructureRecord record,
      TypeLayout layout,
      Lowered lowered,
      StructureChanges changes,
      List<SolvedCell> laid,
      CheckReport report)
      implements CheckResult {}

  /// A tunnel trial ends at the same check as a solve, before any files or edits are made.
  static Optional<Stopped> trial(StructureContext context) {
    var record = record(context.problem(), context.design());
    var result = check(context, record, new Followers.Met());
    return result instanceof Failed failed ? Optional.of(failed.stop()) : Optional.empty();
  }

  private static Outcome solve(
      StructureContext initial,
      StructureRecord record,
      Followers followers,
      Followers.Met reached) {
    return switch (check(initial, record, reached)) {
      case Failed failed -> failed.stop();
      case Checked checked -> finish(checked, followers);
    };
  }

  /// Lays and checks the structure over the world before it, including the changes to water and the
  /// blocks the opening would leave on nothing.
  private static CheckResult check(
      StructureContext initial, StructureRecord record, Followers.Met reached) {
    Problem problem = initial.problem();
    StructureDesign design = initial.design();
    Optional<Stopped> unlaid = design.stopped();
    if (unlaid.isPresent()) {
      return new Failed(unlaid.get());
    }
    TypeLayout layout = given(design.lay(), "StructureDesign.lay()");
    StructureContext context = initial.withHostBlocks(layout);

    // The Engine's own lowering gives the cells the plan will have, curves and climbs included.
    var lowering = problem.lower(design.forms(layout, layout.cells()));
    if (lowering instanceof LoweringRefused refused) {
      String reason =
          context.subject() + " cannot be planned: " + String.join(", ", refused.causes()) + ".";
      var stop = new Stop(reason, problem.bounds(), design.line().source());
      return new Failed(new Stopped(reason, List.of(stop)));
    }
    var lowered = (Lowered) lowering;
    reached.used.addAll(lowered.cells().keySet());
    reached.used.addAll(design.emptied());
    design.requireLaid(layout, lowered);
    Lowered open = lowered;
    TypeLayout closed =
        design.closed(
            layout,
            open,
            () ->
                StructureChanges.of(context, StructureRecord.open(problem), open, Set.of())
                    .removed());
    if (closed != layout) {
      layout = closed;
      lowered = (Lowered) problem.lower(design.forms(layout, layout.cells()));
    }
    Optional<Stopped> met = design.stoppedAsLaid(lowered);
    if (met.isPresent()) {
      return new Failed(met.get());
    }
    KeepOut keepOut = given(design.keepOut(), "StructureDesign.keepOut()");
    Optional<Refusal> kept = keepOut.met(lowered.cells().keySet());
    if (kept.isPresent()) {
      return new Failed(kept.get().stopped());
    }
    design.require(layout, lowered);
    design.requireSite(context, record, layout, lowered);
    return settle(context, record, layout, lowered);
  }

  /// Settles water and clearing before the independent check runs.
  private static CheckResult settle(
      StructureContext context, StructureRecord record, TypeLayout layout, Lowered lowered) {
    Problem problem = context.problem();
    StructureDesign design = context.design();

    // Which cells the plan empties does not depend on where its water is, and it has to be known
    // for that. A record of its own takes what this finds.
    StructureChanges dry = StructureChanges.of(context, record(problem, design), lowered, Set.of());
    // A cell that is kept empty and is empty already has no cell to write, and water would find it
    // empty all the same.
    var planned = new ArrayList<SolvedCell>(dry.cells());
    design.emptied().stream()
        .filter(at -> !context.carried().contains(at))
        .forEach(at -> planned.add(new SolvedCell(at, null, null)));
    StructureWater.Water water =
        StructureWater.of(
            context::block,
            record,
            lowered,
            planned,
            Map.of(),
            design::waterway,
            design::carriesWater,
            design::filledByAnother);
    List<SolvedCell> laid = StructureWater.with(layout.cells(), water.wet());
    if (!water.wet().isEmpty()) {
      // The same forms with these cells on top, which lower as the ones without them did.
      lowered = (Lowered) problem.lower(design.forms(layout, laid));
    }
    StructureChanges changes = StructureChanges.of(context, record, lowered, water.flooded());

    // Before the check, which finds the same cells and does not say what to change.
    design.requireWater(lowered, water.filledParts());
    water.spills().stream()
        .findFirst()
        .ifPresent(spill -> StructureWater.refuseSpill(context, spill));
    water.turned().ifPresent(turned -> StructureWater.refuseTurned(context, turned));
    design.protect(lowered);
    CheckReport report =
        StructureCheck.run(
            request(context, record, layout, lowered, changes), design.members(layout));
    Optional<Stopped> failed = report.stopped();
    if (failed.isPresent()) {
      return new Failed(failed.get());
    }

    return new Checked(context, record, layout, lowered, changes, laid, report);
  }

  /// Writes a checked layout and the structure's proposal.
  private static Outcome finish(Checked checked, Followers followers) {
    var context = checked.context();
    var record = checked.record();
    var layout = checked.layout();
    var lowered = checked.lowered();
    var changes = checked.changes();
    var laid = checked.laid();
    var report = checked.report();
    Problem problem = context.problem();
    StructureDesign design = context.design();
    ByteBuffer formation = formation(design, record, layout, lowered);
    var cells = new ArrayList<SolvedCell>(laid);
    changes.cells().forEach(cell -> cells.add(followers.guarded(cell)));
    cells.addAll(design.taken(context));
    List<SolvedCell> open = withOpenWater(context, cells);
    if (design instanceof WeirStructure) {
      var path = new HashSet<Position>();
      for (SolvedCell cell : open) {
        if (cell.part() == OPEN_WATER) {
          path.add(cell.at());
        }
      }
      record.checkSpread(path);
    }
    ByteBuffer file =
        SolvedWriter.write(
            REVISION,
            given(design.inputs(), "StructureDesign.inputs()"),
            formation,
            layout.line(),
            open,
            given(design.carried(layout), "StructureDesign.carried()"),
            given(
                design.drawing(layout, lowered, formation.duplicate()),
                "StructureDesign.drawing()"));
    // Positions are of every carried structure, so the solve names their stations for each kind.
    String summary =
        given(design.summary(layout, changes.trees()), "StructureDesign.summary()")
            + given(design.positionsTold(problem.element()), "StructureDesign.positionsTold()")
            + given(design.checked(report), "StructureDesign.checked()")
            + StructureBlocks.unsupported(Reread.captured(problem), changes.unsupported())
            + StructureBlocks.kept(problem.world(), changes.kept());
    return solution(summary, file, formation, record.encode(file), design.edits());
  }

  /// The cells of the solved file with air of the waterway role in each cell that water is meant to
  /// run through, whether the plan clears it or finds it empty. The check, the formation and the
  /// record are told nothing new: to them the cell is kept empty.
  private static List<SolvedCell> withOpenWater(StructureContext context, List<SolvedCell> cells) {
    var open = new LinkedHashSet<Position>(context.design().emptied());
    open.removeIf(at -> context.carried().contains(at) || !context.design().runsThrough(at));
    var written = new ArrayList<SolvedCell>();
    for (SolvedCell cell : cells) {
      if (open.remove(cell.at()) && cell.part() == null) {
        written.add(new SolvedCell(cell.at(), cell.expected(), OPEN_WATER));
      } else {
        written.add(cell);
      }
    }
    open.stream()
        .filter(at -> context.captured(at).filter(StructureSolver::waterMayStay).isPresent())
        .forEach(at -> written.add(new SolvedCell(at, null, OPEN_WATER)));
    return written;
  }

  /// Whether a cell of the waterway that the plan writes nothing to can be named open water: it
  /// holds air or running water. It is the captured block that counts. A cell that was dug out of
  /// the ground is empty now and was not before.
  private static boolean waterMayStay(BlockState state) {
    return StructureChanges.air(state)
        || state.block().equals("minecraft:water") && !state.property("level", "0").equals("0");
  }

  /// What the check is asked about the finished cells.
  static CheckRequest request(
      StructureContext context,
      StructureRecord record,
      TypeLayout layout,
      Lowered lowered,
      StructureChanges changes) {
    StructureDesign design = context.design();
    var removed = new HashSet<Position>(changes.removed());
    for (SolvedCell cell : layout.cells()) {
      if (cell.part() == null) {
        removed.add(cell.at());
      }
    }
    // A cell that is empty already, as in a built bore, has no cell in the solved file.
    design.taken(context).forEach(cell -> removed.add(cell.at()));
    for (Position at : design.emptied()) {
      var set = lowered.cells().get(at);
      if ((set == null || set.part().isEmpty()) && !context.carried().contains(at)) {
        removed.add(at);
      }
    }
    var world =
        new CheckWorld(
            context.before(),
            context.natural(),
            SupportWorld.bearingBlocks(context.ground()),
            StructureBlocks.WORLD_BOTTOM,
            SupportWorld.firmBlocks(context.ground()),
            design.builtByOthers());
    var own = new HashSet<Position>();
    Stream.concat(lowered.cells().keySet().stream(), removed.stream())
        .filter(at -> context.block(at).isPresent() && record.owns(at))
        .forEach(own::add);
    own.addAll(changes.cover());
    own.addAll(design.shared());
    StructureDesign.DeckColumns deck = design.deckColumns(layout, lowered);
    return new CheckRequest(
        design.check(),
        design.keepOut(),
        lowered.cells(),
        removed,
        given(design.declared(), "StructureDesign.declared()"),
        world,
        design.roads(),
        design.water(lowered),
        deck.covered(),
        context.carried(),
        context.deck().stretch(),
        own,
        changes.cleared(),
        changes.flooded(),
        Set.of(),
        deck.open(),
        design.bore(),
        design.carriedGrounded(),
        design.conduit());
  }

  /// What the kind asks of an earthwork, with a claim on every cell the record holds.
  private static ByteBuffer formation(
      StructureDesign design, StructureRecord record, TypeLayout layout, Lowered lowered) {
    var formation = Formation.builder();
    var asked = new StructureFormation(formation, record);
    design.claim(asked, layout, lowered);
    record.claim(formation, design.firstBlocks(), design::owes);
    design.keepOpen(asked, lowered);
    var payload = new ByteArrayOutputStream();
    try {
      formation.writeTo(payload);
    } catch (IOException impossible) {
      throw new UncheckedIOException("Unable to encode the structure's formation", impossible);
    }
    return ByteBuffer.wrap(payload.toByteArray());
  }

  /// One answer: the solved file, the formation beside it, the store that is bound to the file and
  /// the edits of the design that the kind wants.
  static Solution solution(
      String summary,
      ByteBuffer file,
      ByteBuffer formation,
      StoreFile store,
      List<DesignEdit> edits) {
    return new Solution(
        StructureMembers.SOLVED.name(),
        file,
        summary,
        List.of(),
        List.of(store),
        edits,
        List.of(new SolvedMember(StructureMembers.FORMATION.name(), formation)));
  }

  private static Stopped stopped(Problem problem, String reason, Member member) {
    var subject = new StopSubject(problem.element().name(), member.name());
    return new Stopped(reason, List.of(new Stop(reason, problem.bounds(), subject)));
  }
}
