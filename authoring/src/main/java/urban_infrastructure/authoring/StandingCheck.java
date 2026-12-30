package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.GroundHistory;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.HostSlots;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.StructureRoles;

/// Whether a structure still stands where a solve stops at what its record holds. A structure saves
/// the ground from before it was built, and an earthwork's fill can be taken for that ground.
/// Rolling both back leaves air where the record expects the fill, so the solve would stop for good
/// with nothing of the structure left.
///
/// Only the cells that the structure changed can tell: those where the block that its last solve
/// set, or would still take away, is another than the one there before it.
final class StandingCheck {
  private StandingCheck() {}

  /// What the cells that a structure changed say of it.
  enum Verdict {
    /// All of them are captured and none holds a block that the structure set.
    GONE,
    /// At least one holds such a block.
    STANDS,
    /// At least one is outside the capture.
    UNSEEN,
    /// There is none, as where the structure only cleared, so nothing can show that it stands.
    UNTOLD
  }

  /// The decision and the cells that it was made from.
  record Judged(Verdict verdict, List<Position> changed) {}

  /// Judges a structure by block names alone, as its record compares them, since the game changes
  /// the states of a block on its own.
  ///
  /// @param set the blocks that the structure set at each cell
  /// @param before the block that was there before it, empty where the record does not hold the
  ///   cell
  /// @param now the block that the capture holds, empty outside it
  static Judged judge(
      Map<Position, Set<String>> set,
      Function<Position, Optional<String>> before,
      Function<Position, Optional<String>> now) {
    var changed = new ArrayList<Position>();
    boolean stands = false;
    boolean unseen = false;
    for (var cell : set.entrySet()) {
      Optional<String> first = before.apply(cell.getKey());
      var own = new HashSet<>(cell.getValue());
      own.removeAll(SupportBlocks.AIR);
      first.ifPresent(own::remove);
      if (first.isEmpty() || own.isEmpty()) {
        continue;
      }
      changed.add(cell.getKey());
      Optional<String> there = now.apply(cell.getKey());
      unseen |= there.isEmpty();
      stands |= there.filter(own::contains).isPresent();
    }
    Verdict verdict = Verdict.GONE;
    if (changed.isEmpty()) {
      verdict = Verdict.UNTOLD;
    } else if (unseen) {
      verdict = Verdict.UNSEEN;
    } else if (stands) {
      verdict = Verdict.STANDS;
    }
    return new Judged(verdict, changed);
  }

  /// Runs a solve. Where it stops at a recorded cell that does not fit the capture and nothing of
  /// the structure is left, it runs the solve again as for a structure that was never built. Where
  /// it stops and a cell that the structure changed is outside the capture, the stops that a
  /// capture reaching farther can answer also say how far to capture.
  static Outcome solve(Problem problem, Function<Problem, Outcome> solver) {
    Outcome outcome = solver.apply(problem);
    if (!(outcome instanceof Stopped stopped)) {
      return outcome;
    }
    Map<Position, String> first = first(problem);
    if (first.isEmpty()) {
      return outcome;
    }
    Judged judged =
        judge(set(problem), at -> Optional.ofNullable(first.get(at)), at -> now(problem, at));
    if (judged.verdict() == Verdict.UNSEEN) {
      return farther(problem, stopped, first.keySet());
    }
    if (judged.verdict() == Verdict.GONE
        && stopped.stops().stream().anyMatch(stop -> atRecord(problem, stop, first.keySet()))
        && !builtByAnother(problem, judged.changed())
        && !ownBlockStands(problem, first)) {
      return told(solver.apply(new Unrecorded(problem)), dropped(problem, judged));
    }
    return outcome;
  }

  /// Whether another element has built in one of the cells. A dropped record takes the capture as
  /// ground, and another element's block is not ground.
  private static boolean builtByAnother(Problem problem, List<Position> cells) {
    Name own = problem.element().name();
    return problem.builders(cells.stream().sorted(FixtureChanges.ORDER).toList()).values().stream()
        .anyMatch(builder -> !builder.element().equals(own));
  }

  /// Whether a recorded cell still holds a block of the structure's own. The last solved file can
  /// name other blocks than those that stand, as after a solve with another kit whose plan was not
  /// applied. Two signs tell, and either keeps the stop: the structure's own ground history, and
  /// the Engine's answer. The Engine gives none while any receipt of the site is open, also one of
  /// another element, while the history is the structure's own file.
  private static boolean ownBlockStands(Problem problem, Map<Position, String> first) {
    var recorded = first.keySet().stream().sorted(FixtureChanges.ORDER).toList();
    return historyStands(problem, recorded, first)
        || problem.ownBlocks(recorded).stream().anyMatch(at -> held(problem, at).isPresent());
  }

  /// Whether the history accounts for a block that is not the first one of its cell. A history that
  /// does not read cannot tell, which never counts as gone.
  private static boolean historyStands(
      Problem problem, List<Position> recorded, Map<Position, String> first) {
    GroundHistory history;
    try {
      // No further blocks are replaceable here, since nothing is written.
      history = StructureRecord.history(problem, List.of());
    } catch (Refusal unreadable) {
      return true;
    }
    return recorded.stream()
        .anyMatch(at ->
            held(problem, at)
                .filter(there -> !there.block().equals(first.get(at)))
                .filter(there -> StructureRecord.accounts(history, at, there))
                .isPresent());
  }

  /// The block at a cell where it can show that something stands there. Air and water cannot, since
  /// a cell that the structure cleared holds the same when it was cleared by hand.
  private static Optional<BlockState> held(Problem problem, Position at) {
    return StructureBlocks.block(problem.world(), at)
        .filter(state ->
            !SupportBlocks.AIR.contains(state.block()) && !state.block().equals("minecraft:water"));
  }

  /// Whether a stop is of the record: it names the solved file, and a cell that the record holds is
  /// in its box, which is one cell for the history's stop and several for the gates of a lock.
  private static boolean atRecord(Problem problem, Stop stop, Set<Position> recorded) {
    var solved = new StopSubject(problem.element().name(), StructureMembers.SOLVED.name());
    return stop.subject().equals(Optional.of(solved))
        && recorded.stream().anyMatch(at -> inside(at, stop.box()));
  }

  private static boolean inside(Position at, Box box) {
    Position min = box.min();
    Position max = box.max();
    return at.x() >= min.x()
        && at.x() <= max.x()
        && at.y() >= min.y()
        && at.y() <= max.y()
        && at.z() >= min.z()
        && at.z() <= max.z();
  }

  private static Optional<String> now(Problem problem, Position at) {
    return StructureBlocks.block(problem.world(), at).map(state -> state.block());
  }

  /// The block that was at each claimed cell before the structure, as the last solve's formation
  /// claims it. None where there is no formation that reads.
  private static Map<Position, String> first(Problem problem) {
    Element element = problem.element();
    var member = StructureMembers.FORMATION.name();
    var first = new HashMap<Position, String>();
    if (!element.has(member)) {
      return first;
    }
    try {
      for (Formation.Claim claim : Formation.decode(element.dataFile(member)).claims()) {
        for (long y = claim.fromY(); y <= claim.toY(); y++) {
          first.put(new Position(claim.x(), y, claim.z()), claim.original().block());
        }
      }
    } catch (IllegalArgumentException damaged) {
      first.clear();
    }
    return first;
  }

  /// The blocks that the structure set, by cell: what its last solve lays, and what that solve
  /// would take away, which stands until its plan is applied. Ground given back is not the
  /// structure's.
  private static Map<Position, Set<String>> set(Problem problem) {
    var set = new HashMap<Position, Set<String>>();
    Optional<HostSlots> last = StructureRecord.lastSolved(problem);
    if (last.isEmpty() || !(problem.lower(last.get().forms()) instanceof Lowered lowered)) {
      return set;
    }
    lowered
        .cells()
        .forEach((at, cell) -> {
          if (cell.part().filter(part -> !part.role().equals(StructureRoles.GROUND)).isPresent()) {
            set.computeIfAbsent(at, _ -> new HashSet<>()).add(cell.state().block());
          }
        });
    for (SolvedCell cell : last.get().cells()) {
      var expected = cell.expected();
      if (expected != null) {
        set.computeIfAbsent(cell.at(), _ -> new HashSet<>()).add(expected.block());
      }
    }
    return set;
  }

  /// What a solve says after it dropped a record.
  private static String dropped(Problem problem, Judged judged) {
    return " The saved record of "
        + problem.element().name().text()
        + " was dropped, since none of the "
        + judged.changed().size()
        + " cells that it had changed still holds its block: it was solved as never built. A hole"
        + " that was dug there by hand now counts as ground.";
  }

  /// The stop, with how far to capture so that the solve can tell whether the structure stands.
  private static Stopped farther(Problem problem, Stopped stopped, Set<Position> recorded) {
    if (stopped.stops().stream().noneMatch(stop -> wantsCapture(problem, stop, recorded))) {
      return stopped;
    }
    Box box = StructureBlocks.around(List.copyOf(recorded));
    String more =
        " To tell whether "
            + problem.element().name().text()
            + " still stands, capture at least the box from "
            + StructureBlocks.told(box.min())
            + " to "
            + StructureBlocks.told(box.max())
            + " and solve again.";
    return new Stopped(
        then(stopped.summary(), more),
        stopped.stops().stream()
            .map(stop ->
                wantsCapture(problem, stop, recorded)
                    ? new Stop(then(stop.reason(), more), stop.box(), stop.subject())
                    : stop)
            .toList());
  }

  /// Whether a capture that reaches farther can answer a stop: one of the record, one at cells
  /// outside the capture, or one that says that something is outside it. Any other, such as one
  /// about the width, stays as it is.
  private static boolean wantsCapture(Problem problem, Stop stop, Set<Position> recorded) {
    boolean uncaptured =
        now(problem, stop.box().min()).isEmpty() && now(problem, stop.box().max()).isEmpty();
    return uncaptured
        || atRecord(problem, stop, recorded)
        || stop.reason().contains("outside_bounds")
        || stop.reason().contains("outside the site");
  }

  /// A message with another sentence after it. Not every message ends with a period.
  private static String then(String said, String more) {
    return (said.endsWith(".") ? said : said + ".") + more;
  }

  private static Outcome told(Outcome outcome, String more) {
    return switch (outcome) {
      case Solution solution ->
          new Solution(
              solution.member(),
              solution.data(),
              then(solution.summary(), more),
              solution.stops(),
              solution.storeFiles(),
              solution.edits(),
              solution.others());
      case Stopped stopped -> new Stopped(then(stopped.summary(), more), stopped.stops());
      default -> outcome;
    };
  }
}
