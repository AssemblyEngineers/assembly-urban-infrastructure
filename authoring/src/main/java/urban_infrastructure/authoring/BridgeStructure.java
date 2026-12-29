package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.NaturalGround;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.SolvedInputs;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.authoring.check.CheckClearance;
import urban_infrastructure.authoring.check.CheckKind;
import urban_infrastructure.authoring.check.CheckReport;

/// What a bridge gives the shared solve of [StructureSolver].
///
/// A carried stretch that lies on the ground has nothing to bridge: it is laid as any other, and
/// the review says so. [Supports] places every support before [TypeLayout] lays the type over the
/// ground that the places give. Where they cannot all stand, the solve stops with each thing in the
/// way.
final class BridgeStructure extends StructureDesign {
  /// How long an abutment is, in stations.
  static final int ABUTMENT = 1;

  private final BridgeDesign design;

  /// What the bridge knows of the ground over what is built below it.
  private final SupportPlacement.Underground underground;

  private final SupportRounds.Outcome placed;

  /// Whether the type is laid as if the bridge met no other structure.
  private boolean apart;

  BridgeStructure(BridgeDesign design) {
    this.design = design;
    Supports.Walked walk =
        Supports.walked(design.line(), design.problem()::lower, design.request().roles());
    SupportRows asked = design.asked();
    Map<Position, Long> ungapped = asked.ungapped();
    Set<Position> resting = resting(ungapped, at -> grounded(design, at));
    Set<Integer> lying = lying(design.line(), asked, walk, ungapped, resting);
    this.underground =
        new SupportPlacement.Underground(
            at -> buries(design, at),
            abutted(design, walk),
            design.crossed().stream()
                .filter(below -> below.kind() == Supports.Below.Kind.BUILT)
                .map(Supports.Below::name)
                .collect(Collectors.toSet()),
            cells -> design.bridgeBlocks(cells).keySet(),
            design.walls());
    this.placed =
        SupportRounds.place(
            moves -> question(design, walk, asked.rows(moves), lying, resting),
            asked::felt,
            underground);
  }

  /// Reads the bridge that the solve is of, over the world as it was before it.
  ///
  /// @throws earthworks.authoring.Refusal when the design cannot be built from
  static BridgeStructure read(Problem problem, SnapshotWorld before) {
    return new BridgeStructure(BridgeDesign.read(problem, before));
  }

  @Override
  SnapshotWorld survey(SnapshotWorld before) {
    return design.world();
  }

  @Override
  protected String word() {
    return "bridge";
  }

  @Override
  protected SolvedInputs inputs() {
    return Bridge.inputs(design.problem().element());
  }

  @Override
  protected StructureLine line() {
    return design.line();
  }

  @Override
  protected KeepOut keepOut() {
    return design.keepOut();
  }

  @Override
  protected Box declared() {
    return design.declared();
  }

  @Override
  Optional<Stopped> stopped() {
    return placed.stops().isEmpty()
        ? Optional.empty()
        : Optional.of(BridgeWords.refused(design, placed.stops(), placed.widest()));
  }

  /// The same stop as that of the look under the deck, for what only the laid bridge shows.
  @Override
  Optional<Stopped> stoppedAsLaid(Lowered lowered) {
    Supports.Question question = placed.question();
    var met = new TreeSet<Position>(SupportJudge.FIRST);
    met.addAll(BridgeCheck.builtUnder(design, question, underground.ground(), lowered));
    met.addAll(placed.passedOver());
    // What another bridge built where this one sets nothing is no matter of this one's.
    Set<Position> others = design.bridgeBlocks(met).keySet();
    met.removeIf(at -> others.contains(at) && !BridgeCheck.sets(lowered, at));
    if (met.isEmpty()) {
      return Optional.empty();
    }

    Position first = met.getFirst();
    var rejection =
        new Supports.Rejection(
            "unnamed",
            SupportJudge.around(met),
            question.first() + SupportPlacement.station(question, first),
            Optional.empty());
    var stopping =
        new SupportPlacement.Stopping(rejection, "", Optional.empty(), Optional.of(first));
    return Optional.of(BridgeWords.refused(design, List.of(stopping), OptionalLong.empty()));
  }

  @Override
  Map<Position, BlockState> givesWayTo() {
    return design.theirs();
  }

  /// The blocks of the bridges that follow this one, where one of them took a place from a support.
  /// This bridge does not look at those that are solved after it.
  @Override
  List<Position> followerBlocksMet() {
    boolean asWanted =
        placed.answer() instanceof Supports.Answer.Placed answer
            && answer.places().stream().allMatch(place -> place.move() == 0);
    if (asWanted
        || placed.taken().isEmpty()
        || design.problem().builders(placed.taken()).values().stream()
            .noneMatch(Builder::followsTarget)
        || design.bridgeBlocks(placed.taken()).values().stream()
            .noneMatch(Builder::followsTarget)) {
      return List.of();
    }
    return design.bridgeBlocks(placed.unnamed()).entrySet().stream()
        .filter(block -> block.getValue().followsTarget())
        .map(Map.Entry::getKey)
        .toList();
  }

  @Override
  protected TypeLayout lay() {
    Ground ground = Supports.ground(placed.question(), (Supports.Answer.Placed) placed.answer());
    TypeRequest over = design.over(ground);
    return TypeLayout.lay(design.type(), apart ? over.beside(List.of()) : over);
  }

  @Override
  boolean setApart() {
    apart = true;
    return !design.request().joints().isEmpty();
  }

  @Override
  Stopped atJoint(Stopped stopped) {
    String note =
        JoinedEnds.note(design.request(), "bridge " + design.problem().element().name().text());
    return new Stopped(
        stopped.summary() + note,
        stopped.stops().stream()
            .map(stop -> new Stop(stop.reason() + note, stop.box(), stop.subject()))
            .toList());
  }

  @Override
  void requireLaid(TypeLayout layout, Lowered lowered) {
    design.line().requireDeckSteps(layout.deck(lowered), design.request().choices().maxStep());
  }

  @Override
  TypeLayout closed(TypeLayout layout, Lowered lowered, Supplier<Set<Position>> clearing) {
    return layout.closing(CarriedSteps.of(design, layout, lowered, clearing));
  }

  @Override
  Set<Position> carriedGrounded() {
    return design.hostGrounded();
  }

  @Override
  protected void require(TypeLayout layout, Lowered lowered) {
    BridgeCheck.requireAbutmentsOffRoads(design, lowered);
    BridgeCheck.requireOffStructures(design, lowered);
  }

  @Override
  void requireWater(Lowered lowered, Set<Position> filled) {
    BridgeCheck.requireReplaceable(design, lowered, filled);
  }

  @Override
  String spillAdvice(boolean part) {
    return "Move the bridge or the support"
        + (part ? ", or use a kit whose supports are full blocks." : ".");
  }

  @Override
  CheckKind check() {
    return CheckKind.BRIDGE;
  }

  @Override
  CarriedDeck.Cells carriedDeck(Problem problem) {
    return design.carried();
  }

  @Override
  List<CheckClearance> roads() {
    var roads = new ArrayList<CheckClearance>();
    for (Supports.Below road : design.roadways()) {
      roads.add(new CheckClearance(new TreeSet<>(road.cells()), design.clearOverRoad()));
    }
    return roads;
  }

  @Override
  List<CheckClearance> water(Lowered lowered) {
    return List.of(new CheckClearance(BridgeCheck.water(design, lowered), design.clearOverWater()));
  }

  /// A deck without a gap has to cover the column of every station of the stretch. With gaps, every
  /// column of the line's band belongs to a station, as [Abreast] says, and is judged by it: a deck
  /// has to be there, or in a gap may not be. What the layout left out is not read here, so that
  /// this can find it wrong.
  @Override
  DeckColumns deckColumns(TypeLayout layout, Lowered lowered) {
    // How far to either side of the line the deck has a surface in every column.
    long reach = layout.surfaceReach();
    StructureLine line = design.line();
    var stations = line.stations().subList(line.first(), line.last() + 1);
    List<TypeRequest.Gap> gaps = design.request().choices().gaps();
    if (gaps.isEmpty()) {
      return new DeckColumns(new TreeSet<>(stations), Set.of());
    }

    var abreast =
        new Abreast(line.corners(), line.radii(), line.stations(), line.first(), line.last());
    Predicate<Position> gapped =
        column -> {
          int station = abreast.station(column);
          return gaps.stream().anyMatch(gap -> station >= gap.from() && station <= gap.to());
        };
    var covered = new HashSet<Position>(stations);
    if (reach >= 0) {
      for (Path.BandCell cell : band(line, reach)) {
        Position at = cell.at();
        int station = abreast.station(at);
        covered.add(new Position(at.x(), line.stations().get(station).y(), at.z()));
      }
    }
    covered.removeIf(gapped);
    var open =
        lowered.cells().entrySet().stream()
            .filter(cell -> cell.getValue().part().filter(BridgeStructure::deck).isPresent())
            .map(cell -> new Position(cell.getKey().x(), 0, cell.getKey().z()))
            .collect(Collectors.toCollection(HashSet::new));
    // One column past the deck, where the line can be laid that wide.
    band(line, reach + 1).forEach(cell -> open.add(new Position(cell.at().x(), 0, cell.at().z())));
    open.removeIf(gapped.negate());
    return new DeckColumns(covered, open);
  }

  /// The columns of the widest band of a line that can be laid, of at most so many to either side.
  private static List<Path.BandCell> band(StructureLine line, long side) {
    try {
      return line.line().cells(2 * side + 1);
    } catch (IllegalArgumentException unfit) {
      return side == 0 ? List.of() : band(line, side - 1);
    }
  }

  /// Whether a part is of a deck.
  private static boolean deck(Part part) {
    return part.tag().replaceAll("x$", "").equals(PartClasses.tag(PartClasses.DECK));
  }

  /// On a path of its own, the columns that [SupportRows#lowest] counts, up to
  /// [BridgeFormation#HEADROOM] blocks over the highest of what is there, outside the keep boxes
  /// and the protections. Those are the columns of the deck and of the guides, sections and braces
  /// between guides along it. Over a carried deck the room is the host's.
  @Override
  List<Position> headroom() {
    var room = new ArrayList<Position>();
    if (design.problem().element().has(StructureMembers.CARRIES.name())) {
      return room;
    }

    Box site = design.problem().bounds();
    var boxes = new ArrayList<Box>(design.keepOut().keep());
    boxes.addAll(design.keepOut().protections());
    Map<Position, Long> highest = design.asked().highest();
    design
        .asked()
        .lowest()
        .forEach((column, low) -> {
          long top =
              Math.min(
                  site.max().y(), requireNonNull(highest.get(column)) + BridgeFormation.HEADROOM);
          for (long y = Math.max(site.min().y(), low); y <= top; y++) {
            var at = new Position(column.x(), y, column.z());
            if (HostLine.contains(site, at)
                && boxes.stream().noneMatch(box -> HostLine.contains(box, at))) {
              room.add(at);
            }
          }
        });
    return room;
  }

  @Override
  protected void claim(StructureFormation formation, TypeLayout layout, Lowered lowered) {
    var held = new HashSet<>(placed.question().grounded());
    held.addAll(((Supports.Answer.Placed) placed.answer()).rested());
    BridgeFormation.claim(
        design, lowered, layout.grounded(), borne(design, placed.question(), held), formation);
  }

  @Override
  protected SolvedDrawing drawing(TypeLayout layout, Lowered lowered) {
    return BridgeDrawing.of(design, placed, layout, lowered);
  }

  @Override
  protected String summary(TypeLayout layout, List<Position> felled) {
    return BridgeWords.summary(
            design,
            (Supports.Answer.Placed) placed.answer(),
            layout,
            felled,
            placed.question().grounded())
        + BridgeWords.crossingAdvice(design, placed);
  }

  @Override
  protected String checked(CheckReport report) {
    return " Checked: " + String.join(", ", report.ran()) + ".";
  }

  /// The columns, at height 0, in which natural ground is directly under the lowest block of the
  /// deck and of what hangs from it. A gap changes nothing here, since the ground is where it is
  /// with the deck or without.
  static Set<Position> resting(Map<Position, Long> ungapped, Predicate<Position> ground) {
    return ungapped.entrySet().stream()
        .filter(column ->
            ground.test(
                new Position(column.getKey().x(), column.getValue() - 1, column.getKey().z())))
        .map(Map.Entry::getKey)
        .collect(Collectors.toSet());
  }

  /// The stations, counted from the first, at which the deck lies directly on natural ground: every
  /// one of its columns rests on it. The walk of a carried stretch reaches past its ends, where it
  /// has no deck to hold.
  static Set<Integer> lying(
      StructureLine line,
      SupportRows asked,
      Supports.Walked walk,
      Map<Position, Long> ungapped,
      Set<Position> resting) {
    var lying = new HashSet<Integer>();
    for (int station = line.first(); station <= line.last(); station++) {
      int at = station;
      if (LongStream.rangeClosed(asked.left(), asked.right())
          .boxed()
          .flatMap(across -> walk.stretch(across, at).stream())
          .map(column -> new Position(column.x(), 0, column.z()))
          .allMatch(column -> resting.contains(column) || !ungapped.containsKey(column))) {
        lying.add(station - line.first());
      }
    }
    return lying;
  }

  /// The columns in which the ground holds the deck: those of the deck that rest on it, at each
  /// station the ground holds. A column of a gap is none.
  private static Set<Position> borne(
      BridgeDesign design, Supports.Question question, Set<Integer> held) {
    SupportRows asked = design.asked();
    var borne = new HashSet<Position>();
    for (int station : held) {
      for (long across = asked.left(); across <= asked.right(); across++) {
        for (Position at : question.walk().stretch(across, question.first() + station)) {
          var column = new Position(at.x(), 0, at.z());
          if (question.resting().contains(column) && !asked.gapped(at)) {
            borne.add(column);
          }
        }
      }
    }
    return borne;
  }

  private static boolean grounded(BridgeDesign design, Position at) {
    return soilOrRock(design.ground(), BridgeCheck.block(design, at));
  }

  /// Whether a block, empty where none was captured, is ground that holds a deck lying on it.
  static boolean soilOrRock(NaturalGround ground, Optional<BlockState> block) {
    NaturalGround.Kind kind = block.map(ground::kindOf).orElse(NaturalGround.Kind.NONE);
    return kind == NaturalGround.Kind.ROCK || kind == NaturalGround.Kind.SOIL;
  }

  /// Whether a block is natural ground itself, so that what is built under it is buried: bedrock,
  /// and the rock and soil that Earthworks knows, sand and gravel among them. Plants, leaves,
  /// layers of snow and water are not.
  private static boolean buries(BridgeDesign design, Position at) {
    return grounded(design, at)
        || BridgeCheck.block(design, at)
            .filter(state -> state.block().equals(SupportBlocks.BEDROCK))
            .isPresent();
  }

  /// The columns, at height 0, that the abutments stand in: those of the deck at the stations of
  /// each abutment that the type gives.
  private static Set<Position> abutted(BridgeDesign design, Supports.Walked walk) {
    StructureLine line = design.line();
    SupportRows asked = design.asked();
    TypeSpec.Ends ends = design.type().spec().abutments();
    int thick = Math.min(ABUTMENT, line.last() - line.first() + 1);
    var stations = new ArrayList<Integer>();
    for (int k = 0; k < thick; k++) {
      if (ends.atStart()) {
        stations.add(line.first() + k);
      }
      if (ends.atEnd()) {
        stations.add(line.last() - k);
      }
    }
    var columns = new HashSet<Position>();
    for (int station : stations) {
      for (long across = asked.left(); across <= asked.right(); across++) {
        for (Position at : walk.stretch(across, station)) {
          columns.add(new Position(at.x(), 0, at.z()));
        }
      }
    }
    return columns;
  }

  /// The question of where the supports go, with the guides where `rows` has them.
  private static Supports.Question question(
      BridgeDesign design,
      Supports.Walked walk,
      List<Supports.Row> rows,
      Set<Integer> lying,
      Set<Position> resting) {
    StructureLine line = design.line();
    SupportRows asked = design.asked();
    return new Supports.Question(
        walk,
        line.first(),
        line.last(),
        rows,
        asked.deck(),
        design.type().spec().maxSpan(),
        design.request().choices().span(),
        design.type().spec().abutments().atStart() ? ABUTMENT : 0,
        design.type().spec().abutments().atEnd() ? ABUTMENT : 0,
        asked.lowest(),
        asked.highest(),
        design.clearOverRoad(),
        design.clearOverWater(),
        design.inWater(),
        design.crossed(),
        design.keepOut(),
        // The world is that before the bridge, so nothing in it is the bridge's own.
        design.supportWorld(),
        lying,
        resting);
  }
}
