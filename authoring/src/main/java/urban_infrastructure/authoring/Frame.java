package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntToLongFunction;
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
import org.jspecify.annotations.Nullable;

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

  /// The blocks of the bridge's ends that a bridge beside fills with a full block of its own, which
  /// the ends leave to it. The two stand as one there.
  final Set<Position> shared = new LinkedHashSet<>();

  /// A bridge's own deck as drawn without its gaps, null where it has none.
  @Nullable Columns wholeDeck;

  /// The role of the deck's section that is drawn with the block of its step role, null as a rule.
  /// [StepBlocks] draws the deck by itself with it, to find the blocks of the role.
  @Nullable Name atStep;

  /// The offsets at which a bridge's own deck has a surface.
  final Set<Long> surfaced = new HashSet<>();

  /// The blocks of a host's deck, which are among [#reserved].
  final Set<Position> hostDeck = new HashSet<>();

  /// The blocks of a bridge's own deck that sections with `into_deck` took.
  final Set<Position> intoDeck = new HashSet<>();

  /// The cells that the sections with `into_deck` hold, as they were claimed.
  final Columns reaching = new Columns();

  /// The height of the host's deck in each column of blocks it stands in, by the column at height
  /// 0.
  final Map<Position, Long> hostColumns = new HashMap<>();

  /// The height of the lowest cell of a bridge's deck in each column of blocks it stands in, by the
  /// column at height 0.
  final Map<Position, Long> deckFloors = new HashMap<>();

  /// The height in the world of the lowest block of the underside of a carried deck, in each of its
  /// columns by the column at height 0.
  final Map<Position, Long> underside = new HashMap<>();

  /// The height in the world of the highest block that the underside leaves to the rock there, in
  /// each column where it does, by the column at height 0. An earthwork has to hold that rock.
  final Map<Position, Long> leftToRock = new HashMap<>();

  /// The structures of the road that this one shares the columns at its ends with.
  final JoinedEnds joined;

  private final Box site;

  /// The shapes of the legs, once a support asks for them.
  private @Nullable LegShapes shapes;

  /// The station of each column, and whether each column asked about so far has no deck, once
  /// [#gapped] asks.
  private @Nullable Abreast abreast;

  private final Map<Position, Boolean> gappedColumns = new HashMap<>();

  /// The sections of the kit as built so far, and the line's runs and the headings of its stations,
  /// once a section asks for them.
  private final Map<Built, List<Section>> sections = new HashMap<>();

  /// The single blocks of `sections` that are set one by one beside a tunnel's clear space. The
  /// sweep gives their blocks up to them where it holds them at a lower rank.
  final Map<Position, Spare.Held> loose = new LinkedHashMap<>();

  /// The columns, at height 0, of a front that stands apart from the stations of its mouth.
  final Set<Position> fronted = new HashSet<>();

  /// Those fronts, by the sign of their end. The mouth of an end that has one is what lies ahead.
  final Map<Integer, TunnelFront> fronts = new HashMap<>();

  private @Nullable LaidLine laid;
  private @Nullable List<Side> headings;

  private record Slope(long rise, long run) {}

  private record Built(Name section, int rank, Side heading, Slope slope) {}

  Frame(TypeSpec spec, TypeRequest request) {
    this.spec = spec;
    this.request = request;
    StructureLine line = request.line();
    this.base = line.corners().getFirst().y();
    this.first = line.first();
    this.length = line.last() - line.first();
    this.walk = Walk.of(line, request.lower(), request.roles());
    this.site = around(line.stations());
    this.joined = new JoinedEnds(request);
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

  /// How far to either side of the line a bridge's own deck has a surface in every column, -1 where
  /// it has none on the line.
  long surfaceReach() {
    long reach = -1;
    while (surfaced.contains(reach + 1) && surfaced.contains(-reach - 1)) {
      reach++;
    }
    return reach;
  }

  /// The deck that the shapes of the legs are chosen by, once the outermost columns are known.
  Supports.Deck deck() {
    // A wall has no road on it.
    IntToLongFunction surface =
        spec.kind() == StructureType.Kind.WALL
            ? station -> Long.MAX_VALUE
            : station -> world(line(station));
    return new Supports.Deck(new Supports.Across(left, right), surface);
  }

  /// The shapes of the legs of the structure, asked once its outermost columns are known.
  LegShapes shapes() {
    if (shapes == null) {
      shapes = new LegShapes(walk, first, last(), deck());
    }
    return shapes;
  }

  /// Whether a bridge builds no deck at a line station.
  boolean inGap(int station) {
    return request.choices().gaps().stream()
        .anyMatch(gap -> station >= gap.from() && station <= gap.to());
  }

  /// Whether a bridge builds no deck in the column of a block. Each column belongs to one station,
  /// as [Abreast] says, so a gap takes the columns of its stations and no others, with its ends
  /// square to the line.
  boolean gapped(Position block) {
    if (request.choices().gaps().isEmpty()) {
      return false;
    }
    if (abreast == null) {
      StructureLine line = request.line();
      abreast = new Abreast(line.corners(), line.radii(), line.stations(), first, last());
    }
    Abreast columns = abreast;
    return gappedColumns.computeIfAbsent(
        new Position(block.x(), 0, block.z()), column -> inGap(columns.station(column)));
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

  /// The blocks that a section of an offset reaches at a height of a line station: one for each
  /// cell of its stretch.
  List<Position> blocks(long across, int station, long height) {
    return walk.stretch(across, station).stream()
        .map(at -> new Position(at.x(), world(height), at.z()))
        .toList();
  }

  /// Leaves to the bridges beside this one those of an end's blocks that one of them fills.
  void share(Collection<Position> blocks) {
    blocks.stream().filter(request.walls()::contains).forEach(shared::add);
  }

  /// The same for the heights of an end's column at a station of an offset.
  void share(long across, int station, long bottom, long top) {
    for (long height = bottom; height <= top; height++) {
      share(blocks(across, station, height));
    }
  }

  /// Whether a block that would be set at a rank is one that an end leaves to a bridge beside. A
  /// deck, a guide or a brace there is none of the end's, and keeps the block.
  boolean sharedAt(Position block, int rank) {
    return rank >= PartClasses.ABUTMENT && rank <= PartClasses.SUPPORT && shared.contains(block);
  }

  /// The rise and run of the leg of the line that a station is on, as it is drawn and not as its
  /// steps are placed. A corner's station is on the leg that ends there, as the Engine counts it.
  private Slope slope(int station) {
    List<Position> corners = request.line().corners();
    if (corners.stream().allMatch(corner -> corner.y() == base)) {
      return new Slope(0, 1);
    }
    List<LaidLine.Run> legs = laid().legs();
    int i = 0;
    while (legs.get(i).end() < station) {
      i++;
    }
    LaidLine.Run leg = legs.get(i);
    long rise = corners.get(leg.corner()).y() - corners.get(leg.corner() - 1).y();
    return new Slope(rise, leg.end() - leg.start());
  }

  private LaidLine laid() {
    if (laid == null) {
      laid = LaidLine.of(request.line().corners(), request.line().radii());
    }
    return laid;
  }

  /// The way a section of the kit is turned at a station.
  private Side heading(int station) {
    if (headings == null) {
      headings = Headings.of(laid(), walk.centre());
    }
    return headings.get(station);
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

  /// A section of the kit as the Engine builds it at a station, as runs of cells by offset and
  /// height from its `at` cell, each with the parts of its paints at a rank. Its blocks are turned
  /// to the way the line runs there, and a cell painted with a brace takes the block for the slope
  /// of the line's leg.
  List<Section> built(Name section, int station, int rank) throws LoweringRefusal {
    Side heading = heading(station);
    Slope slope = slope(station);
    var wanted = new Built(section, rank, heading, slope);
    List<Section> built = sections.get(wanted);
    if (built == null) {
      KitPainter painter =
          (paint, state) -> {
            BlockState block =
                paint.equals(atStep) ? request.kit().role(StepBlocks.step(paint)) : state;
            return java.util.Optional.of(part(PartClasses.Kind.STRUCTURE, rank, block));
          };
      built = request.kit().section(section, heading, slope.rise(), slope.run(), painter);
      sections.put(wanted, built);
    }
    return built;
  }

  /// [#built] for a section that a member of the type draws, which stops the solve when a block of
  /// it cannot be turned.
  List<Section> drawn(Name section, int station, int rank, String member, int row, String field) {
    try {
      return built(section, station, rank);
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
  /// that a design wrote, so a structure's kit without one is told by the member that names its
  /// file. Another element may have no such member, and its kit is told by its name alone.
  String kit() {
    String name = "kit " + request.kit().name().text();
    if (request.kitPath().isPresent()) {
      return name + " (" + request.kitPath().get() + ")";
    }
    StructureLine line = request.line();
    return line.ofStructure()
        ? name + " (the file that kit of " + line.source().element().text() + " names)"
        : name;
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
