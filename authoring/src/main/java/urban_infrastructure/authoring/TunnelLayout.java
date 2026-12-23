package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.Position;

/// A tunnel's clear space, its lining, ribs, lamps and portals. A clear space sits on the line: its
/// floor is the block above the line's height, which is where a deck's surface is.
final class TunnelLayout {
  private final Frame frame;
  private final TypeSpec.Tunnel tunnel;
  private final long height;
  private final long deep;

  /// A rectangle of a cross-section, with heights from the line's.
  private record Around(long left, long right, long bottom, long top) {}

  private TunnelLayout(Frame frame, long height, long deep) {
    this.frame = frame;
    this.tunnel = frame.spec.tunnel();
    this.height = height;
    this.deep = deep;
  }

  /// Sets the outermost columns of the structure to those of the clear space.
  static TunnelLayout of(Frame frame) {
    TypeSpec.Tunnel tunnel = frame.spec.tunnel();
    long deep = 0;
    OptionalLong width = tunnel.clearWidth();
    if (frame.request.deck() instanceof TypeDeck.Carried carried) {
      deep = carried.deep();
      width = width.isPresent() ? width : OptionalLong.of(carried.width());
      DeckLayout.reserveHost(frame, carried);
    }
    if (width.isEmpty()) {
      throw frame.stop(
          "clear_width",
          -1,
          "clear_width",
          "a tunnel with a path of its own needs clear_width, or a section that says its width");
    }
    frame.left = -((width.getAsLong() - 1) / 2);
    frame.right = width.getAsLong() / 2;
    return new TunnelLayout(frame, tunnel.clearHeight(), deep);
  }

  long floor(int station) {
    return frame.line(station) + 1;
  }

  long crown(int station) {
    return frame.line(station) + height;
  }

  boolean clear(long across, int station, long at) {
    return station >= frame.first
        && station <= frame.last()
        && across >= frame.left
        && across <= frame.right
        && at >= floor(station)
        && at <= crown(station);
  }

  /// The blocks of the clear space, which nothing of the tunnel takes.
  List<Position> space() {
    var space = new ArrayList<Position>();
    for (int station = frame.first; station <= frame.last(); station++) {
      for (long across = frame.left; across <= frame.right; across++) {
        for (long at = floor(station); at <= crown(station); at++) {
          space.addAll(frame.blocks(across, station, at));
        }
      }
    }
    return space;
  }

  /// The box that the clear space and a carried deck make, which the first layer goes round.
  private Around inner() {
    if (frame.request.deck() instanceof TypeDeck.Carried carried) {
      long half = carried.width() / 2;
      return new Around(Math.min(frame.left, -half), Math.max(frame.right, half), 1 - deep, height);
    }
    return new Around(frame.left, frame.right, 1, height);
  }

  void build() {
    Around outer =
        frame.request.choices().lining().isPresent()
            ? section(frame.request.choices().lining().get())
            : layers();
    ribs();
    lamps();
    if (tunnel.portalForm() != TypeSpec.Portal.FLUSH) {
      Part part =
          frame.structural(
              tunnel.portal().orElse(tunnel.lining().getFirst().part()),
              PartClasses.PORTAL,
              "portal",
              -1,
              "portal");
      portal(frame.first, outer, part);
      portal(frame.last(), outer, part);
    }
  }

  private Around layers() {
    Around box = inner();
    boolean roof = false;
    boolean walls = false;
    boolean floor = false;
    for (int i = 0; i < tunnel.lining().size(); i++) {
      TypeSpec.Layer layer = tunnel.lining().get(i);
      int rank = PartClasses.LINING - i;
      Part part = frame.structural(layer.part(), rank, "lining", i, "part");
      boolean top = layer.where() == TypeSpec.Sides.ALL || layer.where() == TypeSpec.Sides.ROOF;
      boolean sides = layer.where() == TypeSpec.Sides.ALL || layer.where() == TypeSpec.Sides.WALLS;
      boolean bottom = layer.where() == TypeSpec.Sides.ALL || layer.where() == TypeSpec.Sides.FLOOR;
      long wider = sides ? 1 : 0;
      for (int station = frame.first; station <= frame.last(); station++) {
        if (top) {
          row(station, box.left() - wider, box.right() + wider, box.top() + 1, part, rank);
        }
        if (bottom) {
          row(station, box.left() - wider, box.right() + wider, box.bottom() - 1, part, rank);
        }
        if (sides) {
          column(station, box.left() - 1, box.bottom(), box.top(), part, rank);
          column(station, box.right() + 1, box.bottom(), box.top(), part, rank);
        }
      }
      box =
          new Around(
              box.left() - wider,
              box.right() + wider,
              box.bottom() - (bottom ? 1 : 0),
              box.top() + (top ? 1 : 0));
      roof |= top;
      walls |= sides;
      floor |= bottom;
    }
    if (!(roof && walls && floor)) {
      throw frame.stop("lining", -1, "lining", "the layers together do not cover all four sides");
    }
    return box;
  }

  private void row(int station, long from, long to, long at, Part part, int rank) {
    for (long across = from; across <= to; across++) {
      column(station, across, at, at, part, rank);
    }
  }

  private void column(int station, long across, long from, long to, Part part, int rank) {
    long line = frame.line(station);
    frame.columns.claim(
        across,
        station,
        Math.toIntExact(line + from),
        Math.toIntExact(line + to),
        part,
        rank,
        null);
  }

  /// Draws the lining from a section of the kit, whose `at` cell is on the line.
  private Around section(org.assemblyengine.extension.api.Name name) {
    int rank = PartClasses.LINING;
    List<Section> grid = frame.drawn(name, rank, "lining", -1, "lining");
    long left = frame.left;
    long right = frame.right;
    long bottom = 1;
    long top = height;
    for (Section cell : grid) {
      left = Math.min(left, cell.across());
      right = Math.max(right, cell.across());
      bottom = Math.min(bottom, cell.up());
      top = Math.max(top, cell.toUp());
      boolean inside =
          cell.across() >= frame.left
              && cell.across() <= frame.right
              && cell.toUp() >= 1
              && cell.up() <= height;
      if (inside) {
        throw frame.stop(
            "lining",
            -1,
            "lining",
            "section " + name.text() + " of the kit does not leave the clear space empty");
      }
      for (int station = frame.first; station <= frame.last(); station++) {
        column(station, cell.across(), cell.up(), cell.toUp(), cell.part(), rank);
      }
    }
    return new Around(left, right, bottom, top);
  }

  /// A ring in the place of the first layer at each rib.
  private void ribs() {
    if (tunnel.rib().isEmpty()) {
      return;
    }
    Part part = frame.structural(tunnel.rib().get(), PartClasses.RIB, "rib", -1, "rib");
    Around box = inner();
    long thick = tunnel.ribLong();
    requireRoom(thick);
    for (long from : Places.even(frame.length, tunnel.ribEvery(), thick)) {
      for (long k = from; k < from + thick; k++) {
        int station = frame.first + (int) k;
        row(station, box.left() - 1, box.right() + 1, box.top() + 1, part, PartClasses.RIB);
        row(station, box.left() - 1, box.right() + 1, box.bottom() - 1, part, PartClasses.RIB);
        column(station, box.left() - 1, box.bottom(), box.top(), part, PartClasses.RIB);
        column(station, box.right() + 1, box.bottom(), box.top(), part, PartClasses.RIB);
      }
    }
  }

  private void requireRoom(long thick) {
    if (thick > frame.length + 1) {
      throw frame.stop(
          "rib_long", -1, "rib_long", "a rib is longer than the tunnel, " + thick + " stations");
    }
  }

  private void lamps() {
    if (tunnel.lamp().isEmpty()) {
      return;
    }
    Part part =
        frame.part(
            PartClasses.Kind.LAMP,
            PartClasses.LAMP,
            frame.role(tunnel.lamp().get(), "lamp", -1, "lamp"));
    for (long k : Places.even(frame.length, tunnel.lampEvery(), 1)) {
      column(frame.first + (int) k, 0, height + 1, height + 1, part, PartClasses.LAMP);
    }
  }

  /// A headwall or a collar across the mouth, everywhere but the clear space and the lining. A
  /// headwall goes down to bearing and a collar stops at the underside of the lining.
  private void portal(int station, Around outer, Part part) {
    long line = frame.line(station);
    long top = line + outer.top() + tunnel.portalUp();
    for (long across = outer.left() - tunnel.portalOut();
        across <= outer.right() + tunnel.portalOut();
        across++) {
      long bottom = line + outer.bottom();
      if (tunnel.portalForm() == TypeSpec.Portal.HEADWALL) {
        for (Position at : frame.walk.stretch(across, station)) {
          OptionalLong found = frame.request.ground().bearing(at.x(), at.z());
          if (found.isPresent()) {
            bottom = Math.min(bottom, found.getAsLong() - frame.base + 1);
          }
        }
      }
      for (long at = bottom; at <= top; at++) {
        if (!clear(across, station, at)) {
          int height = Math.toIntExact(at);
          frame.columns.claim(across, station, height, height, part, PartClasses.PORTAL, null);
        }
      }
    }
  }
}
