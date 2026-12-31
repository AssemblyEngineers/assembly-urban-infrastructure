package urban_infrastructure.authoring;

import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.Position;

/// What a type's `underside` sets under its deck: how deep it is, the block it is made of, where
/// rock takes its place, and its blocks under a carried deck. Under a deck of its own it is drawn
/// with the deck, by [Shape#joinThicker].
final class Underside {
  private static final long[][] SIDES = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};

  private Underside() {}

  /// How many blocks the underside adds under the deck, none without one.
  static int deep(Frame frame) {
    return frame.spec.underside().isPresent() ? Math.toIntExact(frame.spec.undersideDeep()) : 0;
  }

  static Part part(Frame frame) {
    return frame.structural(
        frame.spec.underside().orElseThrow(), PartClasses.DECK, "underside", -1, "underside");
  }

  /// The lowest height from the line's path that the underside may take in a column of a deck of
  /// its own, or the lowest long for any. As under a cap, rock counts where it stands under the
  /// whole of the station's stretch. Where that takes a block of the underside, its columns are
  /// left to the rock.
  ///
  /// @param top the height from the line's path of the highest block of the underside there
  /// @param bottom that of the lowest block that it would take there
  static long overRock(Frame frame, long across, int station, long top, long bottom) {
    // An offset that cannot be laid past a bend is left to the lowering's stop.
    if (!frame.walk.fitsAt(across)) {
      return Long.MIN_VALUE;
    }
    long rock =
        frame.walk.stretch(across, station).stream()
            .mapToLong(at -> rock(frame, at, frame.base + top))
            .min()
            .orElse(Long.MIN_VALUE);
    if (rock == Long.MIN_VALUE) {
      return rock;
    }
    if (rock >= frame.base + bottom) {
      frame.walk.stretch(across, station).forEach(at -> leave(frame, at, rock));
    }
    return rock - frame.base + 1;
  }

  private static void leave(Frame frame, Position at, long rock) {
    if (!frame.gapped(at)) {
      frame.leftToRock.merge(new Position(at.x(), 0, at.z()), rock, Math::max);
    }
  }

  /// Sets the underside under a carried deck, a block at a time: under every column of the host's
  /// deck along the stretch, and beside a step down to the underside of the lower column.
  ///
  /// @param width the columns of the host's deck
  /// @param thick how many blocks thick the host's deck is
  static void carried(Frame frame, long width, long thick) {
    var held = new Spare.Held(PartClasses.DECK, 0, part(frame));
    Set<Position> surface = surface(frame, width);
    for (Position top : surface) {
      long lowest = top.y() - thick + 1;
      long bottom = lowest - step(frame, surface, top) - deep(frame);
      var column = new Position(top.x(), 0, top.z());
      frame.underside.merge(column, bottom, Math::min);
      frame.deckFloors.merge(column, bottom - frame.base, Math::min);
      long rock = rock(frame, top, lowest - 1);
      if (rock >= bottom) {
        leave(frame, top, rock);
      }
      for (long y = lowest - 1; y >= bottom && y > rock; y--) {
        var at = new Position(top.x(), y, top.z());
        if (!frame.gapped(at) && !frame.reserved.contains(at)) {
          frame.loose.merge(at, held, Spare::winner);
        }
      }
    }
  }

  /// The surface of the host's deck along the stretch, with both heights where the line passes over
  /// itself on the stretch.
  private static Set<Position> surface(Frame frame, long width) {
    StructureLine line = frame.request.line();
    var surface = new TreeSet<Position>(CarriedDeck.stretch(line, width));
    var laid = LaidLine.of(line.corners(), line.radii()).at(line.stations());
    for (Position at : HostLine.crossings(laid, width)) {
      boolean ours =
          line.stations().subList(line.first(), line.last() + 1).stream()
              .anyMatch(station ->
                  station.y() == at.y()
                      && Math.abs(station.x() - at.x()) <= width / 2 + 1
                      && Math.abs(station.z() - at.z()) <= width / 2 + 1);
      if (ours) {
        surface.add(at);
      }
    }
    return surface;
  }

  /// How far the deck steps down from a block of its surface to a column beside it.
  private static long step(Frame frame, Set<Position> surface, Position at) {
    for (long rise = frame.request.choices().maxStep(); rise > 0; rise--) {
      for (long[] side : SIDES) {
        if (surface.contains(new Position(at.x() + side[0], at.y() - rise, at.z() + side[1]))) {
          return rise;
        }
      }
    }
    return 0;
  }

  /// The height of the highest rock at or under a height in the column of a block, or the lowest
  /// long where there is none.
  private static long rock(Frame frame, Position at, long height) {
    return frame
        .request
        .ground()
        .bearing(at.x(), at.z(), Supports.Bearing.ROCK, height)
        .orElse(Long.MIN_VALUE);
  }
}
