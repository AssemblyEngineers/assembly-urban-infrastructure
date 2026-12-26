package urban_infrastructure.authoring.copy;

import earthworks.authoring.NaturalGround;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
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
/// block was built.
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

  /// The built blocks at a face of the boxes that go on past it.
  private final java.util.List<Position> cut = new java.util.ArrayList<>();

  /// The natural blocks that are neither rock nor soil, as the logs and leaves of a tree are.
  private final java.util.NavigableMap<Position, String> growth = Scene.byPosition();

  /// What was read of the boxes.
  ///
  /// @param scene the built blocks and the ground
  /// @param notes a line for each thing that was left out
  /// @param growth the natural blocks that are neither rock nor soil, by their place
  record Read(Scene scene, List<String> notes, Map<Position, String> growth) {}

  /// The boxes as far as they lie within the site, which is what the snapshot holds of them.
  private final List<Box> boxes;

  private BoxReader(SurveyProblem problem, Job job, List<Box> boxes) {
    this.boxes = boxes;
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
    for (Box box : boxes) {
      for (long x = box.min().x(); x <= box.max().x(); x++) {
        for (long z = box.min().z(); z <= box.max().z(); z++) {
          for (long y = box.min().y(); y <= box.max().y(); y++) {
            if (++looked % CHECKED == 0 && job.cancelled()) {
              throw new Unreadable("The survey was cancelled.", box);
            }
            take(new Position(x, y, z));
          }
        }
      }
    }
    cut();
    var scene = new Scene(built, this::ground, block -> usual(block).orElseThrow());
    return new Read(scene, notes(), growth);
  }

  /// Looks for what is built past the sides and the top of the boxes, against a built block in
  /// them. A box that ends there reads only part of a structure.
  private void cut() {
    for (Position at : built.keySet()) {
      for (Position next :
          List.of(
              new Position(at.x() - 1, at.y(), at.z()),
              new Position(at.x() + 1, at.y(), at.z()),
              new Position(at.x(), at.y(), at.z() - 1),
              new Position(at.x(), at.y(), at.z() + 1),
              new Position(at.x(), at.y() + 1, at.z()))) {
        if (boxes.stream().noneMatch(box -> holds(box, next))
            && seen(next).filter(block -> !air(block) && !natural.test(block)).isPresent()) {
          cut.add(at);
          break;
        }
      }
    }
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

  private Ground ground(Position at) {
    if (built.containsKey(at)) {
      return Ground.BUILT;
    }
    String block = seen(at).orElse("minecraft:air");
    if (!natural.test(block) || block.equals("minecraft:water")) {
      return Ground.OPEN;
    }
    if (NaturalGround.rock().contains(block) || block.equals("minecraft:bedrock")) {
      return Ground.ROCK;
    }
    return NaturalGround.soil().contains(block) || extra.contains(block)
        ? Ground.SOIL
        : Ground.PLANT;
  }

  private List<String> notes() {
    var notes = new java.util.ArrayList<String>();
    if (!boxes.equals(problem.boxes())) {
      notes.add("A box reaches past the site's bounds. Only what lies within them is read.");
    }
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

  static String written(Position at) {
    return "(" + at.x() + ", " + at.y() + ", " + at.z() + ")";
  }
}
