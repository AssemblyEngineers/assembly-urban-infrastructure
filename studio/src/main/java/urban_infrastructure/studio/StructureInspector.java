package urban_infrastructure.studio;

import static java.util.Objects.requireNonNull;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import org.assemblyengine.studio.api.Contributions;
import org.assemblyengine.studio.api.Registration;
import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.api.Tokens;
import org.assemblyengine.studio.api.Workspace;
import org.jspecify.annotations.Nullable;

/// The Inspector section of the selected structure: whether it needs solving and why, with Solve,
/// then what the last solve moved or left out, then what it made. For a bridge type, how the type
/// is edited. What Studio shows of the element's settings is not repeated. Used on the event
/// thread.
///
/// The state is not in Studio's state line, where the sections of all modules share one row: one of
/// Earthworks' keeps half of it while it shows nothing, too little for a sentence and a button.
final class StructureInspector implements Registration {
  /// The findings shown before the rest are folded away.
  private static final int FOLD = 5;

  private final StudioContext context;
  private final Tokens tokens;
  private final Contributions.Action solve;
  private final Consumer<InspectorReport.Place> show;
  private final InspectorColumn column;
  private final List<Registration> registrations;

  /// The selected structure, or null.
  private @Nullable Selected selected;

  /// Whether a bridge type is selected.
  private boolean type;

  private @Nullable SolvedFacts facts;
  private @Nullable KitFacts kit;
  private Registration kitRead = () -> {};
  private final SlotChoice slots;
  private boolean unfolded;

  /// What the design says of the selected structure.
  ///
  /// @param carries the element that it carries
  /// @param readable whether the element's block reads as far as its members
  /// @param state the state of its solved file, or null while Studio does not know it
  /// @param kit its kit as the design writes it
  /// @param gates the word that a lock writes for its gates
  /// @param dam the wall that a weir names as its dam
  /// @param slot the slot that fixtures write
  record Selected(
      String name,
      String kind,
      Optional<String> carries,
      boolean readable,
      Workspace.@Nullable SolveState state,
      Optional<String> kit,
      Optional<String> gates,
      Optional<String> dam,
      Optional<String> slot) {
    /// A selection whose design writes no slot.
    Selected(
        String name,
        String kind,
        Optional<String> carries,
        boolean readable,
        Workspace.SolveState state,
        Optional<String> kit,
        Optional<String> gates,
        Optional<String> dam) {
      this(name, kind, carries, readable, state, kit, gates, dam, Optional.empty());
    }

    /// A selection whose design names no dam.
    Selected(
        String name,
        String kind,
        Optional<String> carries,
        boolean readable,
        Workspace.SolveState state,
        Optional<String> kit,
        Optional<String> gates) {
      this(name, kind, carries, readable, state, kit, gates, Optional.empty());
    }

    /// A selection whose design says nothing of gates.
    Selected(
        String name,
        String kind,
        Optional<String> carries,
        boolean readable,
        Workspace.SolveState state,
        Optional<String> kit) {
      this(name, kind, carries, readable, state, kit, Optional.empty());
    }
  }

  StructureInspector(
      StudioContext context, Contributions.Action solve, Consumer<InspectorReport.Place> show) {
    this.context = context;
    this.solve = solve;
    this.show = show;
    tokens = context.tokens();
    slots = new SlotChoice(context, this::render);
    column = new InspectorColumn(tokens);
    column.setName("urban-infrastructure-structure");
    render();
    registrations =
        List.of(
            context.inspector(
                new Contributions.InspectorSection("structure-facts", "Structure", () -> column)),
            tokens.listen(this::render));
  }

  /// Shows a structure, or nothing for null.
  void follow(@Nullable Selected next) {
    if (Objects.equals(selected, next) && !type) {
      // The structure that fixtures carry may have changed with the design.
      slots.reread();
      return;
    }
    boolean same = next != null && selected != null && next.name().equals(selected.name());
    if (!same) unfolded = false;
    // The same name means that there are both.
    if (!same || !requireNonNull(next).kit().equals(requireNonNull(selected).kit())) kit = null;
    selected = next;
    type = false;
    readKit();
    slots.follow(Optional.ofNullable(next).flatMap(StructureInspector::slotted));
    render();
  }

  private static Optional<SlotChoice.Subject> slotted(Selected structure) {
    if (!structure.kind().equals("fixtures")) return Optional.empty();
    return structure
        .carries()
        .flatMap(host ->
            structure.slot().map(slot -> new SlotChoice.Subject(structure.name(), host, slot)));
  }

  /// Says how a selected bridge type is edited.
  void followType() {
    follow(null);
    type = true;
    render();
  }

  /// Takes what was read of the last solve of a structure, or null for none.
  void solved(@Nullable SolvedFacts next) {
    facts = next;
    // The kit may have changed since it was read.
    readKit();
    render();
  }

  private void readKit() {
    kitRead.close();
    kitRead = () -> {};
    if (selected == null || selected.kit().isEmpty()) return;
    String named = selected.kit().get();
    var files = context.siteFiles();
    kitRead =
        context
            .background()
            .submit(() -> KitFacts.read(files, named), this::landed, _ -> landed(null));
  }

  private void landed(@Nullable KitFacts next) {
    kit = next;
    render();
  }

  /// Draws the section again, as when a solve starts or ends.
  void render() {
    column.removeAll();
    if (selected != null) {
      InspectorReport report = report(selected);
      renderState(selected, report);
      slots.render(column);
      renderDetails(selected, report);
    } else if (type) {
      column.line(
          "A type is edited as text, in the text editor. A bridge that uses it needs solving after"
              + " a change.",
          "text-secondary");
    }
    column.setVisible(column.getComponentCount() > 0);
    column.revalidate();
    column.repaint();
  }

  private InspectorReport report(Selected structure) {
    SolvedFacts own = facts != null && facts.element().equals(structure.name()) ? facts : null;
    return InspectorReport.of(
        new InspectorReport.Subject(
            structure.kind(),
            structure.carries(),
            structure.readable(),
            structure.state(),
            own,
            kit,
            structure.gates(),
            structure.dam()));
  }

  private void renderState(Selected structure, InspectorReport report) {
    if (structure.state() == null) return;
    if (structure.state() == Workspace.SolveState.CURRENT) {
      column.line("Solved, and up to date.", "text-secondary");
      return;
    }
    String sentence =
        structure.state() == Workspace.SolveState.ABSENT
            ? "Not solved yet."
            : "Needs solving. " + report.changed().orElse("");
    var button = column.button(solve.title(), "Solve " + structure.name(), solve.run());
    Optional<String> unavailable = solve.unavailableReason().get();
    button.setEnabled(unavailable.isEmpty());
    button.setToolTipText(unavailable.orElse(solve.description()));
    column.line(sentence.strip(), "warning-text", button);
  }

  private void renderDetails(Selected structure, InspectorReport report) {
    boolean solved = facts != null && facts.element().equals(structure.name());
    if (solved && structure.state() == Workspace.SolveState.STALE) {
      column.line("From the last solve, before your changes.", "text-secondary");
    }
    boolean many = report.findings().size() > FOLD + 1;
    boolean cut = cut(report.findings());
    var shown = many && !unfolded ? report.findings().subList(0, FOLD) : report.findings();
    shown.forEach(this::renderFinding);
    // One link unfolds everything, and stands where the first of what it unfolds is.
    if (many || cut) renderFold();
    if (solved && report.findings().isEmpty() && structure.kind().equals("bridge")) {
      column.line("No support was moved or left out.", "text-primary");
    }
    report
        .result()
        .forEach(said -> column.line(unfolded ? said.whole() : said.text(), "text-secondary"));
    if (!many && !cut && cut(report.result())) renderFold();
  }

  /// A sentence of a finding, with Show where there is a place to look at.
  private void renderFinding(InspectorReport.Finding finding) {
    String sentence = unfolded ? finding.whole() : finding.text();
    finding
        .place()
        .ifPresentOrElse(
            place ->
                column.line(
                    sentence,
                    "text-primary",
                    column.link("Show", "Show: " + sentence, () -> show.accept(place))),
            () -> column.line(sentence, "text-primary"));
  }

  private static boolean cut(List<InspectorReport.Finding> sentences) {
    return sentences.stream().anyMatch(said -> !said.text().equals(said.whole()));
  }

  private void renderFold() {
    String title = unfolded ? "Show fewer" : "Show all";
    column.line(column.link(title, title, this::fold));
  }

  private void fold() {
    unfolded = !unfolded;
    render();
  }

  @Override
  public void close() {
    kitRead.close();
    kitRead = () -> {};
    slots.close();
    registrations.forEach(Registration::close);
  }
}
