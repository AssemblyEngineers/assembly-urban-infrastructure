package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Tunnel;

/// Tunnels through random hills, along x at y 64 from x 0 to 40, each with a method, a form of
/// portal, a width and a cover. Where each portal stands is worked out from the ground by the test
/// itself, then the world with the tunnel in it and the approach cut is searched for air that a
/// block closes off outside the clear space, and the tunnel is solved again over it.
final class TunnelPortalRandomTest {
  private static final int END = 40;
  private static final int DESIGNS = 400;
  private static final List<String> FORMS = List.of("headwall", "collar", "flush");

  @Test
  void randomTunnelsStandTheirPortalsWhereTheCoverStarts() {
    var random = new Random(221);
    var told = new TreeMap<String, Integer>();
    for (int design = 0; design < DESIGNS; design++) {
      var drawn = Design.draw(random);
      BridgeSite site = drawn.site();
      Expected expected = drawn.expected(site);
      Outcome outcome = new StructureSolver(TunnelStructure::read).solve(site.problem(), null);
      String name = "design " + design + " " + drawn;
      if (outcome instanceof Stopped stopped) {
        assertTrue(expected.stops(), name + ": " + stopped.summary());
        told.merge("stopped: " + kind(stopped.summary()), 1, Integer::sum);
        continue;
      }
      var first = (Solution) outcome;
      assertTrue(!expected.stops(), name + " should stop: " + first.summary());
      for (String words : expected.words()) {
        assertTrue(first.summary().contains(words), name + " " + words + ": " + first.summary());
      }
      told.merge("solved", 1, Integer::sum);
      site.build(accept(site, first));
      cut(site, Formation.decode(first.others().getFirst().data()));
      requireNoGap(site, drawn, name);

      var again = new StructureSolver(TunnelStructure::read).solve(site.problem(), null);
      assertTrue(again instanceof Solution, name + ": " + again);
      assertEquals(first.summary(), ((Solution) again).summary(), name);
    }
    System.out.println("random portals: " + told);
    assertTrue(told.getOrDefault("solved", 0) > DESIGNS / 3, told.toString());
  }

  private static String kind(String summary) {
    return summary.replaceAll("-?\\d+", "N");
  }

  private record Design(
      String method, String form, int width, int cover, int[] heights, int cross) {
    static Design draw(Random random) {
      String method = random.nextInt(4) == 0 ? "covered" : "bored";
      String form = FORMS.get(random.nextInt(FORMS.size()));
      var heights = new int[END + 3];
      int height = 64 + random.nextInt(14) - 3;
      for (int k = 0; k < heights.length; k++) {
        height = Math.clamp(height + random.nextInt(5) - (k < heights.length / 2 ? 1 : 3), 58, 92);
        heights[k] = height;
      }
      return new Design(
          method,
          form,
          3 + 2 * random.nextInt(3),
          2 + random.nextInt(3),
          heights,
          random.nextInt(3) - 1);
    }

    /// The highest block of a column.
    long surface(long x, long z) {
      long along = heights[Math.clamp(x + 1, 0, END + 2)];
      return Math.clamp(along + cross * z / 4, 58, 92);
    }

    BridgeSite site() {
      var site = new BridgeSite();
      site.types +=
          """

          tunnel_type drawn {
            method = %s
            portal_form = %s
            min_cover = %d
            lining = [
              { part = lining }, { part = lining where = roof }, { part = invert where = floor }
            ]
          }
          """
              .formatted(method, form, cover);
      site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(END, 64, 0)));
      site.bridge.put("clear_width", (long) width);
      site.bridge.put("type", "drawn");
      site.ground = this::surface;
      return site;
    }

    /// What the ground says about a tunnel of this design. The lining is a block thick beside the
    /// clear space and two over it, so its top is at y 73.
    Expected expected(BridgeSite site) {
      var has = new boolean[END + 1];
      for (int x = 0; x <= END; x++) {
        has[x] = true;
        for (long z = -width / 2 - 1; z <= width / 2 + 1; z++) {
          has[x] &= surface(x, z) - 73 >= cover;
        }
      }
      if (method.equals("covered")) {
        return new Expected(false, List.of());
      }
      // A thin station no more than the width and two past one with the cover is the approach's.
      int near = 0;
      for (int x = 0; x <= END && x <= near + width + 2; x++) {
        near = has[x] ? near : x + 1;
      }
      int far = END;
      for (int x = END; x >= near && x >= far - width - 2; x--) {
        far = has[x] ? far : x - 1;
      }
      if (near > far) {
        return new Expected(true, List.of());
      }
      for (int x = near; x <= far; x++) {
        if (!has[x]) {
          return new Expected(true, List.of());
        }
      }
      return new Expected(false, List.of(words("near", 0, near, -1), words("far", END, far, 1)));
    }

    /// What the summary says of an end of a bored tunnel: `line` is the end of the line and `found`
    /// the first station with the cover from it.
    private String words(String end, int line, int found, int out) {
      boolean left = found != line;
      int station = left && form.equals("collar") ? found + out : found;
      int stations = Math.abs(station - line);
      String after =
          stations > 0
              ? ", with "
                  + stations
                  + (stations == 1 ? " station" : " stations")
                  + " left to the approach."
              : ".";
      if (form.equals("flush")) {
        return stations > 0
            ? "The " + end + " mouth is at station " + station + " of the line" + after
            : "";
      }
      boolean open = left || surface(found + out, 0) <= 64;
      return open
          ? "The " + end + " portal stands at station " + station + " of the line" + after
          : "The " + end + " end, at station " + station + " of the line, faces ground";
    }

    @Override
    public String toString() {
      return method + " " + form + " width " + width + " cover " + cover + " cross " + cross;
    }
  }

  private record Expected(boolean stops, List<String> words) {}

  /// Takes down every column of the rows that is higher than its row asks, as an earthwork does.
  private static void cut(BridgeSite site, Formation.Decoded asked) {
    for (Formation.Row row : asked.rows()) {
      for (long y = 100; y > row.topY(); y--) {
        var at = new Position(row.x(), y, row.z());
        String block = site.now(at).block();
        if (!block.equals("minecraft:air") && !block.startsWith("test:")) {
          site.put(at, new BlockState("minecraft:air", Map.of()));
        }
      }
    }
  }

  /// No air is under a block in a column beside or over the tunnel, but in the clear space, from
  /// the floor of the tunnel up.
  private static void requireNoGap(BridgeSite site, Design drawn, String name) {
    for (long x = -6; x <= END + 6; x++) {
      for (long z = -drawn.width() - 6; z <= drawn.width() + 6; z++) {
        boolean covered = false;
        for (long y = 100; y >= 64; y--) {
          var at = new Position(x, y, z);
          if (!site.now(at).block().equals("minecraft:air")) {
            covered = true;
          } else if (covered) {
            boolean inside = Math.abs(z) <= drawn.width() / 2 && y >= 65 && y <= 71;
            assertTrue(inside, name + ": a gap at " + x + " " + y + " " + z);
          }
        }
      }
    }
  }

  private static void accept(BridgeSite site, Solution solution, ByteBuffer formation) {
    site.files.put("solved", solution.data());
    site.files.put("formation", formation);
    for (var store : solution.storeFiles()) {
      site.stores.put(store.name().filename(), store.data());
    }
  }

  private static Solved accept(BridgeSite site, Solution solution) {
    ByteBuffer formation = solution.others().getFirst().data();
    Solved solved;
    try {
      solved =
          Solved.read(
              solution.data(),
              StructureRoles.ALL,
              Tunnel.inputs(site.problem().element()),
              formation);
    } catch (LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
    accept(site, solution, formation);
    return solved;
  }
}
