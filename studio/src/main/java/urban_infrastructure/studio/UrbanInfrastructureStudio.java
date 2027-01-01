package urban_infrastructure.studio;

import static java.util.Objects.requireNonNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.assemblyengine.studio.api.Contributions;
import org.assemblyengine.studio.api.Registration;
import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.api.StudioModule;
import org.assemblyengine.studio.api.Viewport;
import org.assemblyengine.studio.api.Workspace;
import org.jspecify.annotations.Nullable;

/// The entry Studio loads for each open world. It offers the drawing tools of the structures, kits
/// and sections, Copy style and solves, and draws the last solve of the selected structure. Only
/// the host accepts edits to the world.
public final class UrbanInfrastructureStudio implements StudioModule {
  private static final Set<String> KINDS =
      StructureTool.ALL.stream().map(StructureTool::kind).collect(Collectors.toUnmodifiableSet());

  /// The kind of a type that a bridge picks, which the Inspector says something of.
  private static final String TYPE = "bridge_type";

  /// What the selected element's block is looked for among.
  private static final Set<String> READ =
      Stream.concat(KINDS.stream(), Stream.of(TYPE)).collect(Collectors.toUnmodifiableSet());

  private static final String BROKEN_TEXT = "Fix the design text above this element first.";
  private static final String UNREAD_FILE = "The design file of this element could not be read.";
  private static final String READING = "Reading the selected element.";

  /// The member of every kind here that names its kit.
  private static final String KIT = "kit";

  private static final String COPY_STYLE = "copy-style";

  /// The id of the action that solves, which the solve status names for Studio's run widget.
  private static final String SOLVE = "solve";

  /// The solve state that the selection has of a structure.
  private static final String SOLVED = "solved";

  /// What this module has registered, the latest first, which is the order it is released in.
  private final Deque<Registration> registrations = new ArrayDeque<>();

  // start() sets these six before Studio can reach anything that reads them.
  @SuppressWarnings("NullAway.Init")
  private StudioContext context;

  @SuppressWarnings("NullAway.Init")
  private StructureSolves solves;

  @SuppressWarnings("NullAway.Init")
  private StyleSurvey styles;

  @SuppressWarnings("NullAway.Init")
  private StructureView view;

  @SuppressWarnings("NullAway.Init")
  private StructureInspector inspector;

  @SuppressWarnings("NullAway.Init")
  private TypePictures pictures;

  /// The one selected structure as last read, or null.
  private @Nullable SelectedStructure selected;

  /// The state of its saved solve, or null while Studio has not said it. Studio takes the state
  /// back while it checks a changed design, so what it last said of the same element stands until
  /// then.
  private Workspace.@Nullable SolveState saved;

  /// Whether the first read of a newly selected element is still out.
  private boolean reading;

  /// The name of the element whose last read landed, or null when no element is selected.
  private @Nullable String landed;

  /// Why the selected element's block could not be read, or null.
  private @Nullable String unread;

  private Registration read = () -> {};

  @Override
  public void start(StudioContext supplied) {
    context = supplied;
    try {
      register();
      read(context.selection().current());
      pictures.refresh();
    } catch (RuntimeException | Error failure) {
      try {
        close();
      } catch (RuntimeException | Error cleanup) {
        failure.addSuppressed(cleanup);
      }
      throw failure;
    }
  }

  private void register() {
    solves = new StructureSolves(context.jobs(), this::solvesChanged);
    keep(solves);
    styles = new StyleSurvey(context, this::solvesChanged, this::jobRunning);
    keep(styles);
    // The Inspector's "Show" marks and frames what the view draws, and the view tells it what it
    // read, so each is reached through this module.
    inspector =
        new StructureInspector(
            context, solve(), place -> view.picked(place.station(), Optional.of(place.point())));
    keep(inspector);
    view = new StructureView(context, inspector::solved);
    keep(view);
    pictures = new TypePictures(context);
    keep(pictures);
    var toolbar = new ArrayList<String>();
    for (var tool : StructureTool.ALL) {
      keep(context.tool(drawing(tool)));
      toolbar.add(tool.id());
    }
    for (var action : actions()) {
      keep(context.action(action));
      toolbar.add(action.id());
    }
    keep(
        context.toolbar(
            new Contributions.ToolbarGroup("structures", "Urban Infrastructure", toolbar)));
    keep(context.selection().listen(this::read));
    keep(context.siteFiles().listenDesignChanges(this::designChanged));
  }

  private void designChanged() {
    read(context.selection().current());
    pictures.refresh();
    styles.designChanged();
  }

  private void solvesChanged() {
    publish();
    inspector.render();
  }

  /// Tells Studio how the solve of the selected structure stands, or takes that back, and then has
  /// it ask the actions again. Studio refines the standing with what the Engine says.
  private void publish() {
    context.publishSolveStatus(solveStatus());
    context.refreshActionAvailability();
  }

  private Optional<Contributions.SolveStatus> solveStatus() {
    if (selected == null) return Optional.empty();
    String name = selected.name();
    return solves
        .standing(name, saved)
        .map(standing ->
            new Contributions.SolveStatus(
                name, standing, Optional.of(SOLVE), Optional.empty(), Optional.empty()));
  }

  private void keep(Registration registration) {
    registrations.push(registration);
  }

  /// Registering a tool also registers its action, which the palette lists.
  private Viewport.Tool drawing(StructureTool tool) {
    return new Viewport.Tool(
        tool.id(),
        tool.title(),
        tool.description(),
        tool.icon(),
        tool.workerTool(),
        tool.id(),
        Optional::empty,
        true);
  }

  /// The items that draw nothing: kits, Copy style, sections and solves.
  private List<Contributions.Action> actions() {
    // Studio sets an id that ends in `.section` apart, with the commands that cut a view.
    return List.of(
        kit(
            "new-kit",
            "Kit",
            "Open the kit of the selected structure. With none selected, create a kit.",
            "block-pack",
            "kit.open",
            "kit.new"),
        action(
            COPY_STYLE,
            "Copy style",
            "Copy a bridge that is built in the world into a kit and a type. Only bridges are read"
                + " so far, and the survey guesses the kind.",
            "copy",
            this::styleUnavailable,
            () -> styles.ask()),
        kit(
            "new-section",
            "Section",
            "Add a section to the selected structure's kit. With none selected, to the open kit.",
            "section",
            "kit.new-section",
            "kit.new-section"),
        solve(),
        action(
            "solve-stale",
            "Solve stale",
            "Solve everything that is out of date. Review the results before accepting them.",
            "stale",
            Optional::empty,
            () -> context.jobs().solveOutOfDate()),
        action(
            "see-into",
            "See into tunnel",
            "Open the profile of the selected tunnel or conduit and see through the ground to it.",
            "section",
            () -> view.seeIntoUnavailable(),
            () -> view.seeInto()));
  }

  /// The toolbar's Solve, which the Inspector's button runs too.
  private Contributions.Action solve() {
    return action(
        SOLVE,
        "Solve",
        "Propose the blocks of the selected structure. Review them before accepting.",
        "solve",
        this::solveUnavailable,
        () -> {
          // Studio runs an action only while nothing says why it is unavailable.
          var structure = requireNonNull(selected);
          solves.start(structure.kind(), structure.name(), saved);
        });
  }

  /// An item that runs one of Studio's kit commands: `onSelected` on the kit of the selected
  /// structure, or `otherwise` when no structure is selected.
  private Contributions.Action kit(
      String id,
      String title,
      String description,
      String icon,
      String onSelected,
      String otherwise) {
    return action(
        id,
        title,
        description,
        icon,
        () -> kitUnavailable(onSelected, otherwise),
        () -> runKit(onSelected, otherwise));
  }

  private Optional<String> kitUnavailable(String onSelected, String otherwise) {
    if (reading) {
      return Optional.of(READING);
    }
    if (unread != null) {
      return Optional.of(unread);
    }
    if (selected == null) {
      return context.hostActionUnavailableReason(otherwise);
    }
    var kit = selectedKit(selected);
    if (kit.isEmpty()) {
      return Optional.of("Studio can't say which kit " + selected.name() + " uses.");
    }
    return context.hostActionUnavailableReason(onSelected, kit.get());
  }

  private void runKit(String onSelected, String otherwise) {
    if (selected == null) {
      context.runHostAction(otherwise);
    } else {
      selectedKit(selected).ifPresent(kit -> context.runHostAction(onSelected, kit));
    }
  }

  private Optional<String> selectedKit(SelectedStructure structure) {
    return context.selection().dataFile(structure.name(), KIT);
  }

  private static Contributions.Action action(
      String id,
      String title,
      String description,
      String icon,
      Supplier<Optional<String>> unavailable,
      Runnable run) {
    return new Contributions.Action(
        id, title, description, Optional.of(icon), Optional.empty(), unavailable, run);
  }

  /// Studio runs one job of an extension at a time.
  private Optional<String> jobRunning() {
    if (solves.running()) {
      return Optional.of("Wait for the current solve to finish.");
    }
    return styles.running()
        ? Optional.of("Wait for the current survey to finish.")
        : Optional.empty();
  }

  /// A proposed style is decided on before the next one is asked for, so that the offer that
  /// follows it takes the place of no question that is being filled in.
  private Optional<String> styleUnavailable() {
    return jobRunning()
        .or(() ->
            styles.undecided()
                ? Optional.of("Accept or reject the proposed style first.")
                : Optional.empty());
  }

  private Optional<String> solveUnavailable() {
    var job = jobRunning();
    if (job.isPresent()) {
      return job;
    }
    if (reading) {
      return Optional.of(READING);
    }
    if (unread != null) {
      return Optional.of(unread);
    }
    return selected == null ? Optional.of("Select a structure to solve.") : Optional.empty();
  }

  /// What the selected element's block says, as far as the module shows it.
  private record Block(SelectedStructure.Found found, Optional<DesignText.Element> members) {
    Optional<String> carries() {
      return members.flatMap(element -> element.fields().word("carries"));
    }

    Optional<String> gates() {
      return members.flatMap(element -> element.fields().word("gates"));
    }

    Optional<String> dam() {
      return members.flatMap(element -> element.fields().word("dam"));
    }

    Optional<String> slot() {
      return members.flatMap(element -> element.fields().word("slot"));
    }
  }

  private static Block block(String text, String name) {
    var found = SelectedStructure.find(text, name, READ);
    var members =
        Optional.ofNullable(found.structure())
            .flatMap(structure -> DesignText.element(text, structure.kind(), name));
    return new Block(found, members);
  }

  /// Reads the one selected element's block again, off the event thread. What was read of the same
  /// element stands until the new read lands.
  private void read(Workspace.Selected selection) {
    read.close();
    var elements = selection.elements();
    var element = elements.size() == 1 ? elements.getFirst() : null;
    var file = element == null ? Optional.<String>empty() : element.file();
    if (element == null || file.isEmpty()) {
      show(null, null, null);
      showNothing();
      return;
    }
    String name = element.id();
    if (selected != null && !selected.name().equals(name)) {
      selected = null;
      landed = null;
    }
    view.keepOnly(name);
    reading = !name.equals(landed);
    if (reading) saved = null;
    publish();
    var files = context.siteFiles();
    read =
        context
            .background()
            .submit(
                () -> block(files.readDesignText(file.get()), name),
                block -> land(element, block),
                failure -> {
                  show(name, null, UNREAD_FILE);
                  showNothing();
                });
  }

  private void land(Workspace.Element element, Block block) {
    var found = block.found();
    String name = element.id();
    var structure = found.structure();
    boolean type = structure != null && structure.kind().equals(TYPE);
    if (type) structure = null;
    var state = element.solved().get(SOLVED);
    if (state != null) saved = state;
    show(name, structure, found.read() ? null : BROKEN_TEXT);
    if (!found.read()) {
      inspector.follow(null);
      view.keepStale(name);
    } else if (structure == null) {
      showNothing();
      if (type) inspector.followType();
    } else {
      inspector.follow(
          new StructureInspector.Selected(
              name,
              structure.kind(),
              block.carries(),
              block.members().isPresent(),
              state,
              context.selection().dataFile(name, KIT),
              block.gates(),
              block.dam(),
              block.slot()));
      view.follow(name, state);
    }
  }

  private void showNothing() {
    inspector.follow(null);
    view.follow(null, null);
  }

  private void show(
      @Nullable String name, @Nullable SelectedStructure structure, @Nullable String problem) {
    landed = name;
    selected = structure;
    unread = problem;
    reading = false;
    publish();
  }

  @Override
  public void close() {
    read.close();
    read = () -> {};
    while (!registrations.isEmpty()) {
      registrations.pop().close();
    }
    selected = null;
    saved = null;
    reading = false;
    landed = null;
    unread = null;
  }
}
