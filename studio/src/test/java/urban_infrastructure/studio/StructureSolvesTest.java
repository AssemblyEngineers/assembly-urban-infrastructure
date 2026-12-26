package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import org.assemblyengine.studio.api.Contributions.SolveStanding;
import org.assemblyengine.studio.api.Jobs;
import org.assemblyengine.studio.api.Registration;
import org.assemblyengine.studio.api.Workspace.SolveState;
import org.junit.jupiter.api.Test;

/// The handle of a solve, against jobs that end as the test says.
class StructureSolvesTest {
  /// One job, and the proposal it ends with when it has one.
  static final class Job implements Jobs.OwnedJob {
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
  private final Map<String, Jobs.StopAge> stops = new HashMap<>();
  private boolean refused;
  private int changes;

  private final StructureSolves solves =
      new StructureSolves(
          new Jobs() {
            @Override
            public Jobs.OwnedJob start(Jobs.Request request) {
              if (refused) throw new IllegalStateException("The engine is unavailable.");
              requests.add(request);
              started.add(new Job());
              return started.getLast();
            }

            @Override
            public Optional<Jobs.StopAge> latestStop(String element) {
              return Optional.ofNullable(stops.get(element));
            }
          },
          () -> changes++);

  private Optional<SolveStanding> standing(String element, SolveState saved) {
    return solves.standing(element, saved);
  }

  private static void onUi(Runnable work) throws Exception {
    SwingUtilities.invokeAndWait(work);
  }

  @Test
  void startsTheSolverOfTheKindForTheElement() throws Exception {
    onUi(() -> solves.start("bridge", "arch", null));

    assertEquals("bridge", requests.getFirst().jobId());
    assertEquals(Map.of("element", "arch"), requests.getFirst().arguments());
    assertTrue(requests.getFirst().stopReasonsForBuilders());
    assertTrue(solves.running());
  }

  @Test
  void releasesAJobThatEndsWithoutAProposalAfterItsListenersHaveHeard() throws Exception {
    onUi(() -> {
      solves.start("bridge", "arch", null);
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
      solves.start("bridge", "arch", null);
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
  void saysTheStandingOfTheSavedSolveWhileNoJobSaysOne() {
    assertEquals(Optional.empty(), standing("arch", null));
    assertEquals(Optional.of(SolveStanding.SOLVED), standing("arch", SolveState.CURRENT));
    for (var state : List.of(SolveState.ABSENT, SolveState.STALE, SolveState.INVALID)) {
      assertEquals(Optional.of(SolveStanding.NEEDS_SOLVE), standing("arch", state), state.name());
    }
  }

  @Test
  void saysSolvingOfTheElementOfTheJobAloneAndOnlyUntilItEnds() throws Exception {
    onUi(() -> {
      solves.start("bridge", "arch", SolveState.ABSENT);

      assertEquals(Optional.of(SolveStanding.SOLVING), standing("arch", null));
      assertEquals(Optional.of(SolveStanding.SOLVED), standing("over", SolveState.CURRENT));
      started.getFirst().end("done", true);
      assertEquals(Optional.of(SolveStanding.NEEDS_SOLVE), standing("arch", SolveState.ABSENT));
    });
  }

  @Test
  void saysStoppedOnlyWhileStudioKeepsAStopOfTheDesignAsItIs() {
    stops.put("arch", Jobs.StopAge.CURRENT);

    assertEquals(Optional.of(SolveStanding.STOPPED), standing("arch", SolveState.CURRENT));
    assertEquals(Optional.of(SolveStanding.STOPPED), standing("arch", null));
    assertEquals(Optional.of(SolveStanding.SOLVED), standing("over", SolveState.CURRENT));
    stops.put("arch", Jobs.StopAge.EARLIER);
    assertEquals(Optional.of(SolveStanding.NEEDS_SOLVE), standing("arch", SolveState.STALE));
  }

  @Test
  void keepsAFailureOfItsElementUntilTheNextSolve() throws Exception {
    for (var end : List.of("failed", "legacy-store")) {
      onUi(() -> {
        solves.start("bridge", "arch", SolveState.CURRENT);
        started.getLast().end(end, false);
        stops.put("arch", Jobs.StopAge.CURRENT);

        assertEquals(Optional.of(SolveStanding.FAILED), standing("arch", SolveState.CURRENT), end);
        assertEquals(Optional.of(SolveStanding.SOLVED), standing("over", SolveState.CURRENT), end);
        stops.clear();
        solves.start("bridge", "arch", SolveState.CURRENT);
        started.getLast().end("cancelled", false);
        assertEquals(Optional.of(SolveStanding.SOLVED), standing("arch", SolveState.CURRENT), end);
      });
    }
  }

  /// Another command can solve the structure, such as Studio's own solve of everything out of date.
  @Test
  void forgetsAFailureOnceTheSavedSolveReadsOtherwiseThanWhenItBegan() throws Exception {
    onUi(() -> {
      solves.start("bridge", "arch", SolveState.ABSENT);
      started.getLast().end("failed", false);

      assertEquals(Optional.of(SolveStanding.FAILED), standing("arch", null));
      assertEquals(Optional.of(SolveStanding.FAILED), standing("arch", SolveState.ABSENT));
      assertEquals(Optional.of(SolveStanding.SOLVED), standing("arch", SolveState.CURRENT));
      assertEquals(Optional.of(SolveStanding.NEEDS_SOLVE), standing("arch", SolveState.ABSENT));
    });
  }

  @Test
  void takesTheFirstReadStateForASolveThatBeganWithout() throws Exception {
    onUi(() -> {
      solves.start("bridge", "arch", null);
      started.getLast().end("failed", false);

      assertEquals(Optional.of(SolveStanding.FAILED), standing("arch", SolveState.STALE));
      assertEquals(Optional.of(SolveStanding.FAILED), standing("arch", SolveState.STALE));
      assertEquals(Optional.of(SolveStanding.SOLVED), standing("arch", SolveState.CURRENT));
    });
  }

  /// A solve pressed right after an edit starts before Studio has read the saved solve again.
  @Test
  void keepsAFailureOfASolveWhoseSavedSolveWasReadAgainWhileItRan() throws Exception {
    onUi(() -> {
      solves.start("bridge", "arch", SolveState.CURRENT);
      standing("arch", null);
      standing("arch", SolveState.STALE);
      standing("arch", null);
      standing("over", SolveState.CURRENT);
      started.getLast().end("failed", false);

      assertEquals(Optional.of(SolveStanding.FAILED), standing("arch", SolveState.STALE));
      assertEquals(Optional.of(SolveStanding.SOLVED), standing("arch", SolveState.CURRENT));
    });
  }

  @Test
  void keepsAFailureWhenTheNextSolveIsRefused() throws Exception {
    onUi(() -> {
      solves.start("bridge", "arch", SolveState.CURRENT);
      started.getLast().end("failed", false);
      refused = true;

      assertThrows(
          IllegalStateException.class, () -> solves.start("bridge", "arch", SolveState.CURRENT));
      assertEquals(Optional.of(SolveStanding.FAILED), standing("arch", SolveState.CURRENT));
    });
  }

  @Test
  void closesEveryJobItStillHolds() throws Exception {
    onUi(() -> {
      solves.start("bridge", "arch", null);
      started.getFirst().end("done", true);
      solves.start("bridge", "over", null);

      solves.close();

      assertTrue(started.getFirst().closed);
      assertTrue(started.getLast().closed);
      assertFalse(solves.running());
    });
  }
}
