package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.EngineSite.at;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.LoweredCell;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.StructureForms;

/// A section with `into_deck` on lines that are not along an axis, read from the blocks that the
/// Engine lowers from the finished sweep and the saved cells. The deck is two blocks deep.
final class IntoDeckTest {
  private static final String CROSSHEAD =
      "every = 9 spacing = fixed start = 4 into_deck = yes follows = g part = light";

  private static Map<String, StructureLine> lines() {
    var lines = new TreeMap<String, StructureLine>();
    lines.put("straight", EngineSite.straight(30, 0, 0));
    lines.put("slant", EngineSite.straight(30, 0, 12));
    lines.put("diagonal", EngineSite.straight(24, 0, 24));
    lines.put(
        "bend",
        EngineSite.line(
            List.of(at(0, 100, 0), at(20, 100, 0), at(20, 100, 20)), List.of(0L, 8L, 0L)));
    lines.put("climb", EngineSite.straight(30, 8, 0));
    lines.put("fall", EngineSite.straight(30, -8, 0));
    lines.put("climbing slant", EngineSite.straight(30, 8, 12));
    return lines;
  }

  /// A crosshead 5 wide in the two blocks under the surface, the upper of which is the deck's.
  private static String crosshead() {
    var records = new StringBuilder();
    for (int across = -2; across <= 2; across++) {
      for (int up = -2; up <= -1; up++) {
        records.append("{ across = %d up = %d %s },".formatted(across, up, CROSSHEAD));
      }
    }
    return records.toString();
  }

  private static Map<Position, LoweredCell> blocks(StructureLine line, String records) {
    return blocks(line, "deep_5", records);
  }

  private static Map<Position, LoweredCell> blocks(
      StructureLine line, String deck, String records) {
    TypeLayout layout =
        EngineSite.lay(
            "bridge_type t { abutment = abutment guides = [ { name = g } ] sections = [ "
                + records
                + " ] }",
            BRIDGE,
            line,
            TypeDeck.section(new Name(deck)),
            Ground.level(20));
    return blocks(layout);
  }

  private static Map<Position, LoweredCell> blocks(TypeLayout layout) {
    return EngineSite.lowered(
            StructureForms.forms(Closing.bare(layout.line().sweep()), layout.cells()))
        .cells();
  }

  private static Set<Position> of(Map<Position, LoweredCell> blocks, String block) {
    return blocks.entrySet().stream()
        .filter(cell -> cell.getValue().state().block().equals(block))
        .map(Map.Entry::getKey)
        .collect(Collectors.toSet());
  }

  private static Set<Position> surface(Map<Position, LoweredCell> blocks) {
    return blocks.entrySet().stream()
        .filter(
            cell -> cell.getValue().part().orElseThrow().role().equals(TypeSite.ROLES.surface()))
        .map(Map.Entry::getKey)
        .collect(Collectors.toSet());
  }

  /// A crosshead drawn at three stations. On a slant and a diagonal neighboring stations share
  /// blocks, and on a climb the cells that join it are its own too.
  @Test
  void theCrossheadTakesEveryBlockThatItSharesWithTheDeck() {
    var counts = new TreeMap<String, Integer>();
    lines()
        .forEach((name, line) -> {
          var taken = blocks(line, crosshead());
          var held = blocks(line, crosshead().replace("into_deck = yes", "into_deck = no"));
          assertEquals(surface(held), surface(taken), name);
          assertEquals(held.keySet(), taken.keySet(), name);
          counts.put(name, of(taken, "test:light").size());
        });

    assertEquals(
        Map.of(
            "straight",
            30,
            "slant",
            58,
            "diagonal",
            54,
            "bend",
            52,
            "climb",
            30,
            "fall",
            30,
            "climbing slant",
            56),
        counts);
  }

  /// A deck one block deep has nothing under its surface for a level crosshead to share.
  @Test
  void theCrossheadIsAsWholeAsUnderADeckWithNoUnderside() {
    lines()
        .forEach((name, line) -> {
          if (line.stations().getFirst().y() == line.stations().getLast().y()) {
            var free =
                blocks(line, "deck_5", crosshead().replace("into_deck = yes", "into_deck = no"));
            assertEquals(of(free, "test:light"), of(blocks(line, crosshead()), "test:light"), name);
          }
        });
  }

  /// Only the deck gives blocks up. Between two records the first row wins, as elsewhere.
  @Test
  void anEarlierRecordKeepsItsBlocks() {
    String first = "{ part = sill follows = g across = 3 up = -2 },";
    String second = "{ part = light follows = g across = 2 up = -2 into_deck = yes }";

    lines()
        .forEach((name, line) -> {
          var held = blocks(line, first + second.replace("into_deck = yes", "into_deck = no"));
          var taken = blocks(line, first + second);
          assertTrue(of(taken, "test:sill").containsAll(of(held, "test:sill")), name);
        });
  }

  /// Across a gap a record holds cells beside the surface of the stations next to it, and what
  /// fills the deck's gaps saves blocks of the deck by themselves. The surface stays as it is, and
  /// a block that was saved before is replaced, not saved twice.
  @Test
  void aGapKeepsTheSurfaceAndSavesEachBlockOnce() {
    String records =
        "{ part = light follows = g across = 3 up = -2 every = 7 spacing = fixed start = 3 long = 2"
            + " into_deck = yes }, { part = sill follows = g across = -1 into_deck = yes },"
            + " { section = room follows = g across = 3 up = -1 into_deck = yes }";

    TypeLayout held = gapped(records.replace("into_deck = yes", "into_deck = no"));
    TypeLayout taken = gapped(records);

    assertEquals(surface(blocks(held)), surface(blocks(taken)));
    assertEquals(
        taken.cells().size(), taken.cells().stream().map(SolvedCell::at).distinct().count());
  }

  /// A diagonal bridge 7 wide with a gap in its deck.
  private static TypeLayout gapped(String records) {
    var types =
        TypeText.read(
            "bridge_type t { abutment = abutment floating = yes guides = [ { name = g } ] sections"
                + " = [ "
                + records
                + " ] }");
    var type = StructureType.read(TypeSite.problem(types), new Name("t"), BRIDGE);
    var gap =
        new TypeRequest.Choices(
            OptionalLong.empty(),
            Optional.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            Optional.empty(),
            1,
            List.of(new TypeRequest.Gap(9, 12)));
    return TypeLayout.lay(
        type,
        new TypeRequest(
            EngineSite.straight(30, 0, 30),
            forms -> EngineLowering.lower(EngineSite.BOX, forms),
            TypeSite.kit(),
            Ground.level(20),
            TypeSite.ROLES,
            TypeDeck.section(new Name("full_7")),
            gap));
  }

  @Test
  void anAirCellClearsTheDecksUndersideThere() {
    lines()
        .forEach((name, line) -> {
          var cleared = blocks(line, "{ section = room follows = g up = -1 into_deck = yes }");
          var held = blocks(line, "{ section = room follows = g up = -1 }");
          assertEquals(surface(held), surface(cleared), name);
          assertEquals(0, of(cleared, "test:deck").size() - surface(cleared).size(), name);
        });
  }
}
