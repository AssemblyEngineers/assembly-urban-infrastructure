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

/// What Studio draws of a solved culvert, lock and weir. The solved files are ones that the solver
/// wrote: each along x, between a channel at Y 64 or 63 and what lies past it.
final class WaterProfileTest {
  private static final String FILE = "water.ae";
  private static final String DESIGNS =
      """
      culvert pipe {
        path = [[0, 63, 0], [10, 63, 0]]
      }
      lock step {
        path = [[0, 64, 0], [10, 64, 0]]
        upper = head_water
        lower = tail_water
      }
      weir spill {
        path = [[0, 64, 0], [6, 64, 0]]
        upper = head_water
        lower = tail_water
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

  private void shown(String name, String kind, Workspace.SolveState state) throws Exception {
    context = new FakeStudioContext("dark", Map.of(FILE, DESIGNS, "settings.ae", ""));
    context.setBinaryFile(
        "data/solved/" + name + ".solved",
        SolvedFiles.saved(SolvedFiles.payload("aeui-v5-" + kind)));
    onUi(() -> module.start(context));
    settle();
    var element = new Workspace.Element(name, Optional.of(FILE), Map.of("solved", state));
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

  private static double reach(ProfileSnapshot profile, String label) {
    return profile.lines().stream()
        .filter(line -> line.label().equals(label))
        .flatMap(line -> line.points().stream())
        .mapToDouble(ProfileSource.Point::distance)
        .max()
        .orElseThrow();
  }

  @AfterEach
  void close() throws Exception {
    onUi(() -> {
      module.close();
      context.close();
    });
  }

  @Test
  void showsTheFloorOfACulvertAndTheWaterThroughIt() throws Exception {
    shown("pipe", "culvert", Workspace.SolveState.CURRENT);

    ProfileSnapshot profile = profile();

    assertEquals(List.of("Invert", "Water"), labels(profile));
    assertEquals(List.of(62.0), heights(profile, "Invert"));
    assertEquals(List.of(64.0), heights(profile, "Water"));
    assertEquals(11, reach(profile, "Water"));
    assertEquals(List.of(), profile.markers());
  }

  @Test
  void showsTheSillsOfALockAndItsTwoWaters() throws Exception {
    shown("step", "lock", Workspace.SolveState.CURRENT);

    ProfileSnapshot profile = profile();

    assertEquals(List.of("Invert", "Water"), labels(profile));
    assertEquals(List.of(63.0, 59.0), heights(profile, "Invert"));
    assertEquals(List.of(65.0, 61.0), heights(profile, "Water"));
    assertEquals(11, reach(profile, "Water"));
  }

  @Test
  void showsTheSillOfAWeirOnlyWhereItLaidOne() throws Exception {
    shown("spill", "weir", Workspace.SolveState.CURRENT);

    ProfileSnapshot profile = profile();

    assertEquals(List.of("Invert", "Water"), labels(profile));
    assertEquals(1, reach(profile, "Invert"));
    assertEquals(List.of(65.0, 61.0), heights(profile, "Water"));
    assertEquals(7, reach(profile, "Water"));
  }

  private List<String> legend(String overlay) throws Exception {
    Viewport.Overlay drawn = onUi(() -> context.readOverlay(overlay));
    return drawn.legend().stream().map(Viewport.LegendEntry::label).toList();
  }

  @Test
  void drawsTheFacesAndOpeningsOfACulvertAsOverlays() throws Exception {
    shown("pipe", "culvert", Workspace.SolveState.CURRENT);

    assertEquals(List.of("faces", "openings"), onUi(context::overlayIds));
    assertEquals(List.of("Earthwork face"), legend("faces"));
    assertEquals(List.of("Earthwork opening"), legend("openings"));
  }

  @Test
  void drawsOnlyTheFacesOfALockAsAnOverlay() throws Exception {
    shown("step", "lock", Workspace.SolveState.CURRENT);

    assertEquals(List.of("faces"), onUi(context::overlayIds));
  }

  @Test
  void drawsOnlyTheFacesOfAWeirAsAnOverlay() throws Exception {
    shown("spill", "weir", Workspace.SolveState.CURRENT);

    assertEquals(List.of("faces"), onUi(context::overlayIds));
  }

  @Test
  void saysThatTheFloorOfAStaleCulvertIsOfTheLastSolve() throws Exception {
    shown("pipe", "culvert", Workspace.SolveState.STALE);

    ProfileSnapshot profile = profile();

    assertEquals("Invert, last solve", labels(profile).getFirst());
    assertEquals(
        List.of("text-muted"),
        profile.lines().stream().map(ProfileSource.Line::colorToken).distinct().toList());
  }
}
