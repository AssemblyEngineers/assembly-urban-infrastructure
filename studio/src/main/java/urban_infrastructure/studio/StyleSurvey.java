package urban_infrastructure.studio;

import static java.util.Objects.requireNonNull;

import java.awt.Component;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.assemblyengine.studio.api.Contributions;
import org.assemblyengine.studio.api.Controls;
import org.assemblyengine.studio.api.Jobs;
import org.assemblyengine.studio.api.Registration;
import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.api.Workspace;
import org.jspecify.annotations.Nullable;

/// Copy style: asks for the name and, with something selected that has a place, for the area,
/// starts the survey and offers its result to the selected bridge once the builder has accepted it.
/// Drawing the box, progress, Cancel, the review and the stop are Studio's. Used on the event
/// thread.
final class StyleSurvey implements Registration {
  private static final String SURVEY = "copy_style";
  private static final String TITLE = "Copy style";
  private static final Set<String> ACTIVE = Set.of("pending", "running", "cancelling");

  private final StudioContext context;
  private final Runnable changed;
  private final Supplier<Optional<String>> jobRunning;
  private final StyleOffer offer;

  /// The jobs whose proposal the builder may still decide on, and the one that has not ended.
  private final Set<Jobs.OwnedJob> held = new LinkedHashSet<>();

  private Jobs.@Nullable OwnedJob running;

  private Registration read = () -> {};
  private Registration question = () -> {};

  /// What was last read of the assembly, and the fields of the open question, or null before a
  /// question was asked.
  private @Nullable SiteNames names;

  private Controls.@Nullable TextField name;
  private Controls.@Nullable SegmentedChoice<Jobs.SurveyArea> area;

  /// @param changed told when what this survey holds back changes
  /// @param jobRunning why the module can't start a job now, as a sentence
  StyleSurvey(StudioContext context, Runnable changed, Supplier<Optional<String>> jobRunning) {
    this.context = context;
    this.changed = changed;
    this.jobRunning = jobRunning;
    offer = new StyleOffer(context);
  }

  boolean running() {
    return running != null;
  }

  /// Whether a proposed style waits for the builder to accept or reject it.
  boolean undecided() {
    return running == null && !held.isEmpty();
  }

  /// Reads the assembly and then asks. The elements selected now are the ones that the result is
  /// offered to, whatever is selected by then.
  void ask() {
    var selected = context.selection().current().elements();
    // A question still open is asked anew, and until then a change of the design is not to drop
    // the read that it waits for.
    question.close();
    name = null;
    reread(next -> {
      names = next;
      open(selected);
    });
  }

  /// Reads the names again, which the open question's refusal is judged by. A question that was
  /// canceled is not told apart, and reading for it changes nothing.
  void designChanged() {
    if (name == null) return;
    reread(next -> {
      names = next;
      if (field().invalidMessage() != null) mark(field().value());
      context.refreshActionAvailability();
    });
  }

  private void reread(Consumer<SiteNames> land) {
    read.close();
    var files = context.siteFiles();
    read = context.background().submit(() -> SiteNames.read(files), land, _ -> {});
  }

  private void open(List<Workspace.Element> selected) {
    var controls = context.controls();
    name = controls.text("Name", names().freeName());
    name.onCommit(this::mark);
    area = null;
    var content = new JPanel();
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.setOpaque(false);
    add(content, controls.row("Name", name.component()));
    if (names().placed(selected)) {
      area = areaChoice(controls, names().unsolved(selected));
      content.add(Box.createVerticalStrut(context.tokens().size("space-8")));
      add(content, controls.row("Area", area.component()));
    }
    question =
        context.ask(
            new Contributions.Question(
                TITLE, content, TITLE, this::refusal, () -> start(selected)));
  }

  /// The open question's field, there from when the question opens until it is confirmed or asked
  /// anew.
  private Controls.TextField field() {
    return requireNonNull(name);
  }

  /// The names as last read, which the question is only opened with.
  private SiteNames names() {
    return requireNonNull(names);
  }

  private static void add(JPanel content, Controls.FormRow row) {
    var component = row.component();
    component.setAlignmentX(Component.LEFT_ALIGNMENT);
    content.add(component);
  }

  /// The box is drawn unless the builder says otherwise where Studio can't yet tell where something
  /// selected is.
  private static Controls.SegmentedChoice<Jobs.SurveyArea> areaChoice(
      Controls controls, List<String> unsolved) {
    String covers = "One box around everything selected.";
    if (unsolved.size() == 1) covers += " " + unsolved.getFirst() + " has to be solved first.";
    if (unsolved.size() > 1) covers += " Every selected structure has to be solved first.";

    return controls.segmented(
        "Area",
        List.of(
            new Controls.Option<>(Jobs.SurveyArea.SELECTION, "Around the selection", covers),
            new Controls.Option<>(
                Jobs.SurveyArea.DRAWN_BOX,
                "Draw a box",
                "Draw the box in the 3D view, or type its corners.")),
        unsolved.isEmpty() ? Jobs.SurveyArea.SELECTION : Jobs.SurveyArea.DRAWN_BOX);
  }

  /// Says at the field why a name that was committed is refused.
  private void mark(String committed) {
    field().setInvalidMessage(names().problem(committed).orElse(null));
  }

  /// Why the question can't be confirmed, judged by what is selected and read now.
  private Optional<String> refusal() {
    var job = jobRunning.get();
    if (job.isPresent()) {
      return job;
    }
    if (area != null
        && area.value() == Jobs.SurveyArea.SELECTION
        && context.selection().current().elements().isEmpty()) {
      return Optional.of("Nothing is selected any more. Select it again, or draw a box.");
    }
    return names().problem(field().value());
  }

  private void start(List<Workspace.Element> selected) {
    String style = field().value();
    var from = area == null ? Jobs.SurveyArea.DRAWN_BOX : area.value();
    // A read that lands from here on would find no question's field to judge.
    read.close();
    name = null;
    // Studio says why it refuses a survey, such as one of a selection that has no place.
    var job =
        context
            .jobs()
            .startSurvey(
                new Jobs.SurveyRequest(
                    SURVEY, from, Map.of("name", style), names().designFile(selected)));
    held.add(job);
    running = job;
    job.follow(update -> updated(job, style, selected, update));
    updated(job, style, selected, job.current());
  }

  private void updated(
      Jobs.OwnedJob job, String style, List<Workspace.Element> selected, Jobs.Update update) {
    if (running != job) return;
    if (!ACTIVE.contains(update.state())) {
      running = null;
      job.proposedData()
          .ifPresentOrElse(
              data -> data.onDecision(decision -> decided(job, style, selected, decision)),
              () -> release(job));
    }
    changed.run();
  }

  private void decided(
      Jobs.OwnedJob job, String style, List<Workspace.Element> selected, String decision) {
    release(job);
    if (decision.equals("accepted")) {
      // After Studio has finished with the review.
      SwingUtilities.invokeLater(() -> offer.offer(style, selected));
    }
  }

  /// Studio finishes telling the listeners of an update or a decision before the handle closes.
  private void release(Jobs.OwnedJob job) {
    SwingUtilities.invokeLater(() -> {
      if (held.remove(job)) {
        job.close();
        changed.run();
      }
    });
  }

  @Override
  public void close() {
    read.close();
    question.close();
    offer.close();
    running = null;
    name = null;
    var closing = Set.copyOf(held);
    held.clear();
    closing.forEach(Jobs.OwnedJob::close);
  }
}
