package urban_infrastructure.authoring.copy;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.NavigableSet;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// Where separate structures of different kinds stand in one box, compare the numbers of their
/// built blocks. Keep the full scene for a single kind, including separate pieces such as lamps.
record Kinds(KindFinder.Kind kind, BoxReader.Read read, String other) {
  /// The kind a caller asks for takes precedence over the guess.
  static Kinds of(BoxReader.Read read, KindFinder.Kind asked, Runnable watch) {
    Scene scene = read.scene();
    var left = Scene.positions();
    left.addAll(scene.built().keySet());
    var choices = new ArrayList<Kinds>();
    while (!left.isEmpty()) {
      watch.run();
      var piece = joined(scene, left);
      if (longEnough(piece) && piece.built().keySet().stream().anyMatch(scene.drawn())) {
        choices.add(new Kinds(KindFinder.find(piece), read.with(piece), ""));
      }
    }
    if (choices.stream().map(Kinds::kind).distinct().count() < 2) {
      return new Kinds(asked == null ? KindFinder.find(scene) : asked, read, "");
    }

    var chosen =
        choices.stream()
            .filter(choice -> asked == null || choice.kind == asked)
            .max(java.util.Comparator.comparingInt(choice -> choice.read.scene().built().size()))
            .orElse(null);
    if (chosen == null) {
      return new Kinds(asked, read, "");
    }
    var names =
        choices.stream()
            .map(Kinds::kind)
            .filter(kind -> kind != chosen.kind)
            .distinct()
            .map(kind -> kind.name().toLowerCase(java.util.Locale.ROOT))
            .toList();
    return new Kinds(
        chosen.kind,
        chosen.read,
        "The box also holds a "
            + String.join(" and a ", names)
            + ". Only the "
            + chosen.kind.name().toLowerCase(java.util.Locale.ROOT)
            + " is copied.");
  }

  /// A pillar or tower can have many blocks without making a line of its own.
  private static boolean longEnough(Scene scene) {
    var xs = scene.built().keySet().stream().mapToLong(Position::x).summaryStatistics();
    var zs = scene.built().keySet().stream().mapToLong(Position::z).summaryStatistics();
    return Math.max(xs.getMax() - xs.getMin(), zs.getMax() - zs.getMin()) + 1
        >= Straight.LEAST_STRETCH;
  }

  /// A step between two stations can touch only at an edge. A disconnected support can still be
  /// part of the same bridge, so units smaller than a straight stretch do not decide the kind.
  private static Scene joined(Scene scene, NavigableSet<Position> left) {
    var cells = Scene.<BlockState>byPosition();
    var queue = new ArrayDeque<Position>();
    queue.add(left.pollFirst());
    while (!queue.isEmpty()) {
      var at = queue.removeFirst();
      cells.put(at, scene.built().get(at));
      for (int dx = -1; dx <= 1; dx++) {
        for (int dz = -1; dz <= 1; dz++) {
          for (int dy = -1; dy <= 1; dy++) {
            var next = new Position(at.x() + dx, at.y() + dy, at.z() + dz);
            if (left.remove(next)) {
              queue.add(next);
            }
          }
        }
      }
    }
    return new Scene(cells, scene.world(), scene.usual(), scene.drawn());
  }
}
