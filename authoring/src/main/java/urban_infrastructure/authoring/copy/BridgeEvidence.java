package urban_infrastructure.authoring.copy;

import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// A walkable roof can look like a deck. Ask how the space under it opens out before trusting an
/// automatic guess. A covered bridge has open spans under its deck even though it has a roof.
final class BridgeEvidence {
  /// The documented lake bridge matches 1042 of 1189 blocks. The cabin matches 307 of 408.
  private static final int MINIMUM_MATCH = 85;

  private BridgeEvidence() {}

  /// A room or a bore can be covered by a layer much wider than the space under it. Look from the
  /// center, below the built roof, along both sides of the space, rather than from its overhang.
  static boolean enclosed(Shape shape, Scene scene, Box box) {
    var reading = shape.reading();
    int enclosed = 0;
    int buried = 0;
    for (int i = 0; i <= shape.length(); i++) {
      var center = reading.line(i);
      var below = new Position(center.x(), center.y() - 1, center.z());
      while (scene.built().containsKey(below)) {
        below = new Position(below.x(), below.y() - 1, below.z());
      }
      if (scene.world().apply(below) != Ground.OPEN) {
        continue;
      }
      // The ridge of a cabin can be narrower than the room it covers.
      int width = Math.max(8, shape.deck().width());
      var left = side(scene, below, reading.course().eastward(), -1, width);
      var right = side(scene, below, reading.course().eastward(), 1, width);
      var above = new Position(center.x(), center.y() + 1, center.z());
      boolean covered = ground(scene.world().apply(above));
      // A ridge beyond a deck's edge is a boundary only where the ground covers the roof.
      if (left != Ground.OPEN
          && right != Ground.OPEN
          && (covered || !ground(left) && !ground(right))) {
        enclosed++;
        if (covered) {
          buried++;
        }
      }
    }
    if (enclosed * 2 <= shape.length() + 1) {
      return false;
    }
    if (buried * 2 > shape.length() + 1) {
      throw new Unreadable(
          "The box holds what looks like a tunnel. The space under the roof"
              + " is enclosed in the ground. Draw the box around a straight stretch of the passage."
              + " To read a bridge here, give kind = bridge.",
          box);
    }
    if (closed(scene, reading, 0, -1) && closed(scene, reading, shape.length(), 1)) {
      throw new Unreadable(
          "The box holds an enclosed building. Look for a bridge, wall or tunnel."
              + " If the roof is a deck, give kind = bridge.",
          box);
    }
    return true;
  }

  private static boolean ground(Ground ground) {
    return ground == Ground.ROCK || ground == Ground.SOIL;
  }

  /// A wall has to run down from the roof, not just meet its edge as a beam does.
  private static Ground side(Scene scene, Position center, boolean east, int sign, int width) {
    for (int n = 1; n <= width; n++) {
      var at =
          new Position(
              center.x() + (east ? 0 : sign * n), center.y(), center.z() + (east ? sign * n : 0));
      var here = scene.world().apply(at);
      if (here == Ground.OPEN) {
        continue;
      }
      for (int down = 1; down <= 2; down++) {
        if (scene.world().apply(new Position(at.x(), at.y() - down, at.z())) == Ground.OPEN) {
          return Ground.OPEN;
        }
      }
      return here;
    }
    return Ground.OPEN;
  }

  /// Check the end of the enclosed space under an overhanging roof.
  private static boolean closed(Scene scene, DeckReader.Reading reading, int station, int sign) {
    var center = reading.line(station);
    boolean east = reading.course().eastward();
    for (int n = 0; n <= 2; n++) {
      long x = center.x() - (east ? sign * n : 0);
      long z = center.z() - (east ? 0 : sign * n);
      var at = new Position(x, center.y() - 1, z);
      while (scene.built().containsKey(at)) {
        at = new Position(x, at.y() - 1, z);
      }
      if (ground(scene.world().apply(at))) {
        return true;
      }
    }
    return false;
  }

  /// A failed brace trial on an open roof needs a reason that makes sense to the surveyor.
  static Unreadable explain(Unreadable failure, boolean asked) {
    if (asked || !failure.getMessage().contains("braces:")) {
      return failure;
    }
    return new Unreadable(
        "The walkable layer may be the roof of a building. No bridge of"
            + " it can be built. Draw the box around the deck and its supports, or give kind"
            + " = bridge to see the layout reason. "
            + failure.getMessage(),
        failure.box());
  }

  /// A poor fit is evidence against a guess. A caller can still ask for a bridge explicitly.
  static void requireFit(BridgeComparison compared, Box box, String hints) {
    int matched = compared.found() - compared.missing().size() - compared.different().size();
    if (100L * matched < MINIMUM_MATCH * (long) compared.found()) {
      throw new Unreadable(
          "This could be a bridge or the roof of a building or tunnel."
              + " The bridge type draws only "
              + matched
              + " of "
              + compared.found()
              + " blocks as they are, leaving "
              + (compared.found() - matched)
              + " unexplained. Give kind = bridge to copy the bridge, or draw the box around"
              + " the structure alone."
              + hints,
          box);
    }
  }
}
