package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Component;
import java.awt.Container;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.assemblyengine.studio.api.Contributions;
import org.assemblyengine.studio.api.ProposedEdits;
import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.api.Workspace;
import org.assemblyengine.studio.testkit.FakeStudioContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// The slot of the selected fixtures, chosen among those of the structure that they carry. The
/// structures are the solved files of `tests/formats`: a bridge with a parapet, a structure with a
/// slot for lamps and one for signs, and fixtures, which have no slot of their own.
final class SlotChoiceTest {
  private static final String FILE = "crossings.ae";
  private static final String PARAPETS = "aeui-v5-bridge";
  private static final String SEVERAL = "aeui-v5";
  private static final String NONE = "aeui-v5-fixtures";

  private final FakeStudioContext context =
      new FakeStudioContext(
          "dark",
          Map.of(
              FILE,
              design("arch", "parapet"),
              // The testkit lists only text fixtures, and reads the bytes set beside one.
              solve("arch"),
              "",
              solve("other"),
              "",
              solve("high"),
              ""));

  private final UrbanInfrastructureStudio module = new UrbanInfrastructureStudio();
  private final Map<String, JComponent> sections = new LinkedHashMap<>();

  private static String design(String carries, String slot) {
    return """
    bridge arch {
      path = [[0, 64, 0], [40, 64, 0]]
    }
    bridge other {
      path = [[0, 64, 20], [40, 64, 20]]
    }
    bridge fresh {
      path = [[0, 64, 40], [40, 64, 40]]
    }
    road high {
      line = [[0, 72, 60], [40, 72, 60]]
    }
    road plain {
      line = [[0, 64, 80], [40, 64, 80]]
    }
    fixtures lamps {
      carries = %s
      slot = %s
    }
    """
        .formatted(carries, slot);
  }

  private static String solve(String host) {
    return "data/solved/" + host + ".solved";
  }

  private void solved(String host, String format) {
    context.setBinaryFile(solve(host), SolvedFiles.saved(SolvedFiles.payload(format)));
  }

  private static <T> T onUi(Supplier<T> work) throws Exception {
    var result = new AtomicReference<T>();
    SwingUtilities.invokeAndWait(() -> result.set(work.get()));
    return result.get();
  }

  private static void onUi(Runnable work) throws Exception {
    SwingUtilities.invokeAndWait(work);
  }

  private void settle() throws Exception {
    for (int i = 0; i < 3; i++) {
      context.runBackgroundTasks();
      onUi(() -> {});
    }
  }

  /// The testkit's context with each Inspector section mounted.
  private StudioContext mounting() {
    return (StudioContext)
        Proxy.newProxyInstance(
            StudioContext.class.getClassLoader(),
            new Class<?>[] {StudioContext.class},
            (_, method, args) -> {
              Object result = method.invoke(context, args);
              if (method.getName().equals("inspector")) {
                var section = (Contributions.InspectorSection) args[0];
                sections.put(section.id(), section.content().get());
              }
              return result;
            });
  }

  @BeforeEach
  void start() throws Exception {
    solved("arch", PARAPETS);
    solved("other", SEVERAL);
    onUi(() -> module.start(mounting()));
    settle();
  }

  @AfterEach
  void close() throws Exception {
    onUi(() -> {
      module.close();
      context.close();
    });
  }

  private void select() throws Exception {
    var element =
        new Workspace.Element(
            "lamps", Optional.of(FILE), Map.of("solved", Workspace.SolveState.CURRENT));
    onUi(() -> context.select(new Workspace.Selected(List.of(element))));
    settle();
  }

  private void write(String carries, String slot) throws Exception {
    onUi(() -> context.setDesignBuffer(FILE, design(carries, slot)));
    settle();
  }

  /// What the Inspector says of slots, and each list's slots with the selected one in brackets.
  private List<String> shown() throws Exception {
    return onUi(() -> {
      var found = new ArrayList<String>();
      collect(sections.get("structure-facts"), found);
      return found;
    });
  }

  private static void collect(Component component, List<String> found) {
    if (component instanceof JTextArea text) {
      String said = text.getText();
      if (said.contains("slot") || said.contains("Slot") || said.contains("element named")) {
        found.add(said);
      }
    } else if (component instanceof JComboBox<?> list) {
      var items = new ArrayList<String>();
      for (int i = 0; i < list.getItemCount(); i++) {
        String item = list.getItemAt(i).toString();
        items.add(i == list.getSelectedIndex() ? "[" + item + "]" : item);
      }
      found.add(String.join(", ", items));
    } else if (component instanceof Container container) {
      for (Component child : container.getComponents()) {
        collect(child, found);
      }
    }
  }

  private JComboBox<?> list() throws Exception {
    return onUi(() ->
        find(sections.get("structure-facts"))
            .orElseThrow(() -> new AssertionError("no list of slots")));
  }

  private static Optional<JComboBox<?>> find(Component component) {
    if (component instanceof JComboBox<?> list) return Optional.of(list);
    if (component instanceof Container container) {
      for (Component child : container.getComponents()) {
        var list = find(child);
        if (list.isPresent()) return list;
      }
    }
    return Optional.empty();
  }

  private void choose(int index) throws Exception {
    JComboBox<?> list = list();
    onUi(() -> list.setSelectedIndex(index));
    settle();
  }

  private List<ProposedEdits.Proposal> proposed() throws Exception {
    return onUi(context::proposedChanges);
  }

  @Test
  void offersTheParapetAndEachSideOfIt() throws Exception {
    select();

    assertEquals(List.of("Slot on arch", "[parapet], parapet_left, parapet_right"), shown());
    assertEquals("Slot of lamps", list().getAccessibleContext().getAccessibleName());
  }

  @Test
  void offersTheNameForBothSidesToFixturesAtOneOfThem() throws Exception {
    write("arch", "parapet_right");

    select();

    assertEquals(List.of("Slot on arch", "parapet, parapet_left, [parapet_right]"), shown());
  }

  @Test
  void offersEachSlotOfAStructureThatHasSeveralInTheOrderOfItsSolve() throws Exception {
    write("other", "signs");

    select();

    assertEquals(List.of("Slot on other", "lamps, [signs]"), shown());
  }

  @Test
  void showsAWrittenSlotThatTheStructureDoesNotHaveAndKeepsIt() throws Exception {
    write("arch", "coping");

    select();

    assertEquals(
        List.of(
            "arch has no slot coping. Choose one that it has.",
            "[coping (not on arch)], parapet, parapet_left, parapet_right"),
        shown());
    assertEquals(List.of(), proposed());
  }

  @Test
  void saysThatAStructureHasNoSlotsAndThatAPathWorksInstead() throws Exception {
    solved("arch", NONE);

    select();

    assertEquals(
        List.of(
            "These fixtures name slot parapet, but arch has no slots. Draw them with a path of"
                + " their own instead."),
        shown());
  }

  @Test
  void asksForASolveOfAStructureThatHasNone() throws Exception {
    write("fresh", "parapet");

    select();

    assertEquals(List.of("Solve fresh to choose a slot. These fixtures name parapet."), shown());
  }

  @Test
  void saysThatASolveCannotBeRead() throws Exception {
    context.setBinaryFile(solve("arch"), new byte[] {1, 2, 3});

    select();

    assertEquals(
        List.of("Studio cannot read the solve of arch. Solve it again to choose a slot."), shown());
  }

  @Test
  void offersTheSlotsThatTheRoadOfAnotherExtensionSaved() throws Exception {
    solved("high", SEVERAL);
    write("high", "lamps");

    select();

    assertEquals(List.of("Slot on high", "[lamps], signs"), shown());
  }

  @Test
  void saysNothingOfARoadWhoseSlotsItCannotKnow() throws Exception {
    context.setBinaryFile(solve("high"), new byte[] {1, 2, 3});
    write("high", "lamps");

    select();

    assertEquals(List.of(), shown());

    write("plain", "lamps");

    assertEquals(List.of(), shown());
  }

  @Test
  void followsAnotherStructureThatTheFixturesCarry() throws Exception {
    select();

    write("other", "parapet");

    assertEquals(
        List.of(
            "other has no slot parapet. Choose one that it has.",
            "[parapet (not on other)], lamps, signs"),
        shown());
  }

  @Test
  void followsTheStructureWhenItIsSolvedAgain() throws Exception {
    select();
    solved("arch", SEVERAL);

    select();

    assertEquals(
        List.of(
            "arch has no slot parapet. Choose one that it has.",
            "[parapet (not on arch)], lamps, signs"),
        shown());
  }

  @Test
  void followsAStructureThatIsTakenOutOfTheDesign() throws Exception {
    select();

    onUi(() ->
        context.setDesignBuffer(
            FILE, design("arch", "parapet").replace("bridge arch", "bridge gone")));
    settle();

    assertEquals(List.of("The assembly has no element named arch."), shown());
  }

  @Test
  void proposesTheChosenSlotForReviewAndShowsTheWrittenOneUntilThen() throws Exception {
    select();

    choose(2);

    var change =
        new ProposedEdits.Replace(FILE, design("arch", "parapet"), design("arch", "parapet_right"));
    assertEquals(
        List.of(new ProposedEdits.Proposal("Set slot = parapet_right on lamps", List.of(change))),
        proposed());
    assertEquals(List.of("Slot on arch", "[parapet], parapet_left, parapet_right"), shown());
  }
}
