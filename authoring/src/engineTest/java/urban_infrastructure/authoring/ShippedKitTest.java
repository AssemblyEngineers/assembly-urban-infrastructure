package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import earthworks.authoring.Refusal;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.engine.core.Outcome;
import org.assemblyengine.engine.kit.KitReader;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.engine.plan.lower.KitView;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.sync.protocol.Parsed;
import org.assemblyengine.sync.protocol.Registry;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/// Lays every built-in type out with each shipped kit, read and given out by the Engine's own
/// reader and view, on a straight line, a curve and slants.
///
/// It does not plan what it lays. `planTest` plans the bridge types with sloped lines, whose braces
/// name joints.
final class ShippedKitTest {
  @ParameterizedTest
  @ValueSource(strings = {"plain_stone", "modern_concrete"})
  void everyBuiltInTypeSolvesWithTheKit(String name) {
    Kit kit = shipped(name);
    Map<String, Element> types = TypeLayoutTest.builtIn();
    assertEquals(18, types.size());
    var failures = new ArrayList<String>();

    for (String type : types.keySet()) {
      StructureType.Kind kind = TypeLayoutTest.kind(types.get(type));
      long length = TypeLayoutTest.length(type);
      var lines = new ArrayList<>(TypeLayoutTest.slants(length));
      lines.add(TypeSite.straight(length));
      lines.add(TypeLayoutTest.curved(length));
      for (StructureLine line : lines) {
        for (TypeDeck deck : decks(types.get(type))) {
          try {
            solve(types, type, line, deck, kit);
          } catch (Refusal | AssertionError failed) {
            String why =
                failed instanceof Refusal refused
                    ? refused.stopped().summary()
                    : failed.getMessage();
            failures.add(type + " " + line.corners() + " " + deck + ": " + why);
          }
        }
      }
    }
    assertEquals(List.of(), failures);
  }

  /// A bridge has its own deck, a tunnel the deck it carries and a wall none. A type for a conduit
  /// gives its own width, which is less than a road's.
  private static List<TypeDeck> decks(Element type) {
    Name width = new Name("clear_width");
    return switch (TypeLayoutTest.kind(type)) {
      case BRIDGE -> List.of(TypeDeck.section(new Name("deck_5")), TypeDeck.carried(5, 1));
      case TUNNEL -> List.of(TypeDeck.carried(type.has(width) ? type.integer(width) : 5, 1));
      case WALL -> List.of(TypeDeck.none());
    };
  }

  /// The Fixtures tool writes `faces = road` with its new part, `lamp_single`, since that part has
  /// an arm to one side.
  @ParameterizedTest
  @ValueSource(strings = {"plain_stone", "modern_concrete"})
  void theLampsReachToTheSidesThatTheirNamesSay(String name) {
    Kit kit = shipped(name);

    assertEquals(FixtureFacing.Reach.RIGHT, reach(kit, "lamp_single"));
    assertEquals(FixtureFacing.Reach.BOTH, reach(kit, "lamp_double"));
    assertEquals(FixtureFacing.Reach.NEITHER, reach(kit, "bollard"));
    assertEquals(new Name("lamp_single"), kit.elsePart(new Name("lamp_double")));
  }

  private static FixtureFacing.Reach reach(Kit kit, String part) {
    var painted = Part.of(TypeSite.ROLES.fixture(), "part", new BlockState("test:part", Map.of()));
    return FixtureFacing.reach(kit.part(new Name(part), (_, _) -> Optional.of(painted)).keySet());
  }

  private static void solve(
      Map<String, Element> types, String name, StructureLine line, TypeDeck deck, Kit kit) {
    StructureType.Kind kind = TypeLayoutTest.kind(types.get(name));
    StructureType type = StructureType.read(TypeSite.problem(types), new Name(name), kind);
    TypeLayout layout =
        TypeLayout.lay(
            type,
            new TypeRequest(
                line,
                forms -> EngineLowering.lower(EngineSite.BOX, forms),
                kit,
                Ground.level(40),
                TypeSite.ROLES,
                deck,
                TypeLayoutTest.choices(kind)));

    assertInstanceOf(Lowered.class, EngineLowering.lower(EngineSite.BOX, layout.forms()));
    SolvedWriter.write(
        1, SolvedExample.inputs(), null, layout.line(), layout.cells(), layout.carried());
  }

  static Kit shipped(String name) {
    return new KitView(read(name), registry(), _ -> {});
  }

  /// A shipped kit as the Engine's reader gives it, with its grids and the bay of each section.
  static org.assemblyengine.engine.kit.Kit read(String name) {
    String file = "kits/" + name + ".aekit";
    try {
      // With no families of a block pack the reader judges no side or shape. `planTest` does, as it
      // solves with each kit on the pinned pack.
      var read =
          KitReader.read(
              "urban_infrastructure:" + file,
              Files.readAllBytes(Path.of("library/data", file)),
              registry(),
              null);
      if (read instanceof Outcome.Done<org.assemblyengine.engine.kit.Kit> done) {
        return done.value();
      }
      throw new AssertionError(read.toString());
    } catch (IOException unreadable) {
      throw new UncheckedIOException(unreadable);
    }
  }

  /// The blocks the shipped kits use, as the registry dump of a 1.20.1 site lists them.
  static Registry registry() {
    try {
      String blocks =
          Files.readString(Path.of("tests/shipped_kits_registry.json"))
              .replaceAll("(?m)^\\s+|\\n", "")
              .replace("\": {", "\":{");
      String dump =
          "{\"blocks\":" + blocks + ",\"game\":\"1.20.1\",\"mods\":{\"minecraft\":\"1.20.1\"}}";
      Parsed<Registry> parsed = Registry.read(dump.getBytes(StandardCharsets.UTF_8));
      if (parsed instanceof Parsed.Accepted<Registry> accepted) {
        return accepted.value();
      }
      throw new AssertionError(parsed.toString());
    } catch (IOException unreadable) {
      throw new UncheckedIOException(unreadable);
    }
  }
}
