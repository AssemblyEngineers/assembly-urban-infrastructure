package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.EngineSite.at;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import earthworks.authoring.Refusal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// A built guide through random points stays in one piece over the Engine's lowering, on bends and
/// slants too, where the lines of two neighboring offsets need not touch face to face.
final class GuidePointsTest {
  private static final List<String> JOINS = List.of("straight", "steps", "smooth");
  private static final List<String> SIDES = List.of("center", "left", "right", "both");

  @Test
  void aGuideThatChangesAcrossIsOnePieceOnAnyLine() {
    var random = new Random(344);
    int laid = 0;
    for (int round = 0; round < 400 && laid < 200; round++) {
      String join = JOINS.get(random.nextInt(JOINS.size()));
      String side = SIDES.get(random.nextInt(SIDES.size()));
      String source = type(random, join, side);
      try {
        StructureLine line = line(random);
        TypeLayout layout =
            EngineSite.lay(
                source, BRIDGE, line, TypeDeck.section(new Name("deck_5")), Ground.level(80));
        var cells = EngineSite.lowered(List.of(layout.line().sweep())).cells();
        var guide = new HashSet<Position>();
        cells.forEach((position, cell) -> {
          if (cell.part()
              .map(part -> part.content().block().toString().contains("chord"))
              .orElse(false)) {
            guide.add(position);
          }
        });
        laid++;
        assertEquals(
            side.equals("both") ? 2 : 1,
            pieces(guide),
            "round " + round + " " + line.corners() + " " + line.radii() + " " + source);
      } catch (Refusal | LaidLine.Unlayable unfit) {
        // A line or a bend that cannot be laid at these offsets. Another one is drawn.
      }
    }
    assertTrue(laid >= 100, "laid " + laid);
  }

  /// A guide high over the deck, so that nothing else takes its cells.
  private static String type(Random random, String join, String side) {
    var places = new TreeSet<Integer>();
    int count = 2 + random.nextInt(5);
    while (places.size() < count) {
      places.add(1 + random.nextInt(96));
    }
    var points = new ArrayList<String>();
    for (int place : places) {
      points.add(
          "{ guide = g at = "
              + place
              + "/97 up = "
              + (random.nextInt(9) - 4)
              + " across = "
              + (random.nextInt(9) - 4)
              + " }");
    }
    return "bridge_type t { abutment = abutment guides = [ { name = g side = "
        + side
        + " across = 8 up = 12 wide = "
        + (1 + random.nextInt(3))
        + " join = "
        + join
        + " part = chord } ] points = [ "
        + String.join(", ", points)
        + " ] }";
  }

  /// A level line of two legs at random headings, half of them with an arc at the corner.
  private static StructureLine line(Random random) {
    var corners = new ArrayList<Position>(List.of(at(0, 100, 0)));
    double heading = random.nextDouble() * 2 * Math.PI;
    long x = 0;
    long z = 0;
    for (int leg = 0; leg < 2; leg++) {
      int length = 25 + random.nextInt(30);
      x += Math.round(length * Math.cos(heading));
      z += Math.round(length * Math.sin(heading));
      corners.add(at(x, 100, z));
      heading += (random.nextDouble() - 0.5) * Math.PI;
    }
    long radius = random.nextBoolean() ? 0 : 8 + random.nextInt(26);
    return EngineSite.line(corners, List.of(0L, radius, 0L));
  }

  /// How many pieces the cells make, joined face to face.
  private static int pieces(Set<Position> cells) {
    var left = new HashSet<>(cells);
    int pieces = 0;
    while (!left.isEmpty()) {
      pieces++;
      var next = new ArrayDeque<Position>(List.of(left.iterator().next()));
      while (!next.isEmpty()) {
        Position position = next.pop();
        if (left.remove(position)) {
          next.addAll(EngineSite.beside(position));
        }
      }
    }
    return pieces;
  }
}
