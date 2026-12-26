package urban_infrastructure.authoring.copy;

import earthworks.authoring.NaturalGround;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.SurveyProblem;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Setting;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.SupportWorld;

/// Reads the boxes of a survey and parts what was built in them from the ground: what Earthworks'
/// natural tables hold, with what grows on it, water and bedrock are the ground, and every other
/// block was built. A box is read deeper where something built in it goes on through its floor,
/// since a box that ends above the ground would cut the supports.
final class BoxReader {
  /// The most cells that the boxes may hold.
  static final long MOST_CELLS = 8_000_000;

  /// The stations between two looks at whether the job was cancelled.
  private static final int CHECKED = 4096;

  private final SurveyProblem problem;
  private final Job job;
  private final Predicate<String> natural;
  private final java.util.Set<String> extra = new java.util.TreeSet<>();
  private final java.util.Set<String> growing = NaturalGround.vegetation();
  private final Map<String, Optional<BlockState>> defaults = new java.util.HashMap<>();
  private final java.util.NavigableMap<Position, BlockState> built = Scene.byPosition();

  /// The count of the track rails left out, and where the first is.
  private int rails;

  private Position rail;

  /// The natural blocks that stand over open air, by id.
  private final Map<String, Integer> hanging = new TreeMap<>();

  private Position hung;

  /// The first built block with water beside it, or none.
  private Position wet;

  /// The built blocks at a side or the top of the boxes that go on past it.
  private final java.util.List<Position> cut = new java.util.ArrayList<>();

  /// The built blocks at the floor of the boxes that go on under it.
  private final java.util.List<Position> floor = new java.util.ArrayList<>();

  /// The blocks that can hold data, by id. They are not read as built.
  private final java.util.NavigableMap<Position, String> data = Scene.byPosition();

  /// The natural blocks that lie on built ones, by id.
  private final java.util.NavigableMap<Position, String> resting = Scene.byPosition();

  /// The natural blocks that are neither rock nor soil, as the logs and leaves of a tree are.
  private final java.util.NavigableMap<Position, String> growth = Scene.byPosition();

  /// What was read of the boxes.
  ///
  /// @param scene the built blocks and the ground
  /// @param notes a line for each thing that was left out
  /// @param growth the natural blocks that are neither rock nor soil, by their place
  /// @param data the blocks that can hold data, which no bridge can place
  /// @param resting the natural blocks that lie on built ones
  /// @param floor the built blocks at the floor of the boxes that go on under it
  /// @param world the block of a cell, also outside the boxes, air where the snapshot holds none
  /// @param rock whether a block is rock to the site, as the solver takes it
  record Read(
      Scene scene,
      List<String> notes,
      Map<Position, String> growth,
      NavigableMap<Position, String> data,
      NavigableMap<Position, String> resting,
      List<Position> floor,
      Function<Position, String> world,
      Predicate<String> rock) {
    /// What a stop of the survey adds of a box whose floor cuts, or nothing.
    String floorHint() {
      return floor.isEmpty() ? "" : " " + floorCut(floor);
    }

    /// What a stop of the survey adds, since the notes of a summary are then never read.
    String hints() {
      var hints = new StringBuilder(floorHint());
      if (!data.isEmpty()) {
        hints
            .append(" Blocks that can hold data are not read, since no bridge can place them: ")
            .append(named(data))
            .append(". Where they are part of the bridge, build it of other blocks there.");
      }
      return hints.toString();
    }

    /// The counts of some blocks by id, with where the first is.
    static String named(NavigableMap<Position, String> blocks) {
      var counts = new TreeMap<String, Integer>();
      blocks.values().forEach(block -> counts.merge(block, 1, Integer::sum));
      var named = new java.util.ArrayList<String>();
      counts.forEach((block, count) -> named.add(count + " of " + block));
      return String.join(", ", named) + ", the first at " + written(blocks.firstKey());
    }
  }

  /// The boxes as far as they lie within the site, which is what the snapshot holds of them.
  private final List<Box> drawn;

  /// The drawn boxes, deeper where what is built in them goes on through their floor.
  private final List<Box> boxes;

  private BoxReader(SurveyProblem problem, Job job, List<Box> drawn) {
    this.drawn = drawn;
    this.problem = problem;
    this.job = job;
    Setting listed = problem.setting(new Name("earthworks"), new Name("extra_natural"));
    if (listed.has()) {
      for (int i = 0; i < listed.count(); i++) {
        extra.add(listed.record(i).resourceId(new Name("block")));
      }
    }
    this.natural =
        SupportWorld.naturalBlocksOf(block ->
            NaturalGround.rock().contains(block)
                || NaturalGround.soil().contains(block)
                || growing.contains(block)
                || extra.contains(block));
    this.boxes = deepened(CopyStyle.watch(job, problem.boxes().getFirst()));
  }

  /// Each drawn box over the same area, its floor as deep as something built goes on through it. A
  /// box stays short of that where the site ends, where the snapshot does not hold its whole area,
  /// or where the boxes would then hold more cells than are read.
  private List<Box> deepened(Runnable watch) {
    long cells = drawn.stream().mapToLong(BoxReader::cells).sum();
    var deepened = new ArrayList<Box>();
    for (Box box : drawn) {
      long area = cells(box) / (box.max().y() - box.min().y() + 1);
      long floor = box.min().y();
      while (floor > problem.bounds().min().y()
          && cells + area <= MOST_CELLS
          && goesThrough(box, floor)
          && layerSeen(box, floor - 1)) {
        watch.run();
        floor--;
        cells += area;
      }
      deepened.add(new Box(new Position(box.min().x(), floor, box.min().z()), box.max()));
    }
    return deepened;
  }

  /// Whether something built at a height of a box stands on something built that no drawn box
  /// holds.
  private boolean goesThrough(Box box, long y) {
    for (long x = box.min().x(); x <= box.max().x(); x++) {
      for (long z = box.min().z(); z <= box.max().z(); z++) {
        var below = new Position(x, y - 1, z);
        if (stands(new Position(x, y, z))
            && drawn.stream().noneMatch(other -> holds(other, below))
            && stands(below)) {
          return true;
        }
      }
    }
    return false;
  }

  private boolean layerSeen(Box box, long y) {
    for (long x = box.min().x(); x <= box.max().x(); x++) {
      for (long z = box.min().z(); z <= box.max().z(); z++) {
        if (seen(new Position(x, y, z)).isEmpty()) {
          return false;
        }
      }
    }
    return true;
  }

  static Read read(SurveyProblem problem, Job job) {
    Box site = problem.bounds();
    List<Box> boxes = problem.boxes().stream().flatMap(box -> within(box, site).stream()).toList();
    if (boxes.isEmpty()) {
      throw new Unreadable("The box lies outside the site's bounds.", problem.boxes().getFirst());
    }
    long cells = boxes.stream().mapToLong(BoxReader::cells).sum();
    if (cells > MOST_CELLS) {
      throw new Unreadable(
          "The boxes hold "
              + cells
              + " blocks, more than the "
              + MOST_CELLS
              + " that are read. Put the box close around the structure.",
          problem.boxes().getFirst());
    }
    return new BoxReader(problem, job, boxes).read();
  }

  private static Optional<Box> within(Box box, Box site) {
    var min =
        new Position(
            Math.max(box.min().x(), site.min().x()),
            Math.max(box.min().y(), site.min().y()),
            Math.max(box.min().z(), site.min().z()));
    var max =
        new Position(
            Math.min(box.max().x(), site.max().x()),
            Math.min(box.max().y(), site.max().y()),
            Math.min(box.max().z(), site.max().z()));
    return min.x() <= max.x() && min.y() <= max.y() && min.z() <= max.z()
        ? Optional.of(new Box(min, max))
        : Optional.empty();
  }

  private static long cells(Box box) {
    return (box.max().x() - box.min().x() + 1)
        * (box.max().y() - box.min().y() + 1)
        * (box.max().z() - box.min().z() + 1);
  }

  private Read read() {
    long looked = 0;
    for (int i = 0; i < boxes.size(); i++) {
      Box box = boxes.get(i);
      for (long x = box.min().x(); x <= box.max().x(); x++) {
        for (long z = box.min().z(); z <= box.max().z(); z++) {
          for (long y = box.min().y(); y <= box.max().y(); y++) {
            if (++looked % CHECKED == 0 && job.cancelled()) {
              throw new Unreadable("The survey was cancelled.", box);
            }
            var at = new Position(x, y, z);
            if (y >= drawn.get(i).min().y() || !taken(i, at)) {
              take(at);
            }
          }
        }
      }
    }
    cut();
    var scene = new Scene(built, this::ground, block -> usual(block).orElseThrow());
    return new Read(
        scene,
        notes(),
        growth,
        data,
        resting,
        floor,
        at -> seen(at).orElse("minecraft:air"),
        this::rock);
  }

  /// Whether another box reads a cell that box `i` was deepened to, so that it is counted once.
  private boolean taken(int i, Position at) {
    return drawn.stream().anyMatch(box -> holds(box, at))
        || boxes.subList(0, i).stream().anyMatch(box -> holds(box, at));
  }

  /// Looks for what is built past the faces of the boxes, against a built block in them. A box that
  /// ends there reads only part of a structure.
  private void cut() {
    for (Position at : built.keySet()) {
      var around =
          List.of(
              new Position(at.x() - 1, at.y(), at.z()),
              new Position(at.x() + 1, at.y(), at.z()),
              new Position(at.x(), at.y(), at.z() - 1),
              new Position(at.x(), at.y(), at.z() + 1),
              new Position(at.x(), at.y() + 1, at.z()));
      if (around.stream().anyMatch(this::goesOn)) {
        cut.add(at);
      }
      if (goesOn(new Position(at.x(), at.y() - 1, at.z()))) {
        floor.add(at);
      }
    }
  }

  /// Whether something built stands at a place outside the boxes.
  private boolean goesOn(Position next) {
    return boxes.stream().noneMatch(box -> holds(box, next)) && stands(next);
  }

  /// Whether the snapshot holds a built block at a place.
  private boolean stands(Position at) {
    return seen(at).filter(block -> !air(block) && !natural.test(block)).isPresent();
  }

  private static boolean holds(Box box, Position at) {
    return at.x() >= box.min().x()
        && at.x() <= box.max().x()
        && at.y() >= box.min().y()
        && at.y() <= box.max().y()
        && at.z() >= box.min().z()
        && at.z() <= box.max().z();
  }

  private String block(Position at) {
    return problem
        .world()
        .block(Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z()));
  }

  /// The block of a cell outside the boxes, or nothing where the snapshot does not hold it.
  private Optional<String> seen(Position at) {
    try {
      return Optional.of(block(at));
    } catch (IllegalStateException uncaptured) {
      return Optional.empty();
    }
  }

  private Optional<BlockState> usual(String block) {
    return defaults.computeIfAbsent(block, problem::defaultBlockState);
  }

  private static boolean air(String block) {
    return block.equals("minecraft:air")
        || block.equals("minecraft:cave_air")
        || block.equals("minecraft:void_air");
  }

  private void take(Position at) {
    String block = block(at);
    if (air(block)) {
      return;
    }
    if (natural.test(block)) {
      hangs(at, block);
      lies(at, block);
      if (ground(at) == Ground.PLANT) {
        growth.put(at, block);
      }
      return;
    }
    Optional<BlockState> usual = usual(block);
    if (usual.isEmpty()) {
      throw new Unreadable(
          "The block "
              + block
              + " at "
              + written(at)
              + " is not in this site's block registry, so it cannot be described.",
          new Box(at, at));
    }
    // A track lies on a deck and is no part of what holds it.
    if (block.endsWith("rail") && usual.get().properties().containsKey("shape")) {
      rails++;
      rail = rail == null ? at : rail;
      return;
    }
    if (DataBlocks.holds(block)
        || problem
            .world()
            .hasBlockEntity(
                Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z()))) {
      data.put(at, block);
      return;
    }
    built.put(
        at,
        problem
            .world()
            .blockState(Math.toIntExact(at.x()), Math.toIntExact(at.y()), Math.toIntExact(at.z())));
    wade(at);
  }

  private void wade(Position at) {
    var beside =
        List.of(
            new Position(at.x() - 1, at.y(), at.z()),
            new Position(at.x() + 1, at.y(), at.z()),
            new Position(at.x(), at.y(), at.z() - 1),
            new Position(at.x(), at.y(), at.z() + 1));
    if (beside.stream().anyMatch(next -> seen(next).equals(Optional.of("minecraft:water")))) {
      wet = wet == null ? at : wet;
    }
  }

  private void hangs(Position at, String block) {
    if (growing.contains(block) || block.equals("minecraft:water")) {
      return;
    }
    if (seen(new Position(at.x(), at.y() - 1, at.z())).filter(BoxReader::air).isPresent()) {
      hanging.merge(block, 1, Integer::sum);
      hung = hung == null ? at : hung;
    }
  }

  /// Notes a natural block that lies on a built one, directly or on others that do. Cells are taken
  /// from the bottom of each column up, so what is under one has been seen.
  private void lies(Position at, String block) {
    Position under = new Position(at.x(), at.y() - 1, at.z());
    if (!block.equals("minecraft:water")
        && (built.containsKey(under) || resting.containsKey(under))) {
      resting.put(at, block);
    }
  }

  /// Whether a block is rock to the site: Earthworks' rock and what the site adds to the natural
  /// blocks that is no soil, as Earthworks takes it in a solve.
  private boolean rock(String block) {
    return block.equals("minecraft:bedrock")
        || NaturalGround.rock().contains(block)
        || extra.contains(block) && !NaturalGround.soil().contains(block);
  }

  private Ground ground(Position at) {
    if (built.containsKey(at)) {
      return Ground.BUILT;
    }
    String block = seen(at).orElse("minecraft:air");
    if (!natural.test(block) || block.equals("minecraft:water")) {
      return Ground.OPEN;
    }
    if (rock(block)) {
      return Ground.ROCK;
    }
    return NaturalGround.soil().contains(block) ? Ground.SOIL : Ground.PLANT;
  }

  private List<String> notes() {
    var notes = new java.util.ArrayList<String>();
    if (!drawn.equals(problem.boxes())) {
      notes.add("A box reaches past the site's bounds. Only what lies within them is read.");
    }
    deeper().ifPresent(notes::add);
    if (rails > 0) {
      notes.add(
          "Blocks of track rail left out: "
              + rails
              + ", the first at "
              + written(rail)
              + ": rails lie on a deck and are no part of the structure.");
    }
    if (!cut.isEmpty()) {
      notes.add(
          "The box cuts what is built: blocks at its faces go on past it, at "
              + cut.size()
              + " places, the first "
              + written(cut.getFirst())
              + ". Only what lies in the box is read.");
    }
    if (!floor.isEmpty()) {
      notes.add(floorCut(floor) + " Only what lies in the box is read.");
    }
    if (wet != null) {
      notes.add(
          "Water stands beside what is built, the first at "
              + written(wet)
              + ". A new bridge on this line writes in_water = yes where its supports stand in"
              + " water.");
    }
    if (!hanging.isEmpty()) {
      var held = new java.util.ArrayList<String>();
      hanging.forEach((block, count) -> held.add(count + " of " + block));
      notes.add(
          "Blocks of Earthworks' natural tables stand over open air ("
              + String.join(", ", held)
              + ", the first at "
              + written(hung)
              + "). They are taken for ground and are not copied.");
    }
    return notes;
  }

  /// How much deeper the boxes were read than they were given, or nothing where none was.
  private Optional<String> deeper() {
    long most = 0;
    long lowest = Long.MAX_VALUE;
    int count = 0;
    for (int i = 0; i < boxes.size(); i++) {
      long by = drawn.get(i).min().y() - boxes.get(i).min().y();
      if (by > 0) {
        most = Math.max(most, by);
        lowest = Math.min(lowest, boxes.get(i).min().y());
        count++;
      }
    }
    if (count == 0) {
      return Optional.empty();
    }
    String what = count == 1 ? "the box, so it was" : count + " boxes, so they were";
    String upTo = count == 1 ? "" : "up to ";
    return Optional.of(
        "What is built goes on through the floor of "
            + what
            + " read "
            + upTo
            + most
            + (most == 1 ? " block" : " blocks")
            + " deeper, down to y = "
            + lowest
            + ".");
  }

  private static String floorCut(List<Position> floor) {
    return "The floor of the box cuts what is built, at "
        + floor.size()
        + " places, the first "
        + written(floor.getFirst())
        + ": reach down to the ground, so that the supports are read.";
  }

  static String written(Position at) {
    return "(" + at.x() + ", " + at.y() + ", " + at.z() + ")";
  }
}
