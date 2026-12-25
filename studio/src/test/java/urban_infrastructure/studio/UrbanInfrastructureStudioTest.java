package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;
import org.assemblyengine.studio.api.Contributions;
import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.api.Viewport;
import org.assemblyengine.studio.api.Workspace;
import org.assemblyengine.studio.testkit.FakeStudioContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// The module in the testkit's context. The context keeps a tool's declaration to itself, so the
/// module is started on a view of it that records what is registered.
class UrbanInfrastructureStudioTest {
  private static final String FILE = "crossings.ae";
  private static final String DESIGN =
      """
      bridge arch {
        path = [[0, 64, 0], [20, 64, 0]]
        width = 5
      }
      bridge over {
        carries = main_street
        width = 5
      }
      road main_street {
        line = [[0, 64, 8], [20, 64, 8]]
      }
      """;

  private final FakeStudioContext context = new FakeStudioContext("dark", Map.of(FILE, DESIGN));
  private final Map<String, Viewport.Tool> tools = new LinkedHashMap<>();
  private final List<Contributions.ToolbarGroup> toolbars = new ArrayList<>();
  private final UrbanInfrastructureStudio module = new UrbanInfrastructureStudio();

  private StudioContext recording() {
    return (StudioContext)
        Proxy.newProxyInstance(
            StudioContext.class.getClassLoader(),
            new Class<?>[] {StudioContext.class},
            (_, method, arguments) -> {
              if (method.getName().equals("tool")) {
                var tool = (Viewport.Tool) arguments[0];
                tools.put(tool.id(), tool);
              } else if (method.getName().equals("toolbar")) {
                toolbars.add((Contributions.ToolbarGroup) arguments[0]);
              }
              try {
                return method.invoke(context, arguments);
              } catch (InvocationTargetException failure) {
                throw failure.getCause();
              }
            });
  }

  private static <T> T onUi(Supplier<T> work) throws Exception {
    var result = new AtomicReference<T>();
    SwingUtilities.invokeAndWait(() -> result.set(work.get()));
    return result.get();
  }

  private static void onUi(Runnable work) throws Exception {
    SwingUtilities.invokeAndWait(work);
  }

  /// Runs the reads the module asked for, and lets their results land.
  private void settle() throws Exception {
    context.runBackgroundTasks();
    onUi(() -> {});
  }

  private void select(String... names) throws Exception {
    var elements = new ArrayList<Workspace.Element>();
    for (var name : names) {
      elements.add(new Workspace.Element(name, Optional.of(FILE)));
    }
    onUi(() -> context.select(new Workspace.Selected(elements)));
    settle();
  }

  private Optional<String> toolReason(String id) throws Exception {
    return onUi(() -> tools.get(id).unavailableReason().get());
  }

  private Optional<String> reason(String id) throws Exception {
    return onUi(() -> context.actionUnavailableReason(id));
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

  @Test
  void listsItsToolsAndCommandsInOneToolbarGroup() throws Exception {
    var group = toolbars.getFirst();

    assertEquals("Urban Infrastructure", group.title());
    assertEquals(
        List.of("bridge", "bridge-on-road", "new-kit", "new-section", "solve", "solve-stale"),
        group.actionIds());
    assertEquals(List.of("bridge", "bridge-on-road"), List.copyOf(tools.keySet()));
    assertEquals(
        List.of("new-kit", "new-section", "solve", "solve-stale"),
        onUi(() -> context.actions().stream().map(Contributions.Action::id).toList()));
  }

  @Test
  void drawsWithAWorkerToolUnderTheSameActionAndEditsTheDesign() {
    var path = tools.get("bridge");
    var road = tools.get("bridge-on-road");

    assertEquals("Bridge", path.title());
    assertEquals("Bridge on a road", road.title());
    assertEquals(
        List.of("bridge", "bridge", "bridge_on_road", "bridge-on-road"),
        List.of(path.workerToolId(), path.actionId(), road.workerToolId(), road.actionId()));
    assertTrue(path.editsDesign() && road.editsDesign());
  }

  @Test
  void leavesEachFormOfBridgeToTheToolThatDrawsIt() throws Exception {
    select("arch");
    var onPath = List.of(toolReason("bridge"), toolReason("bridge-on-road"));
    select("over");
    var onRoad = List.of(toolReason("bridge"), toolReason("bridge-on-road"));

    assertEquals(
        List.of(
            Optional.empty(),
            Optional.of(
                "arch has a path of its own. Use Bridge, or clear the selection to start a new"
                    + " bridge.")),
        onPath);
    assertEquals(
        List.of(
            Optional.of(
                "over carries main_street. Use Bridge on a road, or clear the selection to start a"
                    + " new bridge."),
            Optional.empty()),
        onRoad);
  }

  @Test
  void startsANewBridgeFromAnythingElse() throws Exception {
    for (var names :
        List.of(new String[] {"main_street"}, new String[] {"arch", "over"}, new String[] {})) {
      select("over");
      select(names);

      assertEquals(Optional.empty(), toolReason("bridge"), String.join(" ", names));
      assertEquals(Optional.of("Select a structure to solve."), reason("solve"));
    }
  }

  @Test
  void waitsForTheFirstReadOfASelectedElement() throws Exception {
    onUi(() ->
        context.select(
            new Workspace.Selected(List.of(new Workspace.Element("arch", Optional.of(FILE))))));

    var waiting = Optional.of("Reading the selected element.");
    assertEquals(waiting, toolReason("bridge"));
    assertEquals(waiting, reason("solve"));
    int refreshes = onUi(context::actionAvailabilityRefreshes);
    settle();
    assertEquals(Optional.empty(), toolReason("bridge"));
    assertTrue(onUi(context::actionAvailabilityRefreshes) > refreshes);
  }

  @Test
  void waitsAgainWhenAnotherElementIsSelected() throws Exception {
    select("arch");

    onUi(() ->
        context.select(
            new Workspace.Selected(List.of(new Workspace.Element("over", Optional.of(FILE))))));
    var waiting = toolReason("bridge-on-road");
    settle();

    assertEquals(Optional.of("Reading the selected element."), waiting);
    assertEquals(Optional.empty(), toolReason("bridge-on-road"));
  }

  @Test
  void readsTheSelectedBridgeAgainWhenTheDesignChanges() throws Exception {
    select("arch");

    onUi(() -> context.setDesignBuffer(FILE, DESIGN.replace("path = [[", "carries = x #")));
    var stale = toolReason("bridge");
    settle();

    assertEquals(Optional.empty(), stale);
    assertTrue(toolReason("bridge").orElseThrow().startsWith("arch carries x. "));
  }

  @Test
  void solvesTheSelectedBridgeOnceAtATime() throws Exception {
    select("over");
    int refreshes = onUi(context::actionAvailabilityRefreshes);

    onUi(() -> context.runAction("solve"));

    assertTrue(context.outstandingRegistrations().contains("job bridge"));
    assertEquals(Optional.of("Wait for the current solve to finish."), reason("solve"));
    assertTrue(onUi(context::actionAvailabilityRefreshes) > refreshes);
  }

  @Test
  void asksStudioForNewKitsAndSectionsAndSaysWhyNot() throws Exception {
    onUi(() -> context.runAction("new-kit"));
    onUi(() -> context.runAction("new-section"));
    onUi(() -> context.hostActionReason("kit.new-section", "Open a kit first."));

    assertEquals(List.of("kit.new", "kit.new-section"), context.hostActionRuns());
    assertEquals(Optional.of("Open a kit first."), reason("new-section"));
    assertEquals(Optional.empty(), reason("new-kit"));
  }

  @Test
  void startsStudiosRunOfEverythingOutOfDate() throws Exception {
    assertEquals(Optional.empty(), reason("solve-stale"));

    onUi(() -> context.runAction("solve-stale"));

    assertEquals(1, context.outOfDateSolves());
  }

  @Test
  void releasesItsSolveAndItsReadWhenItCloses() throws Exception {
    select("over");
    onUi(() -> context.runAction("solve"));

    onUi(module::close);

    assertEquals(List.of(), context.outstandingRegistrations());
  }

  @Test
  void releasesWhatItRegisteredWhenStudioRefusesAnItem() throws Exception {
    onUi(module::close);
    var taken =
        new Contributions.Action(
            "solve",
            "Solve",
            "Taken.",
            Optional.empty(),
            Optional.empty(),
            Optional::empty,
            () -> {});
    var other = onUi(() -> context.action(taken));

    assertThrows(
        IllegalArgumentException.class,
        () -> {
          try {
            onUi(() -> module.start(context));
          } catch (InvocationTargetException failure) {
            throw failure.getCause();
          }
        });

    assertEquals(List.of("action solve"), context.outstandingRegistrations());
    onUi(other::close);
  }
}
