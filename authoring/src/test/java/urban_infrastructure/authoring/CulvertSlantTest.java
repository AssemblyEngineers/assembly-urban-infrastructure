package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Line;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// Culverts in channels that run at a slant to the grid, straight and round a bend. The barrel's
/// columns are those of the channel.
class CulvertSlantTest {
  private static final long SEED = 223;
  private static final long FIRST_Z = 4;
  private static final long BEND_Z = 23;
  private static final long LAST_Z = 43;

  /// The x of the channel's first and last point, its width, and the two ends of the path.
  private static final long[][] REVIEWED = {
    {27, 30, 3, 28, 15, 29, 33},
    {23, 36, 4, 26, 12, 33, 35},
    {31, 28, 3, 30, 13, 29, 33},
    {23, 34, 4, 26, 15, 31, 33},
    {25, 29, 3, 26, 15, 28, 33},
    {31, 29, 4, 31, 13, 30, 33},
    {31, 37, 3, 33, 15, 35, 33},
    {25, 28, 4, 26, 13, 27, 35},
    {28, 30, 3, 28, 12, 30, 35},
    {30, 38, 4, 32, 13, 36, 33},
    {31, 37, 3, 32, 13, 36, 35},
    {23, 36, 4, 26, 12, 33, 33},
  };

  /// A channel's points and width, and the points of the path that runs in it.
  private record Slant(List<Position> channel, long width, List<Position> path) {}

  @Test
  void theBarrelTakesTheColumnsOfASlantedChannel() {
    var slants = slants();
    var stopped = new ArrayList<String>();

    for (Slant slant : slants) {
      var site = new CulvertSite();
      site.path(slant.path().toArray(Position[]::new));
      site.body(at(0, FIRST_Z), at(0, LAST_Z), slant.width(), 63, 2);
      site.others.get("stream").put("points", slant.channel());
      switch (site.solve()) {
        case Solution solution -> assertInChannel(slant, site, solution);
        case Stopped stop -> {
          assertTrue(stop.summary().contains("pipe"), slant + ": " + stop.summary());
          stopped.add(slant + ": " + stop.summary());
        }
      }
    }

    assertEquals(52, slants.size());
    assertTrue(stopped.size() * 10 <= slants.size(), String.join("\n", stopped));
  }

  @Test
  void aPathThatDoesNotRunAlongItsChannelStopsAtThePath() {
    assertStopsAtPath("runs across stream", new Position(28, 63, 20), new Position(32, 63, 21));
    assertStopsAtPath(
        "leaves stream at X 33",
        new Position(30, 63, 10),
        new Position(34, 63, 20),
        new Position(30, 63, 30));
    assertStopsAtPath(
        "turns back along stream at X 28, Z 30",
        new Position(28, 63, 10),
        new Position(28, 63, 30),
        new Position(32, 63, 30),
        new Position(32, 63, 20));
  }

  private static void assertStopsAtPath(String said, Position... path) {
    var site = new CulvertSite();
    site.path(path);
    site.body(at(30, FIRST_Z), at(30, LAST_Z), 5, 63, 2);

    Stopped stopped = site.stopped();

    assertTrue(stopped.summary().contains(said), stopped.summary());
    assertEquals("path", stopped.stops().getFirst().subject().orElseThrow().member().text());
  }

  /// The barrel lies in the channel and fills its width away from the two ends, and nothing is
  /// built in the channel's water, at Y 62 and 63.
  private static void assertInChannel(Slant slant, CulvertSite site, Solution solution) {
    var planned = CulvertSite.planned(site.accept(solution));
    Set<Position> floor =
        planned.entrySet().stream()
            .filter(cell -> cell.getValue().block().equals("minecraft:polished_andesite"))
            .map(cell -> at(cell.getKey().x(), cell.getKey().z()))
            .collect(Collectors.toSet());
    var radii = Collections.nCopies(slant.channel().size(), 0L);
    Set<Position> channel =
        new Line(slant.channel(), radii)
            .cells(slant.width()).stream()
                .map(cell -> at(cell.at().x(), cell.at().z()))
                .collect(Collectors.toSet());

    var outside = floor.stream().filter(column -> !channel.contains(column)).toList();
    long first = slant.path().getFirst().z() + 2;
    long last = slant.path().getLast().z() - 2;
    var missed =
        channel.stream()
            .filter(column -> column.z() >= first && column.z() <= last && !floor.contains(column))
            .toList();
    var inWater =
        planned.entrySet().stream()
            .filter(cell -> cell.getKey().y() > 61 && cell.getKey().y() <= 63)
            .filter(cell -> !cell.getValue().block().equals(CulvertSite.AIR.block()))
            .filter(cell -> !cell.getValue().block().equals(CulvertSite.WATER.block()))
            .map(Map.Entry::getKey)
            .filter(at -> channel.contains(at(at.x(), at.z())))
            .toList();
    assertEquals(List.of(), inWater, slant + " builds in the water of its channel");
    assertEquals(List.of(), outside, slant + " has a floor outside its channel");
    assertEquals(List.of(), missed, slant + " leaves columns of its channel out");
  }

  /// The twelve slants of the review, and forty more of which every second one bends.
  private static List<Slant> slants() {
    var slants = new ArrayList<Slant>();
    for (long[] row : REVIEWED) {
      slants.add(
          new Slant(
              List.of(at(row[0], FIRST_Z), at(row[1], LAST_Z)),
              row[2],
              List.of(new Position(row[3], 63, row[4]), new Position(row[5], 63, row[6]))));
    }
    var random = new Random(SEED);
    for (int i = 0; i < 40; i++) {
      var channel = new ArrayList<Position>();
      channel.add(at(22 + random.nextInt(11), FIRST_Z));
      channel.add(at(28 + random.nextInt(13), LAST_Z));
      if (i % 2 == 1) {
        int aside = (1 + random.nextInt(4)) * (random.nextBoolean() ? 1 : -1);
        channel.add(1, at(on(channel, BEND_Z) + aside, BEND_Z));
      }
      long from = 12 + random.nextInt(4);
      long to = 33 + random.nextInt(4);
      var path = new ArrayList<Position>();
      path.add(new Position(on(channel, from), 63, from));
      if (i % 2 == 1) {
        path.add(new Position(on(channel, BEND_Z), 63, BEND_Z));
      }
      path.add(new Position(on(channel, to), 63, to));
      slants.add(new Slant(channel, 3 + i % 3, path));
    }
    return slants;
  }

  /// The x of the channel's line at `z`.
  private static long on(List<Position> channel, long z) {
    int next = 1;
    while (next < channel.size() - 1 && channel.get(next).z() < z) {
      next++;
    }
    Position from = channel.get(next - 1);
    Position to = channel.get(next);
    double along = (double) (z - from.z()) / (to.z() - from.z());
    return Math.round(from.x() + (to.x() - from.x()) * along);
  }

  private static Position at(long x, long z) {
    return new Position(x, 0, z);
  }
}
