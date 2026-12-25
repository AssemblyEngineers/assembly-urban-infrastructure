package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.RecordValue;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.StructureMembers;

/// What a bridge's design asks for, read and checked before anything is laid.
///
/// @param line the line and the stretch the bridge covers
/// @param type its type
/// @param request the request for the type, over a ground that is not read. [#over] gives the one
///   to lay
/// @param asked what the supports are asked for
/// @param keepOut the boxes the bridge may not touch
/// @param inWater whether a support may stand in water
/// @param clearOverRoad the blocks that stay clear over a road
/// @param clearOverWater the blocks that stay clear over water
/// @param crossed the roadways of what `crosses` names
/// @param carried the surface blocks of the whole deck of the carried element, or none: one for
///   each column at the height of its nearest station, and both where the line passes over itself
/// @param stretch those of `carried` along the bridge's own stations
/// @param hostSet those of `carried` that the carried element claims to hold in its formation,
///   which are the cells it sets. A cell where somebody had built when it was solved is not
///   claimed, so it is not among them
/// @param ground which blocks are natural ground
/// @param declared the box that the bridge declares: the columns of its stretch, widened by how far
///   its deck, guides, braces, supports and footings reach, and inside a sharp bend as far as those
///   lie from the stretch, from the bottom of the world to the top of the highest of these with the
///   headroom that its formation keeps clear, within the site. Every block that the solve reads and
///   every cell that it sets is in it. It comes from the line and the type and not from the cells
///   laid, so that the check can find a layout wrong
/// @param world the world as it was before the bridge, which every read of the ground goes to
record BridgeDesign(
    Problem problem,
    StructureLine line,
    StructureType type,
    TypeRequest request,
    SupportRows asked,
    KeepOut keepOut,
    boolean inWater,
    long clearOverRoad,
    long clearOverWater,
    List<Supports.Below> crossed,
    Set<Position> carried,
    Set<Position> stretch,
    Set<Position> hostSet,
    NaturalGround ground,
    Box declared,
    SnapshotWorld world) {
  private static final Name HOST_WIDTH = new Name("width");

  /// The least and the most that a clear height of the site may be.
  private static final long LEAST_CLEAR = 0;

  private static final long MOST_CLEAR = 64;

  /// The largest `max_step` that a bridge may write.
  private static final long MOST_STEP = 384;

  /// Reads the design of the solve's target.
  ///
  /// @throws Refusal when a member or a setting holds what a bridge cannot be built from
  static BridgeDesign read(Problem problem, SnapshotWorld world) {
    Element structure = problem.element();
    StructureLine line = StructureLine.read(problem);
    requireLength(structure, line);
    Name typeName = structure.elementOrDefault(StructureMembers.TYPE);
    Kit kit = structure.kitOrDefault(StructureMembers.KIT);
    Optional<String> kitPath =
        structure.has(StructureMembers.KIT.name())
            ? Optional.empty()
            : Optional.of(Bridge.DEFAULT_KIT);
    Set<Position> carried = new HashSet<>();
    Set<Position> stretch = new HashSet<>();
    TypeDeck deck =
        structure.has(StructureMembers.CARRIES.name())
            ? hostDeck(problem, line, carried, stretch)
            : ownDeck(structure, line, kit, kitPath);

    StructureType type = StructureType.read(problem, typeName, StructureType.Kind.BRIDGE);
    KeepOut keepOut = KeepOut.read(problem);
    var request =
        new TypeRequest(
                line,
                problem::lower,
                kit,
                Ground.level(problem.bounds().min().y()),
                new TypeRoles(Bridge.BODY, Bridge.SURFACE, Bridge.EDGE, Bridge.FIXTURE),
                deck,
                choices(structure, line, type),
                kitPath)
            .keeping(keepOut);
    SupportRows asked = SupportRows.of(type, request);
    if (deck instanceof TypeDeck.Own own) {
      requireWidth(structure, line, asked, own);
    }
    return new BridgeDesign(
        problem,
        line,
        type,
        request,
        asked,
        keepOut,
        structure.has(Bridge.IN_WATER.name()) && structure.choice(Bridge.IN_WATER.name()) == 1,
        clearance(problem, "clear_over_road"),
        clearance(problem, "clear_over_water"),
        crossed(problem, line),
        carried,
        stretch,
        hostSet(problem, carried),
        NaturalGround.read(problem),
        declared(problem, line, asked),
        world);
  }

  /// Whether the block at a cell is the carried element's own: it claims the cell, and what is
  /// there is no natural ground. Ground that it has yet to build over is read as ground.
  boolean builtByHost(Position at) {
    // Asked of every cell of a column that a support reads, so the set goes first.
    return hostSet.contains(at)
        && BridgeCheck.block(world, at)
            .filter(state -> !SupportWorld.naturalBlocks(ground).test(state.block()))
            .isPresent();
  }

  /// The formation of the element that the bridge carries. None where the bridge carries nothing,
  /// or the element keeps no formation.
  static Optional<Formation.Decoded> hostFormation(Problem problem) {
    Element structure = problem.element();
    Name carries = StructureMembers.CARRIES.name();
    if (!structure.has(carries)) {
      return Optional.empty();
    }
    Element host = problem.named(structure.element(carries));
    try {
      return Optional.of(Formation.decode(host.dataFile(Bridge.FORMATION.name())));
    } catch (IllegalArgumentException | IllegalStateException none) {
      // The element's kind declares no formation, or nothing is saved for it.
      return Optional.empty();
    }
  }

  private static Set<Position> hostSet(Problem problem, Set<Position> carried) {
    var set = new HashSet<Position>();
    List<Formation.Claim> claims =
        hostFormation(problem).map(Formation.Decoded::claims).orElse(List.of());
    for (Formation.Claim claim : claims) {
      if (claim.holding() != Formation.Holding.HELD) {
        continue;
      }
      for (long y = claim.fromY(); y <= claim.toY(); y++) {
        var at = new Position(claim.x(), y, claim.z());
        if (carried.contains(at)) {
          set.add(at);
        }
      }
    }
    return set;
  }

  private static Box declared(Problem problem, StructureLine line, SupportRows asked) {
    // One more, since a column beside a line that runs on a slant is not square to a station.
    long reach = asked.reach() + 1;
    List<Position> stations = line.stations().subList(line.first(), line.last() + 1);
    var columns = new ArrayList<Position>();
    for (Position at : stations) {
      columns.add(new Position(at.x() - reach, at.y(), at.z() - reach));
      columns.add(new Position(at.x() + reach, at.y(), at.z() + reach));
    }
    // Inside a sharp bend the columns beside a stretch lie further than that from its stations.
    for (Position at : asked.outermost()) {
      columns.add(new Position(at.x() - 1, stations.getFirst().y(), at.z() - 1));
      columns.add(new Position(at.x() + 1, stations.getFirst().y(), at.z() + 1));
    }
    Box stretch = around(columns);
    Box site = problem.bounds();
    long drawn =
        asked.highest().values().stream()
            .mapToLong(Long::longValue)
            .max()
            .orElse(stretch.max().y());
    long top = Math.max(drawn, asked.unlaidTop()) + BridgeFormation.HEADROOM;
    var min =
        new Position(
            Math.max(site.min().x(), stretch.min().x()),
            Math.max(site.min().y(), StructureSolver.WORLD_BOTTOM),
            Math.max(site.min().z(), stretch.min().z()));
    var max =
        new Position(
            Math.min(site.max().x(), stretch.max().x()),
            Math.min(site.max().y(), top),
            Math.min(site.max().z(), stretch.max().z()));
    return new Box(min, max);
  }

  /// The request to lay the type over the ground that the supports were placed on.
  TypeRequest over(Ground placed) {
    return new TypeRequest(
            request.line(),
            request.lower(),
            request.kit(),
            placed,
            request.roles(),
            request.deck(),
            request.choices(),
            request.kitPath())
        .keeping(keepOut);
  }

  /// A stop at a member of the bridge, over the line.
  Refusal refuse(Member member, String reason) {
    return refuse(problem.element(), line, member, reason);
  }

  private static Refusal refuse(
      Element structure, StructureLine line, Member member, String reason) {
    var subject = new StopSubject(structure.name(), member.name());
    return new Refusal(reason, around(line.stations())).at(subject);
  }

  /// The smallest box that holds some cells.
  static Box around(List<Position> cells) {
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

  private static void requireLength(Element structure, StructureLine line) {
    int stations = line.last() - line.first() + 1;
    if (stations < 2) {
      String reason =
          "The bridge "
              + structure.name().text()
              + " is "
              + stations
              + " station long, too short for a line: it needs at least 2 stations.";
      throw new Refusal(reason, around(line.stations())).at(line.source());
    }
  }

  private static TypeDeck hostDeck(
      Problem problem, StructureLine line, Set<Position> carried, Set<Position> stretch) {
    Element structure = problem.element();
    for (Member member : List.of(Bridge.WIDTH, StructureMembers.SECTION, Bridge.GAPS)) {
      if (structure.has(member.name())) {
        throw refuse(
            structure,
            line,
            member,
            "The bridge "
                + structure.name().text()
                + " has "
                + member.name().text()
                + " beside carries. It has the deck of what it carries, so leave "
                + member.name().text()
                + " out.");
      }
    }

    Name hostName = structure.element(StructureMembers.CARRIES.name());
    long width = problem.named(hostName).integer(HOST_WIDTH);
    if (width > Bridge.WIDEST) {
      throw refuse(
          structure,
          line,
          StructureMembers.CARRIES,
          "The deck of "
              + hostName.text()
              + " is "
              + width
              + " blocks wide, and a bridge carries at most "
              + Bridge.WIDEST
              + ".");
    }

    // The line was read from the host, which refuses a host whose deck cannot be laid.
    List<Position> stations = line.stations();
    List<Path.BandCell> band = line.line().cells(width);
    carried.addAll(CarriedDeck.surface(stations, band, 0, stations.size() - 1));
    // A column that the line passes over twice keeps the deck at both heights.
    carried.addAll(HostLine.crossings(LaidLine.of(line.corners(), line.radii()), width));
    stretch.addAll(CarriedDeck.surface(stations, band, line.first(), line.last()));
    return TypeDeck.carried(width, 1);
  }

  /// A deck of its own is the section that `section` names, or `deck_` and the width.
  private static TypeDeck ownDeck(
      Element structure, StructureLine line, Kit kit, Optional<String> kitPath) {
    String name = structure.name().text();
    boolean sized = structure.has(Bridge.WIDTH.name());
    boolean drawn = structure.has(StructureMembers.SECTION.name());
    if (!sized && !drawn) {
      throw refuse(
          structure,
          line,
          Bridge.WIDTH,
          "The bridge "
              + name
              + " is on its own path and has no width. Write width, the odd number of blocks across"
              + " its deck, or section, a section of the kit that draws the deck.");
    }
    long width = sized ? structure.integer(Bridge.WIDTH.name()) : 1;
    if (width < 1 || width > Bridge.WIDEST || width % 2 == 0) {
      throw refuse(
          structure,
          line,
          Bridge.WIDTH,
          "The width of "
              + name
              + " is "
              + width
              + ". Write an odd width from 1 to "
              + Bridge.WIDEST
              + ".");
    }

    Name section =
        drawn ? structure.name(StructureMembers.SECTION.name()) : new Name("deck_" + width);
    if (!kit.hasSection(section)) {
      throw refuse(
          structure,
          line,
          drawn ? StructureMembers.SECTION : Bridge.WIDTH,
          "The kit "
              + kit.name().text()
              + " ("
              + kitPath.orElse("the file that kit of " + name + " names")
              + ") has no section "
              + section.text()
              + ", which the deck of "
              + name
              + " is drawn from."
              + (drawn ? "" : " Use a width that the kit draws, or name a section."));
    }
    return TypeDeck.section(section);
  }

  /// Holds the deck a section draws to the widest a bridge takes and to the width written.
  private static void requireWidth(
      Element structure, StructureLine line, SupportRows asked, TypeDeck.Own own) {
    long drawn = asked.right() - asked.left() + 1;
    boolean sized = structure.has(Bridge.WIDTH.name());
    long width = sized ? structure.integer(Bridge.WIDTH.name()) : drawn;
    if (drawn > Bridge.WIDEST || drawn != width) {
      String reason =
          "The section "
              + own.section().text()
              + " draws a deck "
              + drawn
              + " blocks wide"
              + (drawn > Bridge.WIDEST
                  ? ", and a deck is at most " + Bridge.WIDEST + "."
                  : ", and the width of " + structure.name().text() + " is " + width + ".");
      throw refuse(structure, line, StructureMembers.SECTION, reason);
    }
  }

  private static TypeRequest.Choices choices(
      Element structure, StructureLine line, StructureType type) {
    OptionalLong span = OptionalLong.empty();
    if (structure.has(Bridge.SPAN.name())) {
      long written = structure.integer(Bridge.SPAN.name());
      if (written < 1) {
        throw refuse(
            structure,
            line,
            Bridge.SPAN,
            "The span of "
                + structure.name().text()
                + " is "
                + written
                + ". Write 1 or more, or leave it out.");
      }
      if (type.spec().supports().stream().noneMatch(support -> support.every() > 0)) {
        throw refuse(
            structure,
            line,
            Bridge.SPAN,
            "The bridge "
                + structure.name().text()
                + " writes span, but its type "
                + type.name().text()
                + " has no support that repeats, so span changes nothing. Leave span out.");
      }
      span = OptionalLong.of(written);
    }
    return new TypeRequest.Choices(
        span,
        Optional.empty(),
        OptionalLong.empty(),
        OptionalLong.empty(),
        OptionalLong.empty(),
        Optional.empty(),
        maxStep(structure, line),
        gaps(structure, line));
  }

  private static long maxStep(Element structure, StructureLine line) {
    if (!structure.has(Bridge.MAX_STEP.name())) {
      return 1;
    }
    long written = structure.integer(Bridge.MAX_STEP.name());
    if (written < 1 || written > MOST_STEP) {
      throw refuse(
          structure,
          line,
          Bridge.MAX_STEP,
          "The max_step of "
              + structure.name().text()
              + " is "
              + written
              + ". Write from 1 to "
              + MOST_STEP
              + ", or leave it out.");
    }
    return written;
  }

  /// The stretches without a deck, each within the stations of the bridge. A bridge keeps a deck at
  /// one station at least.
  private static List<TypeRequest.Gap> gaps(Element structure, StructureLine line) {
    Name member = Bridge.GAPS.name();
    var gaps = new ArrayList<TypeRequest.Gap>();
    int count = structure.has(member) ? structure.count(member) : 0;
    var open = new BitSet();
    for (int i = 0; i < count; i++) {
      RecordValue record = structure.record(member, i);
      long from = record.integer(Bridge.GAP_FROM.name());
      long to = record.integer(Bridge.GAP_TO.name());
      if (from < line.first() || to > line.last() || from > to) {
        var subject = new StopSubject(structure.name(), member, i);
        String reason =
            "The gap "
                + (i + 1)
                + " of "
                + structure.name().text()
                + " runs from station "
                + from
                + " to station "
                + to
                + ". Write from no later than to, both from "
                + line.first()
                + " to "
                + line.last()
                + ".";
        throw new Refusal(reason, around(line.stations())).at(subject);
      }
      gaps.add(new TypeRequest.Gap((int) from, (int) to));
      open.set((int) from, (int) to + 1);
    }
    if (open.cardinality() == line.last() - line.first() + 1) {
      throw refuse(
          structure,
          line,
          Bridge.GAPS,
          "The gaps of "
              + structure.name().text()
              + " leave no station with a deck. Leave a station between or beside them.");
    }
    return gaps;
  }

  /// A clear height of the site. The Engine takes the declared range as a hint only.
  static long clearance(Problem problem, String setting) {
    long blocks = problem.element().setting(new Name(setting)).integerOrDefault();
    if (blocks < LEAST_CLEAR || blocks > MOST_CLEAR) {
      String reason =
          "The setting "
              + setting
              + " is "
              + blocks
              + ". Set it from "
              + LEAST_CLEAR
              + " to "
              + MOST_CLEAR
              + " in settings urban_infrastructure.";
      throw new Refusal(reason, problem.bounds());
    }
    return blocks;
  }

  /// The roadway of each element that `crosses` names.
  private static List<Supports.Below> crossed(Problem problem, StructureLine line) {
    Element structure = problem.element();
    Name member = Bridge.CROSSES.name();
    var below = new ArrayList<Supports.Below>();
    int count = structure.has(member) ? structure.count(member) : 0;
    for (int i = 0; i < count; i++) {
      Name other = structure.element(member, i);
      try {
        HostLine road = HostLine.read(problem, other);
        below.add(new Supports.Below(other, Supports.Below.Kind.ROADWAY, road.roadway()));
      } catch (HostLine.Refusal unread) {
        var subject = new StopSubject(structure.name(), member, i);
        String reason =
            unread.getMessage()
                + " crosses takes an element with line, radius and width, such as a road. A bridge"
                + " keeps clear of water without naming it.";
        throw new Refusal(reason, around(line.stations())).at(subject);
      }
    }
    return below;
  }
}
