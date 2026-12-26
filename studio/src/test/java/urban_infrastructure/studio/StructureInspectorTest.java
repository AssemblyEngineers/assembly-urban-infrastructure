package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.assemblyengine.studio.api.Background;
import org.assemblyengine.studio.api.Contributions;
import org.assemblyengine.studio.api.SiteFiles;
import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.api.Workspace;
import org.assemblyengine.studio.testkit.FakeStudioContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/// The Inspector sections of the selected structure. The solved file is one that the solver wrote,
/// of a bridge over a road and water with a support left out at station 9, two moved and one in its
/// place at station 31, solved with a kit whose digest the tests replace by that of their own.
final class StructureInspectorTest {
  private static final String FILE = "crossings.ae";
  private static final String SOLVED = "data/solved/arch.solved";
  private static final String KIT = "kits/stone.aekit";
  private static final String LIBRARY = "3".repeat(64);

  private static final String KIT_TEXT =
      """
      kit stone {
        version = 1
        roles = { deck = "minecraft:stone_bricks" }
      }
      section deck_5 { rows = ["dd"] }
      section deck_7 { rows = ["dd"] }
      """;

  private static final String DESIGN =
      """
      bridge arch {
        path = [[0, 64, 0], [40, 64, 0]]
      }
      bridge over {
        carries = main_street
        from = 4
      }
      fixtures lamps {
        carries = main_street
      }
      road main_street {
        line = [[24, 56, -30], [24, 56, 30]]
      }
      bridge_type beam {
        supports = [{ part = pier at = 0 }]
      }
      """;

  private static final String KIT_FILE = "data/" + KIT;
  private static final String LEFT_OUT =
      "The support wanted at station 9 is left out: a keep box is in the way.";
  private static final String MOVED_FOR_ROAD =
      "The support wanted at station 23 stands at station 20: a road is in the way, with the clear"
          + " height over it.";
  private static final String SOMETHING =
      "Needs solving. Something it was solved from changed since, such as its settings, its type or"
          + " the element it carries.";

  /// The kit of the site, and a library with a kit and the built-in types.
  private final FakeStudioContext context =
      new FakeStudioContext(
          "dark",
          Map.of(
              FILE,
              DESIGN,
              KIT_FILE,
              KIT_TEXT,
              "ae.lock",
              "{ \"components\": {}, \"libraries\": { \"stone\": \"sha256:" + LIBRARY + "\" } }",
              ".ae/libraries/" + LIBRARY + "/data/" + KIT,
              KIT_TEXT + "\n",
              ".ae/libraries/" + LIBRARY + "/bridges.ae",
              builtInTypes()));

  private final UrbanInfrastructureStudio module = new UrbanInfrastructureStudio();
  private final Map<String, JComponent> sections = new LinkedHashMap<>();
  private final List<Exception> thrownInBackground = new CopyOnWriteArrayList<>();
  private volatile boolean unlistable;

  private static String builtInTypes() {
    try {
      return Files.readString(Path.of("library/bridges.ae"));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static <T> T onUi(Supplier<T> work) throws Exception {
    var result = new AtomicReference<T>();
    SwingUtilities.invokeAndWait(() -> result.set(work.get()));
    return result.get();
  }

  private static void onUi(Runnable work) throws Exception {
    SwingUtilities.invokeAndWait(work);
  }

  /// The module reads the design and then, of the structure that it finds, the solve and the kit.
  private void settle() throws Exception {
    for (int i = 0; i < 3; i++) {
      context.runBackgroundTasks();
      onUi(() -> {});
    }
  }

  /// The testkit's context with each Inspector section mounted.
  private StudioContext mounting() {
    return (StudioContext)
        Proxy.newProxyInstance(
            StudioContext.class.getClassLoader(),
            new Class<?>[] {StudioContext.class},
            (_, method, args) -> {
              Object result = method.invoke(context, args);
              if (method.getName().equals("background")) return recording((Background) result);
              if (method.getName().equals("siteFiles")) return failing((SiteFiles) result);
              if (method.getName().equals("inspector")) {
                var section = (Contributions.InspectorSection) args[0];
                sections.put(section.id(), section.content().get());
              }
              return result;
            });
  }

  /// Studio's background tasks with what they throw kept, since Studio tells the person of each.
  private Background recording(Background background) {
    return (Background)
        Proxy.newProxyInstance(
            Background.class.getClassLoader(),
            new Class<?>[] {Background.class},
            (_, method, args) -> {
              if (args != null && args[0] instanceof Callable<?> work) {
                args[0] =
                    (Callable<Object>)
                        () -> {
                          try {
                            return work.call();
                          } catch (Exception thrown) {
                            thrownInBackground.add(thrown);
                            throw thrown;
                          }
                        };
              }
              return method.invoke(background, args);
            });
  }

  /// The site's files, of which none can be listed once a test says so.
  private SiteFiles failing(SiteFiles files) {
    return (SiteFiles)
        Proxy.newProxyInstance(
            SiteFiles.class.getClassLoader(),
            new Class<?>[] {SiteFiles.class},
            (_, method, args) -> {
              if (unlistable && method.getName().equals("list")) {
                throw new IOException("Bad file descriptor");
              }
              try {
                return method.invoke(files, args);
              } catch (InvocationTargetException thrown) {
                throw thrown.getCause();
              }
            });
  }

  @BeforeEach
  void start() throws Exception {
    context.setBinaryFile(SOLVED, solved(KIT_TEXT));
    onUi(() -> module.start(mounting()));
    settle();
  }

  @AfterEach
  void close() throws Exception {
    onUi(() -> {
      module.close();
      context.close();
    });
  }

  /// The example bridge as solved with a kit of this text.
  private static byte[] solved(String kit) {
    byte[] payload = SolvedFiles.payload("aeui-v4-bridge");
    String hex = HexFormat.of().formatHex(payload);
    // The member `kit`, its index of 0 and its digest.
    int digest = hex.indexOf("036b697400000000") / 2 + 8;
    System.arraycopy(sha(kit), 0, payload, digest, 32);
    return SolvedFiles.saved(SolvedFiles.sealed(payload));
  }

  private static byte[] sha(String text) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
  }

  private void select(String name, Workspace.SolveState state) throws Exception {
    var element = new Workspace.Element(name, Optional.of(FILE), Map.of("solved", state));
    onUi(() -> {
      context.setDataFile(name, "kit", KIT);
      context.select(new Workspace.Selected(List.of(element)));
    });
    settle();
  }

  /// The sentences and buttons that a section shows, in order, or nothing while it is hidden.
  private List<String> shown(String section) throws Exception {
    return onUi(() -> {
      var found = new ArrayList<String>();
      JComponent root = sections.get(section);
      if (root.isVisible()) collect(root, found);
      return found;
    });
  }

  private static void collect(Component component, List<String> found) {
    if (component instanceof JTextArea text) {
      found.add(text.getText());
    } else if (component instanceof JButton button) {
      found.add("[" + button.getText() + "]");
    } else if (component instanceof Container container) {
      for (Component child : container.getComponents()) {
        collect(child, found);
      }
    }
  }

  /// The first line, which says whether the structure needs solving, and the button beside it.
  private List<String> state() throws Exception {
    var shown = shown("structure-facts");
    int lines = shown.size() > 1 && shown.get(1).equals("[Solve]") ? 2 : Math.min(1, shown.size());
    return shown.subList(0, lines);
  }

  private JButton button(String section, String name) throws Exception {
    return onUi(() ->
        buttons(sections.get(section)).stream()
            .filter(button -> button.getAccessibleContext().getAccessibleName().equals(name))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no button " + name)));
  }

  private static List<JButton> buttons(Container root) {
    var found = new ArrayList<JButton>();
    for (Component child : root.getComponents()) {
      if (child instanceof JButton button) found.add(button);
      else if (child instanceof Container container) found.addAll(buttons(container));
    }
    return found;
  }

  private void press(String section, String name) throws Exception {
    JButton button = button(section, name);
    onUi(() -> button.doClick(0));
    settle();
  }

  @Test
  void showsWhatMovedAndWhyAndThenTheResult() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);

    assertEquals(
        List.of(
            "Solved, and up to date.",
            LEFT_OUT,
            "[Show]",
            "The support wanted at station 17 stands at station 16: no layout keeps the least"
                + " distance between supports.",
            "[Show]",
            MOVED_FOR_ROAD,
            "[Show]",
            "Supports at stations 16, 20 and 31.",
            "Sections in its kit: deck_5 and deck_7."),
        shown("structure-facts"));
  }

  @Test
  void movesTheCameraToAMovedSupportAndMarksItsStation() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);
    Workspace.CameraPlace before = onUi(() -> context.camera().current());

    press("structure-facts", "Show: " + MOVED_FOR_ROAD);

    Workspace.CameraPlace after = onUi(() -> context.camera().current());
    assertEquals(20.5, after.target().x());
    assertEquals(0.5, after.target().z());
    assertEquals(
        before.eye().x() - before.target().x(), after.eye().x() - after.target().x(), 1e-9);
    assertEquals(
        OptionalDouble.of(20.5), onUi(() -> context.readProfile("structure").selectedAt()));
  }

  @Test
  void saysThatAKitWasEditedSinceTheSolve() throws Exception {
    byte[] edited = (KIT_TEXT + "# A darker stone.\n").getBytes(StandardCharsets.UTF_8);
    context.setBinaryFile(KIT_FILE, edited);

    select("arch", Workspace.SolveState.STALE);

    assertEquals(
        List.of("Needs solving. The kit changed since the last solve.", "[Solve]"), state());
    assertEquals("From the last solve, before your changes.", shown("structure-facts").get(2));
  }

  @Test
  void namesNoInputThatItCannotTellApart() throws Exception {
    select("arch", Workspace.SolveState.STALE);

    assertEquals(List.of(SOMETHING, "[Solve]"), state());
  }

  @Test
  void looksForALibrarysKitWhereTheLockHoldsIt() throws Exception {
    var element =
        new Workspace.Element(
            "arch", Optional.of(FILE), Map.of("solved", Workspace.SolveState.STALE));
    onUi(() -> {
      context.setDataFile("arch", "kit", "stone:" + KIT);
      context.select(new Workspace.Selected(List.of(element)));
    });
    settle();

    // The library's kit ends in one more line than the site's, which the solve was of.
    assertEquals("Needs solving. The kit changed since the last solve.", state().getFirst());
  }

  @Test
  void offersSolveBesideTheSentenceAndStartsIt() throws Exception {
    select("arch", Workspace.SolveState.STALE);

    press("structure-facts", "Solve arch");

    assertFalse(button("structure-facts", "Solve arch").isEnabled(), "a solve is running");
  }

  @Test
  void saysThatAStructureWasNeverSolved() throws Exception {
    select("over", Workspace.SolveState.ABSENT);

    assertEquals(
        List.of("Not solved yet.", "[Solve]", "Carries main_street."), shown("structure-facts"));
  }

  @Test
  void saysWhatABridgeCarriesAndFromWhereToWhere() throws Exception {
    context.setBinaryFile("data/solved/over.solved", solved(KIT_TEXT));

    select("over", Workspace.SolveState.CURRENT);

    assertTrue(
        shown("structure-facts").contains("Carries main_street from station 0 to station 40."),
        shown("structure-facts").toString());
  }

  @Test
  void keepsWhatABridgeSaysWhileAnotherElementInItsFileIsBroken() throws Exception {
    context.setBinaryFile("data/solved/over.solved", solved(KIT_TEXT));
    select("over", Workspace.SolveState.CURRENT);
    var whole = shown("structure-facts");

    onUi(() -> context.setDesignBuffer(FILE, "road side { line = }\n" + DESIGN));
    settle();

    assertEquals(whole, shown("structure-facts"));
  }

  @Test
  void saysNeitherWhatItCarriesNorItsKitsSectionsWhileItsOwnBlockIsBroken() throws Exception {
    select("over", Workspace.SolveState.ABSENT);

    onUi(() -> context.setDesignBuffer(FILE, DESIGN.replace("from = 4", "from = ")));
    settle();

    assertEquals(List.of("Not solved yet.", "[Solve]"), shown("structure-facts"));
  }

  @Test
  void showsNothingWhileTheTextAboveTheElementCannotBeReadPast() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);

    onUi(() -> context.setDesignBuffer(FILE, "road side {\n" + DESIGN));
    settle();

    assertEquals(List.of(), shown("structure-facts"));
  }

  @Test
  void foldsAwayTheStationsOfManyStandingSupports() throws Exception {
    var section = alone();
    var marks = new ArrayList<Drawing.Mark>();
    for (int station = 1; station <= 14; station++) {
      marks.add(new Drawing.Mark(station, station, station, 0, 0, 0, "", 50, 63));
    }
    var drawing = new Drawing(0, List.of(), Map.of(), marks, List.of(), List.of());
    var records = new SolvedRecords(Optional.empty(), Optional.empty());
    onUi(() -> {
      section.follow(bridge("arch", Optional.empty()));
      section.solved(new SolvedFacts("arch", drawing, records));
    });

    assertEquals(
        List.of(
            "Solved, and up to date.",
            "No support was moved or left out.",
            "Supports at stations 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12 and 2 more.",
            "[Show all]"),
        shown("structure-facts"));
    press("structure-facts", "Show all");
    assertEquals(
        "Supports at stations 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13 and 14.",
        shown("structure-facts").get(2));
    onUi(section::close);
  }

  @Test
  void pointsATypeToTheTextEditor() throws Exception {
    select("beam", Workspace.SolveState.CURRENT);

    assertEquals(
        List.of(
            "A type is edited as text, in the text editor. A bridge that uses it needs solving"
                + " after a change."),
        shown("structure-facts"));
  }

  @Test
  void showsNothingOfAnythingElse() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);

    select("main_street", Workspace.SolveState.CURRENT);

    assertEquals(List.of(), shown("structure-facts"));
  }

  @Test
  void showsNothingOfTheLastSolveOfAnotherStructure() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);

    select("over", Workspace.SolveState.ABSENT);

    assertEquals(
        List.of("Not solved yet.", "[Solve]", "Carries main_street."), shown("structure-facts"));
  }

  @Test
  void drawsAPictureOfEachTypeThatABridgeCanPick() throws Exception {
    assertTrue(onUi(() -> context.pictures("bridge", "type")));
    assertFalse(onUi(() -> context.pictures("fixtures", "type")));
    assertTrue(onUi(() -> context.picture("beam")).isPresent());
    assertEquals(Optional.empty(), onUi(() -> context.picture("arch")));
  }

  @Test
  void drawsTheTypesOfTheLockedLibraries() throws Exception {
    for (String type : List.of("std_piers", "std_arch", "std_suspension")) {
      assertTrue(onUi(() -> context.picture(type)).isPresent(), type);
    }
  }

  @Test
  void saysWhichPlacesOfFixturesTakeNoPartAndWhy() throws Exception {
    lamps(
        List.of(
            new SolvedFiles.Spot(0, 0, null),
            new SolvedFiles.Spot(0, 4, "keep_box"),
            new SolvedFiles.Spot(0, 8, "in_water"),
            new SolvedFiles.Spot(0, 12, "keep_box"),
            new SolvedFiles.Spot(1, 0, "meets_block")));

    assertEquals(
        List.of(
            "Solved, and up to date.",
            "Places left out at stations 4 and 12: it would lie in a keep box.",
            "Place left out at station 8: it would stand in water, or on it.",
            "Run left out from station 0: it would meet a block or a part.",
            "1 of 4 places take a part.",
            "Carries main_street from station 0 to station 99."),
        shown("structure-facts"));
  }

  @Test
  void foldsLongListsAndShowsThemWholeWhenAsked() throws Exception {
    var spots = new ArrayList<SolvedFiles.Spot>();
    for (int station = 0; station < 14; station++) {
      spots.add(new SolvedFiles.Spot(0, station, "keep_box"));
    }
    int station = 20;
    for (String reason :
        List.of("in_water", "no_room", "in_tree", "no_bearing", "protected", "meets_block")) {
      spots.add(new SolvedFiles.Spot(0, station++, reason));
    }
    lamps(spots);

    List<String> folded = shown("structure-facts");
    press("structure-facts", "Show all");
    List<String> whole = shown("structure-facts");

    assertEquals(
        "Places left out at stations 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11 and 2 more: it would lie"
            + " in a keep box.",
        folded.get(1));
    // The state, five findings, the button and the two lines of the result.
    assertEquals(9, folded.size(), folded.toString());
    assertEquals("[Show all]", folded.get(6));
    assertEquals(
        "Places left out at stations 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12 and 13: it would lie"
            + " in a keep box.",
        whole.get(1));
    assertEquals(11, whole.size(), whole.toString());
    assertEquals("[Show fewer]", whole.get(8));

    select("arch", Workspace.SolveState.CURRENT);
    select("lamps", Workspace.SolveState.CURRENT);

    assertEquals(folded, shown("structure-facts"), "selected again, it is folded");
  }

  @Test
  void tellsOfOnePlaceInTheSingular() throws Exception {
    lamps(List.of(new SolvedFiles.Spot(0, 0, null)));

    assertEquals("1 of 1 place takes a part.", shown("structure-facts").get(1));
  }

  @Test
  void readsTheKitAgainWhenASolveLands() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);
    String longer = KIT_TEXT + "section deck_9 { rows = [\"dd\"] }\n";
    context.setBinaryFile(KIT_FILE, longer.getBytes(StandardCharsets.UTF_8));

    select("arch", Workspace.SolveState.CURRENT);

    assertEquals(
        "Sections in its kit: deck_5, deck_7 and deck_9.", shown("structure-facts").getLast());
  }

  @Test
  void showsNoFindingsOnceTheSolvedFileIsGone() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);

    select("arch", Workspace.SolveState.ABSENT);

    assertEquals(
        List.of("Not solved yet.", "[Solve]", "Sections in its kit: deck_5 and deck_7."),
        shown("structure-facts"));
  }

  @Test
  void showsNothingOfASolveOfAStructureOtherThanTheSelectedOne() throws Exception {
    var inspector = alone();

    onUi(() -> {
      inspector.follow(bridge("other", Optional.empty()));
      inspector.solved(standing("arch"));
    });

    assertEquals(List.of("Solved, and up to date."), shown("structure-facts"));
    onUi(inspector::close);
  }

  @Test
  void saysThatNoSupportWasMovedOrLeftOut() throws Exception {
    var inspector = alone();

    onUi(() -> {
      inspector.follow(bridge("arch", Optional.empty()));
      inspector.solved(standing("arch"));
    });

    assertEquals(
        List.of(
            "Solved, and up to date.",
            "No support was moved or left out.",
            "A support at station 12."),
        shown("structure-facts"));
    onUi(inspector::close);
  }

  @Test
  void listsNoSectionsOfAKitThatIsNoLongerTheSelectedOne() throws Exception {
    var inspector = alone();
    onUi(() -> inspector.follow(bridge("arch", Optional.of(KIT))));
    settle();
    assertEquals("Sections in its kit: deck_5 and deck_7.", shown("structure-facts").getLast());

    // Neither new kit has been read yet.
    onUi(() -> inspector.follow(bridge("arch", Optional.of("stone:" + KIT))));
    assertEquals(List.of("Solved, and up to date."), shown("structure-facts"));
    settle();
    onUi(() -> inspector.follow(bridge("other", Optional.of("stone:" + KIT))));

    assertEquals(List.of("Solved, and up to date."), shown("structure-facts"));
    onUi(inspector::close);
  }

  @Test
  void takesTheColorsOfANewTheme() throws Exception {
    select("arch", Workspace.SolveState.CURRENT);

    onUi(() -> context.useTheme("light"));
    onUi(() -> {});

    assertEquals(
        onUi(() -> context.tokens().color("text-secondary")),
        onUi(() -> texts(sections.get("structure-facts")).getFirst().getForeground()));
  }

  @Test
  void drawsTheTypesAgainAfterTheDesignChanges() throws Exception {
    String more = DESIGN + "bridge_type fresh { supports = [{ part = pier at = 0 }] }\n";

    onUi(() -> context.setDesignBuffer(FILE, more));
    settle();

    assertTrue(onUi(() -> context.picture("fresh")).isPresent());
  }

  @Test
  void throwsNothingForAKitThatCannotBeRead() throws Exception {
    var element =
        new Workspace.Element(
            "arch", Optional.of(FILE), Map.of("solved", Workspace.SolveState.CURRENT));

    for (String named : List.of("kits/gone.aekit", "unlocked:" + KIT)) {
      onUi(() -> {
        context.setDataFile("arch", "kit", named);
        context.select(new Workspace.Selected(List.of()));
        context.select(new Workspace.Selected(List.of(element)));
      });
      settle();

      assertEquals("Supports at stations 16, 20 and 31.", shown("structure-facts").getLast());
    }

    assertEquals(List.of(), thrownInBackground);
  }

  @Test
  void keepsThePicturesWhenTheSitesFilesCannotBeListed() throws Exception {
    unlistable = true;

    onUi(() -> context.setDesignBuffer(FILE, DESIGN + "# Changed.\n"));
    settle();

    assertTrue(onUi(() -> context.picture("beam")).isPresent());
    assertEquals(List.of(), thrownInBackground);
  }

  /// The section by itself, in place of the module's, so that a test says what it is told.
  private StructureInspector alone() throws Exception {
    onUi(module::close);
    var solve =
        new Contributions.Action(
            "solve",
            "Solve",
            "Solve it.",
            Optional.empty(),
            Optional.empty(),
            Optional::empty,
            () -> {});
    return onUi(() -> new StructureInspector(mounting(), solve, _ -> {}));
  }

  private static StructureInspector.Selected bridge(String name, Optional<String> kit) {
    return new StructureInspector.Selected(
        name, "bridge", Optional.empty(), true, Workspace.SolveState.CURRENT, kit);
  }

  /// What was read of a solve in which the one support stands where it was wanted.
  private static SolvedFacts standing(String element) {
    var mark = new Drawing.Mark(12, 12, 12, 0, 0, 0, "", 50, 63);
    var drawing = new Drawing(0, List.of(), Map.of(), List.of(mark), List.of(), List.of());
    return new SolvedFacts(element, drawing, new SolvedRecords(Optional.empty(), Optional.empty()));
  }

  private static List<JTextArea> texts(Container root) {
    var found = new ArrayList<JTextArea>();
    for (Component child : root.getComponents()) {
      if (child instanceof JTextArea text) found.add(text);
      else if (child instanceof Container container) found.addAll(texts(container));
    }
    return found;
  }

  private void lamps(List<SolvedFiles.Spot> spots) throws Exception {
    context.setBinaryFile(
        "data/solved/lamps.solved", SolvedFiles.saved(SolvedFiles.fixtures(sha(KIT_TEXT), spots)));
    select("lamps", Workspace.SolveState.CURRENT);
  }

  @Test
  void releasesItsSections() throws Exception {
    onUi(module::close);

    assertEquals(List.of(), context.outstandingRegistrations());
    assertEquals(0, context.actions().size(), () -> context.actions().toString());
  }
}
