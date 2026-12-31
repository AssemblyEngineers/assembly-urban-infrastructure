package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import earthworks.authoring.Formation;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
/// does not ask an earthwork to cut. At a mouth with a square face or a frame of even width, which
/// cross the columns of the line in steps, a block may jag into the edge of the clear width where
/// the front stands, so long as the way through stays open.
final class TunnelMouthSweepTest {
  private static final Box BOUNDS = new Box(new Position(-30, 20, -60), new Position(100, 112, 60));

  /// The height of the clear space of the drawn type.
  private static final int HEIGHT = 7;

  /// How far a block's jag reaches into the clear width, measured square to the line.
  private static final double JAG = 0.75;

  /// How many blocks past the station of its mouth, into the tunnel, a front reaches.
  private static final int REACH = 2;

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

  /// A solved tunnel as it stands once built.
  ///
  /// @param walked the clear space of every station of the line
  /// @param inTheWay the blocks of it that are not free
  private record Standing(
      BridgeSite site,
      Solution solution,
      StructureLine line,
      Set<Position> walked,
      Predicate<Position> solid,
      List<Position> inTheWay) {}

  /// One mouth of a standing tunnel.
  ///
  /// @param sign -1 at the near end and 1 at the far one
  /// @param at the cell of its station
  /// @param along how far along the line that station is
  /// @param shaped whether it has a square face or a frame of even width
  private record Mouth(int sign, Position at, double along, boolean shaped) {
    /// How far into the tunnel from this mouth a point of the line is.
    double into(double point) {
      return -sign * (point - along);
    }
  }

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
      Optional<Standing> standing = standing(tunnel);
      if (standing.isPresent()) {
        solved++;
        List<String> found = faults(tunnel, standing.get());
        if (!found.isEmpty()) {
          blocked.add(seed + " " + tunnel + " " + found.getFirst());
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
    return standing(tunnel)
        .map(standing ->
            standing.inTheWay().stream().map(block -> told(standing, block)).sorted().toList());
  }

  private static String told(Standing standing, Position block) {
    String there = standing.site().now(block).block();
    return there + " at " + block.x() + ", " + block.y() + ", " + block.z();
  }

  /// The tunnel built and its approaches cut, or empty where the solve stops.
  private static Optional<Standing> standing(Tunnel tunnel) {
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
    Predicate<Position> solid =
        block -> {
          BlockState there = site.now(block);
          Long top = cut.get(at(block.x(), 0, block.z()));
          boolean natural = !there.block().startsWith("test:");
          return !there.block().endsWith(":air") && !(natural && top != null && top < block.y());
        };
    StructureLine line =
        TunnelStructure.read(site.problem(), StructureRecord.open(site.problem()).before()).line();
    Set<Position> walked = clearSpace(site, line, tunnel.width());
    List<Position> inTheWay = walked.stream().filter(solid).toList();
    return Optional.of(new Standing(site, solution, line, walked, solid, inTheWay));
  }

  /// What a standing tunnel has wrong with its mouths. A mouth with neither shape has nothing in
  /// the clear space. One with a shape has nothing there but jags of its front, and lets a player
  /// through, and a thing of 3 by 3 by 3 where the clear width is 5 or more.
  private static List<String> faults(Tunnel tunnel, Standing standing) {
    var plan = new PlanLine(tunnel.path(), tunnel.radii());
    List<Mouth> mouths = List.of(mouth(standing, plan, -1), mouth(standing, plan, 1));
    var found = new ArrayList<String>();

    for (Position block : standing.inTheWay()) {
      Placed placed = plan.place(block);
      Mouth near =
          mouths.stream()
              .min(Comparator.comparingDouble(one -> Math.abs(one.into(placed.along()))))
              .orElseThrow();
      if (!near.shaped()
          || !jag(placed.aside(), tunnel.width())
          || near.into(placed.along()) > REACH) {
        found.add(told(standing, block));
      }
    }
    found.sort(null);

    double between = Math.abs(mouths.get(1).along() - mouths.get(0).along());
    double deep = Math.min(between / 2, tunnel.width() + 9);
    for (Mouth mouth : mouths) {
      if (!mouth.shaped()) {
        continue;
      }
      if (!passes(tunnel, standing, plan, mouth, deep, 1, 2)) {
        found.add("no way for a player through the mouth of sign " + mouth.sign());
      }
      if (tunnel.width() >= 5 && !passes(tunnel, standing, plan, mouth, deep, 3, 3)) {
        found.add("no way for a thing 3 wide through the mouth of sign " + mouth.sign());
      }
    }
    return found;
  }

  private static Mouth mouth(Standing standing, PlanLine plan, int sign) {
    String end = sign < 0 ? "near" : "far";
    String summary = standing.solution().summary();
    Matcher stands =
        Pattern.compile("The " + end + " portal stands at station (\\d+)").matcher(summary);
    assertTrue(stands.find(), summary);
    Position at = standing.line().stations().get(Integer.parseInt(stands.group(1)));
    boolean shaped =
        Pattern.compile(
                "The " + end + " mouth is on a slant and gets a (square face|frame of even width)")
            .matcher(summary)
            .find();
    return new Mouth(sign, at, plan.place(at).along(), shaped);
  }

  /// Whether a block this far to the side of the line is no more than a jag inside the clear width.
  private static boolean jag(double aside, long width) {
    long offset = aside < 0 ? (width - 1) / 2 : width / 2;
    return offset + 0.5 - Math.abs(aside) <= JAG;
  }

  /// Whether a thing `wide` by `wide` and `high` gets from before a mouth to `deep` blocks inside
  /// it, a block at a time, with its middle in the clear space.
  private static boolean passes(
      Tunnel tunnel,
      Standing standing,
      PlanLine plan,
      Mouth mouth,
      double deep,
      int wide,
      int high) {
    long floor = mouth.at().y();
    Position before = plan.cell(mouth.along() + mouth.sign() * 5, floor + 1);
    var seen = new HashSet<Position>(List.of(before));
    var queue = new ArrayDeque<Position>(seen);
    while (!queue.isEmpty()) {
      Position from = queue.remove();
      if (mouth.into(plan.place(from).along()) >= deep) {
        return true;
      }
      for (Position next : around(from)) {
        Placed placed = plan.place(next);
        double into = mouth.into(placed.along());
        // At the mouth and before it the way is open air, within a block of the clear width.
        boolean open =
            into < REACH
                && Math.abs(placed.aside()) <= tunnel.width() / 2 + 1.5
                && next.y() > floor
                && next.y() <= floor + HEIGHT;
        if (into >= -6
            && (open || standing.walked().contains(next))
            && !seen.contains(next)
            && free(standing.solid(), next, wide, high)) {
          seen.add(next);
          queue.add(next);
        }
      }
    }
    return false;
  }

  private static List<Position> around(Position of) {
    return List.of(
        at(of.x() - 1, of.y(), of.z()),
        at(of.x() + 1, of.y(), of.z()),
        at(of.x(), of.y() - 1, of.z()),
        at(of.x(), of.y() + 1, of.z()),
        at(of.x(), of.y(), of.z() - 1),
        at(of.x(), of.y(), of.z() + 1));
  }

  private static boolean free(Predicate<Position> solid, Position middle, int wide, int high) {
    for (long x = middle.x() - wide / 2; x <= middle.x() + wide / 2; x++) {
      for (long z = middle.z() - wide / 2; z <= middle.z() + wide / 2; z++) {
        for (long y = middle.y(); y < middle.y() + high; y++) {
          if (solid.test(at(x, y, z))) {
            return false;
          }
        }
      }
    }
    return true;
  }

  /// Where a column is against a line: how far along it, and how far to the side, positive to the
  /// right.
  private record Placed(double along, double aside) {}

  /// The line of a tunnel in plan with its arcs, sampled, running on straight past both ends.
  private static final class PlanLine {
    private static final double STEP = 0.02;

    /// Each sample as x, z, the way along x and z, and how far along the line.
    private final List<double[]> samples = new ArrayList<>();

    private final Map<Position, Placed> placed = new HashMap<>();

    private double x;
    private double z;
    private double along = -12;

    PlanLine(List<Position> corners, List<Long> radii) {
      double[] first = way(corners.get(0), corners.get(1));
      x = corners.getFirst().x() - 12 * first[0];
      z = corners.getFirst().z() - 12 * first[1];
      for (int i = 1; i < corners.size() - 1; i++) {
        Position corner = corners.get(i);
        double[] in = way(corners.get(i - 1), corner);
        double[] out = way(corner, corners.get(i + 1));
        long radius = radii.isEmpty() ? 0 : radii.get(i - 1);
        double turn = Math.atan2(in[0] * out[1] - in[1] * out[0], in[0] * out[0] + in[1] * out[1]);
        double tangent = radius * Math.tan(Math.abs(turn) / 2);
        straight(corner.x() - in[0] * tangent, corner.z() - in[1] * tangent);
        arc(Math.atan2(in[1], in[0]), turn, radius);
        x = corner.x() + out[0] * tangent;
        z = corner.z() + out[1] * tangent;
      }
      Position last = corners.getLast();
      double[] end = way(corners.get(corners.size() - 2), last);
      straight(last.x() + 12 * end[0], last.z() + 12 * end[1]);
    }

    private static double[] way(Position from, Position to) {
      double length = Math.hypot(to.x() - from.x(), to.z() - from.z());
      return new double[] {(to.x() - from.x()) / length, (to.z() - from.z()) / length};
    }

    private void straight(double toX, double toZ) {
      double length = Math.hypot(toX - x, toZ - z);
      double dx = (toX - x) / length;
      double dz = (toZ - z) / length;
      for (double run = 0; run < length; run += STEP) {
        samples.add(new double[] {x + run * dx, z + run * dz, dx, dz, along + run});
      }
      along += length;
      x = toX;
      z = toZ;
    }

    private void arc(double heading, double turn, long radius) {
      double length = radius * Math.abs(turn);
      int steps = (int) Math.ceil(length / STEP);
      for (int i = 0; i < steps; i++) {
        double way = heading + turn * (i + 0.5) / steps;
        x += Math.cos(way) * length / steps;
        z += Math.sin(way) * length / steps;
        along += length / steps;
        samples.add(new double[] {x, z, Math.cos(way), Math.sin(way), along});
      }
    }

    Placed place(Position cell) {
      return placed.computeIfAbsent(at(cell.x(), 0, cell.z()), this::nearest);
    }

    private Placed nearest(Position column) {
      double[] best =
          samples.stream()
              .min(
                  Comparator.comparingDouble(
                      sample -> Math.hypot(sample[0] - column.x(), sample[1] - column.z())))
              .orElseThrow();
      double right = best[2] * (column.z() - best[1]) - best[3] * (column.x() - best[0]);
      double away = Math.hypot(column.x() - best[0], column.z() - best[1]);
      return new Placed(best[4], Math.copySign(away, right));
    }

    /// The cell of the point so far along the line, at the height `y`.
    Position cell(double point, long y) {
      double[] best =
          samples.stream()
              .min(Comparator.comparingDouble(sample -> Math.abs(sample[4] - point)))
              .orElseThrow();
      return at(Math.round(best[0]), y, Math.round(best[1]));
    }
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
