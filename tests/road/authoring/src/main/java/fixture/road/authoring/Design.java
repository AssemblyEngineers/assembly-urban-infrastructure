package fixture.road.authoring;

import fixture.road.Engine;
import fixture.road.Profile;
import java.util.List;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// A road's members as the design writes them, each checked on its own.
///
/// @param road the road's name
/// @param corners the corners, with their heights
/// @param radii the radius at every corner, 0 at both ends
/// @param width the deck width
/// @param street the word of [Engine#STREET] that the road writes, 0 for none
/// @param crossed the first and last station of [Engine#CROSSED], empty for none
record Design(
    Name road,
    List<Position> corners,
    List<Long> radii,
    long width,
    int street,
    List<Long> crossed) {
  private static final Name LINE = new Name("line");
  private static final Name RADIUS = new Name("radius");
  private static final Name WIDTH = new Name("width");
  private static final Name KIT = new Name("kit");

  /// Reads the members, refusing what no line can be laid from.
  static Design read(Element road, Box bounds) {
    List<Position> corners = road.positions(LINE);
    var written = new Design(road.name(), corners, List.of(), 0, 0, List.of());
    written.checkCorners(bounds);

    List<Long> inner = road.has(RADIUS) ? road.integers(RADIUS) : List.of();
    written.checkRadii(road.has(RADIUS), inner);

    var design =
        new Design(
            road.name(),
            corners,
            Profile.radii(corners.size(), inner),
            road.integer(WIDTH),
            Engine.street(road),
            road.has(Engine.CROSSED) ? road.integers(Engine.CROSSED) : List.of());
    design.checkWidth(bounds);
    return design;
  }

  /// Whether another road wins a station.
  boolean crossedAt(int station) {
    return crossed.size() == 2 && station >= crossed.get(0) && station <= crossed.get(1);
  }

  private void checkCorners(Box bounds) {
    if (corners.size() < 2) {
      throw new Refusal("A road's line needs at least two corners.", bounds, line());
    }
    if (corners.size() > Profile.MAX_CORNERS) {
      throw new Refusal(
          "The road's line has "
              + corners.size()
              + " corners. A road takes at most "
              + Profile.MAX_CORNERS
              + ".",
          bounds,
          line());
    }

    for (int i = 0; i < corners.size(); i++) {
      Position corner = corners.get(i);
      if (!contains(bounds, corner)) {
        throw refuse(i, "Corner " + (i + 1) + " of the road's line lies outside the assembly.");
      }

      Position before = i == 0 ? null : corners.get(i - 1);
      if (before != null && before.x() == corner.x() && before.z() == corner.z()) {
        throw refuse(
            i, "Corners " + i + " and " + (i + 1) + " of the road's line share one column.");
      }
    }

    long length = Profile.length(corners);
    if (length > Profile.MAX_LENGTH) {
      throw new Refusal(
          "The road's line is "
              + length
              + " blocks long, counted along x and z. A road takes at most "
              + Profile.MAX_LENGTH
              + ".",
          around(0, corners.size() - 1),
          line());
    }
  }

  private void checkRadii(boolean written, List<Long> inner) {
    int needed = corners.size() - 2;
    if (written && inner.size() != needed) {
      throw new Refusal(
          "The road needs one radius for each corner between its ends: "
              + needed
              + ", not "
              + inner.size()
              + ".",
          around(0, corners.size() - 1),
          new StopSubject(road, RADIUS));
    }

    for (int i = 0; i < inner.size(); i++) {
      long radius = inner.get(i);
      if (radius < 0 || radius > Profile.MAX_RADIUS) {
        throw new Refusal(
            "Radius "
                + (i + 1)
                + " is "
                + radius
                + ". Use 0 for a sharp corner or a radius up to "
                + Profile.MAX_RADIUS
                + " blocks.",
            around(i + 1, i + 1),
            new StopSubject(road, RADIUS, i));
      }
    }
  }

  private void checkWidth(Box bounds) {
    if (width < Profile.LEAST_WIDTH || width % 2 == 0) {
      throw refuseWidth(
          "The deck width must be an odd number of at least "
              + Profile.LEAST_WIDTH
              + ", not "
              + width
              + ".",
          around(0, corners.size() - 1));
    }

    long span =
        Math.max(bounds.max().x() - bounds.min().x(), bounds.max().z() - bounds.min().z()) + 1;
    if (width > span) {
      throw refuseWidth("A deck " + width + " blocks wide is wider than the assembly.", bounds);
    }
    if (width > Profile.MAX_WIDTH) {
      throw refuseWidth(
          "The deck width is " + width + ". A road takes at most " + Profile.MAX_WIDTH + ".",
          around(0, corners.size() - 1));
    }
  }

  int cornerCount() {
    return corners.size();
  }

  /// The box around the corners from one index to another.
  Box around(int from, int to) {
    Position first = corners.get(from);
    var box = new Box(first, first);
    for (int i = from + 1; i <= to; i++) {
      Position corner = corners.get(i);
      box =
          new Box(
              new Position(
                  Math.min(box.min().x(), corner.x()),
                  Math.min(box.min().y(), corner.y()),
                  Math.min(box.min().z(), corner.z())),
              new Position(
                  Math.max(box.max().x(), corner.x()),
                  Math.max(box.max().y(), corner.y()),
                  Math.max(box.max().z(), corner.z())));
    }
    return box;
  }

  /// A refusal at one corner of the line.
  Refusal refuse(int corner, String reason) {
    return new Refusal(reason, around(corner, corner), row(corner));
  }

  /// A refusal of the run from one corner to a later one, located at the later corner's row.
  Refusal refuseRun(int from, int to, String reason) {
    return new Refusal(reason, around(from, to), row(to));
  }

  Refusal refuseRadius(String reason) {
    return new Refusal(reason, around(0, corners.size() - 1), new StopSubject(road, RADIUS));
  }

  Refusal refuseWidth(String reason, Box box) {
    return new Refusal(reason, box, new StopSubject(road, WIDTH));
  }

  /// A refusal of the kit that draws the deck.
  Refusal refuseKit(String reason) {
    return new Refusal(reason, around(0, corners.size() - 1), new StopSubject(road, KIT));
  }

  StopSubject line() {
    return new StopSubject(road, LINE);
  }

  private StopSubject row(int corner) {
    return new StopSubject(road, LINE, corner);
  }

  static boolean contains(Box box, Position at) {
    return at.x() >= box.min().x()
        && at.x() <= box.max().x()
        && at.y() >= box.min().y()
        && at.y() <= box.max().y()
        && at.z() >= box.min().z()
        && at.z() <= box.max().z();
  }
}
