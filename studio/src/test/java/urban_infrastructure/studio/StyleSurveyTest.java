package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.swing.AbstractButton;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import org.assemblyengine.studio.api.Jobs;
import org.assemblyengine.studio.api.ProposedEdits;
import org.assemblyengine.studio.api.Workspace;
import org.assemblyengine.studio.testkit.FakeStudioContext;
import org.assemblyengine.studio.testkit.FakeSurvey;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// Copy style in the testkit's context, whose survey does what the test says.
class StyleSurveyTest {
  private static final String FILE = "crossings.ae";
  private static final String DESIGN =
      """
      bridge arch {
        path = [[0, 64, 0], [20, 64, 0]]
        type = std_piers  # the one it has
        width = 5
      }
      bridge over {
        path = [[0, 64, 8], [20, 64, 8]]
        width = 5
      }
      wall yard {
        path = [[0, 64, 4], [20, 64, 4]]
      }
      bridge_type heavy {
        width = 7
      }
      """;

  private static final Jobs.Box BOX =
      new Jobs.Box(new Jobs.Cell(0, 60, -4), new Jobs.Cell(20, 70, 4));

  private static final String LIBRARY = "sha256:" + "0".repeat(64);

  private final FakeStudioContext context =
      new FakeStudioContext(
          "dark",
          Map.of(
              FILE,
              DESIGN,
              "site.ae",
              "settings urban_infrastructure {\n}\n",
              "yards.ae",
              "bridge far {\n}\n",
              "data/kits/style_2.aekit",
              "kit style_2 {}\n",
              "ae.lock",
              "{\"libraries\": {\"urban_infrastructure\": \"" + LIBRARY + "\"}}",
              ".ae/libraries/" + "0".repeat(64) + "/types.ae",
              "bridge_type std_piers {\n}\n"));
  private final UrbanInfrastructureStudio module = new UrbanInfrastructureStudio();

  private static <T> T onUi(Supplier<T> work) throws Exception {
    var result = new AtomicReference<T>();
    SwingUtilities.invokeAndWait(() -> result.set(work.get()));
    return result.get();
  }

  private static void onUi(Runnable work) throws Exception {
    SwingUtilities.invokeAndWait(work);
  }

  /// Runs the reads the module asked for, and lets their results and what they queue land.
  private void settle() throws Exception {
    for (int round = 0; round < 3; round++) {
      onUi(() -> {});
      context.runBackgroundTasks();
      onUi(() -> {});
    }
  }

  private void select(String... names) throws Exception {
    var elements =
        Arrays.stream(names).map(name -> new Workspace.Element(name, Optional.of(FILE))).toList();
    onUi(() -> context.select(new Workspace.Selected(elements)));
    settle();
  }

  private Optional<String> reason() throws Exception {
    return onUi(() -> context.actionUnavailableReason("copy-style"));
  }

  private void copyStyle() throws Exception {
    onUi(() -> context.runAction("copy-style"));
    settle();
  }

  private void confirm() throws Exception {
    onUi(context::confirmQuestion);
    settle();
  }

  private boolean asking() throws Exception {
    return onUi(() -> context.openQuestion().isPresent());
  }

  private static <T extends Component> List<T> all(Component in, Class<T> kind) {
    var found = new ArrayList<T>();
    if (kind.isInstance(in)) found.add(kind.cast(in));
    if (in instanceof Container container) {
      for (var child : container.getComponents()) found.addAll(all(child, kind));
    }
    return found;
  }

  private JTextField nameField() {
    return all(context.openQuestion().orElseThrow().content(), JTextField.class).getFirst();
  }

  /// Types a name and commits it, as Enter does.
  private void type(String name) throws Exception {
    onUi(() -> {
      nameField().setText(name);
      nameField().postActionEvent();
    });
  }

  private List<String> choices() throws Exception {
    return onUi(() ->
        all(context.openQuestion().orElseThrow().content(), AbstractButton.class).stream()
            .map(AbstractButton::getText)
            .toList());
  }

  private void choose(String words) throws Exception {
    onUi(() ->
        all(context.openQuestion().orElseThrow().content(), AbstractButton.class).stream()
            .filter(button -> words.equals(button.getText()))
            .findFirst()
            .orElseThrow()
            .doClick());
  }

  private Optional<String> refusal() throws Exception {
    return onUi(() -> context.openQuestion().orElseThrow().refusal().get());
  }

  private FakeSurvey survey() throws Exception {
    return onUi(() -> context.startedSurveys().getLast());
  }

  /// The survey that the module started last. Call on the event thread.
  private FakeSurvey last() {
    return context.startedSurveys().getLast();
  }

  private Jobs.SurveyRequest request() throws Exception {
    return survey().request();
  }

  /// Draws the box and ends the survey with a kit, as far as the builder's decision.
  private void proposeAndDecide(String decision) throws Exception {
    var survey = survey();
    onUi(() -> {
      if (survey.box().isEmpty()) survey.draw(BOX);
      survey.propose(
          Map.of("data/kits/style_1.aekit", "kit".getBytes(StandardCharsets.UTF_8)),
          Optional.empty());
      survey.openReview();
      survey.decide(decision);
    });
    settle();
  }

  private List<ProposedEdits.Proposal> changes() throws Exception {
    return onUi(context::proposedChanges);
  }

  @BeforeEach
  void start() throws Exception {
    onUi(() -> module.start(context));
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
  void asksOnlyForANameWithNothingSelectedAndThenHasTheBoxDrawn() throws Exception {
    copyStyle();
    assertEquals("Copy style", onUi(() -> context.openQuestion().orElseThrow().title()));
    assertEquals("style_1", onUi(() -> nameField().getText()));
    assertEquals(List.of(), choices());

    confirm();

    assertEquals(
        new Jobs.SurveyRequest(
            "copy_style", Jobs.SurveyArea.DRAWN_BOX, Map.of("name", "style_1"), FILE),
        request());
  }

  @Test
  void putsTheTypeInTheDesignFileOfTheSelectedElement() throws Exception {
    var far = new Workspace.Element("far", Optional.of("yards.ae"));
    onUi(() -> context.select(new Workspace.Selected(List.of(far))));
    settle();
    copyStyle();

    choose("Draw a box");
    confirm();

    assertEquals("yards.ae", request().path());
  }

  @Test
  void offersTheBridgeThatWasSelectedWhenCopyStyleBegan() throws Exception {
    select("arch");
    copyStyle();
    select("over");
    choose("Draw a box");
    confirm();

    proposeAndDecide("accepted");

    assertEquals("Use style_1 on arch?", onUi(() -> context.openQuestion().orElseThrow().title()));
  }

  @Test
  void asksWhichAreaWithASelectionThatHasAPlaceAndCoversIt() throws Exception {
    select("arch");
    onUi(() -> context.selectionBounds(BOX));

    copyStyle();
    assertEquals(List.of("Around the selection", "Draw a box"), choices());
    confirm();

    assertEquals(Jobs.SurveyArea.SELECTION, request().area());
    assertEquals(Optional.of(BOX), onUi(() -> last().box()));
  }

  @Test
  void drawsABoxWhenTheBuilderChoosesToWithASelection() throws Exception {
    select("arch");
    copyStyle();

    choose("Draw a box");
    confirm();

    assertEquals(Jobs.SurveyArea.DRAWN_BOX, request().area());
  }

  @Test
  void offersNoAreaForASelectionWithoutAPlace() throws Exception {
    select("heavy");
    copyStyle();
    assertEquals(List.of(), choices());

    onUi(context::cancelQuestion);
    select("arch", "heavy");
    copyStyle();

    assertEquals(List.of(), choices());
    confirm();
    assertEquals(Jobs.SurveyArea.DRAWN_BOX, request().area());
  }

  @Test
  void leavesStudioToRefuseASelectionThatItCannotPlace() throws Exception {
    select("arch");
    copyStyle();

    var refused = assertThrows(Throwable.class, () -> confirm());

    assertTrue(
        refused.getCause().getMessage().startsWith("Select what the survey should cover"),
        refused.getCause().getMessage());
    assertEquals(List.of(), onUi(context::startedSurveys));
    assertEquals(Optional.empty(), reason());
  }

  @Test
  void asksForADrawnBoxOnceTheSelectionIsGone() throws Exception {
    select("arch");
    copyStyle();

    select();
    assertEquals(
        Optional.of("Nothing is selected any more. Select it again, or draw a box."), refusal());
    choose("Draw a box");

    assertEquals(Optional.empty(), refusal());
  }

  @Test
  void refusesANameAtTheFieldWithWhatIsWrongWithIt() throws Exception {
    copyStyle();

    for (var refused :
        Map.of(
                "", "Type a name for the style.",
                "Stone",
                    "A name starts with a lowercase letter and holds only lowercase letters,"
                        + " digits and underscores.",
                "arch", "An element is already named arch.",
                "heavy", "An element is already named heavy.",
                "style_2", "The site already has the kit file data/kits/style_2.aekit.",
                "std_piers", "An element is already named std_piers.")
            .entrySet()) {
      type(refused.getKey());

      assertEquals(Optional.of(refused.getValue()), refusal(), refused.getKey());
      assertEquals(
          refused.getValue(),
          onUi(() -> nameField().getAccessibleContext().getAccessibleDescription()));
      assertThrows(Throwable.class, () -> confirm(), refused.getKey());
    }
    assertEquals(List.of(), onUi(context::startedSurveys));

    type("urban_infrastructure");
    assertEquals(Optional.empty(), refusal(), "a settings block is no element");
    confirm();
    assertEquals(Map.of("name", "urban_infrastructure"), request().settings());
  }

  @Test
  void judgesTheNameByTheDesignAsItIsWhileTheQuestionIsOpen() throws Exception {
    copyStyle();
    type("viaduct");

    onUi(() -> context.setDesignBuffer(FILE, DESIGN + "bridge viaduct {\n}\n"));
    settle();
    assertEquals(Optional.of("An element is already named viaduct."), refusal());

    onUi(() -> context.setDesignBuffer(FILE, DESIGN));
    settle();

    assertEquals(Optional.empty(), refusal());
    confirm();
    assertEquals(Map.of("name", "viaduct"), request().settings());
  }

  @Test
  void asksAgainThoughTheDesignChangesAfterAnEarlierQuestionWasCanceled() throws Exception {
    copyStyle();
    onUi(context::cancelQuestion);

    onUi(() -> context.runAction("copy-style"));
    onUi(() -> context.setDesignBuffer(FILE, DESIGN + "bridge style_1 {\n}\n"));
    settle();

    assertEquals("style_3", onUi(() -> nameField().getText()));
  }

  @Test
  void startsNothingWhenTheQuestionIsCanceled() throws Exception {
    copyStyle();

    onUi(context::cancelQuestion);

    assertEquals(List.of(), onUi(context::startedSurveys));
    assertEquals(Optional.empty(), reason());
  }

  @Test
  void waitsWhileASolveRuns() throws Exception {
    select("over");

    onUi(() -> context.runAction("solve"));

    assertEquals(Optional.of("Wait for the current solve to finish."), reason());
  }

  @Test
  void holdsSolveAndItselfBackUntilItsSurveyEnds() throws Exception {
    select("over");
    copyStyle();
    choose("Draw a box");
    confirm();
    var running = Optional.of("Wait for the current survey to finish.");
    assertEquals(running, reason());
    assertEquals(running, onUi(() -> context.actionUnavailableReason("solve")));

    onUi(() -> {
      last().draw(BOX);
      last().end("cancelled", "Survey cancelled.", Optional.empty());
    });
    settle();

    assertEquals(Optional.empty(), reason());
    assertEquals(List.of(), jobs());
  }

  /// The registrations that are job handles or their listeners.
  private List<String> jobs() throws Exception {
    return onUi(() ->
        context.outstandingRegistrations().stream()
            .filter(held -> held.startsWith("job"))
            .toList());
  }

  @Test
  void letsGoOfASurveyThatStopped() throws Exception {
    copyStyle();
    confirm();

    onUi(() -> {
      last().draw(BOX);
      last().end("stopped", "Nothing built stands in the box.", Optional.empty());
    });
    settle();

    assertEquals(List.of(), jobs());
    assertEquals(Optional.empty(), reason());
    assertEquals(false, asking());
  }

  @Test
  void offersTheAcceptedStyleToTheSelectedBridgeAsAChangeToReview() throws Exception {
    select("arch");
    copyStyle();
    choose("Draw a box");
    confirm();
    select();

    proposeAndDecide("accepted");

    assertEquals("Use style_1 on arch?", onUi(() -> context.openQuestion().orElseThrow().title()));
    assertTrue(
        onUi(() ->
                all(context.openQuestion().orElseThrow().content(), JTextComponent.class)
                    .getFirst()
                    .getText())
            .contains("type = style_1 and kit = \"kits/style_1.aekit\" on arch"));
    assertEquals(List.of(), changes());

    confirm();

    var change = changes().getFirst();
    assertEquals("Use style_1 on arch", change.title());
    assertEquals(
        List.of(
            new ProposedEdits.Replace(
                FILE,
                DESIGN,
                DESIGN
                    .replace("type = std_piers", "type = style_1")
                    .replace(
                        "  width = 5\n}\nbridge over",
                        "  width = 5\n  kit = \"kits/style_1.aekit\"\n}\nbridge over"))),
        change.changes());
    assertEquals(List.of(), jobs());
  }

  @Test
  void changesNothingWhenTheOfferIsCanceled() throws Exception {
    select("arch");
    copyStyle();
    choose("Draw a box");
    confirm();
    proposeAndDecide("accepted");

    onUi(context::cancelQuestion);
    settle();

    assertEquals(List.of(), changes());
  }

  @Test
  void offersNothingAfterARefusedProposal() throws Exception {
    select("arch");
    copyStyle();
    choose("Draw a box");
    confirm();

    proposeAndDecide("rejected");

    assertEquals(false, asking());
    assertEquals(List.of(), changes());
    assertEquals(List.of(), jobs());
  }

  @Test
  void offersNothingToAWallToTwoBridgesOrWithNothingSelected() throws Exception {
    for (var names :
        List.of(new String[] {"yard"}, new String[] {"arch", "over"}, new String[] {})) {
      select(names);
      copyStyle();
      if (names.length > 0) choose("Draw a box");
      confirm();

      proposeAndDecide("accepted");

      assertEquals(false, asking(), String.join(" ", names));
    }
  }

  @Test
  void offersNothingOnceTheSelectedBridgeIsGone() throws Exception {
    select("arch");
    copyStyle();
    choose("Draw a box");
    confirm();

    onUi(() -> context.setDesignBuffer(FILE, DESIGN.replace("bridge arch", "bridge moved")));
    proposeAndDecide("accepted");

    assertEquals(false, asking());
  }

  @Test
  void closesItsQuestionAndItsSurveyWithTheModule() throws Exception {
    copyStyle();
    confirm();

    onUi(module::close);
    settle();

    assertEquals(List.of(), jobs());
  }

  @Test
  void addsMembersOnTheLineOfABlockThatStandsOnOne() {
    assertEquals(
        Optional.of("bridge a { width = 5 type = made kit = \"kits/made.aekit\" }\nwall b {\n}\n"),
        StyleOffer.use("bridge a { width = 5 }\nwall b {\n}\n", "a", "made"));
    assertEquals(Optional.empty(), StyleOffer.use("wall a {\n}\n", "a", "made"));
    assertEquals(Optional.empty(), StyleOffer.use("bridge a {\n  width = 5\n", "a", "made"));
  }

  @Test
  void leavesAloneWhatARecordInsideTheBlockNamesByTheSameWord() {
    var text = "bridge a {\n  slots = [{ type = x }]\n}\n";

    assertEquals(
        Optional.of(
            "bridge a {\n  slots = [{ type = x }]\n  type = made\n"
                + "  kit = \"kits/made.aekit\"\n}\n"),
        StyleOffer.use(text, "a", "made"));
  }
}
