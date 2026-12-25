package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static urban_infrastructure.authoring.EngineSite.at;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Function;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Gaps in the decks of lines with corners, over the Engine's own lowering, whose filling the
/// stand-in leaves out.
class CornerGapTest {
  @Test
  void leavesNoBlockInAGapBesideASharpCorner() {
    built(site("std_piers", 5, 34, 39, at(0, 64, 0), at(20, 64, 20), at(40, 64, 0)));
    built(site("std_piers", 5, 30, 33, at(0, 64, 0), at(30, 64, 0), at(8, 64, -24)));
    built(site("std_piers", 9, 30, 33, at(0, 64, 0), at(30, 64, 0), at(8, 64, -24)));
  }

  @Test
  void cutsAGapWhereTheLineCanBeLaidNoWiderThanTheDeck() {
    BridgeSite site = site("std_piers", 9, 8, 10, at(0, 64, 0), at(30, 64, 0), at(0, 64, 10));
    site.bridge.put("radius", List.of(1L));

    built(site);
  }

  @Test
  void keepsTheRestOfEachRunGivenUpForAGapAndFillsNoGapAgain() {
    // A gap just before a quarter turn, where runs of the arch and its parapet are given up.
    BridgeSite site = site("std_arch", 5, 21, 25, at(0, 64, 0), at(27, 64, 0), at(27, 64, 11));
    site.bridge.put("radius", List.of(2L));

    built(site);
  }

  @Test
  void keepsTheDecksOwnBlocksOutsideTheGaps() {
    // With the shipped kit, whose deck has blocks of more than one kind.
    var line =
        EngineSite.line(
            List.of(at(0, 100, 0), at(27, 100, 0), at(3, 100, 12), at(-11, 100, 12)),
            List.of(0L, 3L, 3L, 0L));
    Map<Position, BlockState> whole = deck(line, List.of());
    Map<Position, BlockState> gapped =
        deck(
            line,
            List.of(
                new TypeRequest.Gap(32, 33),
                new TypeRequest.Gap(45, 49),
                new TypeRequest.Gap(18, 21)));

    gapped.forEach((block, state) -> assertEquals(whole.get(block), state, block.toString()));
  }

  /// The blocks of the deck of a truss bridge 7 wide with these gaps.
  private static Map<Position, BlockState> deck(StructureLine line, List<TypeRequest.Gap> gaps) {
    var types = TypeText.read(EngineSite.builtIn("std_truss"));
    var type =
        StructureType.read(
            TypeSite.problem(types), new Name("std_truss"), StructureType.Kind.BRIDGE);
    var choices =
        new TypeRequest.Choices(
            OptionalLong.empty(),
            Optional.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            Optional.empty(),
            1,
            gaps);
    Function<List<Form>, Lowering> engine = forms -> EngineLowering.lower(EngineSite.BOX, forms);
    var request =
        new TypeRequest(
            line,
            engine,
            ShippedKitTest.shipped("plain_stone"),
            Ground.level(70),
            TypeSite.ROLES,
            TypeDeck.section(new Name("deck_7")),
            choices);
    var deck = new HashMap<Position, BlockState>();
    var lowered =
        assertInstanceOf(Lowered.class, engine.apply(TypeLayout.lay(type, request).forms()));
    lowered
        .cells()
        .forEach((block, cell) -> {
          if (DeckGaps.deck(cell)) {
            deck.put(block, cell.state());
          }
        });
    return deck;
  }

  /// A bridge on a path with one gap, over rock far below.
  private static BridgeSite site(String type, long width, long from, long to, Position... path) {
    BridgeSite site = BridgeSite.straight(type, 40);
    site.engine = forms -> EngineLowering.lower(EngineSite.BOX, forms);
    site.bridge.put("path", List.of(path));
    site.bridge.put("width", width);
    site.bridge.put("gaps", List.of(Map.of("from", from, "to", to)));
    return site;
  }

  private static void built(BridgeSite site) {
    site.build(site.accept(site.solved()));
  }
}
