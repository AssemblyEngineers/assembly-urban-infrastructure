package urban_infrastructure.studio;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.assemblyengine.studio.api.Contributions;
import org.assemblyengine.studio.api.Registration;
import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.api.StudioModule;
import org.assemblyengine.studio.api.Viewport;
import org.assemblyengine.studio.api.Workspace;

/// The entry Studio loads for each open site. It offers the drawing tools of the structures, kits
/// and sections, and solves, and draws the last solve of the selected structure. Only the host
/// accepts edits to the site.
public final class UrbanInfrastructureStudio implements StudioModule {
  private static final Set<String> KINDS =
      StructureTool.ALL.stream().map(StructureTool::kind).collect(Collectors.toUnmodifiableSet());

  private static final String BROKEN_TEXT = "Fix the design text above this element first.";
  private static final String UNREAD_FILE = "The design file of this element could not be read.";
  private static final String READING = "Reading the selected element.";

  /// The member of every kind here that names its kit.
  private static final String KIT = "kit";

  /// What this module has registered, the latest first, which is the order it is released in.
  private final Deque<Registration> registrations = new ArrayDeque<>();

  private StudioContext context;
  private StructureSolves solves;
  private StructureView view;
  private TypePictures pictures;

  /// The one selected structure as last read, or null.
  private SelectedStructure selected;

  /// Whether the first read of a newly selected element is still out.
  private boolean reading;

  /// The name of the element whose last read landed, or null when no element is selected.
  private String landed;

  /// Why the selected element's block could not be read, or null.
  private String unread;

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
    solves = new StructureSolves(context.jobs(), context::refreshActionAvailability);
    keep(solves);
    view = new StructureView(context);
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
    keep(context.siteFiles().listenDesignChanges(() -> read(context.selection().current())));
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

  /// The items that draw nothing: kits, sections and solves.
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
        kit(
            "new-section",
            "Section",
            "Add a section to the selected structure's kit. With none selected, to the open kit.",
            "section",
            "kit.new-section",
            "kit.new-section"),
        action(
            "solve",
            "Solve",
            "Propose the blocks of the selected structure. Review them before accepting.",
            "solve",
            this::solveUnavailable,
            () -> solves.start(selected.kind(), selected.name())),
        action(
            "solve-stale",
            "Solve stale",
            "Solve everything that is out of date. Review the results before accepting them.",
            "stale",
            Optional::empty,
            () -> context.jobs().solveOutOfDate()));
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
    var kit = selectedKit();
    if (kit.isEmpty()) {
      return Optional.of("Studio can't say which kit " + selected.name() + " uses.");
    }
    return context.hostActionUnavailableReason(onSelected, kit.get());
  }

  private void runKit(String onSelected, String otherwise) {
    if (selected == null) {
      context.runHostAction(otherwise);
    } else {
      selectedKit().ifPresent(kit -> context.runHostAction(onSelected, kit));
    }
  }

  private Optional<String> selectedKit() {
    return context.selection().dataFile(selected.name(), KIT);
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

  private Optional<String> solveUnavailable() {
    if (solves.running()) {
      return Optional.of("Wait for the current solve to finish.");
    }
    if (reading) {
      return Optional.of(READING);
    }
    if (unread != null) {
      return Optional.of(unread);
    }
    return selected == null ? Optional.of("Select a structure to solve.") : Optional.empty();
  }

  /// Reads the one selected element's block again, off the event thread. What was read of the same
  /// element stands until the new read lands.
  private void read(Workspace.Selected selection) {
    read.close();
    var elements = selection.elements();
    var element = elements.size() == 1 ? elements.getFirst() : null;
    var file = element == null ? Optional.<String>empty() : element.file();
    if (file.isEmpty()) {
      show(null, null, null);
      view.follow(null, null);
      return;
    }
    String name = element.id();
    if (selected != null && !selected.name().equals(name)) {
      selected = null;
      landed = null;
    }
    view.keepOnly(name);
    reading = !name.equals(landed);
    context.refreshActionAvailability();
    var files = context.siteFiles();
    read =
        context
            .background()
            .submit(
                () -> SelectedStructure.find(files.readDesignText(file.get()), name, KINDS),
                found -> {
                  show(name, found.structure(), found.read() ? null : BROKEN_TEXT);
                  if (found.read()) {
                    view.follow(
                        found.structure() == null ? null : name, element.solved().get("solved"));
                  } else {
                    view.keepStale(name);
                  }
                },
                failure -> {
                  show(name, null, UNREAD_FILE);
                  view.follow(null, null);
                });
  }

  private void show(String name, SelectedStructure structure, String problem) {
    landed = name;
    selected = structure;
    unread = problem;
    reading = false;
    context.refreshActionAvailability();
  }

  @Override
  public void close() {
    read.close();
    read = () -> {};
    while (!registrations.isEmpty()) {
      registrations.pop().close();
    }
    view = null;
    pictures = null;
    selected = null;
    reading = false;
    landed = null;
    unread = null;
  }
}
