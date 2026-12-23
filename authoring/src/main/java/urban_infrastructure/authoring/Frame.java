package urban_infrastructure.authoring;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.kit.KitPainter;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// What every part of one layout reads: the type, the request, the walk of the line and the cells
/// so far.
///
/// Three ways of counting are used. A line station counts from the start of the line, as a solved
/// file does, and is what [Walk] and [Columns] take. A structure station, `k`, counts from the
/// structure's first and is what places along the structure are worked out in. A height counts from
/// the height of the sweep's path, which is that of the line's first corner.
final class Frame {
  final TypeSpec spec;
  final TypeRequest request;
  final Walk walk;
  final Columns columns = new Columns();
  final long base;
  final int first;
  final int length;

  /// The outermost columns of the structure: of a bridge's deck, of a wall's top or of a tunnel's
  /// clear space.
  long left;

  long right;

  /// The blocks that are not the structure's to set: a host's deck and a tunnel's clear space.
  final Set<Position> reserved = new HashSet<>();

  /// The height of the host's deck in each column of blocks it stands in, by the column at height
  /// 0.
  final Map<Position, Long> hostColumns = new HashMap<>();

  private final Box site;

  Frame(TypeSpec spec, TypeRequest request) {
    this.spec = spec;
    this.request = request;
    StructureLine line = request.line();
    this.base = line.corners().getFirst().y();
    List<Position> corners =
        line.corners().stream().map(at -> new Position(at.x(), base, at.z())).toList();
    var stone = new BlockState("minecraft:stone", Map.of());
    var probe = Part.of(request.roles().body(), PartClasses.tag(PartClasses.DECK), stone);
    this.first = line.first();
    this.length = line.last() - line.first();
    this.walk = new Walk(corners, line.radii(), request.lower(), probe, first, line.last());
    this.site = around(line.stations());
  }

  private static Box around(List<Position> cells) {
    Position min = cells.getFirst();
    Position max = cells.getFirst();
    for (Position at : cells) {
      min =
          new Position(
              Math.min(min.x(), at.x()), Math.min(min.y(), at.y()), Math.min(min.z(), at.z()));
      max =
          new Position(
              Math.max(max.x(), at.x()), Math.max(max.y(), at.y()), Math.max(max.z(), at.z()));
    }
    return new Box(min, max);
  }

  int last() {
    return first + length;
  }

  /// The height of the line at a line station, which is the surface of a deck there.
  long line(int station) {
    return request.line().stations().get(station).y() - base;
  }

  /// The world height of a height.
  long world(long height) {
    return base + height;
  }

  /// The offset `across` blocks outward from the edge of a side, or to the right at the center.
  long outward(int sign, long across) {
    return sign == 0 ? across : (sign < 0 ? left - across : right + across);
  }

  /// The offsets of a thing `wide` columns wide: at the center around `across` with the odd one to
  /// the right, at a side inward from it.
  List<Long> across(int sign, long across, long wide) {
    long from = sign == 0 ? across - (wide - 1) / 2 : outward(sign, across - wide + 1);
    long to = sign == 0 ? across + wide / 2 : outward(sign, across);
    return java.util.stream.LongStream.rangeClosed(Math.min(from, to), Math.max(from, to))
        .boxed()
        .toList();
  }

  /// The sides a `side` stands for: -1 for the left, 0 for the center and 1 for the right.
  static List<Integer> signs(TypeSpec.Aside side) {
    return switch (side) {
      case CENTER -> List.of(0);
      case LEFT -> List.of(-1);
      case RIGHT -> List.of(1);
      case BOTH -> List.of(-1, 1);
    };
  }

  /// The name of the column or slot of one side.
  static String sided(Name name, TypeSpec.Aside side, int sign) {
    if (side != TypeSpec.Aside.BOTH) {
      return name.text();
    }
    return name.text() + (sign < 0 ? "_left" : "_right");
  }

  /// A stop for ground that bears nothing where the structure has to stand on it.
  Refusal ground(String what, int station) {
    Position at = request.line().stations().get(station);
    var reason = "The ground bears nothing under " + what + " at station " + station + ".";
    return new Refusal(reason, new Box(at, at)).at(request.line().source());
  }

  /// The stop for a wall that would set no block.
  Refusal buried() {
    Position at = request.line().stations().get(first);
    var reason =
        "The wall would set no block: the ground stands at or above its top along the whole line."
            + " Raise its top or move the line.";
    return new Refusal(reason, new Box(at, at)).at(request.line().source());
  }

  /// The blocks that a section of an offset reaches at a height of a line station: one for each
  /// cell of its stretch.
  List<Position> blocks(long across, int station, long height) {
    return walk.stretch(across, station).stream()
        .map(at -> new Position(at.x(), world(height), at.z()))
        .toList();
  }

  // What the kit has

  BlockState role(Name role, String member, int row, String field) {
    Kit kit = request.kit();
    if (!kit.hasRole(role)) {
      throw lacks("role", role, member, row, field);
    }
    return kit.role(role);
  }

  Part part(PartClasses.Kind kind, int rank, BlockState state) {
    return Part.of(PartClasses.role(request.roles(), kind), PartClasses.tag(rank), state);
  }

  /// The part of a role of the kit, for what carries or encloses.
  Part structural(Name role, int rank, String member, int row, String field) {
    return part(PartClasses.Kind.STRUCTURE, rank, role(role, member, row, field));
  }

  void requireBrace(Name brace, String member, int row, String field) {
    if (!request.kit().hasBrace(brace)) {
      throw lacks("brace", brace, member, row, field);
    }
  }

  void requireSection(Name section, String member, int row, String field) {
    if (!request.kit().hasSection(section)) {
      throw lacks("section", section, member, row, field);
    }
  }

  /// A section of the kit as runs of cells by offset and height from its `at` cell, each with the
  /// parts of its paints at a rank.
  List<Section> drawn(Name section, int rank, String member, int row, String field) {
    Kit kit = request.kit();
    KitPainter painter =
        (_, state) -> java.util.Optional.of(part(PartClasses.Kind.STRUCTURE, rank, state));
    try {
      return kit.section(section, Side.EAST, 0, 1, painter);
    } catch (LoweringRefusal refused) {
      throw stop(
          member,
          row,
          field,
          "section " + section.text() + " of the kit cannot be drawn: " + refused.getMessage());
    }
  }

  Refusal lacks(String what, Name name, String member, int row, String field) {
    return stop(member, row, field, "the " + kit() + " has no " + what + " " + name.text());
  }

  /// The kit as a stop names it: its own name and its file. The Engine gives no component the path
  /// that a design wrote, so a kit without one is told by the member that names its file.
  String kit() {
    String element = request.line().source().element().text();
    String file = request.kitPath().orElseGet(() -> "the file that kit of " + element + " names");
    return "kit " + request.kit().name().text() + " (" + file + ")";
  }

  /// A stop at a member of the type, or at a field of one of its records when `row` is not below 0.
  Refusal stop(String member, int row, String field, String cause) {
    Name type = spec.name();
    String where = row < 0 ? "" : "record " + (row + 1) + " of " + member + ": ";
    var reason = "The type " + type.text() + " cannot be laid out: " + where + cause + ".";
    StopSubject subject =
        row < 0
            ? new StopSubject(type, new Name(member))
            : new StopSubject(type, new Name(member), row, new Name(field));
    return new Refusal(reason, site).at(subject);
  }
}
