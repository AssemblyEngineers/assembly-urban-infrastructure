package urban_infrastructure.authoring;

import earthworks.authoring.Formation;
import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import earthworks.authoring.VanillaTraits;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.DesignEdit;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.StructureRoles;
import urban_infrastructure.Tunnel;
import urban_infrastructure.authoring.check.CheckBore;
import urban_infrastructure.authoring.check.CheckKind;

/// What a tunnel gives the shared solve of [StructureSolver]: a bore of its type, lined as
/// `docs/types.md` says, along its line.
final class TunnelStructure extends StructureDesign {
  /// The widest clear space, as a type's `clear_width`.
  private static final long WIDEST = 65;

  private static final long MOST_COVER = 384;

  /// The fewest courses of a headwall, as of a wall that does not say.
  private static final long COURSES = 3;

  /// The place of `bore` among the choices of `guard`.
  static final int BORE = 0;

  private static final Comparator<Position> COLUMNS =
      Comparator.comparingLong(Position::x).thenComparingLong(Position::z);

  static final List<String> ALSO_NATURAL =
      Stream.of(
              "ice",
              "packed_ice",
              "snow_block",
              "powder_snow",
              "moss_block",
              "dripstone_block",
              "pointed_dripstone",
              "amethyst_block",
              "budding_amethyst",
              "small_amethyst_bud",
              "medium_amethyst_bud",
              "large_amethyst_bud",
              "amethyst_cluster",
              "calcite",
              "smooth_basalt",
              "sculk",
              "sculk_vein",
              "sculk_catalyst",
              "sculk_sensor",
              "sculk_shrieker",
              "raw_iron_block",
              "raw_copper_block",
              "raw_gold_block",
              "infested_stone",
              "infested_deepslate",
              "infested_cobblestone",
              "infested_stone_bricks",
              "infested_mossy_stone_bricks",
              "infested_cracked_stone_bricks",
              "infested_chiseled_stone_bricks",
              "cobweb",
              "magma_block",
              "brown_mushroom_block",
              "red_mushroom_block",
              "mushroom_stem")
          .map(name -> "minecraft:" + name)
          .toList();

  private final Problem problem;
  private final StructureLine written;
  private final StructureType type;
  private final KeepOut keepOut;

  /// The line with the stretch that is built, which [#prepare] finds.
  private StructureLine line;

  private TypeRequest request;
  private CarriedDeck.Cells carried;

  /// The stations that are built and the ends that get a portal.
  private TunnelPortals.Stretch stretch;

  /// The layout, once it is laid. Set by [#lay], which every solve runs before it reads this.
  @SuppressWarnings("NullAway.Init")
  private TypeLayout layout;

  /// What the portals ask of an earthwork, once the site is looked at. Set by [#requireSite].
  @SuppressWarnings("NullAway.Init")
  private TunnelApproach approach;

  /// The columns of the collar stations and of the fronts of slanted mouths, which ask for no
  /// cover.
  private Set<Position> uncovered = Set.of();

  private final List<Supports.Below> crossed;

  /// The world before the tunnel, with what the crossed elements write off their roadways in it,
  /// built or not.
  private final SnapshotWorld world;

  /// The other tunnels of the carried road, once the site is known. Set by [#prepare].
  @SuppressWarnings("NullAway.Init")
  private TunnelNeighbors neighbors;

  /// The least ground over the lining.
  private final long minCover;

  /// The clear space, empty until the layout is laid. Once the site is known, it leaves out the
  /// blocks of the road that the tunnel carries.
  private List<Position> bore = List.of();

  /// The bore, and once the site is known what [TunnelWayIn] finds of the way in at each mouth.
  private List<Position> emptied = List.of();

  /// The raised cells recognized inside this opening, including the ways in.
  private Set<Position> raised = Set.of();

  /// What the last solve asked of an earthwork.
  private final TunnelCover.Asked asked;

  /// The ground over the lining, once the site is looked at. Set by [#requireSite].
  @SuppressWarnings("NullAway.Init")
  private TunnelProfile profile;

  /// The covered stretches, once the site is looked at. Set by [#requireSite].
  @SuppressWarnings("NullAway.Init")
  private TunnelCover cover;

  /// The covered stations with nothing under a column of theirs.
  private boolean[] unfounded = new boolean[0];

  /// The stations left out of the tunnel where the carried road stands over lower ground.
  private boolean[] hanging = new boolean[0];

  /// The box of the protection around the bore, empty until [#protect] and unless the tunnel asks
  /// for one.
  private Optional<Box> guard = Optional.empty();

  private TunnelStructure(
      Problem problem,
      SnapshotWorld world,
      StructureLine line,
      StructureType type,
      TypeRequest request,
      KeepOut keepOut,
      CarriedDeck.Cells carried,
      List<Supports.Below> crossed,
      long minCover) {
    this.problem = problem;
    this.world = world;
    this.asked = TunnelCover.before(problem.element());
    this.crossed = crossed;
    this.minCover = minCover;
    this.written = line;
    this.line = line;
    this.stretch = TunnelPortals.Stretch.written(line);
    this.type = type;
    this.request = request;
    this.keepOut = keepOut;
    this.carried = carried;
  }

  /// Reads the tunnel that the solve is of.
  ///
  /// @throws Refusal when the design cannot be built from
  static TunnelStructure read(Problem problem, SnapshotWorld before) {
    Element structure = problem.element();
    StructureLine line = StructureLine.read(problem);
    Name typeName = structure.elementOrDefault(StructureMembers.TYPE);
    StructureType type = StructureType.read(problem, typeName, StructureType.Kind.TUNNEL);
    OptionalLong clearWidth = member(structure, line, Tunnel.CLEAR_WIDTH, 1, WIDEST);
    OptionalLong minCover = member(structure, line, Tunnel.MIN_COVER, 2, MOST_COVER);
    boolean carries = structure.has(StructureMembers.CARRIES.name());
    TypeDeck deck = carries ? hostDeck(problem, structure, line) : TypeDeck.none();
    CarriedDeck.Cells carried = carries ? CarriedDeck.cells(problem, line) : CarriedDeck.Cells.NONE;

    Kit kit = structure.kitOrDefault(StructureMembers.KIT);
    Optional<String> kitPath =
        structure.has(StructureMembers.KIT.name())
            ? Optional.empty()
            : Optional.of(StructureMembers.DEFAULT_KIT);
    Optional<Name> section =
        structure.has(StructureMembers.SECTION.name())
            ? Optional.of(structure.name(StructureMembers.SECTION.name()))
            : Optional.empty();
    var choices =
        new TypeRequest.Choices(
            OptionalLong.empty(),
            Optional.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            OptionalLong.empty(),
            section);
    KeepOut keepOut = KeepOut.read(problem);
    SnapshotWorld world = StructureCrossings.standing(problem, Tunnel.CROSSES, before);
    var roles =
        new TypeRoles(
            StructureRoles.BODY,
            StructureRoles.SURFACE,
            StructureRoles.EDGE,
            StructureRoles.FIXTURE);
    var request = request(problem, world, line, kit, deck, choices, kitPath, keepOut, roles);
    return new TunnelStructure(
        problem,
        world,
        line,
        type.forTunnel(clearWidth),
        request,
        keepOut,
        carried,
        StructureCrossings.read(problem, Tunnel.CROSSES, line, ""),
        minCover.orElse(type.minCover()));
  }

  /// Lays the new tunnel over the same ground, with the caller's roles for lowering.
  static TunnelStructure trial(
      TunnelProblem problem, TypeTunnel.Question question, SnapshotWorld before) {
    var stretch = question.stretch();
    var line =
        new StructureLine(
            stretch.corners(),
            stretch.radii(),
            stretch.line(),
            stretch.stations(),
            stretch.first(),
            stretch.last(),
            new StopSubject(problem.element().name(), StructureMembers.CARRIES.name()));
    StructureLine.requireCarried(problem, line, question.maxGrade());
    var deck = hostDeck(problem.element(), line, question.width());
    var keepOut = KeepOut.read(problem);
    var request =
        request(
            problem,
            before,
            line,
            question.kit(),
            deck,
            TypeRequest.Choices.none(),
            Optional.empty(),
            keepOut,
            question.roles());
    var type = question.type();
    return new TunnelStructure(
        problem,
        before,
        line,
        type,
        request,
        keepOut,
        CarriedDeck.cells(line, question.width()),
        question.crossings().stream().map(TypeTunnel.Crossing::below).toList(),
        type.minCover());
  }

  /// A trial checks the whole opening, including the cells cleared on the way in.
  TypeTunnel.Fits fits() {
    var clear = new LinkedHashSet<>(emptied);
    layout.mouths().forEach(mouth -> clear.addAll(mouth.way()));
    clear.removeAll(carried.whole());
    clear.removeAll(raised);
    return new TypeTunnel.Fits(
        line.first(),
        line.last(),
        clear,
        guard.map(box -> TunnelGuard.allowedForNew(problem, box, crossed)).orElse(Set.of()));
  }

  private static TypeRequest request(
      Problem problem,
      SnapshotWorld before,
      StructureLine line,
      Kit kit,
      TypeDeck deck,
      TypeRequest.Choices choices,
      Optional<String> kitPath,
      KeepOut keepOut,
      TypeRoles roles) {
    return new TypeRequest(
            line,
            problem::lower,
            kit,
            // A tunnel has no supports, and a headwall is founded as a wall is.
            new WallTerrain(
                SupportWorld.of(
                    before, NaturalGround.read(problem), _ -> false, StructureBlocks.WORLD_BOTTOM),
                NaturalGround.read(problem),
                problem.bounds(),
                0,
                false,
                false,
                Map.of()),
            roles,
            deck,
            choices,
            kitPath)
        .keeping(keepOut)
        .beside(JoinedEnds.of(problem, line, true));
  }

  private static OptionalLong member(
      Element structure, StructureLine line, Member member, long least, long most) {
    if (!structure.has(member.name())) {
      return OptionalLong.empty();
    }
    long value = structure.integer(member.name());
    if (value < least || value > most) {
      throw refuse(
          structure,
          line,
          member,
          member.name().text()
              + " of the tunnel "
              + structure.name().text()
              + " is "
              + value
              + ", and it takes "
              + least
              + " to "
              + most
              + ".");
    }
    return OptionalLong.of(value);
  }

  private static TypeDeck hostDeck(Problem problem, Element structure, StructureLine line) {
    Name host = structure.element(StructureMembers.CARRIES.name());
    return hostDeck(structure, line, CarriedDeck.width(problem, host));
  }

  private static TypeDeck hostDeck(Element structure, StructureLine line, long width) {
    Name host = structure.element(StructureMembers.CARRIES.name());
    if (width > WIDEST) {
      throw refuse(
          structure,
          line,
          StructureMembers.CARRIES,
          "The deck of "
              + host.text()
              + " is "
              + width
              + " blocks wide, and a tunnel carries at most "
              + WIDEST
              + ".");
    }
    return TypeDeck.carried(width, 1);
  }

  private static Refusal refuse(
      Element structure, StructureLine line, Member member, String reason) {
    return new Refusal(reason, StructureBlocks.around(line.stations()))
        .at(new StopSubject(structure.name(), member.name()));
  }

  @Override
  SnapshotWorld survey(SnapshotWorld before) {
    return world;
  }

  @Override
  protected String word() {
    return "tunnel";
  }

  @Override
  protected SolvedInputs inputs() {
    return Tunnel.inputs(problem.element());
  }

  @Override
  protected StructureLine line() {
    return line;
  }

  /// Ends given as positions are told as the design's, before the approach is left out.
  @Override
  String positionsTold(Element structure) {
    return written.positionsTold(structure);
  }

  /// Leaves the approach of a bored end out of the tunnel, and finds the ends that get a portal.
  @Override
  boolean prepare(StructureContext context) {
    TypeSpec.Tunnel tunnel = type.spec().requiredTunnel();
    TunnelWorked.require(
        problem, request.ground(), written, tunnel, request, type.method().equals("bored"));
    neighbors = TunnelNeighbors.of(problem, written);
    stretch = TunnelPortals.of(context, written, request, type, minCover, crossed, room(context));
    if (stretch.first() == written.first() && stretch.last() == written.last()) {
      return false;
    }
    line = TunnelPortals.along(written, stretch.first(), stretch.last());
    request = request.along(line);
    if (problem.element().has(StructureMembers.CARRIES.name())) {
      carried =
          problem instanceof TunnelProblem trial
              ? CarriedDeck.cells(line, trial.width())
              : CarriedDeck.cells(problem, line);
    }
    return true;
  }

  /// A tunnel that leaves the approach of an end out of itself still answers for the road over it:
  /// the road asks to be carried there as it does inside, and nothing else would answer.
  @Override
  List<Box> carried(TypeLayout layout) {
    if (!(request.deck() instanceof TypeDeck.Carried deck)) {
      return layout.carried();
    }
    var boxes = new ArrayList<>(layout.carried());
    List<Path.BandCell> band = written.line().cells(deck.width());
    if (line.first() > written.first()) {
      boxes.addAll(
          CarriedDeck.boxes(
              TunnelPortals.along(written, written.first(), line.first() - 1), band, deck.deep()));
    }
    if (line.last() < written.last()) {
      boxes.addAll(
          CarriedDeck.boxes(
              TunnelPortals.along(written, line.last() + 1, written.last()), band, deck.deep()));
    }
    return boxes;
  }

  @Override
  protected KeepOut keepOut() {
    return keepOut;
  }

  /// The columns of the stretch, widened by the clear space, the lining and everything that the
  /// type draws beside them, as high and as low as that, within the site. It comes from the line
  /// and the type and not from the cells laid, so that the check can find a layout wrong.
  @Override
  protected Box declared() {
    TypeSpec spec = type.spec();
    TypeSpec.Tunnel tunnel = spec.requiredTunnel();
    long width =
        tunnel.clearWidth().orElse(request.deck() instanceof TypeDeck.Carried c ? c.width() : 1);
    long beside = 0;
    for (TypeSpec.Guide guide : spec.guides()) {
      beside = Math.max(beside, Math.abs(guide.across()) + guide.wide());
    }
    for (TypeSpec.Drawn record : spec.sections()) {
      beside = Math.max(beside, Math.abs(record.across()));
    }
    // What a section of the kit draws past the clear space is within this.
    long reach = width / 2 + tunnel.lining().size() + beside + tunnel.portalOut() + 32;
    Box built = StructureBlocks.around(line.stations().subList(line.first(), line.last() + 1));
    Box site = problem.bounds();
    // A headwall goes down to whatever bears.
    boolean founded = tunnel.portals() && !stretch.ends().equals(TunnelEnds.NEITHER);
    var min =
        new Position(
            Math.max(site.min().x(), built.min().x() - reach),
            founded ? site.min().y() : Math.max(site.min().y(), built.min().y() - reach),
            Math.max(site.min().z(), built.min().z() - reach));
    var max =
        new Position(
            Math.min(site.max().x(), built.max().x() + reach),
            Math.min(
                site.max().y(), built.max().y() + tunnel.clearHeight() + tunnel.portalUp() + reach),
            Math.min(site.max().z(), built.max().z() + reach));
    return new Box(min, max);
  }

  /// The cells where a block stands, before this tunnel, that it may not replace: one that somebody
  /// built or that is another element's. The road that it carries is none of them.
  private Predicate<Position> built(Set<Position> held) {
    var context = new StructureContext(problem, world, NaturalGround.read(problem), this);
    var road = new HashSet<>(context.carried());
    road.addAll(held);
    return at ->
        !road.contains(at)
            && context
                .block(at)
                .filter(state -> TunnelSurvey.builtBefore(context, at, state))
                .isPresent();
  }

  /// The cells where water or lava stood before this tunnel.
  private Predicate<Position> liquid() {
    var context = new StructureContext(problem, world, NaturalGround.read(problem), this);
    return at ->
        context
            .block(at)
            .filter(
                state -> SupportBlocks.holdsWater(state) || state.block().equals("minecraft:lava"))
            .isPresent();
  }

  /// What stands round the mouths, for the layout and for the search for where they stand.
  private TunnelRoom room(StructureContext context) {
    Set<Position> held = HostBlocks.overDeck(context);
    return new TunnelRoom(
        Optional.of(problem.bounds()), crossed, neighbors, built(held), liquid(), held);
  }

  @Override
  protected TypeLayout lay() {
    var context = new StructureContext(problem, world, NaturalGround.read(problem), this);
    layout = TypeLayout.lay(type, request, stretch.ends(), room(context));
    bore = layout.clear();
    emptied = bore;
    return layout;
  }

  @Override
  List<Position> emptied() {
    return emptied;
  }

  /// The passage has to stay empty even where it was air before the tunnel came. The earthwork can
  /// fill that air, so the record holds it too.
  @Override
  List<Position> heldEmpty() {
    return bore;
  }

  /// What the game makes and hardly anybody builds with. The tunnel takes these as it takes rock,
  /// and none of them bears a support.
  @Override
  List<String> alsoNatural() {
    return ALSO_NATURAL;
  }

  @Override
  List<String> replaces() {
    return Stream.concat(ALSO_NATURAL.stream(), VanillaTraits.foliage().stream().sorted()).toList();
  }

  /// A tree that reaches into what is emptied is felled whole.
  @Override
  List<Position> headroom() {
    return emptied;
  }

  @Override
  CheckKind check() {
    return CheckKind.TUNNEL;
  }

  @Override
  void protect(Lowered lowered) {
    Element structure = problem.element();
    if (structure.has(Tunnel.GUARD.name()) && structure.choice(Tunnel.GUARD.name()) == BORE) {
      guard = Optional.of(TunnelGuard.box(layout.clear(), lowered.cells(), problem.bounds()));
    }
  }

  @Override
  List<DesignEdit> edits() {
    return problem.element().has(Tunnel.GUARD.name())
        ? TunnelGuard.edits(problem, guard)
        : List.of();
  }

  /// The columns of the clear space that the layout made, and the two ends of the line. A column
  /// has one record for each pass of the line beside it, so that a line that passes over itself is
  /// looked at on each level.
  @Override
  Optional<CheckBore> bore() {
    TypeSpec.Tunnel tunnel = type.spec().requiredTunnel();
    long width =
        tunnel.clearWidth().orElse(request.deck() instanceof TypeDeck.Carried c ? c.width() : 1);
    Map<Position, List<Long>> laid = new TreeMap<>(COLUMNS);
    for (Position at : JoinedEnds.own(request, bore)) {
      laid.computeIfAbsent(new Position(at.x(), 0, at.z()), _ -> new ArrayList<>()).add(at.y());
    }
    Map<Position, List<Integer>> along = new HashMap<>();
    for (int station = line.first(); station <= line.last(); station++) {
      Position at = line.stations().get(station);
      along.computeIfAbsent(new Position(at.x(), 0, at.z()), _ -> new ArrayList<>()).add(station);
    }
    var columns = new ArrayList<CheckBore.Column>();
    long near = width / 2 + 2;
    laid.forEach((column, heights) ->
        columns.addAll(passes(column, heights, near(along, column, near), 4 * near)));
    Set<Position> planned =
        crossed.stream()
            .flatMap(road -> road.cells().stream())
            .collect(Collectors.toCollection(LinkedHashSet::new));
    return Optional.of(
        new CheckBore(
            columns,
            tunnel.clearHeight(),
            List.of(mouth(layout, line.first(), -1), mouth(layout, line.last(), 1)),
            width + 2,
            minCover,
            planned,
            cover.columns().stream().map(TunnelStructure::covered).toList(),
            new CheckBore.Road(
                line.stations(), line.first(), line.last(), Closing.reach(width), layout.sides()),
            uncovered,
            portals(layout),
            guard));
  }

  /// What the check is told of the portals.
  private List<CheckBore.Portal> portals(TypeLayout layout) {
    if (layout.mouths().isEmpty()) {
      return List.of();
    }
    var taken = new LinkedHashSet<Position>();
    layout.clear().forEach(at -> taken.add(new Position(at.x(), 0, at.z())));
    carried.whole().forEach(at -> taken.add(new Position(at.x(), 0, at.z())));
    layout
        .mouths()
        .forEach(mouth -> mouth.way().forEach(at -> taken.add(new Position(at.x(), 0, at.z()))));
    Supports.Walked walk = Supports.walked(line, problem::lower, request.roles());
    TypeSpec.Tunnel tunnel = type.spec().requiredTunnel();
    long width = TunnelPortals.width(request, tunnel);
    return layout.mouths().stream()
        .map(mouth -> TunnelPortalCover.of(mouth, tunnel, line, walk, taken, width))
        .toList();
  }

  private static CheckBore.Covered covered(TunnelCover.Column column) {
    return new CheckBore.Covered(
        column.at(),
        column.top(),
        column.from(),
        column.to(),
        column.refilled(),
        column.asks(),
        column.bored());
  }

  /// The stations within `near` of a column along x and z, in order along the line.
  private static List<Integer> near(
      Map<Position, List<Integer>> along, Position column, long near) {
    var found = new ArrayList<Integer>();
    for (long x = -near; x <= near; x++) {
      for (long z = -near; z <= near; z++) {
        var at = new Position(column.x() + x, 0, column.z() + z);
        found.addAll(along.getOrDefault(at, List.of()));
      }
    }
    Collections.sort(found);
    return found;
  }

  /// The records of one column. The stations beside it are one pass while the line does not leave
  /// it for more than `gap` of them, and a pass has a record where the layout cleared a block at
  /// its height.
  private List<CheckBore.Column> passes(
      Position column, List<Long> heights, List<Integer> near, long gap) {
    var passes = new ArrayList<CheckBore.Column>();
    int from = 0;
    for (int next = 1; next <= near.size(); next++) {
      if (next < near.size() && near.get(next) - near.get(next - 1) <= gap) {
        continue;
      }
      record(column, heights, near.subList(from, next), passes.size()).ifPresent(passes::add);
      from = next;
    }
    return passes;
  }

  /// A column of the clear space on one pass, at the floor of the nearest of its stations and with
  /// the floors that the line has beside it, or none where the layout cleared nothing there.
  private Optional<CheckBore.Column> record(
      Position column, List<Long> heights, List<Integer> stations, int pass) {
    long floor = 0;
    long nearest = Long.MAX_VALUE;
    long lowest = Long.MAX_VALUE;
    long highest = Long.MIN_VALUE;
    for (int station : stations) {
      Position at = line.stations().get(station);
      long x = at.x() - column.x();
      long z = at.z() - column.z();
      if (x * x + z * z < nearest) {
        nearest = x * x + z * z;
        floor = at.y() + 1;
      }
      lowest = Math.min(lowest, at.y() + 1);
      highest = Math.max(highest, at.y() + 1);
    }
    long bottom = lowest;
    long top = highest + type.spec().requiredTunnel().clearHeight() - 1;
    if (heights.stream().noneMatch(y -> y >= bottom && y <= top)) {
      return Optional.empty();
    }
    var at = new Position(column.x(), floor, column.z());
    return Optional.of(new CheckBore.Column(at, lowest, highest, pass));
  }

  /// The end at a station, `out` being -1 at the near one and 1 at the far one, with the way out of
  /// it as the layout takes it.
  private CheckBore.Mouth mouth(TypeLayout layout, int station, int out) {
    Closing.End end = Closing.end(line, station, out);
    Set<Position> way =
        layout.mouths().stream()
            .filter(mouth -> mouth.sign() == out)
            .findFirst()
            .map(TunnelMouth::way)
            .orElse(Set.of());
    way = new LinkedHashSet<>(way);
    way.addAll(JoinedEnds.beyond(request, station, out, bore));
    return new CheckBore.Mouth(end.at(), end.dx(), end.dz(), way);
  }

  @Override
  CarriedDeck.Cells carriedDeck(Problem solve) {
    return carried;
  }

  /// Stops at a build in the tunnel's way, at a void that is longer than a bored stretch may run
  /// through, where the ground over the lining is thinner than it has to be and cannot be made up,
  /// and where a covered stretch asks for what an earthwork cannot keep.
  @Override
  void requireSite(
      StructureContext context, StructureRecord record, TypeLayout layout, Lowered lowered) {
    if (problem instanceof TunnelProblem) {
      var above = new LinkedHashSet<>(context.carried());
      above.removeAll(carried.whole());
      raised = above;
    }
    bore = bore.stream().filter(at -> !context.carried().contains(at)).toList();
    var survey = new TunnelSurvey(context, record, crossed, JoinedEnds.own(request, bore), lowered);
    if (problem instanceof TunnelProblem trial) {
      survey.onGround(trial, layout.mouths());
    } else {
      survey.onGround(StructureCrossings.onGround(problem, crossed));
    }
    survey.requireClear(context.subject());
    Set<Position> fronts = fronts(layout.mouths());
    survey.exempt(fronts::contains);
    TunnelProfile natural = survey.profile(minCover);
    for (int station = 0; station < natural.cover().length; station++) {
      if (stretch.collar(station)) {
        natural.cover()[station] = TunnelProfile.NONE;
      }
    }
    cover = TunnelCover.of(survey, natural, type.method(), minCover, asked(layout));
    survey.requireShortVoids(
        context.subject(),
        type.spec().requiredTunnel().maxVoid(),
        type.name().text(),
        station -> cover.covered(station) || stretch.collar(station));
    unfounded = survey.unfounded(cover::covered);
    hanging = overLowerGround();
    profile = cover.after(natural);
    requireCover(context);
    cover.require(context.subject(), survey, line);
    uncovered =
        survey.reached().stream()
            .filter(column ->
                fronts.contains(column) || stretch.collar(survey.stationFromFirst(column)))
            .collect(Collectors.toCollection(LinkedHashSet::new));
    approach = TunnelApproach.of(site(context, survey), layout.mouths());
    List<Position> wayIn =
        TunnelWayIn.emptied(
            context,
            layout.mouths(),
            lowered.cells().keySet(),
            new HashSet<>(bore),
            approach,
            cover);
    emptied = Stream.concat(bore.stream(), wayIn.stream()).distinct().toList();
    survey.requireUnbuilt(context.subject(), emptied);
  }

  /// The columns, at height 0, of the fronts of slanted mouths, of what joins them to the walked
  /// lining and of what else is the portal's there. None of them need cover, as a collar doesn't.
  private static Set<Position> fronts(List<TunnelMouth> mouths) {
    var found = new LinkedHashSet<Position>();
    mouths.stream()
        .flatMap(mouth -> mouth.slant().flatMap(TunnelMouth.Slant::front).stream())
        .forEach(front -> {
          found.addAll(front.face().keySet());
          found.addAll(front.behind().keySet());
          found.addAll(front.portal());
        });
    return found;
  }

  /// The stations left to the approach with air under the carried road's deck. The tunnel answers
  /// for the road there, so nothing else says that it is in the air.
  private boolean[] overLowerGround() {
    var over = new boolean[written.stations().size()];
    if (!(request.deck() instanceof TypeDeck.Carried deck)) {
      return over;
    }
    Map<Position, Integer> first = HostLine.firstStations(written.stations(), 0, over.length - 1);
    for (Path.BandCell cell : written.line().cells(deck.width())) {
      Position at = cell.at();
      int station = HostLine.nearest(at, first);
      boolean left =
          station >= written.first() && station < line.first()
              || station > line.last() && station <= written.last();
      long floor = written.stations().get(station).y() - 1;
      if (left && request.ground().surface(at.x(), at.z()) < floor) {
        over[station] = true;
      }
    }
    return over;
  }

  /// What the last solve asked, without the ground that was held at the portals where a type is
  /// `either`, which would read as covered columns. Those are cut off on every side, and every
  /// covered station has a column that is not.
  private TunnelCover.Asked asked(TypeLayout laid) {
    if (!type.method().equals("either") || laid.mouths().isEmpty()) {
      return asked;
    }
    int all = (1 << Formation.Side.values().length) - 1;
    var rows = new HashMap<>(asked.rows());
    rows.values().removeIf(row -> row.faceMask() == all);
    return new TunnelCover.Asked(rows, asked.open());
  }

  private TunnelApproach.Site site(StructureContext context, TunnelSurvey survey) {
    boolean carries = problem.element().has(StructureMembers.CARRIES.name());
    var deck = new HashMap<Position, Long>();
    for (Position at : context.carried()) {
      deck.merge(new Position(at.x(), 0, at.z()), at.y(), Math::max);
    }
    return new TunnelApproach.Site(
        written,
        line,
        survey.reached(),
        survey.blocks(),
        cover.columns().stream()
            .filter(TunnelCover.Column::asks)
            .map(TunnelCover.Column::at)
            .collect(Collectors.toCollection(LinkedHashSet::new)),
        crossed.stream()
            .flatMap(road -> road.cells().stream())
            .collect(Collectors.toCollection(LinkedHashSet::new)),
        cover,
        request.ground(),
        carries,
        deck,
        minCover,
        neighbors,
        type.method().equals("bored"));
  }

  @Override
  SolvedDrawing drawing(TypeLayout layout, Lowered lowered, ByteBuffer formation) {
    var drawn = new TunnelDrawing(line);
    drawn.portals(layout.mouths());
    drawn.ribs(lowered.cells());
    guard.ifPresent(drawn::protection);
    drawn.formation(formation);
    return drawn.drawing(profile, minCover, layout.clear());
  }

  @Override
  protected void claim(StructureFormation formation, TypeLayout layout, Lowered lowered) {
    cover.claim(formation);
    for (Position at : bore) {
      var cell = lowered.cells().get(at);
      if ((cell == null || cell.part().isEmpty()) && !approach.pinsSurface(at)) {
        formation.keepOpen(at);
      }
    }
    approach.claim(formation);
  }

  /// The plants of which a covered column sets one half.
  @Override
  boolean givesUp(Position half) {
    return cover.givesUp(half);
  }

  private void requireCover(StructureContext context) {
    int station = profile.firstBelow(minCover);
    if (station < 0) {
      return;
    }
    long cover = profile.cover()[station];
    Position roof = profile.roof(station);
    var above = new Position(roof.x(), roof.y() + 1, roof.z());
    String under = profile.under()[station];
    // Deeper adds the block at the top of the lining to what is under a cave, where there was one.
    boolean deeper =
        !TunnelProfile.CAVE.equals(under)
            || context.block(roof).filter(CheckBore::covers).isPresent();
    String reason =
        context.subject()
            + " has "
            + cover
            + (cover == 1 ? " block" : " blocks")
            + " of ground over its lining at station "
            + station
            + ", at "
            + StructureBlocks.told(above)
            + ", and needs "
            + minCover
            + (under == null ? "" : ". Above that is " + under)
            + (deeper ? ". Move the line deeper." : ". Move the line.");
    var refusal = new Refusal(reason, new Box(above, above)).at(line.source());
    throw TunnelProblem.atStation(problem, line.first() + station, refusal);
  }

  /// The length, the least cover and where it is, and the cover along the line. Of a tunnel with a
  /// covered stretch it also says the method of each stretch and the ground that it asks for, and
  /// there the cover is what it is once an earthwork has put that ground.
  @Override
  protected String summary(TypeLayout layout, List<Position> felled) {
    int length = line.last() - line.first() + 1;
    return opening()
        + " tunnel of "
        + type.name().text()
        + ", "
        + length
        + " blocks long."
        + leastCoverTold()
        + (felled.isEmpty() ? "" : " Trees felled: " + felled.size() + ".")
        + (cover.any() ? covering() : "")
        + portalsTold()
        + shapesTold(layout.mouths())
        + hangingTold()
        + guard.map(box -> TunnelGuard.told(problem.element().name(), box)).orElse("")
        + coverTold();
  }

  /// Where the cover is least. In a short tunnel with portals that reach far, every column can
  /// belong to a portal, and then no station has a cover to tell.
  private String leastCoverTold() {
    int station = profile.thinnest();
    long least = profile.cover()[station];
    return least == TunnelProfile.NONE
        ? ""
        : " The least cover is "
            + least
            + " blocks, at station "
            + station
            + ", "
            + StructureBlocks.told(profile.roof(station))
            + ".";
  }

  private String coverTold() {
    String stations = profile.told();
    return stations.isEmpty() ? "" : " Cover by station: " + stations + ".";
  }

  /// What fills under a carried road that is over lower ground outside the portals.
  private String hangingTold() {
    String over = stretches(hanging);
    return over.isEmpty()
        ? ""
        : " The road is over lower ground at stations "
            + over
            + ". An earthwork that lists the tunnel in fits fills under the deck there; without one"
            + " it stands in the air.";
  }

  /// The station of the line at each end, and how many stations past it are left to the approach.
  private String portalsTold() {
    return endTold("near", line.first(), line.first() - written.first(), stretch.ends().near())
        + endTold("far", line.last(), written.last() - line.last(), stretch.ends().far())
        + neighborTold("from", line.first(), written.first(), -1)
        + neighborTold("up to", line.last(), written.last(), 1);
  }

  /// Which shape each mouth on a slant took, and why where there was no room for another.
  private static String shapesTold(List<TunnelMouth> mouths) {
    return mouths.stream()
        .flatMap(mouth -> mouth.slant().map(slant -> shapeTold(mouth.sign(), slant)).stream())
        .collect(Collectors.joining());
  }

  private static String shapeTold(int sign, TunnelMouth.Slant slant) {
    String mouth = " The " + (sign < 0 ? "near" : "far") + " mouth is on a slant and ";
    var front = slant.front();
    if (front.isEmpty()) {
      String why =
          slant.bent()
              ? slant.lack().map(lack -> "a square face would " + lack + " and ").orElse("")
                  + "the line bends there"
              : "a frame of even width would " + slant.lack().orElseThrow();
      return mouth + "keeps the front that follows the stations, since " + why + ".";
    }
    return mouth
        + (front.get().square() ? "gets a square face" : "gets a frame of even width")
        + slant.lack().map(why -> ", since a square face would " + why).orElse("")
        + ".";
  }

  /// That stations lie open between this tunnel and one that its design lets it meet. A solve
  /// cannot read the type or the kit of that one, so nothing is said of how it ends there.
  private String neighborTold(String side, int built, int asked, int sign) {
    return built != asked && neighbors.cover(asked + sign)
        ? " By the design another tunnel meets it at station "
            + (asked + sign)
            + ", but it is built only "
            + side
            + " station "
            + built
            + "."
        : "";
  }

  private String endTold(String end, int station, int left, boolean portal) {
    String after =
        left > 0
            ? ", with " + left + (left == 1 ? " station" : " stations") + " left to the approach"
            : "";
    if (portal && type.spec().requiredTunnel().portals()) {
      return " The " + end + " portal stands at station " + station + " of the line" + after + ".";
    }
    if (!type.spec().requiredTunnel().portals()) {
      return left > 0
          ? " The " + end + " mouth is at station " + station + " of the line" + after + "."
          : "";
    }
    int next = station + (end.equals("near") ? -1 : 1);
    boolean joined = next >= 0 && next < line.stations().size();
    return " The "
        + end
        + " end, at station "
        + station
        + " of the line, "
        + (joined
            ? "gets no portal, since another tunnel is to take the road on from there."
            : "faces ground and gets no portal.");
  }

  private String opening() {
    if (!cover.any()) {
      return "A bored";
    }
    return type.method().equals("covered") ? "A covered" : "A";
  }

  private String covering() {
    var covering = new StringBuilder(" Method by station: ").append(cover.methods()).append('.');
    String needed = cover.needed();
    if (!needed.isEmpty()) {
      covering
          .append(" An earthwork that lists it in fits puts the ground over each covered stretch,")
          .append(" up to Y by station: ")
          .append(needed)
          .append('.');
    }
    String over = stretches(unfounded);
    if (!over.isEmpty()) {
      covering.append(" Nothing is under the box at stations ").append(over).append('.');
    }
    return covering.toString();
  }

  /// The runs of stations that are marked, such as `3, 5 to 9`.
  private static String stretches(boolean[] marked) {
    var told = new StringBuilder();
    int from = -1;
    for (int station = 0; station <= marked.length; station++) {
      boolean in = station < marked.length && marked[station];
      if (in && from < 0) {
        from = station;
      } else if (!in && from >= 0) {
        told.append(told.isEmpty() ? "" : ", ").append(from);
        if (station - 1 > from) {
          told.append(" to ").append(station - 1);
        }
        from = -1;
      }
    }
    return told.toString();
  }
}
