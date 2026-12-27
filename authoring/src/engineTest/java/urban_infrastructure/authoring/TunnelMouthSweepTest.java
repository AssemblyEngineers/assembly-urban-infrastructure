package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Solution;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;
import urban_infrastructure.Solved;
import urban_infrastructure.StructureRoles;

/// Tunnels on slanted and bent lines through a block of rock, with low ground before each end, so
/// that each gets its portals at an angle to the hill. From outside through both mouths, the clear
/// space of every station of the line holds no block of the tunnel, and no ground that the tunnel
/// does not ask an earthwork to cut.
final class TunnelMouthSweepTest {
  private static final Box BOUNDS = new Box(new Position(-30, 20, -60), new Position(100, 112, 60));

  /// The height of the clear space of the drawn type.
  private static final int HEIGHT = 7;

  /// One tunnel. The hill's face stands `in` stations inside each end, and at the near end it leans
  /// `lean` blocks for each block across the line.
  private record Tunnel(
      String form,
      long out,
      long up,
      long width,
      boolean carries,
      List<Position> path,
      List<Long> radii,
      double in,
      double lean) {}

  private static Position at(long x, long y, long z) {
    return new Position(x, y, z);
  }

  /// On a bend this tight, a block before the mouth is beside the clear space on one side of the
  /// station just inside it.
  @Test
  void aBendAtAMouthLeavesTheWayIn() {
    var bend =
        new Tunnel(
            "collar",
            3,
            1,
            7,
            false,
            List.of(at(0, 64, 0), at(10, 64, 0), at(10, 64, -29)),
            List.of(7L),
            5,
            0);

    assertEquals(Optional.of(List.of()), inTheWay(bend));
  }

  /// On this slant, a column of the way in has a station behind the portal as its nearest.
  @Test
  void aSlantedMouthHoldsNoGroundInTheWayIn() {
    var slant =
        new Tunnel(
            "headwall", 2, 2, 5, false, List.of(at(0, 64, 0), at(42, 64, 24)), List.of(), 7, 0);

    assertEquals(Optional.of(List.of()), inTheWay(slant));
  }

  @Test
  void noRandomTunnelStandsInItsOwnMouths() {
    var blocked = new ArrayList<String>();
    int solved = 0;
    for (long seed = 1; seed <= 400; seed++) {
      Tunnel tunnel = drawn(seed);
      Optional<List<String>> found = inTheWay(tunnel);
      if (found.isPresent()) {
        solved++;
        if (!found.get().isEmpty()) {
          blocked.add(seed + " " + tunnel + " " + found.get().getFirst());
        }
      }
    }

    assertEquals(List.of(), blocked);
    // Most lines can be built, so a pass is not for want of tunnels.
    assertTrue(solved > 300, "solved " + solved);
  }

  private static Tunnel drawn(long seed) {
    var random = new Random(seed * 7349 + 5);
    long width = List.of(1L, 2L, 3L, 4L, 5L, 5L, 7L, 9L).get(random.nextInt(8));
    String form = List.of("headwall", "headwall", "collar").get(random.nextInt(3));
    long out = random.nextInt(5);
    long up = random.nextInt(4);
    int shape = random.nextInt(5);
    boolean carries = random.nextInt(3) == 0;
    if (carries && width % 2 == 0) {
      width++;
    }
    if (carries && width < 3) {
      width = 3;
    }
    var path = new ArrayList<Position>();
    var radii = new ArrayList<Long>();
    int length = 24 + random.nextInt(24);
    path.add(at(0, 64, 0));
    switch (shape) {
      case 0 -> path.add(at(length, 64, 0));
      case 1 -> path.add(at(length, 64, random.nextInt(2 * length) - length));
      case 2 -> {
        int corner = 4 + random.nextInt(length - 6);
        path.add(at(corner, 64, 0));
        path.add(at(length, 64, (random.nextBoolean() ? 1 : -1) * (6 + random.nextInt(20))));
        radii.add((long) random.nextInt(12));
      }
      case 3 ->
          path.add(at(length, carries ? 64 + length / 7 : 64 + random.nextInt(length / 4), 0));
      default -> {
        int corner = 3 + random.nextInt(8);
        path.add(at(corner, 64, 0));
        path.add(at(corner, 64, (random.nextBoolean() ? 1 : -1) * (20 + random.nextInt(20))));
        radii.add((long) random.nextInt(corner));
      }
    }
    double in = random.nextInt(3) == 0 ? 0 : random.nextInt(9);
    double lean = random.nextInt(3) == 0 ? random.nextDouble() - 0.5 : 0;
    return new Tunnel(form, out, up, width, carries, path, radii, in, lean);
  }

  private static BridgeSite site(Tunnel tunnel) {
    var site = new BridgeSite();
    site.bounds = BOUNDS;
    site.engine = forms -> EngineLowering.lower(BOUNDS, forms);
    site.types +=
        """

        tunnel_type drawn {
          method = bored
          portal_form = %s
          portal_out = %d
          portal_up = %d
          min_cover = 2
          lining = [ { part = lining }, { part = lining where = roof },
            { part = invert where = floor } ]
        }
        """
            .formatted(tunnel.form(), tunnel.out(), tunnel.up());
    site.bridge.put("type", "drawn");
    if (tunnel.carries()) {
      site.road.put("line", tunnel.path());
      site.road.put("width", tunnel.width());
      if (!tunnel.radii().isEmpty()) {
        site.road.put("radius", tunnel.radii());
      }
      site.bridge.put("carries", "road");
    } else {
      site.bridge.put("path", tunnel.path());
      site.bridge.put("clear_width", tunnel.width());
      if (!tunnel.radii().isEmpty()) {
        site.bridge.put("radius", tunnel.radii());
      }
    }
    site.ground = ground(tunnel);
    return site;
  }

  /// Low ground before the face at each end, within reach of it, and rock everywhere else.
  private static java.util.function.LongBinaryOperator ground(Tunnel tunnel) {
    Position a = tunnel.path().getFirst();
    Position b = tunnel.path().get(1);
    Position z = tunnel.path().getLast();
    Position y = tunnel.path().get(tunnel.path().size() - 2);
    double ax = b.x() - a.x();
    double az = b.z() - a.z();
    double al = Math.hypot(ax, az);
    double zx = y.x() - z.x();
    double zz = y.z() - z.z();
    double zl = Math.hypot(zx, zz);
    long lower = tunnel.carries() ? 1 : 0;
    return (px, pz) -> {
      double fromNear =
          ((px - a.x()) * ax + (pz - a.z()) * az) / al
              - tunnel.lean() * ((pz - a.z()) * ax - (px - a.x()) * az) / al;
      double fromFar = ((px - z.x()) * zx + (pz - z.z()) * zz) / zl;
      if (fromNear < tunnel.in() - 0.5
          && fromNear > -26
          && Math.hypot(px - a.x(), pz - a.z()) < 30) {
        return 64 - lower;
      }
      return fromFar < tunnel.in() - 0.5 && Math.hypot(px - z.x(), pz - z.z()) < 26
          ? z.y() - lower
          : 100;
    };
  }

  /// What stands in the clear space of the line once the tunnel is built and its approaches are cut
  /// as it asks, or empty where the solve stops.
  private static Optional<List<String>> inTheWay(Tunnel tunnel) {
    BridgeSite site = site(tunnel);
    Outcome outcome = new StructureSolver(TunnelStructure::read).solve(site.problem(), null);
    if (outcome instanceof Stopped stopped) {
      // A line or a ground that no tunnel fits. A tunnel that fails its own check is not one.
      assertTrue(!stopped.summary().contains("fail the check"), stopped.summary());
      return Optional.empty();
    }
    var solution = assertInstanceOf(Solution.class, outcome);
    site.build(accept(site, solution));

    var cut = new HashMap<Position, Long>();
    for (Formation.Row row : Formation.decode(solution.others().getFirst().data()).rows()) {
      cut.merge(at(row.x(), 0, row.z()), (long) row.topY(), Math::max);
    }
    StructureLine line =
        TunnelStructure.read(site.problem(), StructureRecord.open(site.problem()).before()).line();
    var found = new ArrayList<String>();
    for (Position block : clearSpace(site, line, tunnel.width())) {
      BlockState there = site.now(block);
      Long top = cut.get(at(block.x(), 0, block.z()));
      boolean natural = !there.block().startsWith("test:");
      if (!there.block().endsWith(":air") && !(natural && top != null && top < block.y())) {
        found.add(there.block() + " at " + block.x() + ", " + block.y() + ", " + block.z());
      }
    }
    found.sort(null);
    return Optional.of(found);
  }

  /// Takes a solve as an editor does, for what a tunnel's solved file is made from.
  private static Solved accept(BridgeSite site, Solution solution) {
    ByteBuffer formation = solution.others().getFirst().data();
    Solved solved;
    try {
      solved =
          Solved.read(
              solution.data(),
              StructureRoles.ALL,
              urban_infrastructure.Tunnel.inputs(site.problem().element()),
              formation);
    } catch (LoweringRefusal refused) {
      throw new AssertionError(refused);
    }
    site.files.put("solved", solution.data());
    site.files.put("formation", formation);
    solution.storeFiles().forEach(store -> site.stores.put(store.name().filename(), store.data()));
    return solved;
  }

  /// The clear space of every station of a line, as the Engine lowers it.
  private static Set<Position> clearSpace(BridgeSite site, StructureLine line, long width) {
    long base = line.corners().getFirst().y();
    var stone = new BlockState("minecraft:stone", Map.of());
    var body = StructureRoles.ALL.getFirst();
    var keys = new ArrayList<Key>();
    for (int station = 0; station < line.stations().size(); station++) {
      long floor = line.stations().get(station).y() - base;
      // Stations side by side get parts of their own, so that the Engine joins none to the next.
      var part = Part.of(body, station % 2 == 0 ? "clear" : "clearx", stone);
      var sections = new ArrayList<Section>();
      for (long across = -((width - 1) / 2); across <= width / 2; across++) {
        sections.add(new Section(across, floor + 1, floor + HEIGHT, part, Optional.empty()));
      }
      keys.add(new Key(new Place.Station(station), sections));
    }
    List<Anchor> path =
        line.corners().stream()
            .<Anchor>map(corner -> new Anchor.At(at(corner.x(), base, corner.z())))
            .toList();
    var sweep =
        new Form.Sweep(
            path, line.radii(), Path.Laying.WALKED, List.of(), List.of(), keys, List.of());
    return assertInstanceOf(Lowered.class, site.problem().lower(List.of(sweep))).cells().keySet();
  }
}
