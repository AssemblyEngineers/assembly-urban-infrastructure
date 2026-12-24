package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static urban_infrastructure.authoring.EngineSite.at;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.kit.KitPainter;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.sync.protocol.Registry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureForms;

/// Holds the blocks of saved lines to what the Engine gives the same lines as braces: which part
/// has a block that more than one thing reaches, and how a block is turned.
final class SavedLineTest {
  /// Hangers from towers to edge beams, crossbeams between the towers and short upright posts on
  /// the edge beams, which the Engine turns by the way their station faces. A chord in the plane of
  /// the hangers stops short of the ends of the farthest ones, which pass through it, and beside a
  /// carried deck the edge beam under those ends loses stretches off the axes.
  private static final String CROSSED =
      """
      bridge_type crossed {
        abutment = anchorage
        guides = [
          { name = edge side = both across = 1 part = beam },
          { name = chord side = both across = 1 up = 4 from = 3/16 to = 13/16 part = chord }
        ]
        supports = [
          { name = tower part = tower at = 1/2 side = both across = 2 rise = 6 share_rise = 1/5 long = 2 footing = footing }
        ]
        braces = [
          { brace = %s from = tower from_across = -1 to = edge reach = 1/8 },
          { brace = %s from = tower from_across = -1 to = edge reach = -1/8 },
          { brace = %s from = tower from_across = -1 to = edge reach = 3/8 },
          { brace = %s from = tower from_across = -1 to = edge reach = -3/8 },
          { brace = %s from = tower to = tower to_side = opposite },
          { brace = %s from = edge to = edge every = 4 from_up = 2 }
        ]
      }
      """;

  private static final Function<List<Form>, Lowering> PLAIN =
      forms -> EngineLowering.lower(EngineSite.BOX, forms);

  /// How far under the line the sections stand that the braces of a reference are placed from.
  private static final long UNDER = -80;

  /// Slants in every direction, level and climbing, and two bends.
  private static List<StructureLine> lines() {
    var lines = new ArrayList<StructureLine>();
    int[][] directions = {
      {2, 1}, {1, 2}, {-2, 1}, {-1, 2}, {2, -1}, {1, -2}, {-2, -1}, {-1, -2}, {1, 1}, {-1, -1},
      {-1, 1}, {1, -1}, {3, 1}, {-3, -5}, {5, 3}, {-1, 3}
    };
    for (int[] direction : directions) {
      int longer = Math.max(Math.abs(direction[0]), Math.abs(direction[1]));
      for (long length : new long[] {30, 61}) {
        long x = Math.round((double) length * direction[0] / longer);
        long z = Math.round((double) length * direction[1] / longer);
        lines.add(EngineSite.straight(x, 0, z));
        lines.add(EngineSite.straight(x, length / 9, z));
      }
    }
    lines.add(EngineSite.turn(20, 1));
    lines.add(EngineSite.turn(40, -1));
    return lines;
  }

  @Test
  void aSavedLineTakesTheBlocksThatItWouldTakeAsABrace() {
    String source = CROSSED.formatted("hanger", "hanger", "hanger", "hanger", "crossbeam", "post");
    var met = new TreeSet<String>();
    for (StructureLine line : lines()) {
      TypeLayout layout =
          EngineSite.lay(source, BRIDGE, line, TypeDeck.carried(5, 1), Ground.level(40));

      Map<Position, LoweredCell> braced = asBraces(layout, line, PLAIN);
      Map<Position, LoweredCell> laid = lowered(PLAIN, layout.forms());
      Set<Position> host = EngineSite.hostDeck(line, 5, 1);
      for (BraceLine one : layout.braceLines()) {
        for (Position block : one.blocks()) {
          if (!host.contains(block)) {
            assertEquals(braced.get(block), laid.get(block), () -> line.corners() + " " + block);
          }
        }
      }
      met.addAll(onSavedLines(layout, laid));
    }

    assertEquals(Set.of("test:beam", "test:chord", "test:hanger", "test:post", "test:tower"), met);
  }

  /// The kinds of block that stand where saved lines run.
  private static Set<String> onSavedLines(TypeLayout layout, Map<Position, LoweredCell> laid) {
    return layout.braceLines().stream()
        .filter(BraceLine::saved)
        .flatMap(line -> line.blocks().stream())
        .filter(laid::containsKey)
        .map(block -> laid.get(block).state().block())
        .collect(Collectors.toSet());
  }

  @ParameterizedTest
  @ValueSource(strings = {"plain_stone", "modern_concrete"})
  void stairsAndLogsOfSavedLinesAreTurnedAsThoseOfBraces(String kit) {
    String source = CROSSED.formatted("stairs", "log", "stairs", "log", "stairs", "stairs");
    Registry registry = ShippedKitTest.registry();
    Function<List<Form>, Lowering> turning =
        forms -> EngineLowering.lower(EngineSite.BOX, forms, registry);
    var stairs = new TreeSet<String>();
    var logs = new TreeSet<String>();
    for (StructureLine line : lines()) {
      TypeLayout layout =
          layWith(source, line, stairsAndLogs(ShippedKitTest.shipped(kit)), turning);

      Map<Position, LoweredCell> braced = asBraces(layout, line, turning);
      Map<Position, LoweredCell> laid = lowered(turning, layout.forms());
      for (SolvedCell cell : layout.lineCells()) {
        LoweredCell mine = laid.get(cell.at());
        assertEquals(braced.get(cell.at()), mine, () -> line.corners() + " " + cell.at());
        BlockState state = mine.state();
        if (state.block().endsWith("_stairs")) {
          stairs.add(state.properties().get("facing"));
        } else if (state.block().endsWith("_log")) {
          logs.add(state.properties().get("axis"));
        }
      }
    }

    assertEquals(Set.of("east", "north", "south", "west"), stairs);
    assertFalse(logs.size() < 2, () -> "the logs of saved lines were never turned: " + logs);
  }

  private static Map<Position, LoweredCell> lowered(
      Function<List<Form>, Lowering> engine, List<Form> forms) {
    return assertInstanceOf(Lowered.class, engine.apply(forms)).cells();
  }

  private static TypeLayout layWith(
      String source, StructureLine line, Kit kit, Function<List<Form>, Lowering> engine) {
    var types = TypeText.read(source);
    var name = new Name(types.keySet().iterator().next());
    var type = StructureType.read(TypeSite.problem(types), name, BRIDGE);
    return TypeLayout.lay(
        type,
        new TypeRequest(
            line, engine, kit, Ground.level(40), TypeSite.ROLES, TypeDeck.carried(5, 1)));
  }

  /// A kit with two braces more, one of stairs on every slope and one of logs that lie along x.
  private static Kit stairsAndLogs(Kit kit) {
    var stairs =
        new BlockState("minecraft:spruce_stairs", Map.of("facing", "east", "half", "bottom"));
    var log = new BlockState("minecraft:stripped_spruce_log", Map.of("axis", "x"));
    Map<String, BlockState> added = Map.of("stairs", stairs, "log", log);
    return (Kit)
        Proxy.newProxyInstance(
            Kit.class.getClassLoader(),
            new Class<?>[] {Kit.class},
            (_, method, arguments) -> {
              BlockState block =
                  arguments != null && arguments[0] instanceof Name name
                      ? added.get(name.text())
                      : null;
              if (block != null && method.getName().equals("hasBrace")) {
                return true;
              }
              if (block != null && method.getName().equals("brace")) {
                Name name = (Name) arguments[0];
                Part part = ((KitPainter) arguments[1]).paint(name, block).orElseThrow();
                return new Brace.Parts(part);
              }
              try {
                return method.invoke(kit, arguments);
              } catch (InvocationTargetException thrown) {
                throw thrown.getCause();
              }
            });
  }

  /// The structure with every line as a brace of its sweep, in the order of the layout. Each end is
  /// placed from a section of its own far under the line, on the column that the line is placed
  /// from, which stands in for that column where the host's deck took it.
  private static Map<Position, LoweredCell> asBraces(
      TypeLayout layout, StructureLine line, Function<List<Form>, Lowering> engine) {
    Form.Sweep sweep = layout.line().sweep();
    long base = line.corners().getFirst().y();
    var walk =
        new Walk(
            line.corners().stream().map(corner -> at(corner.x(), base, corner.z())).toList(),
            line.radii(),
            engine,
            sweep.keys().stream()
                .flatMap(key -> key.sections().stream())
                .findFirst()
                .orElseThrow()
                .part(),
            line.first(),
            line.last());
    var anchors = new ArrayList<List<Section>>();
    for (int station = 0; station < walk.stations(); station++) {
      anchors.add(new ArrayList<>());
    }
    var braces = new ArrayList<Brace>();
    for (BraceLine one : layout.braceLines()) {
      var ends = new ArrayList<Brace.End>();
      for (BraceLine.End end : List.of(one.from(), one.to())) {
        var name = new Name("reference_" + braces.size() + "_" + ends.size());
        anchors.get(end.station()).add(anchor(sweep, end.column(), name));
        ends.add(new Brace.End(name, across(walk, end), end.at().y() - base - UNDER));
      }
      braces.add(
          new Brace(
              ends.getFirst(),
              ends.getLast(),
              one.to().station() - one.from().station(),
              walk.stations(),
              one.from().station(),
              one.parts()));
    }
    var reference =
        new Form.Sweep(
            sweep.path(),
            sweep.radii(),
            sweep.laying(),
            sweep.profile(),
            sweep.slots(),
            keys(sweep, anchors),
            braces);
    List<SolvedCell> others =
        layout.cells().stream().filter(cell -> !layout.lineCells().contains(cell)).toList();
    return lowered(engine, StructureForms.forms(reference, others));
  }

  private static Section anchor(Form.Sweep sweep, long column, Name name) {
    Part some =
        sweep.keys().stream()
            .flatMap(key -> key.sections().stream())
            .findFirst()
            .orElseThrow()
            .part();
    var part = Part.of(some.role(), "a", new BlockState("minecraft:stone", Map.of()));
    return new Section(column, UNDER, UNDER, part, java.util.Optional.of(name));
  }

  /// How far a line's end is to the right of its column's cell.
  private static long across(Walk walk, BraceLine.End end) {
    Position cell = walk.cell(end.column(), end.station());
    Position ahead = Walk.step(walk.station(end.station()).facing());
    return (end.at().x() - cell.x()) * -ahead.z() + (end.at().z() - cell.z()) * ahead.x();
  }

  /// A key for every station: the sections of the sweep there, and then the anchors.
  private static List<Key> keys(Form.Sweep sweep, List<List<Section>> anchors) {
    var keys = new ArrayList<Key>();
    List<Section> held = List.of();
    int next = 0;
    for (int station = 0; station < anchors.size(); station++) {
      while (next < sweep.keys().size()
          && ((Place.Station) sweep.keys().get(next).at()).index() <= station) {
        held = sweep.keys().get(next).sections();
        next++;
      }
      var sections = new ArrayList<>(held);
      sections.addAll(anchors.get(station));
      keys.add(new Key(new Place.Station(station), sections));
    }
    return keys;
  }
}
