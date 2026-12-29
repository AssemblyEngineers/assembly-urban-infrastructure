package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.NavigableSet;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// Where separate structures of different kinds stand in one box, compare the numbers of their
/// built blocks. Keep the full scene for a single kind, including separate pieces such as lamps.
record Kinds(KindFinder.Kind kind, BoxReader.Read read, String other) {
  /// The kind a caller asks for takes precedence over the guess.
  static Kinds of(BoxReader.Read read, KindFinder.@Nullable Kind asked, Runnable watch) {
    Scene scene = read.scene();
    var left = Scene.positions();
    left.addAll(scene.built().keySet());
    var choices = new ArrayList<Kinds>();
    var tunnel = takeTunnel(read, watch, left, choices);
    while (!left.isEmpty()) {
      watch.run();
      var piece = joined(scene, left);
      if (longEnough(piece) && piece.built().keySet().stream().anyMatch(scene.drawn())) {
        if (tunnel != null && continues(tunnel, piece)) {
          choices.add(new Kinds(KindFinder.Kind.TUNNEL, read.with(piece), ""));
          continue;
        }
        var kind = KindFinder.find(piece);
        if (kind == KindFinder.Kind.BRIDGE
            && (corner(read, piece, choices, watch)
                || split(read, piece, choices, asked == null))) {
          continue;
        }
        choices.add(new Kinds(kind, read.with(piece), ""));
      }
    }
    if (choices.stream().map(Kinds::kind).distinct().count() < 2) {
      if (asked == null && tunnel != null) {
        return new Kinds(KindFinder.Kind.TUNNEL, read, "");
      }
      return new Kinds(asked == null ? KindFinder.find(scene) : asked, read, "");
    }

    var chosen =
        choices.stream()
            .filter(choice -> asked == null || choice.kind == asked)
            .max(java.util.Comparator.comparingInt(choice -> choice.read.scene().built().size()))
            .orElse(null);
    if (chosen == null) {
      // Without an asked kind every piece stays in, so one is chosen.
      return new Kinds(requireNonNull(asked), read, "");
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

  /// Count the lining separately from a span overhead, even when it touches the roof.
  private static @Nullable TunnelLine takeTunnel(
      BoxReader.Read read, Runnable watch, NavigableSet<Position> left, ArrayList<Kinds> choices) {
    var scene = read.scene();
    var tunnel = TunnelLine.find(read, watch);
    if (tunnel != null) {
      var inside = Scene.<BlockState>byPosition();
      var mouths = tunnel.face(scene, 0);
      mouths.addAll(tunnel.face(scene, tunnel.rows().size() - 1));
      int depth = tunnel.roofDepth(scene);
      for (var at : scene.built().keySet()) {
        if (tunnel.includes(at, mouths, depth)) {
          inside.put(at, scene.built().get(at));
          left.remove(at);
        }
      }
      var piece = new Scene(inside, scene.world(), scene.usual(), scene.drawn());
      choices.add(new Kinds(KindFinder.Kind.TUNNEL, read.with(piece), ""));
    }
    return tunnel;
  }

  /// A bend can leave a longer piece outside the straight stretch. Count it with the tunnel where
  /// the roof continues into that piece, instead of guessing a bridge from its top.
  private static boolean continues(TunnelLine tunnel, Scene piece) {
    int last = tunnel.rows().size() - 1;
    return piece.built().containsKey(tunnel.beyondRoof(0, -1)) && tunnel.continues(piece, 0, -1)
        || piece.built().containsKey(tunnel.beyondRoof(last, 1))
            && tunnel.continues(piece, last, 1);
  }

  /// A wall can touch a bridge at one corner without sharing any of its stations. A long grounded
  /// stretch beyond the deck's end counts separately from the span.
  private static boolean corner(
      BoxReader.Read read, Scene scene, ArrayList<Kinds> choices, Runnable watch) {
    var layer = Walkable.deck(scene);
    var xs = layer.stream().mapToLong(Position::x).summaryStatistics();
    var zs = layer.stream().mapToLong(Position::z).summaryStatistics();
    boolean x = span(xs) >= span(zs);
    var span = deckSpan(layer, x);
    var wall = Scene.<BlockState>byPosition();
    var bridge = Scene.<BlockState>byPosition();
    scene
        .built()
        .forEach((at, state) -> {
          long u = x ? at.x() : at.z();
          long v = x ? at.z() : at.x();
          boolean beyond = u < span.first || u > span.last;
          boolean aside = v < span.left || v > span.right;
          (beyond && aside ? wall : bridge).put(at, state);
        });
    if (wall.isEmpty()) {
      return false;
    }
    var piece = new Scene(wall, scene.world(), scene.usual(), scene.drawn());
    if (!longEnough(piece)
        || wall.keySet().stream().noneMatch(scene.drawn())
        || KindFinder.find(piece) != KindFinder.Kind.WALL) {
      return false;
    }
    // The end of a footing can project past its own top. A wall at a corner runs across
    // the span, with a length of its own in that direction.
    var line = WallLine.find(read.with(piece), watch);
    if (line == null || line.alongX() == x) {
      return false;
    }
    choices.add(new Kinds(KindFinder.Kind.WALL, read.with(piece), ""));
    choices.add(
        new Kinds(
            KindFinder.Kind.BRIDGE,
            read.with(new Scene(bridge, scene.world(), scene.usual(), scene.drawn())),
            ""));
    return true;
  }

  /// Most rows of the deck have the same edges. A wall one step above the deck can join its
  /// walkable layer without sharing those rows, so use the rows that span its middle.
  private record Span(long first, long last, long left, long right) {}

  private static Span deckSpan(NavigableSet<Position> layer, boolean x) {
    var rows = new java.util.TreeMap<Long, java.util.LongSummaryStatistics>();
    for (var at : layer) {
      rows.computeIfAbsent(x ? at.x() : at.z(), key -> new java.util.LongSummaryStatistics())
          .accept(x ? at.z() : at.x());
    }
    long left = Tally.most(rows.values().stream().map(row -> row.getMin()).toList());
    long right = Tally.most(rows.values().stream().map(row -> row.getMax()).toList());
    long center = left + (right - left) / 2;
    var along =
        rows.entrySet().stream()
            .filter(row -> row.getValue().getMin() <= center && row.getValue().getMax() >= center)
            .mapToLong(java.util.Map.Entry::getKey)
            .summaryStatistics();
    return new Span(along.getMin(), along.getMax(), left, right);
  }

  /// A long strip of ground-bearing columns can touch the deck along its whole edge. Count the
  /// strip separately from the span and its piers. A roof bounded by walls on both sides and at
  /// both ends encloses a room.
  private static boolean split(
      BoxReader.Read read, Scene scene, ArrayList<Kinds> choices, boolean guessing) {
    var layer = Walkable.deck(scene);
    var xs = layer.stream().mapToLong(Position::x).summaryStatistics();
    var zs = layer.stream().mapToLong(Position::z).summaryStatistics();
    boolean x = xs.getMax() - xs.getMin() >= zs.getMax() - zs.getMin();
    var rows = new java.util.TreeMap<Long, Long>();
    var columns = new java.util.TreeMap<Long, Long>();
    for (Position at : layer) {
      long u = x ? at.x() : at.z();
      long v = x ? at.z() : at.x();
      if (standing(scene, at)) {
        rows.merge(u, 1L, Long::sum);
        columns.merge(v, 1L, Long::sum);
      }
    }
    long length = span(x ? xs : zs);
    var across = x ? zs : xs;
    long width = span(across);
    var full =
        columns.keySet().stream().filter(v -> requireNonNull(columns.get(v)) == length).toList();
    if (full.isEmpty()) {
      return false;
    }
    if (full.getLast() - full.getFirst() + 1 > full.size()) {
      if (guessing && rows.values().stream().filter(count -> count == width).count() >= 2) {
        throw new Unreadable(
            "The box holds an enclosed building. Look for a bridge, wall or tunnel.",
            Grid.around(new ArrayList<>(layer)));
      }
      return false;
    }
    if (width - full.size() < 2 || interiorStrip(full, across)) {
      return false;
    }
    var wall = Scene.<BlockState>byPosition();
    var bridge = Scene.<BlockState>byPosition();
    scene
        .built()
        .forEach((at, state) -> {
          long v = x ? at.z() : at.x();
          (full.contains(v) ? wall : bridge).put(at, state);
        });
    choices.add(
        new Kinds(
            KindFinder.Kind.WALL,
            read.with(new Scene(wall, scene.world(), scene.usual(), scene.drawn())),
            ""));
    choices.add(
        new Kinds(
            KindFinder.Kind.BRIDGE,
            read.with(new Scene(bridge, scene.world(), scene.usual(), scene.drawn())),
            ""));
    return true;
  }

  /// A single column down the middle can be part of the deck's own support.
  private static boolean interiorStrip(
      java.util.List<Long> full, java.util.LongSummaryStatistics across) {
    return full.size() == 1
        && full.getFirst() != across.getMin()
        && full.getFirst() != across.getMax();
  }

  private static long span(java.util.LongSummaryStatistics axis) {
    return axis.getMax() - axis.getMin() + 1;
  }

  private static boolean standing(Scene scene, Position at) {
    var below = at;
    while (scene.built().containsKey(below)) {
      below = new Position(at.x(), below.y() - 1, at.z());
    }
    var ground = scene.world().apply(below);
    return at.y() - below.y() >= 3 && (ground == Ground.ROCK || ground == Ground.SOIL);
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
