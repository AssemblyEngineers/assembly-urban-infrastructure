package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.assemblyengine.studio.api.Jobs;
import org.assemblyengine.studio.api.Registration;
import org.junit.jupiter.api.Test;

/// The handle of a solve, against jobs that end as the test says.
class StructureSolvesTest {
  /// One job, and the proposal it ends with when it has one.
  private static final class Job implements Jobs.OwnedJob {
    private final List<Consumer<Jobs.Update>> followers = new ArrayList<>();
    private final List<Consumer<String>> decisions = new ArrayList<>();
    private Jobs.Update update = new Jobs.Update("pending", "Waiting", -1);
    private boolean proposes;
    private boolean closed;

    void end(String state, boolean proposal) {
      proposes = proposal;
      update = new Jobs.Update(state, state, 1);
      List.copyOf(followers).forEach(follower -> follower.accept(update));
    }

    @Override
    public Jobs.Update current() {
      return update;
    }

    @Override
    public Optional<Jobs.ProposedData> proposedData() {
      return proposes ? Optional.of(new Proposal(this)) : Optional.empty();
    }

    @Override
    public Registration follow(Consumer<Jobs.Update> listener) {
      followers.add(listener);
      return () -> followers.remove(listener);
    }

    @Override
    public void cancel() {}

    @Override
    public void close() {
      closed = true;
    }
  }

  private record Proposal(Job job) implements Jobs.ProposedData {
    @Override
    public byte[] read(int maxBytes) {
      return new byte[0];
    }

    @Override
    public boolean pending() {
      return true;
    }

    @Override
    public void preparePreview(Callable<Jobs.Preview> prepare) {}

    @Override
    public Registration onDecision(Consumer<String> listener) {
      job.decisions.add(listener);
      return () -> job.decisions.remove(listener);
    }
  }

  private final List<Job> started = new ArrayList<>();
  private final List<Jobs.Request> requests = new ArrayList<>();
  private int changes;

  private final StructureSolves solves =
      new StructureSolves(
          request -> {
            requests.add(request);
            started.add(new Job());
            return started.getLast();
          },
          () -> changes++);

  private static void onUi(Runnable work) throws Exception {
    SwingUtilities.invokeAndWait(work);
  }

  @Test
  void startsTheSolverOfTheKindForTheElement() throws Exception {
    onUi(() -> solves.start("bridge", "arch"));

    assertEquals("bridge", requests.getFirst().jobId());
    assertEquals(Map.of("element", "arch"), requests.getFirst().arguments());
    assertTrue(requests.getFirst().stopReasonsForBuilders());
    assertTrue(solves.running());
  }

  @Test
  void releasesAJobThatEndsWithoutAProposalAfterItsListenersHaveHeard() throws Exception {
    onUi(() -> {
      solves.start("bridge", "arch");
      started.getFirst().end("running", false);
      assertTrue(solves.running());
      started.getFirst().end("stopped", false);
      assertFalse(solves.running());
      assertFalse(started.getFirst().closed);
    });

    onUi(() -> assertTrue(started.getFirst().closed));
    assertTrue(changes > 0);
  }

  @Test
  void keepsAProposalUntilTheBuilderDecides() throws Exception {
    onUi(() -> {
      solves.start("bridge", "arch");
      started.getFirst().end("done", true);
    });
    onUi(() -> {
      assertFalse(solves.running());
      assertFalse(started.getFirst().closed);
      started.getFirst().decisions.getFirst().accept("accepted");
    });

    onUi(() -> assertTrue(started.getFirst().closed));
  }

  @Test
  void closesEveryJobItStillHolds() throws Exception {
    onUi(() -> {
      solves.start("bridge", "arch");
      started.getFirst().end("done", true);
      solves.start("bridge", "over");

      solves.close();

      assertTrue(started.getFirst().closed);
      assertTrue(started.getLast().closed);
      assertFalse(solves.running());
    });
  }
}
