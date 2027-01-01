package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.EngineSite.at;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;
import static urban_infrastructure.authoring.StructureType.Kind.TUNNEL;

import earthworks.authoring.Refusal;
import java.util.List;
import java.util.Random;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Rules of a layout that only the Engine's own lowering can show.
final class EngineRuleTest {
  private static final Ground BED = Ground.level(60);

  private static void requireDeck(StructureLine line, String section) {
    TypeLayout layout =
        EngineSite.lay(
            EngineSite.builtIn("std_piers"),
            BRIDGE,
            line,
            TypeDeck.section(new Name(section)),
            BED);
    line.requireDeckSteps(layout.deck(EngineSite.lowered(layout.forms())));
  }

  /// A parapet stands a block above the walked surface, which is what has to be climbed.
  @Test
  void aClimbingDeckWithParapetsIsNotTakenForASteppedOne() {
    var random = new Random(3);
    int laid = 0;
    for (int i = 0; i < 400; i++) {
      long dx = random.nextInt(81) - 40L;
      long dz = i % 3 == 0 ? 0 : random.nextInt(81) - 40L;
      long run = Math.max(Math.abs(dx), Math.abs(dz));
      if (run < 12) {
        continue;
      }
      long rise = 1 + random.nextInt((int) (run / 6));
      long width = 5 + 2L * random.nextInt(3);
      StructureLine line = EngineSite.straight(dx, rise, dz);
      try {
        line.requireSteps(-width / 2, width / 2);
      } catch (Refusal tooSteep) {
        continue;
      }
      assertDoesNotThrow(() -> requireDeck(line, "full_" + width), () -> line.corners() + "");
      laid++;
    }
    assertTrue(laid > 200, "laid " + laid);
  }

  @Test
  void aDeckThatReallyStepsTwoBlocksIsRefused() {
    StructureLine steep = EngineSite.straight(14, 30, 0);

    Refusal refused = assertThrows(Refusal.class, () -> requireDeck(steep, "full_5"));
    assertTrue(refused.getMessage().contains("steps 2 blocks"), refused.getMessage());
  }

  private static Refusal stop(String type, StructureLine line, TypeDeck deck) {
    return assertThrows(
        Refusal.class, () -> EngineSite.lay(EngineSite.builtIn(type), BRIDGE, line, deck, BED));
  }

  @Test
  void aBendBesideWhichTheEngineFillsAHostsBlockStopsWithTheBlockAndTheBend() {
    StructureLine line =
        EngineSite.part(
            List.of(at(11, 100, -14), at(11, 99, -42), at(-31, 105, 0), at(-1, 108, -1)),
            List.of(0L, 0L, 0L, 0L),
            98,
            112);

    Refusal refused = stop("std_piers", line, TypeDeck.carried(7, 2));

    assertTrue(
        refused.getMessage().matches("The Engine fills the block at .* beside the bend at .*"),
        refused.getMessage());
  }

  @Test
  void aHostsDeckThatCannotBeLaidPastABendStopsAsTheStructureWould() {
    StructureLine line =
        EngineSite.part(
            List.of(at(0, 100, -5), at(5, 99, -12), at(-35, 96, 28), at(-81, 89, 28)),
            List.of(0L, 0L, 0L, 0L),
            45,
            114);

    Refusal refused = stop("std_piers", line, TypeDeck.carried(9, 2));

    assertTrue(
        refused.getMessage().contains("where the line cannot be laid past a bend"),
        refused.getMessage());
  }

  /// The host starts 4 blocks from the edge of the site, where the structure's offsets would leave
  /// it, and turns away before the structure starts.
  @Test
  void aHostsLineMayRunNearTheEdgeOfTheSiteOutsideTheStructure() {
    long edge = EngineSite.BOX.min().z() + 4;
    List<Position> corners = List.of(at(0, 100, edge), at(60, 100, edge), at(60, 100, edge + 90));
    StructureLine line = EngineSite.part(corners, List.of(0L, 0L, 0L), 90, 140);
    String type =
        "bridge_type t { abutment = abutment"
            + " guides = [{ name = edge side = both across = 5 part = beam }] }";

    TypeLayout layout = EngineSite.lay(type, BRIDGE, line, TypeDeck.carried(5, 1), BED);

    assertTrue(!EngineSite.lowered(layout.forms()).cells().isEmpty());
  }

  /// Nothing but the sweep reaches a guide far from a deck of the bridge's own.
  @Test
  void anOffsetThatLeavesTheSiteStopsWithTheSideItIsOn() {
    StructureLine line = EngineSite.straight(40, 0, 0);
    Ground ground = Ground.level(60);
    var near = new Box(new Position(-8, 0, -8), new Position(48, 255, 8));
    String type =
        "bridge_type t { abutment = abutment"
            + " guides = [{ name = a side = right across = 12 part = beam }] }";

    Refusal refused =
        assertThrows(
            Refusal.class,
            () ->
                EngineSite.lay(
                    near, type, BRIDGE, line, TypeDeck.section(new Name("deck_5")), ground));

    assertEquals(
        "The structure reaches 14 to the right of its line, which leaves the assembly.",
        refused.getMessage());
  }

  @Test
  void aTunnelsDeckThatCannotBeLaidPastABendStopsTheSameWay() {
    StructureLine line =
        EngineSite.part(
            List.of(at(0, 100, -5), at(5, 99, -12), at(-35, 96, 28), at(-81, 89, 28)),
            List.of(0L, 0L, 0L, 0L),
            45,
            114);

    Refusal refused =
        assertThrows(
            Refusal.class,
            () ->
                EngineSite.lay(
                    EngineSite.builtIn("std_bored"),
                    TUNNEL,
                    line,
                    TypeDeck.carried(9, 2),
                    Ground.level(200)));

    assertTrue(
        refused.getMessage().contains("where the line cannot be laid past a bend"),
        refused.getMessage());
  }

  /// Behind this wall the stretch of station 6 is at x 3 and 4, z 2. Ground that stands above the
  /// top at one of them leaves the column, and takes away that of station 5, which is at x 3 alone.
  @Test
  void aColumnStandsWhileOneBlockOfItsStretchIsUnderTheTop() {
    Ground hill =
        new TypeCells.Uneven((_, _) -> 90, (x, z) -> x == 3 && z == 2 ? 110 : 90, 0, false);

    var built =
        EngineSite.lowered(
                EngineSite.lay(
                        "wall_type t { part = one top_height = 4 }",
                        StructureType.Kind.WALL,
                        EngineSite.straight(16, 0, 16),
                        TypeDeck.none(),
                        hill)
                    .forms())
            .cells()
            .keySet();

    assertTrue(built.contains(at(3, 104, 2)), "the column at x 3");
    assertTrue(built.contains(at(4, 104, 2)), "the column at x 4");
  }

  /// The two ways of saving single cells differ here. A brace passes through a block of a chord's
  /// stretch that is given up, and the chord ranks above it. Only what that stretch held saves the
  /// chord, since the pass over the whole lowering leaves every block of a brace alone. The truss
  /// here stands one block from the deck, as a copy may: the shipped one stands further out, where
  /// none of its webs passes through a chord like this.
  @Test
  void aChordKeepsABlockThatABracePassesThrough() {
    TypeLayout layout =
        EngineSite.lay(
            EngineSite.builtIn("std_truss").replace("across = 2", "across = 1"),
            BRIDGE,
            EngineSite.straight(10, 0, 3),
            TypeDeck.carried(3, 1),
            Ground.level(70));
    Position braced = at(8, 100, 5);

    var swept = EngineSite.lowered(List.of(layout.line().sweep())).cells();
    var all = EngineSite.lowered(layout.forms()).cells();

    assertEquals("test:web", swept.get(braced).state().block());
    assertEquals("test:chord", all.get(braced).state().block());
  }
}
