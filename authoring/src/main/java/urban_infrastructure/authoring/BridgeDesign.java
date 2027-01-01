package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Formation;
import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.RecordValue;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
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
/// @param crossed the roadways and built blocks of what `crosses` names, followed by the lower deck
///   of the carried element where it returns under or beside the bridge, then by the blocks of each
///   bridge in `beside`, and then by those of what `crosses` names that stand off its roadway
/// @param carried the surface blocks of the whole deck of the carried element, or none: one for
///   each column at the height of its nearest station, and both where the line passes over itself
/// @param stretch those of `carried` along the bridge's own stations
/// @param hostSet those of `carried` that the carried element claims to hold in its formation,
///   which are the cells it sets. A cell where somebody had built when it was solved is not
///   claimed, so it is not among them. `world` shows each as the element's block
/// @param ground which blocks are natural ground
/// @param declared the box that the bridge declares: the columns of its stretch, widened by how far
///   its deck, guides, braces, supports and footings reach, and inside a sharp bend as far as those
///   lie from the stretch, from the bottom of the world to the top of the highest of these with the
///   headroom that its formation keeps clear, within the site. Every block that the solve reads and
///   every cell that it sets is in it. It comes from the line and the type and not from the cells
///   laid, so that the check can find a layout wrong
/// @param world the world as it was before the bridge, which every read of the ground goes to
/// @param theirs the cells that the bridges in `beside` write, each with what the solve reads there
/// @param walls those of them that one of the bridges fills with a full block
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
    CarriedDeck.Cells carried,
    Set<Position> hostSet,
    NaturalGround ground,
    Box declared,
    SnapshotWorld world,
    Map<Position, BlockState> theirs,
    Set<Position> walls) {
  /// The largest `max_step` that a bridge may write.
  private static final long MOST_STEP = 384;

  /// The world as the supports see it. What the carried element holds of its deck is its block, and
  /// what is built in a column of a structure that meets this one is that one's: neither bears nor
  /// stands in a support's way. What a crossed element built is no ground, so no support stands on
  /// it.
  SupportWorld supportWorld() {
    return supportWorld(
        request, world, ground, hostSet::contains, StructureCrossings.built(crossed));
  }

  /// A trial can also identify blocks of its candidate among the cells that the site owns.
  static SupportWorld supportWorld(
      TypeRequest request,
      SnapshotWorld world,
      NaturalGround ground,
      Predicate<Position> owned,
      Set<Position> crossedBuilt) {
    var joined = new JoinedEnds(request);
    SupportWorld all = SupportWorld.of(world, ground, _ -> false, StructureBlocks.WORLD_BOTTOM);
    SupportWorld standing =
        SupportWorld.of(
            world,
            ground,
            at -> owned.test(at) || joined.theirs(at) && !all.natural(at),
            StructureBlocks.WORLD_BOTTOM);
    return noGround(standing, crossedBuilt::contains);
  }

  /// The world with the blocks of `built` as no ground: they neither bear nor pass for natural, so
  /// that a column reads on past them.
  static SupportWorld noGround(SupportWorld world, Predicate<Position> built) {
    return new SupportWorld() {
      @Override
      public Optional<BlockState> block(Position at) {
        return world.block(at);
      }

      @Override
      public boolean bears(Position at) {
        return world.bears(at) && !built.test(at);
      }

      @Override
      public boolean firm(Position at) {
        return world.firm(at) && !built.test(at);
      }

      @Override
      public boolean natural(Position at) {
        return world.natural(at) && !built.test(at);
      }

      @Override
      public boolean owned(Position at) {
        return world.owned(at);
      }
    };
  }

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
            : Optional.of(StructureMembers.DEFAULT_KIT);
    boolean carries = structure.has(StructureMembers.CARRIES.name());
    TypeDeck deck = carries ? hostDeck(problem, line) : ownDeck(structure, line, kit, kitPath);
    CarriedDeck.Cells carried = carries ? CarriedDeck.cells(problem, line) : CarriedDeck.Cells.NONE;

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
            .keeping(keepOut)
            .beside(JoinedEnds.of(problem, line, false));
    // A deck of its own decides where the line takes its steps, so this comes before anything
    // measures from a height. A carried line has its host's heights already.
    if (deck instanceof TypeDeck.Own) {
      line = DeckLayout.stepped(type.spec(), request);
      request = request.along(line);
    }
    SupportRows asked = SupportRows.of(type, request);
    if (deck instanceof TypeDeck.Own own) {
      requireWidth(structure, line, asked, own);
    }
    var survey =
        StructureCrossings.survey(
            problem,
            Bridge.CROSSES,
            line,
            world,
            " A bridge keeps clear of water without naming it.");
    var beside = StructureCrossings.beside(problem, Bridge.BESIDE, line, Bridge.KIND);
    var crossed = new ArrayList<>(survey.below());
    if (carries) {
      addReturn(
          crossed, request, structure.element(StructureMembers.CARRIES.name()), carried.stretch());
    }
    crossed.addAll(beside.blocks());
    crossed.addAll(survey.written());
    return new BridgeDesign(
        problem,
        line,
        type,
        request,
        asked,
        keepOut,
        structure.has(Bridge.IN_WATER.name()) && structure.choice(Bridge.IN_WATER.name()) == 1,
        StructureSettings.clearance(problem, "clear_over_road"),
        StructureSettings.clearance(problem, "clear_over_water"),
        crossed,
        carried,
        HostBlocks.held(problem, carried.whole()),
        NaturalGround.read(problem),
        declared(problem, line, asked),
        survey.world(),
        beside.shown(),
        beside.walls());
  }

  /// Beyond the approaches, a return of the host has the same clearance as a road in `crosses`.
  static void addReturn(
      List<Supports.Below> crossed, TypeRequest request, Name host, Set<Position> stretch) {
    if (request.deck() instanceof TypeDeck.Carried deck) {
      List<Position> lower = BridgeApproach.returns(request, stretch, deck.width());
      if (!lower.isEmpty()) {
        crossed.add(new Supports.Below(host, Supports.Below.Kind.ROADWAY, lower));
      }
    }
  }

  /// The carried element cannot be named in `crosses`.
  boolean carries(Name name) {
    Element bridge = problem.element();
    return bridge.has(StructureMembers.CARRIES.name())
        && bridge.element(StructureMembers.CARRIES.name()).equals(name);
  }

  /// Where `crosses` names an element.
  Optional<StopSubject> inCrosses(Name name) {
    return naming(problem.element(), Bridge.CROSSES, name);
  }

  /// Where `beside` names an element.
  Optional<StopSubject> inBeside(Name name) {
    return naming(problem.element(), Bridge.BESIDE, name);
  }

  private static Optional<StopSubject> naming(Element bridge, Member list, Name name) {
    Name member = list.name();
    int count = bridge.has(member) ? bridge.count(member) : 0;
    for (int i = 0; i < count; i++) {
      if (bridge.element(member, i).equals(name)) {
        return Optional.of(new StopSubject(bridge.name(), member, i));
      }
    }
    return Optional.empty();
  }

  /// The first bridge in `beside` that writes a cell.
  Optional<Name> besideAt(Position at) {
    return crossed.stream()
        .filter(below -> below.kind() == Supports.Below.Kind.BESIDE && below.cells().contains(at))
        .map(Supports.Below::name)
        .findFirst();
  }

  /// Those of the cells that hold a block of another bridge, each with who built it, but for the
  /// cells that a bridge in `beside` writes. Which elements are bridges is asked only where
  /// somebody built, so the solved file of a bridge with nothing near it does not record them.
  Map<Position, Builder> bridgeBlocks(Collection<Position> cells) {
    return bridgeBlocks(problem, cells, theirs);
  }

  /// The bridge needs the site's own list of bridges only for cells that may be in its way.
  static Map<Position, Builder> bridgeBlocks(
      Problem problem, Collection<Position> cells, Map<Position, BlockState> theirs) {
    return bridgeBlocks(problem, cells, theirs, _ -> true);
  }

  /// Those of the cells under the deck that a bridge built which passes over the road of this one,
  /// or under a road that this one crosses. Such a block does not stand in the way of a support's
  /// column. The site is asked nothing where no road is crossed or carried or nothing is built, and
  /// a block with no known builder stays in the way.
  static Set<Position> atCrossing(
      Problem problem,
      List<Supports.Below> below,
      Collection<Position> cells,
      Map<Position, BlockState> theirs) {
    Set<Name> roads = crossedRoads(below);
    Optional<Name> carried = roadOf(problem.element());
    if (roads.isEmpty() && carried.isEmpty()) {
      return Set.of();
    }
    return bridgeBlocks(problem, cells, theirs, peer -> crossing(peer, roads, carried)).keySet();
  }

  /// The roads that pass under the bridge.
  static Set<Name> crossedRoads(List<Supports.Below> below) {
    return below.stream()
        .filter(one -> one.kind() == Supports.Below.Kind.ROADWAY)
        .map(Supports.Below::name)
        .collect(Collectors.toSet());
  }

  /// The road that the bridge follows, empty for one with a line of its own.
  static Optional<Name> roadOf(Element bridge) {
    Name carries = StructureMembers.CARRIES.name();
    return bridge.has(carries) ? Optional.of(bridge.element(carries)) : Optional.empty();
  }

  /// Whether one of two bridges passes over the road of the other: the peer carries one of the
  /// roads crossed, or its `crosses` names the road carried. The second half gives the lower bridge
  /// the answer that the upper one gets, or it would give way to blocks that the upper one was free
  /// to put there.
  static boolean crossing(Element peer, Set<Name> crossed, Optional<Name> carried) {
    return roadOf(peer).filter(crossed::contains).isPresent()
        || carried.flatMap(road -> naming(peer, Bridge.CROSSES, road)).isPresent();
  }

  private static Map<Position, Builder> bridgeBlocks(
      Problem problem,
      Collection<Position> cells,
      Map<Position, BlockState> theirs,
      Predicate<Element> which) {
    List<Position> open = cells.stream().filter(at -> !theirs.containsKey(at)).toList();
    var blocks = new TreeMap<Position, Builder>(SupportJudge.FIRST);
    Map<Position, Builder> built = open.isEmpty() ? Map.of() : problem.builders(open);
    if (built.isEmpty()) {
      return blocks;
    }
    var bridges = new HashSet<Name>();
    problem.peers(Bridge.KIND).stream().filter(which).forEach(peer -> bridges.add(peer.name()));
    bridges.remove(problem.element().name());
    built.forEach((at, builder) -> {
      if (bridges.contains(builder.element())) {
        blocks.put(at, builder);
      }
    });
    return blocks;
  }

  /// Those of the cells that the deck may pass over where the bridge sets nothing: the blocks of
  /// another bridge, and the carried ones of [#carriedPassable].
  static Set<Position> passable(
      Problem problem,
      Collection<Position> cells,
      Map<Position, BlockState> theirs,
      Function<Position, Optional<BlockState>> ground) {
    Set<Position> passable = carriedPassable(problem, cells, theirs, ground);
    passable.addAll(bridgeBlocks(problem, cells, theirs).keySet());
    return passable;
  }

  /// Those of the cells under the deck that do not stand in the way of a support's column: the
  /// blocks of a bridge at a crossing, and the carried ones of [#carriedPassable]. A support that
  /// would go into one of them is still barred where it claims the column.
  static Set<Position> passedUnder(
      Problem problem,
      List<Supports.Below> below,
      Collection<Position> cells,
      Map<Position, BlockState> theirs,
      Function<Position, Optional<BlockState>> ground) {
    Set<Position> passed = carriedPassable(problem, cells, theirs, ground);
    passed.addAll(atCrossing(problem, below, cells, theirs));
    return passed;
  }

  /// Those of the cells that hold what a bridge linked to this one by `beside` carries, where it
  /// stands clear of the ground. Without the link it is more likely a road that `crosses` forgot.
  /// The stretch that the other bridge takes cannot be read here, and the rest of what it carries
  /// is crossed like any other element.
  static Set<Position> carriedPassable(
      Problem problem,
      Collection<Position> cells,
      Map<Position, BlockState> theirs,
      Function<Position, Optional<BlockState>> ground) {
    List<Position> open = cells.stream().filter(at -> !theirs.containsKey(at)).toList();
    Map<Position, Builder> built = open.isEmpty() ? Map.of() : problem.builders(open);
    var others = new TreeMap<Position, Builder>(SupportJudge.FIRST);
    others.putAll(built);
    var bridges = new HashSet<Name>();
    if (!others.isEmpty()) {
      // A bridge carries no bridge, and asking for the names alone leaves the solve current when
      // another bridge moves and only blocks of bridges stand here.
      bridges.addAll(problem.peerNames(Bridge.KIND));
      bridges.add(problem.element().name());
      others.values().removeIf(builder -> bridges.contains(builder.element()));
    }
    if (!others.isEmpty()) {
      Set<Name> carried = carriers(problem, true).keySet();
      others.values().removeIf(builder -> !carried.contains(builder.element()));
    }
    var resting = new TreeMap<Position, Position>(SupportJudge.FIRST);
    others.keySet().forEach(at -> resting.put(at, at));
    return clearOfGround(problem, resting, bridges, ground);
  }

  /// Each element that another bridge carries, with the first bridge that carries it, but for what
  /// this bridge carries itself.
  ///
  /// @param linkedOnly whether only the bridges linked to this one by `beside` count
  private static Map<Name, Name> carriers(Problem problem, boolean linkedOnly) {
    Element self = problem.element();
    Name carries = StructureMembers.CARRIES.name();
    var carriers = new HashMap<Name, Name>();
    for (Element peer : problem.peers(Bridge.KIND)) {
      if (peer.has(carries)
          && !peer.name().equals(self.name())
          && (!linkedOnly || namesBeside(self, peer.name()) || namesBeside(peer, self.name()))) {
        carriers.putIfAbsent(peer.element(carries), peer.name());
      }
    }
    if (self.has(carries)) {
      carriers.remove(self.element(carries));
    }
    return carriers;
  }

  private static boolean namesBeside(Element bridge, Name other) {
    Name member = Bridge.BESIDE.name();
    int count = bridge.has(member) ? bridge.count(member) : 0;
    return IntStream.range(0, count).anyMatch(i -> bridge.element(member, i).equals(other));
  }

  /// The other bridge that carries an element.
  Optional<Name> carrier(Name element) {
    return Optional.ofNullable(carriers(problem, false).get(element));
  }

  /// Whether a bridge linked to this one by `beside` carries an element.
  boolean carriedBeside(Name element) {
    return carriers(problem, true).containsKey(element);
  }

  /// Those of some carried blocks under which, below any more of the same element, there is air or
  /// a bridge. Each block is mapped to the lowest of its element found so far in its column.
  private static Set<Position> clearOfGround(
      Problem problem,
      Map<Position, Position> carried,
      Set<Name> bridges,
      Function<Position, Optional<BlockState>> ground) {
    var clear = new TreeSet<Position>(SupportJudge.FIRST);
    Map<Position, Position> resting = carried;
    while (!resting.isEmpty()) {
      var asked = new TreeSet<Position>(SupportJudge.FIRST);
      for (Position low : resting.values()) {
        asked.add(low);
        asked.add(new Position(low.x(), low.y() - 1, low.z()));
      }
      Map<Position, Builder> built = problem.builders(List.copyOf(asked));
      var deeper = new TreeMap<Position, Position>(SupportJudge.FIRST);
      for (Map.Entry<Position, Position> one : resting.entrySet()) {
        Position low = one.getValue();
        var under = new Position(low.x(), low.y() - 1, low.z());
        Builder builder = built.get(under);
        if (builder == null) {
          if (ground
              .apply(under)
              .filter(at -> SupportBlocks.AIR.contains(at.block()))
              .isPresent()) {
            clear.add(one.getKey());
          }
        } else if (builder.element().equals(requireNonNull(built.get(low)).element())) {
          deeper.put(one.getKey(), under);
        } else if (bridges.contains(builder.element())) {
          clear.add(one.getKey());
        }
      }
      resting = deeper;
    }
    return clear;
  }

  /// Only a roadway has a clear height or a band in the drawing.
  List<Supports.Below> roadways() {
    return crossed.stream().filter(below -> below.kind() == Supports.Below.Kind.ROADWAY).toList();
  }

  /// The highest block of ground that the host's formation asks for in each of its columns, where
  /// an earthwork fits it.
  Set<Position> hostGround() {
    return HostBlocks.formation(problem).map(Formation.Decoded::rows).orElse(List.of()).stream()
        .map(row -> new Position(row.x(), row.topY(), row.z()))
        .collect(Collectors.toSet());
  }

  /// Those of the stretch's carried deck that the host stands on the ground, as its formation asks
  /// for ground directly under them.
  Set<Position> hostGrounded() {
    Set<Position> tops = hostGround();
    return carried.stretch().stream()
        .filter(at -> tops.contains(new Position(at.x(), at.y() - 1, at.z())))
        .collect(Collectors.toSet());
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
    for (Position at : asked.rectangles()) {
      columns.add(new Position(at.x(), stations.getFirst().y(), at.z()));
    }
    Box stretch = StructureBlocks.around(columns);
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
            Math.max(site.min().y(), StructureBlocks.WORLD_BOTTOM),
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
    return request.over(placed).keeping(keepOut).against(walls);
  }

  /// A stop at a member of the bridge, over the line.
  Refusal refuse(Member member, String reason) {
    return refuse(problem.element(), line, member, reason);
  }

  private static Refusal refuse(
      Element structure, StructureLine line, Member member, String reason) {
    var subject = new StopSubject(structure.name(), member.name());
    return new Refusal(reason, StructureBlocks.around(line.stations())).at(subject);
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
      throw new Refusal(reason, StructureBlocks.around(line.stations())).at(line.source());
    }
  }

  private static TypeDeck hostDeck(Problem problem, StructureLine line) {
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
    long width = CarriedDeck.width(problem, hostName);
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
        structure.numberOrDefault(StructureMembers.MAX_GRADE),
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
        throw new Refusal(reason, StructureBlocks.around(line.stations())).at(subject);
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
}
