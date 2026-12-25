package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static urban_infrastructure.authoring.EngineSite.at;
import static urban_infrastructure.authoring.StructureType.Kind.BRIDGE;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Types whose braces reach a host's deck, over curves and climbs drawn at random from fixed seeds,
/// so that the lines are the same on each run.
final class RandomLineTest {
  /// One type whose crossbeams and posts reach the deck, and the one whose hangers do.
  private static final List<String> TYPES = List.of("std_arch", "cable_stayed_fan");

  private static final int COUNT = 100;

  private static final List<StructureLine> CURVES = curves(286);

  private static final List<StructureLine> CLIMBS = climbs(287);

  /// The one of the curves that stops both types. A tight bend turns under the end of a line, which
  /// is then still in a column of the deck after it has moved two blocks, and takes a block of it.
  private static final List<Position> STOPPED =
      List.of(
          at(0, 100, 0), at(-57, 100, -12), at(-75, 100, 18), at(-78, 100, 52), at(-99, 100, 71));

  /// A second curve that stops the arch alone, in the same way. One of its hangers, which stand
  /// every 4 stations, is under a bend of radius 14.
  private static final List<Position> ARCH_STOPPED =
      List.of(
          at(0, 100, 0), at(1, 100, -42), at(-57, 100, -61), at(-71, 100, -30), at(-33, 100, 5));

  /// Level lines of 2 to 4 legs at random headings, with and without arcs, that a deck lays on.
  private static List<StructureLine> curves(long seed) {
    var random = new Random(seed);
    var lines = new ArrayList<StructureLine>();
    while (lines.size() < COUNT) {
      var corners = new ArrayList<Position>(List.of(at(0, 100, 0)));
      var radii = new ArrayList<Long>(List.of(0L));
      double heading = random.nextDouble() * 2 * Math.PI;
      int legs = 2 + random.nextInt(3);
      long x = 0;
      long z = 0;
      for (int leg = 0; leg < legs; leg++) {
        int length = 25 + random.nextInt(46);
        x += Math.round(length * Math.cos(heading));
        z += Math.round(length * Math.sin(heading));
        corners.add(at(x, 100, z));
        if (leg < legs - 1) {
          radii.add(random.nextInt(4) == 0 ? 0L : 8L + random.nextInt(33));
        }
        heading += (random.nextDouble() - 0.5) * Math.PI;
      }
      radii.add(0L);
      try {
        StructureLine line = EngineSite.line(corners, radii);
        requireHost(line);
        lines.add(line);
      } catch (Refusal | LaidLine.Unlayable | IllegalArgumentException unfit) {
        // A bend that cannot be laid. Another one is drawn.
      }
    }
    return lines;
  }

  /// Straight lines at random headings and lengths that climb or fall 1 block in 6 to 24.
  private static List<StructureLine> climbs(long seed) {
    var random = new Random(seed);
    var lines = new ArrayList<StructureLine>();
    while (lines.size() < COUNT) {
      double heading = random.nextDouble() * 2 * Math.PI;
      int length = 20 + random.nextInt(81);
      double longest = Math.max(Math.abs(Math.cos(heading)), Math.abs(Math.sin(heading)));
      long x = Math.round(length * Math.cos(heading) / longest);
      long z = Math.round(length * Math.sin(heading) / longest);
      int grade = 6 + random.nextInt(19);
      long rise = Math.max(1, length / grade) * (random.nextBoolean() ? 1 : -1);
      lines.add(EngineSite.straight(x, rise, z));
    }
    return lines;
  }

  /// Refuses a line that no bridge can carry: the plainest type has to lay out on a deck of its own
  /// and beside a host's.
  private static void requireHost(StructureLine line) {
    String piers = EngineSite.builtIn("std_piers");
    TypeDeck own = TypeDeck.section(new Name("deck_5"));
    EngineSite.lay(piers, BRIDGE, line, own, Ground.level(70));
    EngineSite.lay(piers, BRIDGE, line, TypeDeck.carried(5, 1), Ground.level(70));
  }

  /// Why a type stops on a line beside a host's deck, or nothing when it lays out. The fan is drawn
  /// one block in from where the fixture has it, so that its hangers start over the deck's edge.
  private static Optional<String> stop(String name, StructureLine line) {
    String source =
        EngineSite.builtIn(name)
            .replaceAll("max_span = \\d+", "max_span = 4096")
            .replace("side = both across = 2 part = beam", "side = both across = 1 part = beam")
            .replace("side = both across = 3 rise", "side = both across = 2 rise");
    try {
      EngineSite.lay(source, BRIDGE, line, TypeDeck.carried(5, 1), Ground.level(70));
    } catch (Refusal refused) {
      return Optional.of(refused.getMessage());
    }
    return Optional.empty();
  }

  @Test
  void theCurvesLayOutButForThoseWhoseLineEndsStayOnTheDeck() {
    for (String name : TYPES) {
      var stopped = new ArrayList<List<Position>>();
      for (StructureLine line : CURVES) {
        stop(name, line)
            .ifPresent(why -> {
              assertTrue(why.contains("which is the deck of the host"), why);
              stopped.add(line.corners());
            });
      }
      var expected = name.equals("std_arch") ? List.of(ARCH_STOPPED, STOPPED) : List.of(STOPPED);
      assertEquals(expected, stopped, name);
    }
  }

  @Test
  void theClimbsAndFallsAllLayOut() {
    for (String name : TYPES) {
      for (StructureLine line : CLIMBS) {
        assertEquals(Optional.empty(), stop(name, line), () -> name + " " + line.corners());
      }
    }
  }
}
