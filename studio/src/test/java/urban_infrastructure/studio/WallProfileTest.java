package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;
import org.assemblyengine.studio.api.ProfileSource;
import org.assemblyengine.studio.api.Viewport;
import org.assemblyengine.studio.api.Workspace;
import org.assemblyengine.studio.testkit.FakeStudioContext;
import org.assemblyengine.studio.testkit.ProfileSnapshot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/// What Studio draws of a solved wall. The solved file is one that the solver wrote: a retaining
/// wall from x 0 to 40 on ground at 40, with higher ground behind it that rises toward its far end.
final class WallProfileTest {
  private static final String FILE = "walls.ae";
  private static final String WALL =
      """
      wall arch {
        path = [[0, 40, 0], [40, 40, 0]]
        type = std_retaining
      }
      """;

  private FakeStudioContext context;
  private final UrbanInfrastructureStudio module = new UrbanInfrastructureStudio();

  private static <T> T onUi(Supplier<T> work) throws Exception {
    var result = new AtomicReference<T>();
    SwingUtilities.invokeAndWait(() -> result.set(work.get()));
    return result.get();
  }

  private static void onUi(Runnable work) throws Exception {
    SwingUtilities.invokeAndWait(work);
  }

  private void settle() throws Exception {
    for (int i = 0; i < 2; i++) {
      context.runBackgroundTasks();
      onUi(() -> {});
    }
  }

  private void shown(Workspace.SolveState state) throws Exception {
    context = new FakeStudioContext("dark", Map.of(FILE, WALL, "settings.ae", ""));
    context.setBinaryFile(
        "data/solved/arch.solved", SolvedFiles.saved(SolvedFiles.payload("aeui-v5-wall")));
    onUi(() -> module.start(context));
    settle();
    var element = new Workspace.Element("arch", Optional.of(FILE), Map.of("solved", state));
    onUi(() -> context.select(new Workspace.Selected(List.of(element))));
    settle();
  }

  private ProfileSnapshot profile() throws Exception {
    return onUi(() -> context.readProfile("structure"));
  }

  private static List<String> labels(ProfileSnapshot profile) {
    return profile.lines().stream().map(ProfileSource.Line::label).toList();
  }

  private static List<Double> heights(ProfileSnapshot profile, String label) {
    return profile.lines().stream()
        .filter(line -> line.label().equals(label))
        .flatMap(line -> line.points().stream())
        .map(ProfileSource.Point::height)
        .distinct()
        .toList();
  }

  @AfterEach
  void close() throws Exception {
    onUi(() -> {
      module.close();
      context.close();
    });
  }

  @Test
  void showsTheTopTheFootingAndTheGroundAtBothSides() throws Exception {
    shown(Workspace.SolveState.CURRENT);

    ProfileSnapshot profile = profile();

    assertEquals(List.of("Wall", "Footing", "Ground in front", "Ground behind"), labels(profile));
    assertEquals(
        List.of("Wall depth"), profile.bands().stream().map(ProfileSource.Band::label).toList());
    assertEquals(41, profile.lines().getFirst().points().getLast().distance());
    assertEquals(List.of(), profile.markers());
  }

  @Test
  void drawsOnlyTheFacesOfAWallAsAnOverlay() throws Exception {
    shown(Workspace.SolveState.CURRENT);

    assertEquals(List.of("faces"), onUi(context::overlayIds));
    Viewport.Overlay faces = onUi(() -> context.readOverlay("faces"));
    assertEquals(
        List.of("Earthwork face"),
        faces.legend().stream().map(Viewport.LegendEntry::label).toList());
  }

  @Test
  void offersToSeeIntoNoWall() throws Exception {
    shown(Workspace.SolveState.CURRENT);

    assertEquals(
        Optional.of("Select a solved tunnel or conduit."),
        onUi(() -> context.actionUnavailableReason("see-into")));
  }

  @Test
  void keepsTheProfileOfAStaleWallAndSaysThatItIsOfTheLastSolve() throws Exception {
    shown(Workspace.SolveState.STALE);

    ProfileSnapshot profile = profile();

    assertEquals("Wall, last solve", labels(profile).getFirst());
    assertEquals(
        List.of("text-muted"),
        profile.lines().stream().map(ProfileSource.Line::colorToken).distinct().toList());
  }
}
