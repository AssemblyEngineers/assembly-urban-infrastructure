package urban_infrastructure.studio;

import static java.util.Objects.requireNonNull;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.swing.SwingUtilities;
import org.assemblyengine.studio.api.Contributions.SolveStanding;
import org.assemblyengine.studio.api.Jobs;
import org.assemblyengine.studio.api.Registration;
import org.assemblyengine.studio.api.Workspace.SolveState;
import org.jspecify.annotations.Nullable;

/// Starts the solve of a structure, one at a time. Studio shows the command, runs it and opens the
/// review. A job's handle is what keeps its proposal readable, so it is held until the builder has
/// decided, or until the job ends without one. A job is of the element it was started for, whatever
/// is selected by the time it ends.
final class StructureSolves implements Registration {
  private static final Set<String> ACTIVE = Set.of("pending", "running", "cancelling");

  /// How a job ends that did not solve and gave no stops.
  private static final Set<String> FAILURES = Set.of("failed", "legacy-store");

  private final Jobs jobs;
  private final Runnable changed;
  private final Set<Jobs.OwnedJob> held = new LinkedHashSet<>();

  /// The structures whose last solve failed, each with the state of its saved solve that the
  /// failure is about, or null until one is read.
  private final Map<String, @Nullable SolveState> failed = new HashMap<>();

  /// The job that has not ended, or null.
  private Jobs.@Nullable OwnedJob running;

  /// The element of that job and the state of its saved solve as last read for it, which may be
  /// null.
  private @Nullable String solving;

  private @Nullable SolveState began;

  StructureSolves(Jobs jobs, Runnable changed) {
    this.jobs = jobs;
    this.changed = changed;
  }

  boolean running() {
    return running != null;
  }

  /// How the solve of a structure stands: what its jobs say, and otherwise whether its saved solve
  /// is current. A failure stands until the next solve, or until the saved solve reads otherwise
  /// than while that one ran, as after another command has solved the structure.
  ///
  /// @param saved the state of the saved solve, or null while Studio has not said it
  /// @return the standing, or empty when neither a job nor the saved solve says one
  Optional<SolveStanding> standing(String element, @Nullable SolveState saved) {
    if (running != null && element.equals(solving)) {
      // A solve pressed right after an edit starts with the state from before it.
      if (saved != null) began = saved;
      return Optional.of(SolveStanding.SOLVING);
    }
    retire(element, saved);
    if (failed.containsKey(element)) return Optional.of(SolveStanding.FAILED);
    // Studio keeps the stops. After an edit the stop is an earlier one, and the structure needs
    // solving.
    if (jobs.latestStop(element).orElse(null) == Jobs.StopAge.CURRENT) {
      return Optional.of(SolveStanding.STOPPED);
    }
    return Optional.ofNullable(saved)
        .map(state ->
            state == SolveState.CURRENT ? SolveStanding.SOLVED : SolveStanding.NEEDS_SOLVE);
  }

  private void retire(String element, @Nullable SolveState saved) {
    if (saved == null || !failed.containsKey(element)) return;
    var before = failed.get(element);
    if (before == null) {
      failed.put(element, saved);
    } else if (before != saved) {
      failed.remove(element);
    }
  }

  /// @param saved the state of the element's saved solve, or null while Studio has not said it
  void start(String solver, String element, @Nullable SolveState saved) {
    var job = jobs.start(Jobs.Request.forElement(solver, element, true));
    held.add(job);
    running = job;
    solving = element;
    began = saved;
    failed.remove(element);
    job.follow(update -> updated(job, update));
    updated(job, job.current());
  }

  private void updated(Jobs.OwnedJob job, Jobs.Update update) {
    if (running != job) {
      return;
    }
    if (!ACTIVE.contains(update.state())) {
      running = null;
      // The running job was started for an element.
      if (FAILURES.contains(update.state())) failed.put(requireNonNull(solving), began);
      job.proposedData()
          .ifPresentOrElse(data -> data.onDecision(decision -> release(job)), () -> release(job));
    }
    changed.run();
  }

  /// Studio finishes telling the listeners of an update or a decision before the handle closes.
  private void release(Jobs.OwnedJob job) {
    SwingUtilities.invokeLater(() -> {
      if (held.remove(job)) {
        job.close();
      }
    });
  }

  @Override
  public void close() {
    running = null;
    var closing = Set.copyOf(held);
    held.clear();
    closing.forEach(Jobs.OwnedJob::close);
  }
}
