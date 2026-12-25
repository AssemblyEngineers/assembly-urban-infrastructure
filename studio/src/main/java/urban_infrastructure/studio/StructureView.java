package urban_infrastructure.studio;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.assemblyengine.studio.api.Registration;
import org.assemblyengine.studio.api.SiteFiles;
import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.api.Viewport;
import org.assemblyengine.studio.api.Workspace;

/// Draws the last solve of the selected structure: its layers over the views and its profile, or
/// says why it cannot. Used on the event thread.
final class StructureView implements Registration {
  /// The most that is read of a solved file. Its drawing takes little of it. Around the solution
  /// the Engine's envelope lists every world cell that the solve read, about 47 bytes a cell, and
  /// has no limit of its own, so a long or high bridge makes a large file.
  private static final int MAX_BYTES = 512 << 20;

  private static final String UNREAD =
      DrawingFile.CANNOT + "could not be read, or is larger than 512 MiB.";

  private final StudioContext context;
  private final StructureProfile profile = new StructureProfile();
  private final SolveNotice notice;
  private final Registration feed;

  /// The overlays of the structure shown.
  private final List<Registration> layers = new ArrayList<>();

  /// The element that what is shown or said is of, or null.
  private String followed;

  private ShownStructure shown;
  private Registration read = () -> {};

  StructureView(StudioContext context) {
    this.context = context;
    notice = new SolveNotice(context);
    feed = context.profile("structure", profile);
  }

  /// What a read of a solved file found: a structure to draw, a sentence that says why there is
  /// none, or neither for one with nothing to draw.
  private record Loaded(ShownStructure structure, String sentence) {
    static Loaded none(String sentence) {
      return new Loaded(null, sentence);
    }
  }

  /// Reads the solve of another structure, or of the same one again. What is drawn of the same one
  /// stands until the new read lands.
  ///
  /// @param element the selected structure, or null
  /// @param state the state of its solved file, or null
  void follow(String element, Workspace.SolveState state) {
    read.close();
    read = () -> {};
    if (element == null || state == null || state == Workspace.SolveState.ABSENT) {
      clear();
      return;
    }
    keepOnly(element);
    followed = element;
    // The Engine cannot read an invalid result, so it is read only for the reason.
    boolean drawable = state != Workspace.SolveState.INVALID;
    boolean stale = state == Workspace.SolveState.STALE;
    SiteFiles files = context.siteFiles();
    read =
        context
            .background()
            .submit(
                () -> load(files, element, stale),
                loaded -> land(drawable, loaded),
                _ -> land(drawable, Loaded.none(UNREAD)));
  }

  /// Takes away at once what is drawn or said of any other element than this one.
  void keepOnly(String element) {
    if (!element.equals(followed)) {
      read.close();
      read = () -> {};
      clear();
    }
  }

  /// Keeps the last drawing of an element as one of an earlier design, while its block cannot be
  /// read, and draws nothing where there was none.
  void keepStale(String element) {
    boolean drawn = shown != null && shown.name().equals(element);
    follow(drawn ? element : null, Workspace.SolveState.STALE);
  }

  private void clear() {
    followed = null;
    show(null);
    notice.say("");
  }

  private void land(boolean drawable, Loaded loaded) {
    show(drawable ? loaded.structure() : null);
    notice.say(loaded.sentence());
  }

  private static Loaded load(SiteFiles files, String element, boolean stale) throws Exception {
    byte[] solved = files.readBytes("data/solved/" + element + ".solved", MAX_BYTES);
    Optional<Drawing> drawing;
    try {
      drawing = DrawingFile.read(solved);
    } catch (DrawingFile.Unreadable unreadable) {
      return Loaded.none(unreadable.getMessage());
    }
    if (drawing.isEmpty()) return Loaded.none("");
    ClearHeights heights;
    try {
      heights = ClearHeights.read(files);
    } catch (Exception unread) {
      // The solve's own clear heights still tell what was short when it ran.
      heights = ClearHeights.UNWRITTEN;
    }
    return new Loaded(new ShownStructure(element, drawing.get(), stale, heights), "");
  }

  /// Replacing an overlay is what tells Studio to draw it again. Studio keeps a layer switched off
  /// by its id.
  private void show(ShownStructure next) {
    if (Objects.equals(shown, next)) return;
    removeLayers();
    profile.show(next);
    shown = next;
    if (next == null) return;

    boolean captioned = false;
    for (StructureLayers.Layer layer : StructureLayers.ALL) {
      Viewport.Overlay drawn = layer.draw().apply(next, this::picked);
      if (drawn.primitives().isEmpty()) continue;
      if (next.stale() && !captioned) {
        drawn =
            new Viewport.Overlay(
                drawn.primitives(), drawn.legend(), "Last solve, before your changes");
        captioned = true;
      }
      Viewport.Overlay snapshot = drawn;
      layers.add(context.overlay(layer.id(), () -> snapshot));
    }
  }

  private void picked(int station, Optional<Workspace.Point> visit) {
    profile.select(station);
    visit.ifPresent(this::lookAt);
  }

  /// Moves the camera to look at a place from the direction and distance it looks from now.
  private void lookAt(Workspace.Point target) {
    Workspace.CameraPlace now = context.camera().current();
    var eye =
        new Workspace.Point(
            target.x() + now.eye().x() - now.target().x(),
            target.y() + now.eye().y() - now.target().y(),
            target.z() + now.eye().z() - now.target().z());
    context.camera().requestMove(new Workspace.CameraPlace(eye, target));
  }

  private void removeLayers() {
    layers.forEach(Registration::close);
    layers.clear();
  }

  @Override
  public void close() {
    read.close();
    read = () -> {};
    removeLayers();
    feed.close();
    notice.close();
  }
}
