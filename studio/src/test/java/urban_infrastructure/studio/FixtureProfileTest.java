package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javax.swing.SwingUtilities;
import org.assemblyengine.studio.api.ProfileSource;
import org.assemblyengine.studio.api.Viewport;
import org.assemblyengine.studio.api.Workspace;
import org.assemblyengine.studio.testkit.FakeStudioContext;
import org.assemblyengine.studio.testkit.ProfileSnapshot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/// What Studio draws of solved fixtures. The solved file is one that the solver wrote: three parts
/// of six blocks, 12 stations apart along x, over ground at Y 40.
final class FixtureProfileTest {
  private static final String FILE = "lamps.ae";
  private static final String DESIGNS =
      """
      fixtures lamps {
        path = [[0, 40, 0], [24, 40, 0]]
        every = 12
        part = mast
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
    context = new FakeStudioContext("dark", Map.of(FILE, DESIGNS, "settings.ae", ""));
    context.setBinaryFile(
        "data/solved/lamps.solved", SolvedFiles.saved(SolvedFiles.payload("aeui-v5-fixtures")));
    onUi(() -> module.start(context));
    settle();
    var element = new Workspace.Element("lamps", Optional.of(FILE), Map.of("solved", state));
    onUi(() -> context.select(new Workspace.Selected(List.of(element))));
    settle();
  }

  private ProfileSnapshot profile() throws Exception {
    return onUi(() -> context.readProfile("structure"));
  }

  private Viewport.Overlay overlay() throws Exception {
    return onUi(() -> context.readOverlay("fixture-places"));
  }

  private static List<Viewport.Line> lines(Viewport.Overlay overlay) {
    return overlay.primitives().stream()
        .flatMap(primitive ->
            primitive instanceof Viewport.Pickable item
                ? item.parts().stream()
                : Stream.of(primitive))
        .map(Viewport.Line.class::cast)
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
  void marksWhereEachPartStandsInTheProfile() throws Exception {
    shown(Workspace.SolveState.CURRENT);

    ProfileSnapshot profile = profile();

    assertEquals(
        List.of("Fixture 0", "Fixture 12", "Fixture 24"),
        profile.markers().stream().map(ProfileSource.Marker::label).toList());
    assertEquals(
        List.of(0.5, 12.5, 24.5),
        profile.markers().stream().map(ProfileSource.Marker::distance).toList());
    assertEquals(41, profile.markers().getFirst().low());
    assertEquals(47, profile.markers().getFirst().high());
  }

  @Test
  void drawsADiamondAroundEachPartAsAnOverlay() throws Exception {
    shown(Workspace.SolveState.CURRENT);

    Viewport.Overlay drawn = overlay();

    assertEquals(List.of("fixture-places"), onUi(context::overlayIds));
    assertEquals(
        List.of("Fixture"), drawn.legend().stream().map(Viewport.LegendEntry::label).toList());
    assertEquals(3, drawn.primitives().size());
    assertEquals(36, lines(drawn).size());
    assertEquals(new Workspace.Point(0.5, 41, 0.5), lines(drawn).getFirst().from());
    assertEquals(new Workspace.Point(12.5, 47, 0.5), lines(drawn).get(23).to());
    assertEquals(
        List.of("cad-role-1"),
        lines(drawn).stream().map(Viewport.Line::colorToken).distinct().toList());
  }

  @Test
  void marksTheStationOfAPartThatIsPickedIn3d() throws Exception {
    shown(Workspace.SolveState.CURRENT);
    String second = ((Viewport.Pickable) overlay().primitives().get(1)).description();

    onUi(() -> context.pickOverlayItem("fixture-places", second));

    assertEquals("Mark station 12 in the profile, fixture", second);
    assertEquals(OptionalDouble.of(12.5), profile().selectedAt());
  }

  @Test
  void drawsTheFixturesOfAStaleSolveMuted() throws Exception {
    shown(Workspace.SolveState.STALE);

    assertEquals(
        List.of("text-muted"),
        lines(overlay()).stream().map(Viewport.Line::colorToken).distinct().toList());
  }
}
