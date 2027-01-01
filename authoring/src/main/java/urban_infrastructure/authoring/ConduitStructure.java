package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.GroundHistory;
import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import earthworks.authoring.VanillaTraits;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.Anchor;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Key;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Place;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.Conduit;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Tunnel;
import urban_infrastructure.authoring.check.CheckBore;
import urban_infrastructure.authoring.check.CheckConduit;
import urban_infrastructure.authoring.check.CheckKind;

/// What a conduit gives the shared solve of [StructureSolver]. Its cells are those of its
/// [ConduitShape], less what the junctions of [ConduitNetwork] give to others, and its ground is
/// held as a tunnel's is.
final class ConduitStructure extends StructureDesign {
  private static final long WIDEST = 65;

  private static final long MOST_COVER = 384;

  /// The most stations from an open end that are free of min_cover.
  private static final int OPEN_END = 16;

  /// Nothing tells what a deleted conduit built from what somebody built by hand.
  private static final String DELETED =
      "Where a conduit that was since deleted built it, roll back the plans that built it or take"
          + " the blocks away.";

  private final Problem problem;
  private final SnapshotWorld before;
  private final ConduitDesign design;
  private final Kit kit;
  private final Optional<String> kitPath;
  private final KeepOut keepOut;
  private final CarriedDeck.Cells carried;
  private final List<Supports.Below> crossed;
  private final long minCover;

  /// What the last solve asked of an earthwork.
  private final TunnelCover.Asked asked;

  /// The other conduits, empty until the layout is laid.
  private List<ConduitDesign> others = List.of();

  /// Set by [#lay], which the solve calls before anything that reads it.
  @SuppressWarnings("NullAway.Init")
  private ConduitNetwork network;

  /// The cells whose first block only the records of the others hold, while this one reads none.
  private Set<Position> unread = Set.of();

  /// The cells that this conduit sets or clears where another was, by [ConduitShape#ORDER].
  private List<Position> anothers = List.of();

  /// The claimed cells for whose first block no record holds natural ground or water.
  private Set<Position> unknown = Set.of();

  /// The columns, at height 0, where the survey reads ground that does not stand yet.
  private Set<Position> awaited = Set.of();

  /// The shapes of this conduit and of the others.
  private final List<ConduitShape> shapes = new ArrayList<>();

  /// Set by [#lay], as the network is.
  @SuppressWarnings("NullAway.Init")
  private ConduitShape shape;

  /// Set by [#lay], as the network is.
  @SuppressWarnings("NullAway.Init")
  private ConduitShafts shafts;

  /// The shafts of the other conduits, each where the network stands it.
  private final List<ConduitShape.Shaft> foreign = new ArrayList<>();

  /// The blocks that are set, and those kept empty.
  private final Map<Position, Part> set = new LinkedHashMap<>();

  private final Set<Position> empty = new TreeSet<>(ConduitShape.ORDER);

  /// The ends that open into the air.
  private final List<ConduitShape.End> open = new ArrayList<>();

  /// The blocks of other conduits that stand in cells of this one.
  private Set<Position> shared = new TreeSet<>(ConduitShape.ORDER);

  /// Set by [#requireSite], which the solve calls before anything that reads it.
  @SuppressWarnings("NullAway.Init")
  private TunnelProfile profile;

  /// Set by [#requireSite], as the profile is.
  @SuppressWarnings("NullAway.Init")
  private TunnelCover cover;

  private ConduitStructure(
      Problem problem,
      SnapshotWorld before,
      ConduitDesign design,
      Kit kit,
      Optional<String> kitPath,
      CarriedDeck.Cells carried,
      List<Supports.Below> crossed,
      long minCover) {
    this.problem = problem;
    this.before = before;
    this.design = design;
    this.kit = kit;
    this.kitPath = kitPath;
    this.keepOut = KeepOut.read(problem);
    this.carried = carried;
    this.crossed = crossed;
    this.minCover = minCover;
    this.asked = TunnelCover.before(problem.element());
  }

  /// Reads the conduit that the solve is of.
  ///
  /// @throws Refusal when the design cannot be built from
  static ConduitStructure read(Problem problem, SnapshotWorld before) {
    Element conduit = problem.element();
    StructureLine line = StructureLine.read(problem);
    ConduitDesign design = ConduitDesign.read(problem, conduit, line, problem::named);
    OptionalLong minCover = ConduitType.written(conduit, Tunnel.MIN_COVER);
    if (minCover.isPresent() && (minCover.getAsLong() < 2 || minCover.getAsLong() > MOST_COVER)) {
      throw refuse(
          design,
          Tunnel.MIN_COVER.name(),
          "min_cover of the conduit "
              + conduit.name().text()
              + " is "
              + minCover.getAsLong()
              + ", and it takes 2 to "
              + MOST_COVER
              + ".");
    }
    requireFalling(design);
    Kit kit = conduit.kitOrDefault(StructureMembers.KIT);
    Optional<String> kitPath =
        conduit.has(StructureMembers.KIT.name())
            ? Optional.empty()
            : Optional.of(StructureMembers.DEFAULT_KIT);
    return new ConduitStructure(
        problem,
        StructureCrossings.standing(problem, Tunnel.CROSSES, before),
        design,
        kit,
        kitPath,
        deck(problem, design),
        StructureCrossings.read(problem, Tunnel.CROSSES, line, ""),
        minCover.orElse(design.type().tunnel().minCover()));
  }

  /// A drain never rises along its path.
  private static void requireFalling(ConduitDesign design) {
    if (!design.drain()) {
      return;
    }
    StructureLine line = design.line();
    for (int station = line.first() + 1; station <= line.last(); station++) {
      Position at = line.stations().get(station);
      long before = line.stations().get(station - 1).y();
      if (at.y() > before) {
        String reason =
            "The drain "
                + design.name().text()
                + " rises at station "
                + (station - line.first())
                + ", from Y "
                + before
                + " to Y "
                + at.y()
                + " at "
                + StructureBlocks.told(at)
                + ". Water does not run up: lower the path there, or turn it around.";
        throw new Refusal(reason, new Box(at, at)).at(line.source());
      }
    }
  }

  private static CarriedDeck.Cells deck(Problem problem, ConduitDesign design) {
    Element conduit = problem.element();
    if (!conduit.has(StructureMembers.CARRIES.name())) {
      return CarriedDeck.Cells.NONE;
    }
    Name host = conduit.element(StructureMembers.CARRIES.name());
    long width = CarriedDeck.width(problem, host);
    if (width > design.size().width()) {
      throw refuse(
          design,
          StructureMembers.CARRIES.name(),
          "The deck of "
              + host.text()
              + " is "
              + width
              + " blocks wide, and the conduit "
              + conduit.name().text()
              + " is "
              + design.size().width()
              + " wide inside. Widen it.");
    }
    return CarriedDeck.cells(problem, design.line());
  }

  private static Refusal refuse(ConduitDesign design, Name member, String reason) {
    return new Refusal(reason, StructureBlocks.around(design.line().stations()))
        .at(new StopSubject(design.name(), member));
  }

  /// What the crossed elements write off their roadways is in this world, built or not.
  @Override
  SnapshotWorld survey(SnapshotWorld before) {
    return this.before;
  }

  @Override
  protected String word() {
    return "conduit";
  }

  @Override
  protected SolvedInputs inputs() {
    return Conduit.inputs(problem.element());
  }

  @Override
  protected StructureLine line() {
    return design.line();
  }

  @Override
  protected KeepOut keepOut() {
    return keepOut;
  }

  /// The box round the line, widened by the size and the lining, and up to the top of the assembly
  /// where there are shafts.
  @Override
  protected Box declared() {
    StructureLine line = design.line();
    long reach = design.size().width() + design.size().layers().size() + 16;
    Box stretch = StructureBlocks.around(line.stations().subList(line.first(), line.last() + 1));
    Box site = problem.bounds();
    var min =
        new Position(
            Math.max(site.min().x(), stretch.min().x() - reach),
            Math.max(site.min().y(), stretch.min().y() - reach),
            Math.max(site.min().z(), stretch.min().z() - reach));
    long top =
        design.shafts().isEmpty()
            ? stretch.max().y() + design.size().height() + reach
            : site.max().y();
    var max =
        new Position(
            Math.min(site.max().x(), stretch.max().x() + reach),
            Math.min(site.max().y(), top),
            Math.min(site.max().z(), stretch.max().z() + reach));
    return new Box(min, max);
  }

  @Override
  protected TypeLayout lay() {
    shape = design.shape(problem);
    shapes.add(shape);
    if (!problem.element().has(StructureMembers.CARRIES.name())) {
      others = ConduitDesign.others(problem, design.line());
      others.forEach(other -> laid(other).ifPresent(shapes::add));
    }
    network = ConduitNetwork.of(shapes);
    requireNoClash();
    requireLevel();
    requireLadders();
    for (ConduitShape other : shapes) {
      if (!other.name().equals(design.name())) {
        foreign.addAll(network.shafts(other.name()));
      }
    }

    ConduitParts parts = ConduitParts.of(problem, design, kit, kitPath);
    Map<Position, Integer> stations =
        HostLine.firstStations(
            design.line().stations(), design.line().first(), design.line().last());
    Set<Position> open = openings();
    for (Position at : network.ownLining(design.name())) {
      if (!open.contains(at) && !carried.whole().contains(at)) {
        ConduitShape.Lining cell = shape.lining().get(at);
        if (cell == null) {
          int station = HostLine.nearest(at, stations);
          cell =
              new ConduitShape.Lining(ConduitShape.Lining.CLOSING, TypeSpec.Sides.WALLS, station);
        }
        set.put(at, parts.lining(at, cell));
      }
    }
    network.ownClear(design.name()).stream()
        .filter(at -> !carried.whole().contains(at))
        .forEach(empty::add);
    shafts(parts);
    return layout();
  }

  /// The shape of another conduit, empty where it cannot be laid, as where it leaves the site. That
  /// one stops at its own solve, and takes no part here.
  private Optional<ConduitShape> laid(ConduitDesign other) {
    try {
      return Optional.of(other.shape(problem));
    } catch (Refusal unlaid) {
      return Optional.empty();
    }
  }

  /// Two conduits that run into each other on a climb would leave a trench between them where their
  /// floors are more than a block apart, though they meet elsewhere.
  private void requireLevel() {
    Map<Position, Long> floors = ConduitShape.floors(shape.clear());
    for (ConduitShape other : shapes) {
      if (other.name().equals(design.name())) {
        continue;
      }
      Map<Position, Long> theirs = ConduitShape.floors(other.clear());
      for (var floor : floors.entrySet()) {
        Position at = floor.getKey();
        Optional<Position> beside =
            Stream.concat(Stream.of(at), Closing.beside(at).stream())
                .filter(theirs::containsKey)
                .filter(next -> Math.abs(requireNonNull(theirs.get(next)) - floor.getValue()) > 1)
                .findFirst();
        if (beside.isPresent()) {
          throw ConduitStops.beside(
              design, other.name(), at, floor.getValue(), requireNonNull(theirs.get(beside.get())));
        }
      }
    }
  }

  /// Stops where the type has a ladder and no wall of a shaft holds one from the floor to the top.
  private void requireLadders() {
    if (design.type().ladder().isEmpty()) {
      return;
    }
    for (ConduitShape.Shaft shaft : network.shafts(design.name())) {
      if (!network.hangs(design.name(), shaft)) {
        throw unreachable(shaft);
      }
    }
  }

  private Refusal unreachable(ConduitShape.Shaft shaft) {
    int first = design.line().first();
    int last = design.line().last();
    String better =
        IntStream.rangeClosed(1, last - first)
            .flatMap(apart -> IntStream.of(shaft.station() - apart, shaft.station() + apart))
            .filter(station -> station >= first && station <= last)
            .filter(station ->
                shape.places().apply(station).stream()
                    .anyMatch(place -> network.hangs(design.name(), place)))
            .findFirst()
            .stream()
            .mapToObj(station ->
                " The nearest station where one is, is station "
                    + (station - first)
                    + ": move the shaft there.")
            .findFirst()
            .orElse(" No station of the conduit has such a wall.");
    return refuse(
        design,
        Conduit.SHAFTS.name(),
        "No wall of the shaft of the conduit "
            + design.name().text()
            + " at station "
            + (shaft.station() - first)
            + " is lined from its floor to its top, so a ladder there would not reach from the floor."
            + better);
  }

  private void requireNoClash() {
    for (ConduitNetwork.Clash clash : network.clashes()) {
      boolean first = clash.one().equals(design.name());
      if (first || clash.other().equals(design.name())) {
        Name other = first ? clash.other() : clash.one();
        long height =
            others.stream()
                .filter(peer -> peer.name().equals(other))
                .findFirst()
                .orElseThrow()
                .size()
                .height();
        throw ConduitStops.of(clash, design, design.size().height(), height);
      }
    }
  }

  private void shafts(ConduitParts parts) {
    var crossedBlocks = StructureCrossings.crossed(problem, Tunnel.CROSSES, before);
    shafts = new ConduitShafts(problem, crossedBlocks, natural(), kit, design);
    for (ConduitShape.Shaft shaft : network.shafts(design.name())) {
      shafts.add(shaft, network, at -> network.liningOwner(at).isPresent());
    }
    empty.addAll(shafts.clear());
    shafts.walls().forEach(at -> set.put(at, parts.wall()));
    shafts.parts().forEach(set::put);
    empty.removeAll(set.keySet());
  }

  /// The blocks of the caps of the ends that open into the air, which are not built: the blocks
  /// just past such an end are air or plants with no ground over any of them, and no other conduit
  /// reaches them or the cap.
  private Set<Position> openings() {
    var removed = new LinkedHashSet<Position>();
    if (problem.element().has(StructureMembers.CARRIES.name())) {
      return removed;
    }
    for (ConduitShape.End end : shape.ends()) {
      var past =
          end.face().stream()
              .map(at -> new Position(at.x() + end.dx(), at.y(), at.z() + end.dz()))
              .toList();
      boolean air = past.stream().allMatch(this::openToSky);
      boolean alone = Stream.concat(end.cap().stream(), past.stream()).noneMatch(this::ofAnother);
      if (air && alone) {
        open.add(end);
        end.cap().stream().filter(at -> closesOnly(at, end)).forEach(removed::add);
      }
    }
    return removed;
  }

  private boolean closesOnly(Position at, ConduitShape.End end) {
    ConduitShape.Lining cell = shape.lining().get(at);
    if (cell == null || cell.rank() != ConduitShape.Lining.CLOSING) {
      return false;
    }
    var behind = new Position(at.x() - end.dx(), at.y(), at.z() - end.dz());
    return Closing.beside(at).stream().filter(shape.clear()::contains).allMatch(behind::equals);
  }

  private boolean openToSky(Position at) {
    Predicate<String> natural = natural();
    for (long y = at.y(); y <= problem.bounds().max().y(); y++) {
      var above = new Position(at.x(), y, at.z());
      var there = StructureBlocks.block(before, above);
      if (there.isEmpty()) {
        return false;
      }
      var state = there.get();
      boolean ground =
          CheckBore.covers(state)
              && natural.test(state.block())
              && !VanillaTraits.logs().contains(state.block())
              && !VanillaTraits.leaves().contains(state.block());
      if (ground || y == at.y() && CheckBore.covers(state)) {
        return false;
      }
    }
    return !SupportBlocks.WATER.contains(StructureBlocks.block(before, at).orElseThrow().block());
  }

  private boolean ofAnother(Position at) {
    return network.anothersByName(at, design.name());
  }

  private Predicate<String> natural() {
    Predicate<String> listed = SupportWorld.naturalBlocks(NaturalGround.read(problem));
    Set<String> also = new LinkedHashSet<>(TunnelStructure.ALSO_NATURAL);
    return block -> listed.test(block) || also.contains(block);
  }

  /// The keys of a sweep that sets no block: the saved file takes a line with at least one, and
  /// with one on each side that the structure stops short of.
  private static List<Key> emptyKeys(StructureLine line) {
    var keys = new ArrayList<Key>();
    if (line.first() > 0) {
      keys.add(new Key(new Place.Station(0), List.of()));
    }
    keys.add(new Key(new Place.Station(line.first()), List.of()));
    if (line.last() < line.stations().size() - 1) {
      keys.add(new Key(new Place.Station(line.last() + 1), List.of()));
    }
    return keys;
  }

  /// The layout of the blocks, along the line with a sweep that sets none of them.
  private TypeLayout layout() {
    StructureLine line = design.line();
    long base = line.corners().getFirst().y();
    var anchors =
        line.corners().stream()
            .<Anchor>map(corner -> new Anchor.At(new Position(corner.x(), base, corner.z())))
            .toList();
    var sweep =
        new Form.Sweep(
            anchors,
            line.radii(),
            Path.Laying.WALKED,
            List.of(),
            List.of(),
            emptyKeys(line),
            List.of());
    var solved =
        new SolvedLine(
            line.stations().size(), line.first(), line.last(), sweep, List.of(), List.of());
    var cells =
        set.entrySet().stream()
            .map(cell -> new SolvedCell(cell.getKey(), null, cell.getValue()))
            .toList();
    return TypeLayout.ofCells(solved, cells, List.copyOf(empty));
  }

  /// A conduit gives its cells one by one, so its layout has no boxes of the deck that it carries.
  @Override
  List<Box> carried(TypeLayout layout) {
    if (carried.whole().isEmpty()) {
      return List.of();
    }
    long width =
        CarriedDeck.width(problem, problem.element().element(StructureMembers.CARRIES.name()));
    return CarriedDeck.boxes(design.line(), design.line().line().cells(width), 1);
  }

  @Override
  List<Position> emptied() {
    return List.copyOf(empty);
  }

  @Override
  List<String> alsoNatural() {
    return TunnelStructure.ALSO_NATURAL;
  }

  @Override
  List<String> replaces() {
    return Stream.concat(
            TunnelStructure.ALSO_NATURAL.stream(), VanillaTraits.foliage().stream().sorted())
        .toList();
  }

  /// A tree that reaches into the conduit, a shaft or over its cover is felled whole.
  @Override
  List<Position> headroom() {
    var free = new ArrayList<Position>(empty);
    free.addAll(shafts.over());
    return free;
  }

  @Override
  Set<Position> shared() {
    return shared;
  }

  /// The blocks of other conduits that stand in the clear space are removed, and so is the air of
  /// it that was air before the conduit came. That changes nothing, but it claims the block:
  /// another conduit that cleared it and has moved away gives its ground back only where nobody
  /// claims it.
  @Override
  List<SolvedCell> taken(StructureContext context) {
    var taken = new ArrayList<SolvedCell>();
    for (Position at : empty) {
      var there = context.captured(at);
      boolean air =
          there.filter(ConduitStructure::air).isPresent()
              && context.block(at).filter(ConduitStructure::air).isPresent();
      if (air || shared.contains(at)) {
        taken.add(new SolvedCell(at, there.orElseThrow(), null));
      }
    }
    return taken;
  }

  /// The passage has to stay empty even where it was air before the conduit came. The earthwork can
  /// fill that air, so the record holds it too.
  @Override
  List<Position> heldEmpty() {
    return List.copyOf(empty);
  }

  @Override
  void requireSite(
      StructureContext context, StructureRecord record, TypeLayout layout, Lowered lowered) {
    shared = shared(context, record);
    anothers = anothers(record);
    ConduitLeft.Ground left =
        ConduitLeft.read(context, record, ownCells(), keptByOthers(), linedByOthers(), minCover);
    awaited = left.stood();
    StructureContext ground = left.context();
    var shaftCells = new LinkedHashSet<Position>(shafts.clear());
    shaftCells.addAll(shafts.walls());
    shaftCells.addAll(shafts.parts().keySet());
    var survey =
        new TunnelSurvey(
            ground,
            record,
            crossed,
            empty.stream().filter(at -> !shaftCells.contains(at)).toList(),
            among(lowered, at -> set.containsKey(at) && !shaftCells.contains(at)));
    survey.accept(shared);
    survey.advise(DELETED);
    survey.exempt(column -> underForeignShaft(column) || underOwnLadder(column));
    survey.onGround(StructureCrossings.onGround(problem, crossed));
    survey.requireClear(context.subject());
    var up =
        new TunnelSurvey(
            ground, record, crossed, shafts.clear(), among(lowered, shaftCells::contains));
    up.accept(shared);
    up.advise(DELETED);
    up.requireClear(context.subject());

    TunnelProfile natural = survey.profile(minCover);
    cover = TunnelCover.of(survey, natural, design.type().type().method(), minCover, asked);
    TypeSpec.Tunnel tunnel = design.type().tunnel();
    survey.requireShortVoids(
        context.subject(), tunnel.maxVoid(), design.typeName().text(), cover::covered);
    profile = cover.after(natural);
    requireCover(context);
    cover.require(context.subject(), survey, design.line());
    requireBoredShafts();
  }

  private static Lowered among(Lowered lowered, Predicate<Position> cells) {
    var kept = new LinkedHashMap<>(lowered.cells());
    kept.keySet().removeIf(at -> !cells.test(at));
    return new Lowered(kept, lowered.slots());
  }

  private List<Position> ownCells() {
    return Stream.concat(set.keySet().stream(), empty.stream()).toList();
  }

  private Set<Position> linedByOthers() {
    var lined = new LinkedHashSet<Position>();
    for (ConduitShape other : shapes) {
      if (!other.name().equals(design.name())) {
        lined.addAll(other.lining().keySet());
      }
    }
    return lined;
  }

  /// The cells that other conduits keep clear now, their shafts among them.
  private Set<Position> keptByOthers() {
    var kept = new LinkedHashSet<Position>();
    for (ConduitShape other : shapes) {
      if (!other.name().equals(design.name())) {
        kept.addAll(other.clear());
      }
    }
    long top = problem.bounds().max().y();
    foreign.forEach(up -> kept.addAll(up.inside(top)));
    return kept;
  }

  private static boolean air(BlockState state) {
    return SupportBlocks.AIR.contains(state.block());
  }

  /// The blocks that conduits of the design built where this one has cells, which it takes as its
  /// own. Only blocks that are no ground, no air, no water and not in the record are asked about.
  private Set<Position> shared(StructureContext context, StructureRecord record) {
    Predicate<String> natural = context.natural();
    var doubtful = new ArrayList<Position>();
    Stream.of(set.keySet(), empty)
        .flatMap(Set::stream)
        .filter(at -> !record.owns(at))
        .filter(at ->
            context
                .block(at)
                .map(state -> state.block())
                .filter(block -> !SupportBlocks.AIR.contains(block))
                .filter(block -> !SupportBlocks.WATER.contains(block))
                .filter(block -> !natural.test(block))
                .isPresent())
        .forEach(doubtful::add);
    var found = new TreeSet<Position>(ConduitShape.ORDER);
    if (doubtful.isEmpty()) {
      return found;
    }
    found.addAll(problem.ownBlocks(doubtful));
    // One that the design takes out is among them: what closes this conduit stands where it built.
    Set<Name> peers = new LinkedHashSet<>();
    problem.peers(Conduit.KIND).forEach(peer -> peers.add(peer.name()));
    problem
        .builders(doubtful)
        .forEach((at, builder) -> {
          if (peers.contains(builder.element())) {
            found.add(at);
          }
        });
    return found;
  }

  /// The cells that this conduit sets or clears where another was. Another was there where it built
  /// what stands in the cell now. It was there too where this conduit was last solved from the
  /// design it has now and yet holds no record of the cell: only another takes a cell from a shape
  /// that has not changed. Without either sign the cell may be a cave. A cell that another conduit
  /// still takes is left out.
  private List<Position> anothers(StructureRecord record) {
    var taken = new HashSet<Position>();
    for (ConduitShape other : shapes) {
      if (!other.name().equals(design.name())) {
        taken.addAll(other.clear());
        taken.addAll(other.lining().keySet());
      }
    }
    List<Position> own =
        Stream.concat(set.keySet().stream(), empty.stream())
            .distinct()
            .filter(at -> !taken.contains(at))
            .sorted(ConduitShape.ORDER)
            .toList();
    Set<Name> peers =
        problem.peers(Conduit.KIND).stream().map(Element::name).collect(Collectors.toSet());
    if (own.isEmpty()) {
      return own;
    }
    Map<Position, Builder> builders = problem.builders(own);
    boolean unchanged = solvedFromThisDesign();
    return own.stream()
        .filter(at ->
            builders.containsKey(at) && peers.contains(builders.get(at).element())
                || unchanged && !record.tracks(at))
        .toList();
  }

  private boolean solvedFromThisDesign() {
    var member = StructureMembers.SOLVED.name();
    if (!problem.element().has(member)) {
      return false;
    }
    try {
      return Solved.sameDesign(
          problem.element().dataFile(member), inputs(), StructureMembers.KIT.name());
    } catch (LoweringRefusal unreadable) {
      return false;
    }
  }

  /// Where another conduit left air or its own lining and this one builds, what stood there first
  /// is in that one's record alone. A claim that named what stands there now would deny the other's
  /// claim, and an earthwork that fits both would stop for good. So such a cell is claimed with the
  /// first block that a record of the others holds, natural ground before all else. A conduit that
  /// has no solved file yet cannot read them, and claims such a cell as owed, which gives way to
  /// the claim that the other has.
  @Override
  Optional<UnaryOperator<Map<Position, BlockState>>> firstBlocks() {
    return Optional.of(this::first);
  }

  private Map<Position, BlockState> first(Map<Position, BlockState> claimed) {
    Predicate<String> natural = natural();
    List<Position> doubtful =
        claimed.keySet().stream()
            .filter(at -> !block(claimed, at).equals("minecraft:cave_air"))
            .filter(at -> !natural.test(block(claimed, at)))
            .sorted(ConduitShape.ORDER)
            .toList();
    // A conduit that the design takes out is among them: its record still holds what it replaced.
    List<Element> peers = problem.peers(Conduit.KIND);
    if (doubtful.isEmpty() || peers.isEmpty()) {
      return claimed;
    }
    if (!problem.element().has(StructureMembers.SOLVED.name())) {
      unread = new LinkedHashSet<>(doubtful);
      return claimed;
    }
    var told = new LinkedHashMap<>(claimed);
    for (Element peer : peers) {
      StructureRecord.recordOf(problem, peer.name())
          .ifPresent(record -> learn(record, doubtful, natural, told));
    }
    unknown =
        doubtful.stream()
            .filter(at -> !natural.test(block(told, at)))
            .filter(at -> !SupportBlocks.WATER.contains(block(told, at)))
            .collect(Collectors.toSet());
    return told;
  }

  /// The block of a cell that the map was made with.
  private static String block(Map<Position, BlockState> cells, Position at) {
    return requireNonNull(cells.get(at)).block();
  }

  @Override
  boolean owes(Position at) {
    return unread.contains(at);
  }

  /// Takes for each cell what a record holds where it is not what stands there now, which a record
  /// that does not track the cell would give, and where nothing better is known.
  private void learn(
      GroundHistory record,
      List<Position> cells,
      Predicate<String> natural,
      Map<Position, BlockState> told) {
    for (Position at : cells) {
      String first = record.originalBlock(at);
      boolean tracked =
          StructureBlocks.block(problem.world(), at)
              .filter(there -> !there.block().equals(first))
              .isPresent();
      String known = block(told, at);
      if (tracked && !natural.test(known) && !known.equals(first)) {
        told.put(at, new BlockState(first, Map.of()));
      }
    }
  }

  /// The cover that the conduit needs, but for the stations that run out into the air at an open
  /// end, where the ground thins.
  private void requireCover(StructureContext context) {
    requireUnderGround(context);
    long[] cover = profile.cover();
    Set<Integer> near = nearOpenEnds();
    for (int station = 0; station < cover.length; station++) {
      if (cover[station] < minCover && !near.contains(design.line().first() + station)) {
        Position roof = profile.roof(station);
        var above = new Position(roof.x(), roof.y() + 1, roof.z());
        @Nullable String under = profile.under()[station];
        String reason =
            context.subject()
                + " has "
                + blocks(cover[station])
                + " of ground over its lining at station "
                + station
                + ", at "
                + StructureBlocks.told(above)
                + ", and needs "
                + minCover
                + (under == null ? "" : ". Above that is " + under)
                + (open.isEmpty()
                    ? ""
                    : ". "
                        + openEnds()
                        + " into the air, which frees at most "
                        + OPEN_END
                        + " stations from "
                        + (open.size() == 1 ? "there" : "each end"))
                + ". Move the line deeper.";
        throw new Refusal(reason, new Box(above, above)).at(design.line().source());
      }
    }
  }

  /// Stops a conduit with an open end that has its cover nowhere: it is not under the ground.
  private void requireUnderGround(StructureContext context) {
    long[] cover = profile.cover();
    @Nullable Position[] at = profile.at();
    int most = -1;
    for (int station = 0; station < cover.length; station++) {
      if (at[station] != null && (most < 0 || cover[station] > cover[most])) {
        most = station;
      }
    }
    if (open.isEmpty() || most < 0 || cover[most] >= minCover) {
      return;
    }
    Position roof = profile.roof(most);
    var above = new Position(roof.x(), roof.y() + 1, roof.z());
    String reason =
        context.subject()
            + " isn't under the ground. "
            + openEnds()
            + " into the air, and nowhere along it lie "
            + minCover
            + " blocks of ground over its lining: the most is "
            + blocks(cover[most])
            + ", at station "
            + most
            + ", at "
            + StructureBlocks.told(above)
            + ". Move the line deeper.";
    throw new Refusal(reason, new Box(above, above)).at(design.line().source());
  }

  private static String blocks(long count) {
    return count + (count == 1 ? " block" : " blocks");
  }

  /// The ends that open, as `The end at station 20 opens` or `The ends at stations 0 and 20 open`.
  private String openEnds() {
    String stations =
        open.stream()
            .map(end -> Integer.toString(end.station() - design.line().first()))
            .collect(Collectors.joining(" and "));
    return open.size() == 1
        ? "The end at station " + stations + " opens"
        : "The ends at stations " + stations + " open";
  }

  /// The stations from each open end inward, at most [#OPEN_END], for as long as their cover is
  /// less than the least. A station with no cover measured, under another's shaft, is passed.
  private Set<Integer> nearOpenEnds() {
    long[] cover = profile.cover();
    var near = new TreeSet<Integer>();
    for (ConduitShape.End end : open) {
      int step = end.station() == design.line().first() ? 1 : -1;
      int i = end.station() - design.line().first();
      for (int count = 0;
          count < OPEN_END
              && i >= 0
              && i < cover.length
              && (profile.at()[i] == null || cover[i] < minCover);
          count++, i += step) {
        near.add(design.line().first() + i);
      }
    }
    return near;
  }

  private boolean underForeignShaft(Position at) {
    return foreign.stream().anyMatch(up -> up.around(at));
  }

  /// Whether a column is the one that a ladder of an own shaft stands in. The shaft takes every
  /// cell of it over the floor, so its cover would be counted through the ladder, and where the
  /// Engine no longer knows what stood in a rung's cell, the ladder ends the count.
  private boolean underOwnLadder(Position column) {
    return design.type().ladder().isPresent()
        && network.shafts(design.name()).stream().anyMatch(up -> up.ladder().equals(column));
  }

  private void requireBoredShafts() {
    for (ConduitShape.Shaft shaft : network.shafts(design.name())) {
      if (cover.covered(shaft.station() - design.line().first())) {
        throw refuse(
            design,
            Conduit.SHAFTS.name(),
            "A shaft of the conduit "
                + design.name().text()
                + " stands on a covered stretch, at station "
                + (shaft.station() - design.line().first())
                + ", where the earthwork puts the ground back. Move the shaft to a bored"
                + " stretch, or the line deeper.");
      }
    }
  }

  @Override
  SolvedDrawing drawing(TypeLayout layout, Lowered lowered, ByteBuffer formation) {
    var drawn = new TunnelDrawing(design.line());
    drawn.ribs(lowered.cells());
    drawn.shafts(network.shafts(design.name()), shafts.clear());
    drawn.junctions(junctions());
    drawn.formation(formation);
    return drawn.drawing(profile, minCover, shape.clear());
  }

  /// The blocks of the passage where this conduit is open to another.
  private List<Position> junctions() {
    var theirs = new HashSet<Position>(network.opened());
    for (ConduitShape other : shapes) {
      if (!other.name().equals(design.name())) {
        theirs.addAll(other.clear());
      }
    }
    return shape.clear().stream()
        .filter(at -> theirs.contains(at) || Closing.beside(at).stream().anyMatch(theirs::contains))
        .toList();
  }

  @Override
  CheckKind check() {
    return CheckKind.CONDUIT;
  }

  /// The clear space the solve claims, each block a column of its own, with the open ends as the
  /// mouths.
  @Override
  Optional<CheckBore> bore() {
    var columns = empty.stream().map(at -> new CheckBore.Column(at, at.y(), at.y(), 0)).toList();
    var mouths =
        open.stream()
            .map(end ->
                new CheckBore.Mouth(
                    design.line().stations().get(end.station()), end.dx(), end.dz()))
            .toList();
    Set<Position> planned = new LinkedHashSet<>();
    crossed.forEach(road -> planned.addAll(road.cells()));
    var covered =
        cover.columns().stream()
            .map(column ->
                new CheckBore.Covered(
                    column.at(),
                    column.top(),
                    column.from(),
                    column.to(),
                    column.refilled(),
                    column.asks(),
                    column.bored()))
            .toList();
    return Optional.of(
        new CheckBore(
            columns,
            1,
            mouths,
            design.size().width() + 2,
            minCover,
            planned,
            covered,
            new CheckBore.Road(List.of(), 0, 0, 0)));
  }

  @Override
  Optional<CheckConduit> conduit() {
    var up =
        shafts.built().stream()
            .map(built -> new CheckConduit.Shaft(built.clear(), built.cover(), built.ladder()))
            .toList();
    List<Position> drain = design.drain() ? design.line().stations() : List.of();
    long top = problem.bounds().max().y();
    return Optional.of(asked(shapes, design.name(), foreign, top, thinColumns(), up, drain));
  }

  /// What the rows are told of a conduit among the others: what they keep clear, and what of theirs
  /// closes its lining, their shafts among it.
  ///
  /// @param shapes the conduits of the network, the own one among them
  /// @param foreign the shafts of the others
  /// @param top the height of the top of the assembly
  /// @param thin the columns of its own where less than the least cover is meant
  static CheckConduit asked(
      List<ConduitShape> shapes,
      Name own,
      List<ConduitShape.Shaft> foreign,
      long top,
      Set<Position> thin,
      List<CheckConduit.Shaft> shafts,
      List<Position> drain) {
    var peers = new ArrayList<Set<Position>>();
    var closed = new LinkedHashSet<Position>();
    Set<Position> clear = new LinkedHashSet<>();
    for (ConduitShape conduit : shapes) {
      if (conduit.name().equals(own)) {
        clear = conduit.clear();
      } else {
        peers.add(conduit.clear());
        closed.addAll(conduit.clear());
        closed.addAll(conduit.lining().keySet());
      }
    }
    for (ConduitShape.Shaft up : foreign) {
      closed.addAll(up.inside(top));
      closed.addAll(up.around(top));
      closed.addAll(up.under());
    }
    var meant = new LinkedHashSet<>(thin);
    meant.addAll(columns(foreign));
    return new CheckConduit(clear, peers, closed, meant, shafts, drain);
  }

  /// The columns, at height 0, of shafts and their walls.
  private static Set<Position> columns(List<ConduitShape.Shaft> shafts) {
    var columns = new LinkedHashSet<Position>();
    for (ConduitShape.Shaft shaft : shafts) {
      for (long x = shaft.minX() - 1; x <= shaft.minX() + shaft.size(); x++) {
        for (long z = shaft.minZ() - 1; z <= shaft.minZ() + shaft.size(); z++) {
          columns.add(new Position(x, 0, z));
        }
      }
    }
    return columns;
  }

  /// The own columns where less than the least cover is meant: those of the shafts, those of the
  /// stations near an end that opens into the air, and those where ground that another conduit took
  /// comes back once that one is built. The survey has held the last to the least cover.
  private Set<Position> thinColumns() {
    Set<Position> thin = columns(network.shafts(design.name()));
    thin.addAll(awaited);
    long reach = design.size().width() + design.size().layers().size();
    for (int station : nearOpenEnds()) {
      Position at = design.line().stations().get(station);
      for (long x = at.x() - reach; x <= at.x() + reach; x++) {
        for (long z = at.z() - reach; z <= at.z() + reach; z++) {
          thin.add(new Position(x, 0, z));
        }
      }
    }
    return thin;
  }

  @Override
  protected void claim(StructureFormation formation, TypeLayout layout, Lowered lowered) {
    cover.claim(formation);
  }

  @Override
  void keepOpen(StructureFormation formation, Lowered lowered) {
    for (Position at : empty) {
      var cell = lowered.cells().get(at);
      if ((cell == null || cell.part().isEmpty()) && !owes(at)) {
        formation.keepOpen(at);
      }
    }
  }

  @Override
  boolean givesUp(Position half) {
    return cover.givesUp(half);
  }

  @Override
  protected String summary(TypeLayout layout, List<Position> felled) {
    int length = design.line().last() - design.line().first() + 1;
    var meets = new ArrayList<String>();
    for (ConduitDesign other : others) {
      boolean touches =
          network.ownClear(design.name()).stream()
              .anyMatch(at ->
                  Closing.beside(at).stream()
                      .anyMatch(next ->
                          network.clearOwner(next).filter(other.name()::equals).isPresent()));
      if (touches) {
        meets.add(other.name().text());
      }
    }
    return (design.drain() ? "Drain of " : "Conduit of ")
        + design.typeName().text()
        + ", "
        + length
        + " blocks long, "
        + design.size().width()
        + " wide and "
        + design.size().height()
        + " high inside."
        + (meets.isEmpty() ? "" : " It meets " + String.join(", ", meets) + ".")
        + (shape.shafts().isEmpty() ? "" : " Shafts: " + shape.shafts().size() + ".")
        + (open.isEmpty() ? "" : " Ends open into the air: " + open.size() + ".")
        + (felled.isEmpty() ? "" : " Trees felled: " + felled.size() + ".")
        + notGivenBack();
  }

  /// What the summary says of the cells where another conduit was and whose first block this one
  /// doesn't know, with the middle one of them as the place.
  private String notGivenBack() {
    List<Position> lost = anothers.stream().filter(unknown::contains).toList();
    if (lost.isEmpty()) {
      return "";
    }
    Position near = lost.get(lost.size() / 2);
    return " "
        + blocks(lost.size())
        + " near "
        + near.x()
        + ", "
        + near.y()
        + ", "
        + near.z()
        + ", where another conduit was, won't be given back as ground, since this one has no record"
        + " of what stood there first.";
  }
}
