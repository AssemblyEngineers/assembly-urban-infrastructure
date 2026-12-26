package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.swing.SwingUtilities;
import org.assemblyengine.studio.api.Contributions.SolveStanding;
import org.assemblyengine.studio.api.Contributions.SolveStatus;
import org.assemblyengine.studio.api.Jobs;
import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.api.Workspace;
import org.assemblyengine.studio.api.Workspace.SolveState;
import org.assemblyengine.studio.testkit.FakeStudioContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// What the module publishes of the solve of the selected structure, on a view of the testkit's
/// context that records it and whose solves end as a test says.
class SolveStatusTest {
  private static final String FILE = "crossings.ae";
  private static final String DESIGN =
      """
      bridge arch {
        path = [[0, 64, 0], [20, 64, 0]]
        width = 5
      }
      road main_street {
        line = [[0, 64, 8], [20, 64, 8]]
      }
      wall yard {
        path = [[0, 64, 4], [20, 64, 4]]
      }
      tunnel tube {
        path = [[0, 40, 0], [20, 40, 0]]
        clear_width = 5
      }
      fixtures lamps {
        carries = arch
        slot = parapet
        part = lamp_single
      }
      """;

  private static final List<String> STRUCTURES = List.of("arch", "yard", "tube", "lamps");

  private final FakeStudioContext context = new FakeStudioContext("dark", Map.of(FILE, DESIGN));
  private final UrbanInfrastructureStudio module = new UrbanInfrastructureStudio();

  /// Every status that the module published, the latest last.
  private final List<Optional<SolveStatus>> published = new ArrayList<>();

  /// The order in which the module published a status and had the actions asked again.
  private final List<String> calls = new ArrayList<>();

  private final List<StructureSolvesTest.Job> jobs = new ArrayList<>();
  private final Map<String, Jobs.StopAge> stops = new HashMap<>();

  private final Jobs solvers =
      new Jobs() {
        @Override
        public Jobs.OwnedJob start(Jobs.Request request) {
          jobs.add(new StructureSolvesTest.Job());
          return jobs.getLast();
        }

        @Override
        public Optional<Jobs.StopAge> latestStop(String element) {
          return Optional.ofNullable(stops.get(element));
        }
      };

  private StudioContext recording() {
    return (StudioContext)
        Proxy.newProxyInstance(
            StudioContext.class.getClassLoader(),
            new Class<?>[] {StudioContext.class},
            (_, method, arguments) -> {
              if (method.getName().equals("jobs")) return solvers;
              if (method.getName().equals("publishSolveStatus")) {
                published.add(((Optional<?>) arguments[0]).map(SolveStatus.class::cast));
                calls.add("publish");
              } else if (method.getName().equals("refreshActionAvailability")) {
                calls.add("refresh");
              }
              try {
                return method.invoke(context, arguments);
              } catch (InvocationTargetException failure) {
                throw failure.getCause();
              }
            });
  }

  @BeforeEach
  void start() throws Exception {
    onUi(() -> module.start(recording()));
    settle();
  }

  @AfterEach
  void close() throws Exception {
    onUi(() -> {
      module.close();
      context.close();
    });
  }

  private static void onUi(Runnable work) throws Exception {
    SwingUtilities.invokeAndWait(work);
  }

  private void settle() throws Exception {
    context.runBackgroundTasks();
    onUi(() -> {});
  }

  private static Workspace.Element element(String name, SolveState saved) {
    Map<String, SolveState> solved = saved == null ? Map.of() : Map.of("solved", saved);
    return new Workspace.Element(name, Optional.of(FILE), solved);
  }

  private void choose(Workspace.Element... elements) throws Exception {
    onUi(() -> context.select(new Workspace.Selected(List.of(elements))));
  }

  private void select(String name, SolveState saved) throws Exception {
    choose(element(name, saved));
    settle();
  }

  private Optional<SolveStatus> last() {
    return published.getLast();
  }

  private static Optional<SolveStatus> status(String name, SolveStanding standing) {
    return Optional.of(
        new SolveStatus(name, standing, Optional.of("solve"), Optional.empty(), Optional.empty()));
  }

  private void solve() throws Exception {
    onUi(() -> context.runAction("solve"));
  }

  private void end(String state) throws Exception {
    onUi(() -> jobs.getLast().end(state, false));
  }

  @Test
  void publishesTheSavedSolveOfEveryKindWithTheModulesSolve() throws Exception {
    for (var name : STRUCTURES) {
      select(name, SolveState.ABSENT);
      assertEquals(status(name, SolveStanding.NEEDS_SOLVE), last(), name);
      select(name, SolveState.CURRENT);
      assertEquals(status(name, SolveStanding.SOLVED), last(), name);
      select(name, SolveState.STALE);
      assertEquals(status(name, SolveStanding.NEEDS_SOLVE), last(), name);
    }
  }

  @Test
  void publishesNothingWhileStudioHasNotSaidTheSavedSolve() throws Exception {
    select("arch", null);

    assertEquals(Optional.empty(), last());
  }

  @Test
  void keepsTheStandingWhileStudioTakesTheSavedSolveBack() throws Exception {
    select("arch", SolveState.CURRENT);

    choose(element("arch", null));
    var reading = last();
    settle();

    assertEquals(status("arch", SolveStanding.SOLVED), reading);
    assertEquals(status("arch", SolveStanding.SOLVED), last());
  }

  @Test
  void keepsNoSavedSolveOfAnElementThatWasSelectedBefore() throws Exception {
    select("arch", SolveState.CURRENT);
    select("yard", null);

    assertEquals(Optional.empty(), last());
    select("arch", null);
    assertEquals(Optional.empty(), last());
  }

  @Test
  void withdrawsTheStatusForNothingAndForAnythingButOneStructure() throws Exception {
    for (var elements :
        List.of(
            new Workspace.Element[] {element("main_street", SolveState.CURRENT)},
            new Workspace.Element[] {
              element("arch", SolveState.CURRENT), element("yard", SolveState.CURRENT)
            },
            new Workspace.Element[] {})) {
      select("arch", SolveState.CURRENT);
      choose(elements);
      settle();

      assertEquals(Optional.empty(), last());
    }
  }

  @Test
  void withdrawsTheStatusAsSoonAsTheSelectionMovesOn() throws Exception {
    select("arch", SolveState.CURRENT);
    solve();
    int before = published.size();

    choose(element("yard", SolveState.ABSENT));
    var atOnce = last();
    end("failed");
    settle();

    assertEquals(Optional.empty(), atOnce);
    assertFalse(
        published.subList(before, published.size()).stream()
            .flatMap(Optional::stream)
            .anyMatch(status -> status.element().equals("arch")));
    assertEquals(status("yard", SolveStanding.NEEDS_SOLVE), last());
  }

  @Test
  void keepsTheStandingOfAJobWithItsElement() throws Exception {
    select("arch", SolveState.ABSENT);

    solve();
    assertEquals(status("arch", SolveStanding.SOLVING), last());
    select("yard", SolveState.CURRENT);
    assertEquals(status("yard", SolveStanding.SOLVED), last());
    select("arch", SolveState.ABSENT);
    assertEquals(status("arch", SolveStanding.SOLVING), last());
    select("yard", SolveState.CURRENT);
    end("failed");
    assertEquals(status("yard", SolveStanding.SOLVED), last());
    select("arch", SolveState.ABSENT);
    assertEquals(status("arch", SolveStanding.FAILED), last());
  }

  /// Another command can solve the structure while it is not selected.
  @Test
  void forgetsTheFailureOfAStructureThatIsSolvedByTheTimeItIsSelectedAgain() throws Exception {
    select("arch", SolveState.ABSENT);
    solve();
    select("yard", SolveState.ABSENT);
    end("failed");

    select("arch", SolveState.CURRENT);

    assertEquals(status("arch", SolveStanding.SOLVED), last());
  }

  @Test
  void publishesTheStopThatStudioKeepsOfTheSelectedStructure() throws Exception {
    select("tube", SolveState.ABSENT);
    solve();

    stops.put("tube", Jobs.StopAge.CURRENT);
    end("stopped");

    assertEquals(status("tube", SolveStanding.STOPPED), last());
    select("arch", SolveState.ABSENT);
    assertEquals(status("arch", SolveStanding.NEEDS_SOLVE), last());
  }

  @Test
  void withdrawsTheStatusWhenTheDesignFileOfTheStructureCannotBeRead() throws Exception {
    select("arch", SolveState.CURRENT);

    choose(new Workspace.Element("arch", Optional.of("gone.ae"), Map.of()));
    settle();

    assertEquals(Optional.empty(), last());
  }

  @Test
  void withdrawsTheStatusWhenTheTextAboveTheStructureIsBroken() throws Exception {
    select("arch", SolveState.CURRENT);

    onUi(() -> context.setDesignBuffer(FILE, "post extra { size = 3; }\n" + DESIGN));
    settle();

    assertEquals(Optional.empty(), last());
  }

  @Test
  void publishesBeforeItHasTheActionsAskedAgain() throws Exception {
    select("arch", SolveState.ABSENT);
    solve();
    end("failed");
    choose();
    settle();

    assertTrue(calls.contains("refresh"));
    for (int i = 0; i < calls.size(); i++) {
      if (calls.get(i).equals("refresh")) {
        assertEquals("publish", i == 0 ? "" : calls.get(i - 1), "call " + i + " of " + calls);
      }
    }
  }
}
