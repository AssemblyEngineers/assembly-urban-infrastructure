package urban_infrastructure.studio;

import java.util.LinkedHashSet;
import java.util.Set;
import javax.swing.SwingUtilities;
import org.assemblyengine.studio.api.Jobs;
import org.assemblyengine.studio.api.Registration;

/// Starts the solve of a structure, one at a time. Studio shows the command, runs it and opens the
/// review. A job's handle is what keeps its proposal readable, so it is held until the builder has
/// decided, or until the job ends without one.
final class StructureSolves implements Registration {
  private static final Set<String> ACTIVE = Set.of("pending", "running", "cancelling");

  private final Jobs jobs;
  private final Runnable changed;
  private final Set<Jobs.OwnedJob> held = new LinkedHashSet<>();

  /// The job that has not ended, or null.
  private Jobs.OwnedJob running;

  StructureSolves(Jobs jobs, Runnable changed) {
    this.jobs = jobs;
    this.changed = changed;
  }

  boolean running() {
    return running != null;
  }

  void start(String solver, String element) {
    var job = jobs.start(Jobs.Request.forElement(solver, element, true));
    held.add(job);
    running = job;
    job.follow(update -> updated(job, update));
    updated(job, job.current());
  }

  private void updated(Jobs.OwnedJob job, Jobs.Update update) {
    if (running != job) {
      return;
    }
    if (!ACTIVE.contains(update.state())) {
      running = null;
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
