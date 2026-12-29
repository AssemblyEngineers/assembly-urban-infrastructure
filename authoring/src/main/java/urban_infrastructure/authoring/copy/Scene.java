package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;

/// The built blocks of the boxes of a survey, told apart from the ground. It reads the world only
/// where asked, and everything it holds is in the order of x, then z, then y.
///
/// @param built the blocks somebody built, by position
/// @param world what a cell of the world is, also outside the boxes
/// @param usual the default state of each block of `built`, by its id
/// @param drawn whether a place is in a box as it was drawn, and not under one that was read
///   deeper. The deck is looked for and the kind of the thing is judged from those alone
record Scene(
    NavigableMap<Position, BlockState> built,
    Function<Position, Ground> world,
    Function<String, BlockState> usual,
    Predicate<Position> drawn) {
  /// A scene of boxes that were read as they were drawn.
  Scene(
      NavigableMap<Position, BlockState> built,
      Function<Position, Ground> world,
      Function<String, BlockState> usual) {
    this(built, world, usual, at -> true);
  }

  /// The scene with what was built in the boxes as they were drawn and nothing under them.
  Scene above() {
    var above = Scene.<BlockState>byPosition();
    built.forEach((at, state) -> {
      if (drawn.test(at)) {
        above.put(at, state);
      }
    });
    return new Scene(above, world, usual);
  }

  /// The order of every collection of positions of a survey.
  static int compare(Position a, Position b) {
    int x = Long.compare(a.x(), b.x());
    if (x != 0) {
      return x;
    }
    int z = Long.compare(a.z(), b.z());
    return z != 0 ? z : Long.compare(a.y(), b.y());
  }

  static <V> TreeMap<Position, V> byPosition() {
    return new TreeMap<>(Scene::compare);
  }

  static TreeSet<Position> positions() {
    return new TreeSet<>(Scene::compare);
  }

  /// The built blocks that stand on natural ground: in each run of built blocks, one on another,
  /// whose lowest has rock or soil directly under it, those of its first two blocks, as a footing
  /// and the column on it are. What is of a third lies on the support and is not part of it, unless
  /// it goes on in bands or mixed as [#banded] tells.
  NavigableSet<Position> grounded() {
    var changes = Scene.<Integer>byPosition();
    for (var entry : built.entrySet()) {
      Position at = entry.getKey();
      Position under = new Position(at.x(), at.y() - 1, at.z());
      Integer below = changes.get(under);
      if (below != null) {
        boolean same = builtAt(under).block().equals(entry.getValue().block());
        if (same || below == 0) {
          changes.put(at, same ? below : 1);
        }
      } else if (!built.containsKey(under) && bears(world.apply(under))) {
        changes.put(at, 0);
      }
    }
    var grounded = positions();
    grounded.addAll(changes.keySet());
    banded(grounded);
    return grounded;
  }

  /// Adds the rows in which the blocks of what stands on the ground go on over more than one
  /// change. A row of built blocks side by side is of the columns under it where it reaches no
  /// further than they do and holds only blocks of theirs, of which there are two or more: a girder
  /// that rests on a support runs on past it, and is left.
  private void banded(NavigableSet<Position> grounded) {
    var columns = new HashMap<Position, Set<String>>();
    for (Position at : grounded) {
      columns.computeIfAbsent(column(at), of -> new TreeSet<>()).add(builtAt(at).block());
    }
    var upward =
        new TreeSet<Position>(Comparator.comparingLong(Position::y).thenComparing(Scene::compare));
    upward.addAll(built.keySet());
    var seen = positions();
    for (Position at : upward) {
      Position under = new Position(at.x(), at.y() - 1, at.z());
      if (!grounded.contains(at) && !seen.contains(at) && grounded.contains(under)) {
        List<Position> row = row(at);
        seen.addAll(row);
        if (of(row, columns)) {
          grounded.addAll(row);
        }
      }
    }
  }

  /// The block at a place where one is built.
  private BlockState builtAt(Position at) {
    return requireNonNull(built.get(at));
  }

  private static Position column(Position at) {
    return new Position(at.x(), 0, at.z());
  }

  /// The built blocks side by side at one height with a block, itself among them.
  private List<Position> row(Position from) {
    var row = new ArrayList<Position>();
    var reached = positions();
    var next = new ArrayDeque<Position>();
    reached.add(from);
    next.add(from);
    while (!next.isEmpty()) {
      Position at = next.remove();
      row.add(at);
      for (Position beside :
          List.of(
              new Position(at.x() - 1, at.y(), at.z()),
              new Position(at.x() + 1, at.y(), at.z()),
              new Position(at.x(), at.y(), at.z() - 1),
              new Position(at.x(), at.y(), at.z() + 1))) {
        if (built.containsKey(beside) && reached.add(beside)) {
          next.add(beside);
        }
      }
    }
    return row;
  }

  private boolean of(List<Position> row, Map<Position, Set<String>> columns) {
    var theirs = new TreeSet<String>();
    for (Position at : row) {
      Set<String> under = columns.get(column(at));
      if (under == null) {
        return false;
      }
      theirs.addAll(under);
    }
    return theirs.size() > 1 && row.stream().allMatch(at -> theirs.contains(builtAt(at).block()));
  }

  private static boolean bears(Ground ground) {
    return ground == Ground.ROCK || ground == Ground.SOIL;
  }
}
