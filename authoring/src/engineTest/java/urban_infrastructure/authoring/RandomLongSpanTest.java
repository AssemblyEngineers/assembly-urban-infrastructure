package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Outcome;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.engine.plan.lower.EngineLowering;
import org.assemblyengine.extension.api.space.Position;
import org.junit.jupiter.api.Test;

/// The arch, truss and suspension types and changed copies of them, solved over random level
/// ground, slopes, gorges and water on straight, slanted and bent lines drawn from a fixed seed. A
/// design either solves, with every block of it joined to the ground, or stops with a reason.
final class RandomLongSpanTest {
  private static final int COUNT = 243;

  /// What a line can be: along the grid, on a slant or with one bend.
  private enum Shape {
    STRAIGHT,
    SLANTED,
    BENT
  }

  private static final long SEED = 7;

  /// The designs with banks right under the deck: each type on each shape of line, twice.
  private static final int RIMS = 54;

  /// The rows of the check that a shipped type or a copy of one may fail: supports of different
  /// parts, such as a tower and an anchorage, that a short bend or a slant pushes into one block.
  private static final String TOWERS_MEET = "fail the check fixed_supports_are_apart";

  /// The same on a bend tight enough for the towers, which stand four blocks out, to reach over the
  /// road beyond it too. The check then names that row first and this one after it.
  private static final String TOWERS_MEET_OVER_THE_ROAD = "Also failed: fixed_supports_are_apart.";

  /// The text of each type by its name: the three that ship and copies of them.
  private static Map<String, String> types() {
    var types = new LinkedHashMap<String, String>();
    for (String type : List.of("std_arch", "std_truss", "std_suspension")) {
      types.put(type, TypeSources.library());
    }
    // The beams between the ribs hang on the guide `crown`, which has the rib's height at the
    // quarters, so a copy that moves the rib moves the crown with it.
    String crown = "up = 0 share = 3/20 up_middle = 3";
    copy(
        types,
        "arch_through",
        "std_arch",
        "up = -9 up_middle = 3",
        "up = -6 up_middle = 8",
        crown,
        "up = 4 share = 3/20 up_middle = 8");
    copy(
        types,
        "arch_low_deck",
        "std_arch",
        "up = -9 up_middle = 3",
        "up = -2 up_middle = 12",
        crown,
        "up = 8 share = 3/20 up_middle = 12");
    copy(types, "truss_tall", "std_truss", "up = 7", "up = 11");
    copy(types, "truss_short_bays", "std_truss", "every = 6 step", "every = 4 step");
    copy(types, "susp_tall", "std_suspension", "rise = 5", "rise = 14");
    copy(types, "susp_thirds", "std_suspension", "1/4", "1/3", "3/4", "2/3");
    return types;
  }

  private static void copy(Map<String, String> types, String name, String of, String... changes) {
    String all = TypeSources.library();
    int from = all.indexOf("bridge_type " + of + " {");
    String text =
        all.substring(from, all.indexOf("\n}", from) + 2)
            .replace("bridge_type " + of, "bridge_type " + name);
    for (int i = 0; i < changes.length; i += 2) {
      assertTrue(text.contains(changes[i]), name + ": " + changes[i]);
      text = text.replace(changes[i], changes[i + 1]);
    }
    types.put(name, all + "\n" + text + "\n");
  }

  /// A bridge on a line of one or two legs, over water, a gorge or level ground, or between banks
  /// that reach right under its deck.
  private static BridgeSite site(Random random, String type, Shape shape, boolean rim) {
    long leg = 8 + random.nextInt(48);
    boolean bent = shape == Shape.BENT;
    var corners = new ArrayList<Position>(List.of(new Position(0, 64, 0)));
    if (bent) {
      corners.add(new Position(leg, 64, 0));
      corners.add(new Position(leg, 64, Math.min(60, leg + random.nextInt(9))));
    } else {
      long aside = shape == Shape.SLANTED ? 1 + random.nextInt((int) Math.min(60, 2 * leg)) : 0;
      corners.add(new Position(2 * leg, 64, aside));
    }
    BridgeSite site = BridgeSite.straight(type, 2 * leg);
    site.bridge.put("path", List.copyOf(corners));
    if (bent) {
      site.bridge.put("radius", List.of(4L + random.nextInt((int) leg)));
    }
    site.bridge.put("width", 1L + 2 * random.nextInt(4));
    site.bridge.put("in_water", 1);
    site.engine = forms -> EngineLowering.lower(EngineSite.BOX, forms);
    if (rim) {
      long edge = 2 + random.nextInt(10);
      int bed = 20 + random.nextInt(30);
      site.ground = (x, z) -> onBank(x, z, leg, bent, edge) ? 63 : bed;
    } else {
      ground(site, random, leg, bent);
    }
    return site;
  }

  /// Lays a road on the path of a bridge and lets the bridge carry it.
  private static void carried(BridgeSite site) {
    site.road.put("line", site.bridge.remove("path"));
    site.road.put("width", site.bridge.remove("width"));
    if (site.bridge.containsKey("radius")) {
      site.road.put("radius", site.bridge.remove("radius"));
    }
    site.bridge.put("carries", "road");
  }

  /// Level ground, a slope, a gorge with level banks or wide water, one of the four.
  private static void ground(BridgeSite site, Random random, long leg, boolean bent) {
    int kind = random.nextInt(4);
    if (kind == 3) {
      int foot = 30 + random.nextInt(16);
      int rise = 1 + random.nextInt(16);
      site.ground = (x, _) -> foot + Math.clamp(x, 0, 2 * leg) * rise / (2 * leg);
      return;
    }
    if (kind == 0) {
      int height = 30 + random.nextInt(32);
      site.ground = (_, _) -> height;
      return;
    }
    if (kind == 1) {
      int bank = 40 + random.nextInt(18);
      site.ground = (x, z) -> onBank(x, z, leg, bent, 4) ? bank : 20;
      return;
    }
    site.ground = (x, z) -> onBank(x, z, leg, bent, 8) ? 46 : 38;
    for (long x = -30; x <= 2 * leg + 30; x++) {
      for (long z = -30; z <= 63; z++) {
        water(site, x, z, onBank(x, z, leg, bent, 8));
      }
    }
  }

  /// Whether a column is within some blocks along the line of one of its ends.
  private static boolean onBank(long x, long z, long leg, boolean bent, long edge) {
    long along = bent && z > leg / 2 ? leg + z : x;
    return along < edge || along > 2 * leg - edge;
  }

  /// Fills a column over its rock: dirt on a bank, and water on the bed.
  private static void water(BridgeSite site, long x, long z, boolean bank) {
    for (long y = bank ? 47 : 39; y <= (bank ? 56 : 50); y++) {
      site.blocks.put(new Position(x, y, z), bank ? "minecraft:dirt" : "minecraft:water");
    }
  }

  /// Whether a design solved, and what is wrong with what came of it.
  private record Judged(boolean solved, Optional<String> wrong) {}

  private static Judged judged(BridgeSite site) {
    return judged(site, new Outcome[1]);
  }

  private static Judged judged(BridgeSite site, Outcome[] told) {
    var laid = new AtomicReference<Lowered>();
    var engine = site.engine;
    site.engine =
        forms -> {
          var lowering = engine.apply(forms);
          // The largest of the lowerings of a solve is the whole structure.
          if (lowering instanceof Lowered lowered
              && (laid.get() == null || lowered.cells().size() > laid.get().cells().size())) {
            laid.set(lowered);
          }
          return lowering;
        };

    Outcome outcome = site.solve();
    told[0] = outcome;

    if (outcome instanceof Stopped stopped) {
      String reason = stopped.summary();
      boolean towersMeet =
          reason.contains(TOWERS_MEET) || reason.endsWith(TOWERS_MEET_OVER_THE_ROAD);
      boolean odd =
          reason.contains("cannot be planned") || reason.contains("fail the check") && !towersMeet;
      return new Judged(false, odd ? Optional.of(reason) : Optional.empty());
    }
    // A carried deck is not among the cells laid, and on a slant or a bend what stands beside it
    // can join only through it. The check judges that, by nothing_floats.
    int loose = !site.bridge.containsKey("carries") || straight(site) ? loose(site, laid.get()) : 0;
    String found = "it solves with " + loose + " loose blocks";
    return new Judged(true, loose > 0 ? Optional.of(found) : Optional.empty());
  }

  @Test
  void everyDesignSolvesWithEveryBlockJoinedOrStopsWithAReason() {
    var random = new Random(SEED);
    var types = types();
    var names = List.copyOf(types.keySet());
    var solved = new HashSet<String>();
    var wrong = new ArrayList<String>();
    for (int i = 0; i < COUNT; i++) {
      String type = names.get(i % names.size());
      Shape shape = Shape.values()[i / names.size() % Shape.values().length];
      BridgeSite site = site(random, type, shape, false);
      site.types = types.get(type);
      Judged judged = judged(site);
      if (judged.solved()) {
        solved.add(type + " " + shape);
      }
      judged.wrong().ifPresent(found -> wrong.add(type + ": " + found));
    }

    assertEquals(List.of(), wrong);
    // Each type solves on every shape of line for some of the designs.
    for (String type : names) {
      for (Shape shape : Shape.values()) {
        assertTrue(solved.contains(type + " " + shape), type + " " + shape + ": " + solved);
      }
    }
  }

  @Test
  void banksRightUnderTheDeckLeaveNoLegAndNoBraceWanting() {
    var random = new Random(SEED);
    var types = types();
    var names = List.copyOf(types.keySet());
    var solved = new HashSet<String>();
    var wrong = new ArrayList<String>();
    for (int i = 0; i < RIMS; i++) {
      String type = names.get(i % names.size());
      Shape shape = Shape.values()[i / names.size() % Shape.values().length];
      BridgeSite site = site(random, type, shape, true);
      site.types = types.get(type);
      if (i >= RIMS / 2) {
        carried(site);
      }
      Outcome[] outcome = new Outcome[1];
      Judged judged = judged(site, outcome);
      if (judged.solved()) {
        solved.add(type);
      } else {
        String reason = ((Stopped) outcome[0]).summary();
        if (reason.contains("takes every leg") || reason.contains("no built section")) {
          wrong.add(type + ": " + reason);
        }
      }
      judged.wrong().ifPresent(found -> wrong.add(type + ": " + found));
    }

    assertEquals(List.of(), wrong);
    assertEquals(types.keySet(), solved);
  }

  @Test
  void eachOfTheThreeTypesCarriesARoadOverOpenGroundAndFromBanksThatItLiesOn() {
    for (String type : List.of("std_arch", "std_truss", "std_suspension")) {
      for (int bank : new int[] {0, 10}) {
        BridgeSite site = BridgeSite.straight(type, 40);
        site.engine = forms -> EngineLowering.lower(EngineSite.BOX, forms);
        // Rock right under the road for some stations at each end, where the bridge builds nothing.
        site.ground = (x, _) -> x < bank || x > 40 - bank ? 63 : 40;
        carried(site);

        Judged judged = judged(site);

        assertTrue(judged.solved(), type + " " + bank);
        assertEquals(Optional.empty(), judged.wrong(), type + " " + bank);
      }
    }
  }

  @Test
  void leavesOutTheCrossbeamsWhereRockCarriesTheRoadIntoACutting() {
    // The road comes down from one bank into the other, and the truss stops short of the cutting,
    // whose rock reaches under the whole road or only under one side of it.
    for (long side : new long[] {Long.MIN_VALUE, -2}) {
      BridgeSite site = BridgeSite.straight("std_truss", 107);
      site.engine = forms -> EngineLowering.lower(EngineSite.BOX, forms);
      site.bridge.put("path", List.of(new Position(0, 64, 0), new Position(107, 47, 0)));
      site.ground = (x, z) -> x < 4 || x > 100 && z > side ? 63 : 23;
      site.bridge.put("width", 5L);
      carried(site);

      Judged judged = judged(site);

      assertTrue(judged.solved(), "rock from " + side);
      assertEquals(Optional.empty(), judged.wrong(), "rock from " + side);
    }
  }

  /// Whether the carried road runs along one axis.
  private static boolean straight(BridgeSite site) {
    var line = (List<?>) site.road.get("line");
    return line.size() == 2 && ((Position) line.getFirst()).z() == ((Position) line.getLast()).z();
  }

  /// The blocks of a structure that no chain of shared faces joins to natural ground.
  private static int loose(BridgeSite site, Lowered lowered) {
    var cells = lowered.cells();
    var built = new HashSet<Position>();
    cells.forEach((at, cell) -> {
      if (cell.part().isPresent()) {
        built.add(at);
      }
    });
    var joined = new HashSet<Position>();
    var next = new ArrayDeque<Position>();
    for (Position at : built) {
      for (Position beside : faces(at)) {
        String block = site.block(beside.x(), beside.y(), beside.z());
        boolean ground = block.equals("minecraft:stone") || block.equals("minecraft:dirt");
        if (!cells.containsKey(beside) && ground && joined.add(at)) {
          next.add(at);
        }
      }
    }
    while (!next.isEmpty()) {
      for (Position beside : faces(next.remove())) {
        if (built.contains(beside) && joined.add(beside)) {
          next.add(beside);
        }
      }
    }
    return built.size() - joined.size();
  }

  private static List<Position> faces(Position at) {
    return List.of(
        new Position(at.x() + 1, at.y(), at.z()),
        new Position(at.x() - 1, at.y(), at.z()),
        new Position(at.x(), at.y() + 1, at.z()),
        new Position(at.x(), at.y() - 1, at.z()),
        new Position(at.x(), at.y(), at.z() + 1),
        new Position(at.x(), at.y(), at.z() - 1));
  }
}
