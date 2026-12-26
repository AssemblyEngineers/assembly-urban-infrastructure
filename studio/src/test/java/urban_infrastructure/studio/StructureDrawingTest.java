package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.assemblyengine.studio.api.Contributions;
import org.assemblyengine.studio.api.Jobs;
import org.assemblyengine.studio.api.ProfileSource;
import org.assemblyengine.studio.api.SiteFiles;
import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.api.Viewport;
import org.assemblyengine.studio.api.Workspace;
import org.assemblyengine.studio.testkit.FakeStudioContext;
import org.assemblyengine.studio.testkit.ProfileSnapshot;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// What Studio draws of a solved bridge. The solved file is one that the solver wrote, of a bridge
/// of 41 stations over a road and water, with a support left out, two moved and one in its place.
final class StructureDrawingTest {
  private static final String FILE = "crossings.ae";
  private static final String SOLVED = "data/solved/arch.solved";
  private static final String DESIGN =
      """
      bridge arch {
        path = [[0, 64, 0], [40, 64, 0]]
        width = 3
      }
      road road {
        line = [[24, 56, -30], [24, 56, 30]]
      }
      """;
  private static final String RAISED = "settings urban_infrastructure { clear_over_road = 8 }\n";

  private final FakeStudioContext context =
      new FakeStudioContext(
          "dark",
          Map.of(FILE, DESIGN, "settings.ae", "", ".backup/settings.ae", "", "data/copy.ae", ""));
  private final UrbanInfrastructureStudio module = new UrbanInfrastructureStudio();

  /// What the module put in the Inspector, as Studio mounts it.
  private JTextArea notice;

  /// Whether the site's solved files, or its design files, fail to be read.
  private boolean solvedUnread;

  private boolean designUnread;

  private static <T> T onUi(Supplier<T> work) throws Exception {
    var result = new AtomicReference<T>();
    SwingUtilities.invokeAndWait(() -> result.set(work.get()));
    return result.get();
  }

  private static void onUi(Runnable work) throws Exception {
    SwingUtilities.invokeAndWait(work);
  }

  /// The module reads the design and then, of the structure that it finds, the solve.
  private void settle() throws Exception {
    for (int i = 0; i < 2; i++) {
      context.runBackgroundTasks();
      onUi(() -> {});
    }
  }

  private void select(String name, Workspace.SolveState state) throws Exception {
    var element = new Workspace.Element(name, Optional.of(FILE), Map.of("solved", state));
    onUi(() -> context.select(new Workspace.Selected(List.of(element))));
    settle();
  }

  private void setBuffer(String file, String text) throws Exception {
    onUi(() -> context.setDesignBuffer(file, text));
    settle();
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

  private static List<Viewport.Pickable> items(Viewport.Overlay overlay) {
    return overlay.primitives().stream().map(Viewport.Pickable.class::cast).toList();
  }

  private static List<String> colors(Viewport.Overlay overlay) {
    return overlay.primitives().stream()
        .flatMap(primitive ->
            primitive instanceof Viewport.Pickable item
                ? item.parts().stream()
                : Stream.of(primitive))
        .map(StructureDrawingTest::color)
        .distinct()
        .sorted()
        .toList();
  }

  private static String color(Viewport.Primitive primitive) {
    return switch (primitive) {
      case Viewport.Line line -> line.colorToken();
      case Viewport.Outline outline -> outline.colorToken();
      case Viewport.Label label -> label.colorToken();
      default -> throw new AssertionError(primitive);
    };
  }

  private static List<String> texts(Viewport.Pickable item) {
    return item.parts().stream()
        .filter(Viewport.Label.class::isInstance)
        .map(part -> ((Viewport.Label) part).text())
        .toList();
  }

  @BeforeEach
  void start() throws Exception {
    context.setBinaryFile(SOLVED, SolvedFiles.saved(SolvedFiles.payload("aeui-v4-bridge")));
    onUi(() -> module.start(watched()));
    settle();
  }

  /// The testkit's context, which keeps no Inspector section and reads every file, with the
  /// module's section mounted and reads that a test can make fail.
  private StudioContext watched() {
    return proxy(
        StudioContext.class,
        context,
        (method, args, result) -> {
          if (method.equals("inspector")
              && args[0] instanceof Contributions.InspectorSection section
              && section.id().equals("solve-drawing")) {
            assertTrue(section.message(), "the sentence stands where repairs do");
            notice = (JTextArea) section.content().get();
          }
          return method.equals("siteFiles") ? watched((SiteFiles) result) : result;
        });
  }

  private SiteFiles watched(SiteFiles files) {
    return proxy(
        SiteFiles.class,
        files,
        (method, args, result) -> {
          if (solvedUnread && method.equals("readBytes")
              || designUnread && method.equals("readDesignText")) {
            throw new IOException("unreadable");
          }
          return result;
        });
  }

  /// Sees each call that a proxy passes on, and gives what it answers.
  private interface Watch {
    Object seen(String method, Object[] args, Object result) throws Exception;
  }

  private static <T> T proxy(Class<T> type, T of, Watch watch) {
    return type.cast(
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (_, method, args) -> {
              Object result = method.invoke(of, args);
              return watch.seen(method.getName(), args, result);
            }));
  }

  /// The sentence that the person sees, or nothing.
  private String sentence() throws Exception {
    return onUi(() -> notice.isVisible() ? notice.getText() : "");
  }

  private static byte[] drawn() {
    return SolvedFiles.payload("aeui-v4-bridge");
  }

  @AfterEach
  void close() throws Exception {
    onUi(() -> {
      module.close();
      context.close();
    });
  }

  @Test
  void drawsTheThreeLayersOfASelectedBridge() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);

    assertEquals(List.of("clearance", "supports", "faces"), overlays());
    assertEquals(
        List.of(
            "Mark station 24 in the profile, road: 7 clear",
            "Mark station 9 in the profile, Water: 22 clear"),
        items(overlay("clearance")).stream().map(Viewport.Pickable::description).toList());
    assertEquals(
        List.of(
            "Show: The support wanted at station 9 is left out: a keep box is in the way.",
            "The support wanted at station 17 stands at station 16: no layout keeps the least"
                + " distance between supports.",
            "The support wanted at station 23 stands at station 20: a road is in the way, with the"
                + " clear height over it.",
            "Support at station 31"),
        items(overlay("supports")).stream().map(Viewport.Pickable::description).toList());
    assertEquals(
        List.of(List.of("Left out"), List.of("Moved"), List.of("Moved"), List.of()),
        items(overlay("supports")).stream().map(StructureDrawingTest::texts).toList());
    assertEquals(2, overlay("faces").primitives().size());
    assertEquals(List.of("cad-dimension"), colors(overlay("clearance")));
    assertEquals(List.of("cad-plan-held", "cad-role-1"), colors(overlay("supports")));
    assertEquals(List.of("cad-role-3"), colors(overlay("faces")));
    assertEquals("", overlay("clearance").caption());
  }

  @Test
  void showsTheProfileWithAMarkerForEachSupportAndClearHeight() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);

    ProfileSnapshot profile = profile();

    assertEquals(Optional.of("arch"), profile.element());
    assertEquals(
        List.of("Deck", "Ground"),
        profile.lines().stream().map(ProfileSource.Line::label).toList());
    assertEquals(
        List.of("Deck depth", "road: 7 clear", "Water: 22 clear"),
        profile.bands().stream().map(ProfileSource.Band::label).toList());
    assertEquals(41, profile.lines().getFirst().points().getLast().distance());
    assertEquals(
        List.of(
            "clear:road:road:22",
            "clear:water::5",
            "support:9:9:2",
            "support:16:17:1",
            "support:20:23:1",
            "support:31:31:0"),
        profile.markers().stream().map(ProfileSource.Marker::id).toList());
    assertEquals(
        List.of(24.5, 9.5, 9.5, 16.5, 20.5, 31.5),
        profile.markers().stream().map(ProfileSource.Marker::distance).toList());
    assertEquals(
        List.of(
            ProfileSource.MarkerState.NORMAL,
            ProfileSource.MarkerState.NORMAL,
            ProfileSource.MarkerState.SKIPPED,
            ProfileSource.MarkerState.MOVED,
            ProfileSource.MarkerState.MOVED,
            ProfileSource.MarkerState.NORMAL),
        profile.markers().stream().map(ProfileSource.Marker::state).toList());

    // The road's surface is the block at 56 and seven blocks over it are clear, up to the deck.
    ProfileSource.Marker road = profile.markers().getFirst();
    assertEquals(57, road.low());
    assertEquals(64, road.high());
    assertEquals(OptionalDouble.empty(), profile.selectedAt());
  }

  /// The setting is raised after the solve, so the file still says 4 was asked and 7 found.
  @Test
  void drawsAClearHeightShortOfWhatTheDesignNowAsksInTheConflictColor() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);

    setBuffer("settings.ae", RAISED);

    Viewport.Pickable road = items(overlay("clearance")).getFirst();
    assertEquals(List.of("road: 7 clear, 8 needed"), texts(road));
    assertEquals(List.of("cad-conflict", "cad-dimension"), colors(overlay("clearance")));
    assertEquals(
        List.of("Too little clear height", "Clear height"),
        overlay("clearance").legend().stream().map(Viewport.LegendEntry::label).toList());
    ProfileSource.Marker marker = profile().markers().getFirst();
    assertEquals(ProfileSource.MarkerState.WARNING, marker.state());
    assertEquals("road: 7 clear, 8 needed", marker.label());
    ProfileSource.Band band = profile().bands().get(1);
    assertEquals("road: 7 clear, 8 needed", band.label());
    assertEquals("cad-conflict", band.colorToken());
  }

  /// The road's surface is at 56 with 7 clear, and the water's at 41 with 22.
  @Test
  void standsTheFigureOfARoadAboveThatOfTheWaterUnderIt() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);

    var heights =
        items(overlay("clearance")).stream()
            .flatMap(item -> item.parts().stream())
            .filter(Viewport.Label.class::isInstance)
            .map(part -> ((Viewport.Label) part).at().y())
            .toList();

    assertEquals(List.of(57 + 3.5, 42 + 5.5), heights);
  }

  @Test
  void drawsAStaleStructureAsStale() throws Exception {
    select("arch", Workspace.SolveState.STALE);

    assertEquals(List.of("clearance", "supports", "faces"), overlays());
    assertEquals(List.of("text-muted"), colors(overlay("clearance")));
    assertEquals(List.of("text-muted"), colors(overlay("supports")));
    assertEquals(List.of("text-muted"), colors(overlay("faces")));
    assertEquals("Last solve, before your changes", overlay("clearance").caption());
    assertEquals("", overlay("supports").caption());
    assertEquals("Deck, last solve", profile().lines().getFirst().label());
  }

  @Test
  void takesAClearHeightOfJustWhatTheDesignAsksForEnough() throws Exception {
    setBuffer("settings.ae", "settings urban_infrastructure { clear_over_road = 7 }\n");

    select("arch", Workspace.SolveState.CURRENT);

    assertEquals(List.of("cad-dimension"), colors(overlay("clearance")));
  }

  @Test
  void readsNoClearHeightFromAHiddenFolderOrFromData() throws Exception {
    setBuffer(".backup/settings.ae", RAISED);
    setBuffer("data/copy.ae", RAISED);

    select("arch", Workspace.SolveState.CURRENT);

    assertEquals(List.of("cad-dimension"), colors(overlay("clearance")));
  }

  @Test
  void drawsASupportThatWasLeftOutFromTheGroundToTheDeck() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);

    var item =
        items(overlay("supports")).stream()
            .filter(found -> found.description().startsWith("Show: "))
            .findFirst()
            .orElseThrow();
    var box =
        item.parts().stream()
            .filter(Viewport.Outline.class::isInstance)
            .map(Viewport.Outline.class::cast)
            .findFirst()
            .orElseThrow();

    assertEquals(41, box.minimum().y());
    assertEquals(64, box.maximum().y());
  }

  @Test
  void marksNoStationOfAnotherStructureThanTheOnePicked() throws Exception {
    context.setBinaryFile(
        "data/solved/ford.solved", SolvedFiles.saved(SolvedFiles.payload("aeui-v4-bridge")));
    setBuffer(FILE, DESIGN + "bridge ford {\n  path = [[0, 64, 8], [40, 64, 8]]\n}\n");
    select("arch", Workspace.SolveState.CURRENT);
    onUi(() -> context.pickOverlayItem("supports", "Support at station 31"));

    select("ford", Workspace.SolveState.CURRENT);

    assertEquals(Optional.of("ford"), profile().element());
    assertEquals(OptionalDouble.empty(), profile().selectedAt());
  }

  @Test
  void keepsAShortClearHeightInTheConflictColorWhenStale() throws Exception {
    setBuffer("settings.ae", RAISED);

    select("arch", Workspace.SolveState.STALE);

    assertEquals(List.of("cad-conflict", "text-muted"), colors(overlay("clearance")));
  }

  @Test
  void marksInTheProfileTheStationOfWhatIsPickedInTheViews() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);
    Workspace.CameraPlace before = onUi(() -> context.camera().current());

    onUi(() -> context.pickOverlayItem("supports", "Support at station 31"));

    assertEquals(OptionalDouble.of(31.5), profile().selectedAt());
    assertEquals(before, onUi(() -> context.camera().current()));
  }

  @Test
  void movesTheCameraToASupportThatWasLeftOutWhenItIsPicked() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);
    Workspace.CameraPlace before = onUi(() -> context.camera().current());

    onUi(() ->
        context.pickOverlayItem(
            "supports",
            "Show: The support wanted at station 9 is left out: a keep box is in the way."));

    Workspace.CameraPlace after = onUi(() -> context.camera().current());
    assertEquals(9.5, after.target().x());
    assertEquals(0.5, after.target().z());
    assertEquals(
        before.eye().x() - before.target().x(), after.eye().x() - after.target().x(), 1e-9);
    assertEquals(
        before.eye().y() - before.target().y(), after.eye().y() - after.target().y(), 1e-9);
    assertEquals(OptionalDouble.of(9.5), profile().selectedAt());
  }

  /// Studio frames the cells of a marker, which moves its camera.
  @Test
  void givesStudioTheCellsOfASupportPickedInTheProfile() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);

    onUi(() -> context.pickProfileMarker("structure", "support:31:31:0"));

    assertEquals(
        List.of(new Jobs.Box(new Jobs.Cell(31, 41, 0), new Jobs.Cell(31, 63, 0))),
        onUi(context::framedCells));
    assertEquals(OptionalDouble.of(31.5), profile().selectedAt());
  }

  @Test
  void drawsNothingWithoutASavedSolve() throws Exception {
    for (var state : List.of(Workspace.SolveState.ABSENT, Workspace.SolveState.INVALID)) {
      select("arch", Workspace.SolveState.CURRENT);

      select("arch", state);

      assertEquals(List.of(), overlays(), state.toString());
      assertTrue(profile().lines().isEmpty() && profile().markers().isEmpty());
    }
  }

  @Test
  void takesItsDrawingAwayWithTheSelection() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);

    onUi(() -> context.select(new Workspace.Selected(List.of())));
    settle();

    assertEquals(List.of(), overlays());
    assertEquals(Optional.empty(), profile().element());
  }

  @Test
  void drawsNothingOfAnElementThatIsNoStructure() throws Exception {
    context.setBinaryFile(
        "data/solved/road.solved", SolvedFiles.saved(SolvedFiles.payload("aeui-v4-bridge")));

    select("road", Workspace.SolveState.CURRENT);

    assertEquals(List.of(), overlays());
  }

  @Test
  void drawsNothingOfADamagedFile() throws Exception {
    byte[] payload = SolvedFiles.payload("aeui-v4-bridge");
    ByteBuffer.wrap(payload).putInt(payload.length - 4, 0);
    context.setBinaryFile(SOLVED, SolvedFiles.saved(payload));

    select("arch", Workspace.SolveState.CURRENT);

    assertEquals(List.of(), overlays());
  }

  private static final String DAMAGED = "This solve cannot be drawn: its solved file is damaged.";
  private static final String UNREADABLE =
      "This solve cannot be drawn: its solved file could not be read, or is larger than 512 MiB.";

  /// The envelope that the Engine writes lists every world cell the solve read, so the file of a
  /// long or high bridge is mostly that.
  @Test
  void drawsASolveWhoseEnvelopeTakesMoreThanSixtyFourMebibytes() throws Exception {
    context.setBinaryFile(SOLVED, SolvedFiles.saved(drawn(), 70 << 20));

    select("arch", Workspace.SolveState.CURRENT);

    assertEquals(List.of("clearance", "supports", "faces"), overlays());
    assertEquals("", sentence());
  }

  @Test
  void saysWhyASolveThatCannotBeReadIsNotDrawn() throws Exception {
    solvedUnread = true;

    select("arch", Workspace.SolveState.CURRENT);

    assertEquals(UNREADABLE, sentence());
  }

  @Test
  void saysThatADamagedSolveIsNotDrawn() throws Exception {
    byte[] payload = drawn();
    ByteBuffer.wrap(payload).putInt(payload.length - 4, 0);
    context.setBinaryFile(SOLVED, SolvedFiles.saved(payload));

    for (var state : List.of(Workspace.SolveState.STALE, Workspace.SolveState.INVALID)) {
      select("arch", state);

      assertEquals(DAMAGED, sentence(), state.toString());
      assertEquals(List.of(), overlays(), state.toString());
    }
  }

  @Test
  void saysThatASolveOfAnOlderVersionIsNotDrawn() throws Exception {
    byte[] payload = drawn();
    payload[4] = 3;
    context.setBinaryFile(SOLVED, SolvedFiles.saved(SolvedFiles.sealed(payload)));

    select("arch", Workspace.SolveState.STALE);

    assertEquals(
        "This solve cannot be drawn: its solved file is of an older version, so solve it again.",
        sentence());
  }

  @Test
  void saysNothingOfAStructureWithNothingToDraw() throws Exception {
    context.setBinaryFile(SOLVED, SolvedFiles.saved(SolvedFiles.withoutDrawing(drawn())));

    select("arch", Workspace.SolveState.CURRENT);

    assertEquals(List.of(), overlays());
    assertEquals("", sentence());
  }

  @Test
  void takesTheSentenceAwayWithTheSelection() throws Exception {
    solvedUnread = true;
    select("arch", Workspace.SolveState.CURRENT);

    onUi(() -> context.select(new Workspace.Selected(List.of())));

    assertEquals("", sentence());
  }

  @Test
  void takesTheEarlierDrawingAwayBeforeTheNextElementIsRead() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);
    var element = new Workspace.Element("ford", Optional.of(FILE), Map.of());

    onUi(() -> context.select(new Workspace.Selected(List.of(element))));

    assertEquals(List.of(), overlays());
    assertEquals(Optional.empty(), profile().element());
  }

  @Test
  void landsNoSolveOnASelectionThatOvertookItsRead() throws Exception {
    var element =
        new Workspace.Element(
            "arch", Optional.of(FILE), Map.of("solved", Workspace.SolveState.CURRENT));
    onUi(() -> context.select(new Workspace.Selected(List.of(element))));
    context.runBackgroundTasks();
    onUi(() -> {});

    onUi(() -> context.select(new Workspace.Selected(List.of())));
    settle();

    assertEquals(List.of(), overlays());
  }

  @Test
  void takesTheDrawingAwayWhenItsSolveCannotBeReadAgain() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);
    solvedUnread = true;

    select("arch", Workspace.SolveState.STALE);

    assertEquals(List.of(), overlays());
  }

  @Test
  void takesTheDrawingAwayWhenTheDesignCannotBeRead() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);
    designUnread = true;

    setBuffer("settings.ae", RAISED);

    assertEquals(List.of(), overlays());
  }

  @Test
  void keepsTheLastDrawingAsStaleWhileTheTextAboveItsBlockIsBroken() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);

    setBuffer(FILE, "bridge broken {\n" + DESIGN);

    assertEquals(List.of("clearance", "supports", "faces"), overlays());
    assertEquals("Last solve, before your changes", overlay("clearance").caption());
  }

  @Test
  void drawsTheFacesAndTheBandsOfTheProfileWhereTheSolveHasThem() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);

    assertEquals(
        List.of("1.0 64.0 -1.0 to 1.0 64.0 2.0", "40.0 64.0 -1.0 to 40.0 64.0 2.0"),
        overlay("faces").primitives().stream()
            .map(Viewport.Line.class::cast)
            .map(line -> corner(line.from()) + " to " + corner(line.to()))
            .toList());
    var road = profile().bands().get(1);
    assertEquals(
        List.of("22.0 57.0", "27.0 57.0"), road.upper().stream().map(this::point).toList());
    assertEquals(
        List.of("22.0 56.0", "27.0 56.0"), road.lower().stream().map(this::point).toList());
    var ground = profile().lines().get(1).points();
    assertEquals("0.0 41.0", point(ground.getFirst()));
    assertEquals("41.0 41.0", point(ground.getLast()));
  }

  private static String corner(Workspace.Point at) {
    return at.x() + " " + at.y() + " " + at.z();
  }

  private String point(ProfileSource.Point at) {
    return at.distance() + " " + at.height();
  }

  @Test
  void takesItsOverlaysAndProfileAwayWhenItCloses() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);

    onUi(module::close);

    assertEquals(List.of(), overlays());
    assertEquals(List.of(), onUi(context::profileIds));
  }
}
