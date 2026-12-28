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

/// What Studio draws of a solved tunnel and a solved conduit. The solved files are ones that the
/// solver wrote: a guarded tunnel with its portals at stations 5 and 55 and little over it from 28
/// to 32, and a sewer with shafts at 8 and 40, a junction at 30 and little over it from 16 to 20.
final class BoreDrawingTest {
  private static final String FILE = "bores.ae";
  private static final String TUNNEL =
      """
      tunnel arch {
        path = [[0, 64, 0], [60, 64, 0]]
        clear_width = 5
      }
      """;
  private static final String CONDUIT =
      """
      conduit arch {
        path = [[0, 64, 0], [60, 64, 0]]
      }
      """;
  private static final String THIN = "Mark station 30 in the profile, thin cover: 4 blocks";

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

  private void start(String design, String fixture) throws Exception {
    context = new FakeStudioContext("dark", Map.of(FILE, design, "settings.ae", ""));
    context.setBinaryFile(
        "data/solved/arch.solved", SolvedFiles.saved(SolvedFiles.payload(fixture)));
    onUi(() -> module.start(context));
    settle();
  }

  private void select(Workspace.SolveState state) throws Exception {
    var element = new Workspace.Element("arch", Optional.of(FILE), Map.of("solved", state));
    onUi(() -> context.select(new Workspace.Selected(List.of(element))));
    settle();
  }

  private void tunnel() throws Exception {
    start(TUNNEL, "aeui-v5-tunnel");
    select(Workspace.SolveState.CURRENT);
  }

  private List<String> overlays() throws Exception {
    return onUi(context::overlayIds);
  }

  private Viewport.Overlay overlay(String id) throws Exception {
    return onUi(() -> context.readOverlay(id));
  }

  private ProfileSnapshot profile() throws Exception {
    return onUi(() -> context.readProfile("structure"));
  }

  private List<String> legend(String id) throws Exception {
    return overlay(id).legend().stream().map(Viewport.LegendEntry::label).toList();
  }

  private static Stream<Viewport.Primitive> parts(Viewport.Overlay overlay) {
    return overlay.primitives().stream()
        .flatMap(primitive ->
            primitive instanceof Viewport.Pickable item
                ? item.parts().stream()
                : Stream.of(primitive));
  }

  private static List<String> texts(Viewport.Overlay overlay) {
    return parts(overlay)
        .filter(Viewport.Label.class::isInstance)
        .map(part -> ((Viewport.Label) part).text())
        .toList();
  }

  private static List<Viewport.Outline> outlines(Viewport.Overlay overlay) {
    return parts(overlay)
        .filter(Viewport.Outline.class::isInstance)
        .map(Viewport.Outline.class::cast)
        .toList();
  }

  private static List<String> colors(Viewport.Overlay overlay) {
    return parts(overlay)
        .map(part ->
            switch (part) {
              case Viewport.Line line -> line.colorToken();
              case Viewport.Outline outline -> outline.colorToken();
              case Viewport.Label label -> label.colorToken();
              default -> throw new AssertionError(part);
            })
        .distinct()
        .sorted()
        .toList();
  }

  private static List<String> thinItems(Viewport.Overlay overlay) {
    return overlay.primitives().stream()
        .filter(Viewport.Pickable.class::isInstance)
        .map(primitive -> ((Viewport.Pickable) primitive).description())
        .toList();
  }

  private static List<String> ids(ProfileSnapshot profile) {
    return profile.markers().stream().map(ProfileSource.Marker::id).toList();
  }

  @AfterEach
  void close() throws Exception {
    onUi(() -> {
      module.close();
      context.close();
    });
  }

  @Test
  void drawsTheLayersOfAGuardedTunnel() throws Exception {
    tunnel();

    assertEquals(List.of("faces", "openings", "cover", "protection"), overlays());
    assertEquals(14, overlay("faces").primitives().size());
    assertEquals(List.of("Opening"), texts(overlay("openings")));
    assertEquals(1, outlines(overlay("openings")).size());
    assertEquals(Viewport.LineStyle.SOLID, outlines(overlay("openings")).getFirst().style());
    assertEquals(List.of("Thin cover: 4 blocks"), texts(overlay("cover")));
    assertEquals(List.of(THIN), thinItems(overlay("cover")));
    assertEquals(List.of("Protection"), texts(overlay("protection")));
    assertEquals(1, outlines(overlay("protection")).size());
    assertEquals(Viewport.LineStyle.DASHED, outlines(overlay("protection")).getFirst().style());
    assertEquals(List.of("Earthwork opening"), legend("openings"));
    assertEquals(List.of("Cover", "Thin cover"), legend("cover"));
    assertEquals(List.of("Protection box"), legend("protection"));
    assertEquals(List.of("cad-role-2"), colors(overlay("openings")));
    assertEquals(List.of("cad-role-4", "cad-role-5"), colors(overlay("cover")));
    assertEquals(List.of("cad-protection"), colors(overlay("protection")));
  }

  @Test
  void showsTheProfileOfATunnelWithItsLiningCoverPortalsAndRibs() throws Exception {
    tunnel();

    ProfileSnapshot profile = profile();

    assertEquals(
        List.of("Lining", "Floor", "Ground", "Least cover"),
        profile.lines().stream().map(ProfileSource.Line::label).toList());
    assertEquals(
        List.of("Lining depth"), profile.bands().stream().map(ProfileSource.Band::label).toList());
    assertEquals(51, profile.lines().getFirst().points().getLast().distance());
    assertEquals(
        List.of(
            "cover:28",
            "portal:5",
            "portal:55",
            "rib:6",
            "rib:12",
            "rib:18",
            "rib:24",
            "rib:30",
            "rib:36",
            "rib:42",
            "rib:48",
            "rib:54"),
        ids(profile));
    ProfileSource.Marker thin = profile.markers().getFirst();
    assertEquals("Thin cover 30: 4 blocks", thin.label());
    assertEquals(ProfileSource.MarkerState.WARNING, thin.state());
    assertEquals(25.5, thin.distance());
    assertEquals(74, thin.low());
    assertEquals(78, thin.high());
    assertEquals("Portal 5", profile.markers().get(1).label());
    assertEquals(0.5, profile.markers().get(1).distance());
    assertEquals("Rib 6", profile.markers().get(3).label());
    assertEquals(OptionalDouble.empty(), profile.selectedAt());
  }

  @Test
  void marksTheStationOfThinCoverPickedIn3d() throws Exception {
    tunnel();

    onUi(() -> context.pickOverlayItem("cover", THIN));

    assertEquals(OptionalDouble.of(25.5), profile().selectedAt());
  }

  @Test
  void drawsAStaleTunnelAsStale() throws Exception {
    start(TUNNEL, "aeui-v5-tunnel");

    select(Workspace.SolveState.STALE);

    assertEquals(List.of("faces", "openings", "cover", "protection"), overlays());
    for (String layer : overlays()) {
      assertEquals(List.of("text-muted"), colors(overlay(layer)), layer);
    }
    assertEquals("Lining, last solve", profile().lines().getFirst().label());
  }

  @Test
  void showsTheShaftsAndTheJunctionOfAConduit() throws Exception {
    start(CONDUIT, "aeui-v5-conduit");
    select(Workspace.SolveState.CURRENT);

    assertEquals(List.of("openings", "cover"), overlays());
    assertEquals(4, outlines(overlay("openings")).size());
    assertEquals(List.of("Opening"), texts(overlay("openings")));
    assertEquals(
        List.of("Mark station 18 in the profile, thin cover: 3 blocks"),
        thinItems(overlay("cover")));
    ProfileSnapshot profile = profile();
    assertEquals(List.of("cover:16", "junction:30", "shaft:8", "shaft:40"), ids(profile));
    assertEquals("Junction 30", profile.markers().get(1).label());
    assertEquals("Shaft 8", profile.markers().get(2).label());
    assertEquals(8.5, profile.markers().get(2).distance());
  }

  @Test
  void seesIntoASolvedTunnelAndOpensItsProfile() throws Exception {
    tunnel();

    onUi(() -> context.runAction("see-into"));

    assertEquals(List.of("arch"), onUi(context::seeThroughRequests));
    assertEquals(1, (int) onUi(context::profileRequests));
  }

  @Test
  void stopsSeeingIntoATunnelThatIsNoLongerShown() throws Exception {
    tunnel();
    onUi(() -> context.runAction("see-into"));

    onUi(() -> context.select(new Workspace.Selected(List.of())));
    settle();

    assertEquals(List.of(), onUi(context::seeThroughRequests));
  }

  @Test
  void stopsSeeingIntoATunnelWhenTheModuleCloses() throws Exception {
    tunnel();
    onUi(() -> context.runAction("see-into"));

    onUi(module::close);

    assertEquals(List.of(), onUi(context::seeThroughRequests));
  }

  @Test
  void refreshesItsActionsWhenATunnelIsShown() throws Exception {
    context = new FakeStudioContext("dark", Map.of(FILE, TUNNEL, "settings.ae", ""));
    context.setBinaryFile(
        "data/solved/arch.solved", SolvedFiles.saved(SolvedFiles.payload("aeui-v5-tunnel")));
    var view = onUi(() -> new StructureView(context, _ -> {}));
    int refreshes = onUi(context::actionAvailabilityRefreshes);

    onUi(() -> view.follow("arch", Workspace.SolveState.CURRENT));
    settle();

    assertEquals(Optional.empty(), onUi(view::seeIntoUnavailable));
    assertEquals(refreshes + 1, (int) onUi(context::actionAvailabilityRefreshes));
    onUi(view::close);
  }

  @Test
  void offersToSeeIntoNothingWithoutASelectedBore() throws Exception {
    start(TUNNEL, "aeui-v5-tunnel");

    assertEquals(
        Optional.of("Select a solved tunnel or conduit."),
        onUi(() -> context.runAction("see-into")));
    assertEquals(List.of(), onUi(context::seeThroughRequests));
  }
}
