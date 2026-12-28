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
        List.of(
            "bridge",
            "wall",
            "tunnel",
            "conduit",
            "fixtures",
            "lock",
            "culvert",
            "weir",
            "new-kit",
            "copy-style",
            "new-section",
            "solve",
            "solve-stale",
            "see-into"),
        group.actionIds());
    assertEquals(
        List.of("bridge", "wall", "tunnel", "conduit", "fixtures", "lock", "culvert", "weir"),
        List.copyOf(tools.keySet()));
    assertEquals(
        List.of("new-kit", "copy-style", "new-section", "solve", "solve-stale", "see-into"),
        onUi(() -> context.actions().stream().map(Contributions.Action::id).toList()));
  }

  @Test
  void drawsWithAWorkerToolUnderTheSameActionAndEditsTheDesign() {
    for (var id :
        List.of("bridge", "wall", "tunnel", "conduit", "fixtures", "lock", "culvert", "weir")) {
      var tool = tools.get(id);

      assertEquals(List.of(id, id), List.of(tool.workerToolId(), tool.actionId()));
      assertTrue(tool.editsDesign());
    }
    assertEquals("Wall", tools.get("wall").title());
    assertEquals("Fixtures", tools.get("fixtures").title());
  }

  /// A saved element keeps its form, which the authoring tool holds, so Studio is never told to
  /// keep an item from one.
  @Test
  void offersEachToolWhateverIsSelected() throws Exception {
    for (var names :
        List.of(
            new String[] {"arch"},
            new String[] {"over"},
            new String[] {"main_street"},
            new String[] {"arch", "over"},
            new String[] {})) {
      select(names);

      assertEquals(Optional.empty(), toolReason("bridge"), String.join(" ", names));
      assertEquals(Optional.empty(), toolReason("wall"), String.join(" ", names));
      assertEquals(Optional.empty(), toolReason("tunnel"), String.join(" ", names));
      assertEquals(Optional.empty(), toolReason("conduit"), String.join(" ", names));
      assertEquals(Optional.empty(), toolReason("fixtures"), String.join(" ", names));
    }
  }

  @Test
  void offersNoSolveForAnythingButOneStructure() throws Exception {
    for (var names :
        List.of(new String[] {"main_street"}, new String[] {"arch", "over"}, new String[] {})) {
      select("over");
      select(names);

      assertEquals(Optional.of("Select a structure to solve."), reason("solve"));
    }
  }

  @Test
  void waitsForTheFirstReadOfASelectedElement() throws Exception {
    onUi(() ->
        context.select(
            new Workspace.Selected(List.of(new Workspace.Element("arch", Optional.of(FILE))))));

    assertEquals(Optional.of("Reading the selected element."), reason("solve"));
    int refreshes = onUi(context::actionAvailabilityRefreshes);
    settle();
    assertEquals(Optional.empty(), reason("solve"));
    assertTrue(onUi(context::actionAvailabilityRefreshes) > refreshes);
  }

  @Test
  void waitsAgainWhenAnotherElementIsSelected() throws Exception {
    select("arch");

    onUi(() ->
        context.select(
            new Workspace.Selected(List.of(new Workspace.Element("over", Optional.of(FILE))))));
    var waiting = reason("solve");
    settle();

    assertEquals(Optional.of("Reading the selected element."), waiting);
    assertEquals(Optional.empty(), reason("solve"));
  }

  @Test
  void waitsForAnElementSelectedAgainBeforeTheNextOneIsRead() throws Exception {
    select("arch");

    for (var name : List.of("over", "arch")) {
      onUi(() ->
          context.select(
              new Workspace.Selected(List.of(new Workspace.Element(name, Optional.of(FILE))))));
    }

    for (var id : List.of("new-kit", "new-section", "solve")) {
      assertEquals(Optional.of("Reading the selected element."), reason(id), id);
    }
    settle();
    assertEquals(Optional.empty(), reason("solve"));
  }

  @Test
  void readsTheSelectedElementAgainWhenTheDesignChanges() throws Exception {
    select("arch");

    onUi(() -> context.setDesignBuffer(FILE, DESIGN.replace("bridge arch", "road arch")));
    var stale = reason("solve");
    settle();

    assertEquals(Optional.empty(), stale);
    assertEquals(Optional.of("Select a structure to solve."), reason("solve"));
  }

  @Test
  void saysToFixTheTextWhenItCannotReadAsFarAsTheElement() throws Exception {
    select("arch");

    onUi(() -> context.setDesignBuffer(FILE, "post extra { size = 3; }\n" + DESIGN));
    settle();
    var broken = reason("solve");
    onUi(() -> context.setDesignBuffer(FILE, DESIGN));
    settle();

    assertEquals(Optional.of("Fix the design text above this element first."), broken);
    assertEquals(Optional.empty(), reason("solve"));
  }

  @Test
  void saysWhenTheDesignFileCannotBeRead() throws Exception {
    var gone = new Workspace.Element("arch", Optional.of("gone.ae"));

    onUi(() -> context.select(new Workspace.Selected(List.of(gone))));
    settle();

    assertEquals(
        Optional.of("The design file of this element could not be read."), reason("solve"));
    select();
    assertEquals(Optional.of("Select a structure to solve."), reason("solve"));
  }

  @Test
  void holdsOneReadOfTheSelectionAndDropsItWhenItCloses() throws Exception {
    var held = context.outstandingRegistrations().size();
    for (var name : List.of("arch", "over")) {
      onUi(() ->
          context.select(
              new Workspace.Selected(List.of(new Workspace.Element(name, Optional.of(FILE))))));
    }

    assertEquals(held + 1, context.outstandingRegistrations().size());
    onUi(module::close);
    assertEquals(List.of(), context.outstandingRegistrations());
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
  void solvesASelectedWall() throws Exception {
    select("yard");

    onUi(() -> context.runAction("solve"));

    assertTrue(context.outstandingRegistrations().contains("job wall"));
  }

  @Test
  void solvesSelectedFixtures() throws Exception {
    select("lamps");

    onUi(() -> context.runAction("solve"));

    assertTrue(context.outstandingRegistrations().contains("job fixtures"));
  }

  @Test
  void solvesASelectedTunnel() throws Exception {
    select("tube");

    onUi(() -> context.runAction("solve"));

    assertTrue(context.outstandingRegistrations().contains("job tunnel"));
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
  void opensTheKitOfTheSelectedStructureAndAddsASectionToIt() throws Exception {
    for (var name : List.of("arch", "lamps")) {
      select(name);
      onUi(() -> context.setDataFile(name, "kit", "kits/" + name + ".aekit"));
      onUi(() -> context.runAction("new-kit"));
      onUi(() -> context.runAction("new-section"));
    }

    assertEquals(
        List.of(
            new FakeStudioContext.KitAction("kit.open", "kits/arch.aekit"),
            new FakeStudioContext.KitAction("kit.new-section", "kits/arch.aekit"),
            new FakeStudioContext.KitAction("kit.open", "kits/lamps.aekit"),
            new FakeStudioContext.KitAction("kit.new-section", "kits/lamps.aekit")),
        context.kitActionRuns());
    assertEquals(List.of(), context.hostActionRuns());
  }

  @Test
  void saysWhyStudioCannotActOnTheKitOfTheSelectedStructure() throws Exception {
    var kit = "urban_infrastructure:kits/plain_stone.aekit";
    var locked = "A kit of a locked library cannot be given a section.";
    select("over");
    var unknown = reason("new-kit");

    onUi(() -> context.setDataFile("over", "kit", kit));
    onUi(() -> context.kitActionReason("kit.new-section", kit, locked));
    onUi(() -> context.hostActionReason("kit.new-section", "Open a kit first."));

    assertEquals(Optional.of("Studio can't say which kit over uses."), unknown);
    assertEquals(Optional.empty(), reason("new-kit"));
    assertEquals(Optional.of(locked), reason("new-section"));
  }

  @Test
  void asksStudioForANewKitWhenNoStructureIsSelected() throws Exception {
    select("main_street");
    onUi(() -> context.setDataFile("main_street", "kit", "kits/road.aekit"));

    onUi(() -> context.runAction("new-kit"));

    assertEquals(List.of("kit.new"), context.hostActionRuns());
    assertEquals(List.of(), context.kitActionRuns());
  }

  @Test
  void holdsTheKitItemsBackWhileItCannotTellWhatIsSelected() throws Exception {
    onUi(() ->
        context.select(
            new Workspace.Selected(List.of(new Workspace.Element("arch", Optional.of(FILE))))));
    var reading = reason("new-kit");
    settle();
    onUi(() -> context.setDesignBuffer(FILE, "post extra { size = 3; }\n" + DESIGN));
    onUi(() -> context.select(new Workspace.Selected(List.of())));
    select("arch");

    assertEquals(Optional.of("Reading the selected element."), reading);
    assertEquals(
        Optional.of("Fix the design text above this element first."), reason("new-section"));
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
