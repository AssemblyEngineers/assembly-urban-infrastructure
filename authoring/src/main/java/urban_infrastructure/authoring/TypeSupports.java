package urban_infrastructure.authoring;

import earthworks.authoring.NaturalGround;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.authoring.api.LoweringRefused;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;

/// The supports of a bridge type as [Supports] is asked about them, for any type, so that a caller
/// neither writes the rows itself nor has to know what a `Supports.Question` takes. [#question]
/// gives the whole question from what the caller has: the line, its stretch and the deck in the
/// request, the world and what is below.
///
/// ```java
/// var request =
///     new TypeRequest(line, problem::lower, kit, Ground.level(floor), roles, TypeDeck.carried(5, 1));
/// Supports.Question question = TypeSupports.of(type, request).question(problem, world, List.of());
/// if (Supports.place(question) instanceof Supports.Answer.Placed placed) {
///   Ground under = Supports.ground(question, placed);
///   // Lay the type over this ground, in a request that is the same but for it.
/// }
/// ```
///
/// [#settle] tries the supports of a bridge, including moves that change the guides. The rows of
/// [#question] are those of the type as no support has moved. In a type whose guides change across
/// with the supports that hold them, the solve of a bridge places again once a support has moved,
/// and its answer can differ from the answer to these rows.
public final class TypeSupports {
  private final StructureType type;
  private final TypeRequest request;
  private final SupportRows asked;
  private final List<Supports.Row> rows;
  private final OptionalLong maxSpan;
  private final int startAbutment;
  private final int endAbutment;
  private final Map<Position, Long> lowest;
  private final Map<Position, Long> highest;

  private TypeSupports(StructureType type, TypeRequest request, SupportRows asked) {
    this.type = type;
    TypeSpec spec = type.spec();
    this.request = request;
    this.asked = asked;
    this.rows = asked.rows();
    this.maxSpan = spec.maxSpan();
    this.startAbutment = spec.abutments().atStart() ? BridgeStructure.ABUTMENT : 0;
    this.endAbutment = spec.abutments().atEnd() ? BridgeStructure.ABUTMENT : 0;
    this.lowest = Collections.unmodifiableMap(new TreeMap<>(asked.lowest()));
    this.highest = Collections.unmodifiableMap(new TreeMap<>(asked.highest()));
  }

  /// Draws the deck of a request and reads the type's supports against it.
  ///
  /// @param type a bridge type
  /// @param request the line, the kit and the deck that the bridge builds or carries, as
  ///   `TypeLayout.lay` takes them. Its ground is not read
  /// @throws earthworks.authoring.Refusal when the deck cannot be drawn, as `TypeLayout` throws it
  /// @throws IllegalArgumentException for a type that is not a bridge type, or a request with no
  ///   deck
  public static TypeSupports of(StructureType type, TypeRequest request) {
    Objects.requireNonNull(type, "supports are those of a type");
    Objects.requireNonNull(request, "supports are measured from the deck of a request");
    if (type.kind() != StructureType.Kind.BRIDGE) {
      throw new IllegalArgumentException(
          "only a bridge type has supports that Supports places, and "
              + type.name().text()
              + " is not one");
    }
    return new TypeSupports(type, request, SupportRows.of(type, request));
  }

  /// The question of where the supports can stand under the stretch of the request's line, as the
  /// solve of a bridge asks it. It holds the stations and the columns at which the deck already
  /// lies on natural ground, so that a support that the ground takes is left out as the bridge
  /// leaves it out, and the clear heights that the site sets in `clear_over_road` and
  /// `clear_over_water` of `urban_infrastructure`. The boxes to keep off are the request's, or
  /// those that [KeepOut#read] gives for the solve's target when the request has none. The bridge
  /// is taken not to set `in_water`.
  ///
  /// About what is built under the deck, [Supports#place] can refuse where the bridge builds. The
  /// bridge's solve lets be what natural ground lies over, away from its supports and abutments,
  /// and a question does not carry that, so here any built block under the structure that `below`
  /// does not name stops it, unless `world` says that the site built it.
  ///
  /// @param problem the solve, which gives the site's settings, its protections and which blocks
  ///   are natural ground
  /// @param world the blocks around the stretch, as [SupportWorld#of] gives them. A cell that it
  ///   says the site built is no ground to lie on, as the cells that a host claims are none
  /// @param below the roadways, waters and built things that the bridge passes over, as its
  ///   `crosses` would name them
  /// @throws earthworks.authoring.Refusal when a clear height of the site is out of range
  public Supports.Question question(
      Problem problem, SupportWorld world, List<Supports.Below> below) {
    Objects.requireNonNull(problem, "a question is asked in a solve");
    Objects.requireNonNull(world, "a question needs the world");
    Objects.requireNonNull(below, "a question needs what is below, which may be nothing");
    NaturalGround natural = NaturalGround.read(problem);
    Supports.Walked walk = Supports.walked(request.line(), request.lower(), request.roles());
    return question(
        walk,
        rows,
        world,
        below,
        request.keepOut().orElseGet(() -> KeepOut.read(problem)),
        false,
        StructureSettings.clearanceFromAnywhere(problem, "clear_over_road"),
        StructureSettings.clearanceFromAnywhere(problem, "clear_over_water"),
        contact(
            walk, at -> BridgeStructure.soilOrRock(natural, world.block(at)) && !world.owned(at)));
  }

  /// The bridge's last question and the result of placing its supports. Use this question with
  /// [Supports#ground] for a placed answer. A refusal lists the stops in bridge order, including a
  /// support that water keeps out or a guide whose moves never settle. The names in [#designOnly]
  /// apply to every outcome, including a refusal. An empty list means that no crossing or neighbor
  /// was supplied from design alone.
  public record Settled(Supports.Question question, Supports.Answer answer, List<Name> designOnly) {
    /// Keep the names in the order of the crossings and neighbors.
    public Settled {
      designOnly = List.copyOf(designOnly);
    }

    /// No crossing or neighbor was supplied from design alone.
    public Settled(Supports.Question question, Supports.Answer answer) {
      this(question, answer, List.of());
    }
  }

  /// What the caller can tell from a design, without a solved file. A bridge keeps clear of the
  /// taken cells even where their blocks are not known. Give a roadway's surface separately in
  /// [Supports.Below]. For a structure or neighbor its entry's cells also count as taken.
  ///
  /// @param taken the cells the design takes, possibly more than the element will build
  /// @param shown states known at cells of this element, including air for a clear. Solid blocks
  ///   count as taken even when omitted from the set. A taken cell cannot be shown as air. A taken
  ///   cell with no known state bars a place and gives no bearing
  /// @param ground the cells in shown that the element gives back as ground, of class EARTH. Each
  ///   needs a block other than air in shown. None may be taken, nor be among the cells of a
  ///   `BESIDE` entry
  public record Supply(Set<Position> taken, Map<Position, BlockState> shown, Set<Position> ground) {
    /// Give the footprint and states with no returned ground.
    public Supply(Set<Position> taken, Map<Position, BlockState> shown) {
      this(taken, shown, Set.of());
    }

    /// Copy the collections in cell order.
    public Supply {
      taken = Collections.unmodifiableSet(new TreeSet<>(taken));
      shown = Collections.unmodifiableMap(new TreeMap<>(shown));
      ground = Collections.unmodifiableSet(new TreeSet<>(ground));
    }
  }

  /// Try a bridge with only the crossings and neighbors the caller directly names. An element the
  /// calling target does not name gives [Supports.Answer.Unknown]. See the overload with supplies
  /// for the placement and input rules.
  public Settled settle(
      Problem problem,
      SnapshotWorld before,
      Set<Position> carriedCells,
      List<Supports.Below> below,
      boolean inWater,
      Set<Name> bridges,
      Optional<Name> candidate) {
    return settle(problem, before, carriedCells, below, inWater, bridges, candidate, Map.of());
  }

  /// Tries the supports of a bridge without making an offer. Give the request the bridge's own keep
  /// boxes with [TypeRequest#keeping], even when empty. The site's protections for a new element
  /// take the place of any protections in that request.
  ///
  /// Read the type, kit, host cells and crossed elements through the calling problem. Pass its
  /// captured world. The trial reads each directly named crossing or neighbor's solved file and
  /// shows its writes and clears unless the caller supplies it instead. A supplied element is never
  /// read by name. A missing direct reference without a supply gives [Supports.Answer.Unknown] with
  /// its name and no cell.
  ///
  /// With supplies the answer is provisional. [Settled#designOnly] names all elements known from
  /// design alone. Both a placed answer and a refusal can change in the bridge's own solve.
  /// Generous cells can rule out a support that would stand, while a missing wall can make a
  /// support move or stop the solve. The supports may stand elsewhere than in the trial. The Engine
  /// tracks the ground rules, clear heights, protections and cells read during placement, including
  /// on refusal.
  ///
  /// The caller must also save and check the inputs used to make the request and the crossings. The
  /// caller's digest covers its own members. Reading a named type or a crossed element alone does
  /// not make changes to it stale. Declare a digest read for each named input and compare the saved
  /// `Element.digestOf` with the current one in the lowerer. For a kit file, do the same with
  /// `Element.dataFileDigest`. Include the host's inputs if they come from another element. These
  /// obligations apply to every answer.
  ///
  /// The request gives the walked line, carried deck, roles, span, grade limit and gaps. [#of]
  /// checks the steps of that line when it draws the rows. Placement also checks the abutments'
  /// bearing and the steps of the lowered deck. For a stop in this layout, the rejection gives the
  /// stop's wording and box at its station, or the station nearest its first corner if none is
  /// known. A full solve still checks the laid blocks and their ownership.
  ///
  /// The caller supplies the bridges that matter. Blocks of the caller, the candidate, those
  /// bridges and the elements named below are judged as in the bridge's solve. A block built by
  /// anyone else gives [Supports.Answer.Unknown] with the builder and cell. The bridge's own solve
  /// has the last word.
  ///
  /// @param problem the caller's solve
  /// @param before the captured world, without projecting the crossed elements onto it
  /// @param carriedCells the exact cells held by the host of the carried deck
  /// @param below the roads, water and tunnels the bridge would cross, and the solved bridges in
  ///   `beside`, each with its non-ground cells. Give the roadway surface alone for a road. For
  ///   named elements without a supply, the trial reads off-surface blocks and the full blocks of
  ///   neighbors beside for sharing at the ends. A missing or mismatched solved file refuses the
  ///   trial. Give a carried line with the host as its source, as [Host#line] does, or a structure
  ///   with `carries`. The trial finds the host's own return from the stretch and width
  /// @param inWater whether the bridge allows supports in water
  /// @param bridges the names of the bridges to consider, including every bridge in `beside`. A
  ///   neighbor missing from this set gives a refusal naming it
  /// @param candidate the name of the bridge being tried, empty for a new bridge. Its own blocks
  ///   show the first block where the site records one and otherwise cannot bear
  /// @param supplies by name of an entry in below, the cells and states the caller knows from its
  ///   design. The caller must read the design through the problem even on refusal
  /// @throws IllegalArgumentException when the request omits its keep boxes, supplies an element
  ///   outside below, gives a cell as both taken and air, or gives back ground without a block or
  ///   at a cell it takes
  /// @throws earthworks.authoring.Refusal when a clear height is out of range
  public Settled settle(
      Problem problem,
      SnapshotWorld before,
      Set<Position> carriedCells,
      List<Supports.Below> below,
      boolean inWater,
      Set<Name> bridges,
      Optional<Name> candidate,
      Map<Name, Supply> supplies) {
    Objects.requireNonNull(problem, "a trial needs the caller's solve");
    Objects.requireNonNull(before, "a trial needs the world");
    Objects.requireNonNull(carriedCells, "a trial needs the host's cells");
    Objects.requireNonNull(below, "a trial needs the crossings");
    var given = new TreeSet<Name>(Comparator.comparing(Name::text));
    given.addAll(bridges);
    Objects.requireNonNull(candidate, "a trial needs the candidate or an empty name");

    KeepOut own =
        request
            .keepOut()
            .orElseThrow(() ->
                new IllegalArgumentException(
                    "give the new bridge its keep boxes, even when empty"));
    KeepOut keep = new KeepOut(own.structure(), own.keep(), problem.protectionsForNewElement());
    var supplied = new TreeMap<Name, Supply>(Comparator.comparing(Name::text));
    supplied.putAll(supplies);
    StructureCrossings.validateSupplies(below, supplied);
    var designOnly =
        below.stream().map(Supports.Below::name).filter(supplied::containsKey).distinct().toList();
    if (designOnly.size() != supplied.size()) {
      throw new IllegalArgumentException("Supply only elements in below.");
    }
    var source = request.line().source();
    boolean needsSource =
        needsCarrierSource() && !source.element().equals(problem.element().name());
    Optional<Name> missing =
        needsSource && (supplied.containsKey(source.element()) || !named(problem, source.element()))
            ? Optional.of(source.element())
            : Optional.empty();
    Optional<Name> host = missing.isPresent() ? Optional.empty() : host(problem);
    // The host's return is derived from the stretch, even if the caller supplied it as a roadway.
    var named =
        below.stream()
            .filter(one ->
                one.kind() != Supports.Below.Kind.ROADWAY || !host.equals(Optional.of(one.name())))
            .toList();
    var crossings =
        StructureCrossings.trialCrossings(
            problem,
            request.line(),
            named,
            given,
            request.roles(),
            returns(host),
            supplied,
            missing);
    var trial =
        new BridgeTrialWorld(
            problem,
            before,
            crossings,
            given,
            candidate,
            missing.isPresent() ? Optional.empty() : road(problem),
            supplied);
    Placement placement =
        place(
            Optional.of(trial),
            problem,
            before,
            new TreeSet<>(carriedCells),
            crossings,
            keep,
            inWater,
            NaturalGround.read(problem),
            StructureSettings.clearanceFromAnywhere(problem, "clear_over_road"),
            StructureSettings.clearanceFromAnywhere(problem, "clear_over_water"));
    SupportRounds.Outcome outcome = placement.outcome();
    if (crossings.stop().isPresent() || crossings.missing().isPresent()) {
      return new Settled(outcome.question(), outcome.answer(), designOnly);
    }
    Settled result = result(problem, placement, host, trial);
    Supports.Answer answer =
        trial.unknown().<Supports.Answer>map(unknown -> unknown).orElse(result.answer());
    return new Settled(result.question(), answer, designOnly);
  }

  /// Only a direct name on the solve's target grants access to an element's solved file.
  static boolean named(Problem problem, Name name) {
    try {
      return problem.named(name) != null;
    } catch (IllegalArgumentException unavailable) {
      return false;
    }
  }

  /// A carried stretch with a structure as its source needs the structure's carries member.
  private boolean needsCarrierSource() {
    StructureLine line = request.line();
    return request.deck() instanceof TypeDeck.Carried
        && (line.first() != 0 || line.last() != line.stations().size() - 1)
        && line.source().member().equals(StructureMembers.CARRIES.name());
  }

  /// Keep the placement's stops in bridge order, including a stop before any round could run.
  private Settled result(
      Problem problem, Placement placement, Optional<Name> host, BridgeTrialWorld trial) {
    SupportRounds.Outcome outcome = placement.outcome();
    if (outcome.answer() instanceof Supports.Answer.Refused && outcome.stops().isEmpty()) {
      return new Settled(outcome.question(), outcome.answer());
    }
    if (outcome.stops().isEmpty()) {
      return checked(problem, placement, host, trial);
    }
    var rejected = outcome.stops().stream().map(SupportPlacement.Stopping::rejection).toList();
    return new Settled(outcome.question(), new Supports.Answer.Refused(rejected));
  }

  /// The road whose stretch the deck covers, empty for a whole road, which has no return.
  private Optional<Name> host(Problem problem) {
    StructureLine line = request.line();
    if (line.first() == 0 && line.last() == line.stations().size() - 1) {
      return Optional.empty();
    }
    return road(problem);
  }

  /// The road that a carried deck follows, where the caller's solve can tell it. A host line names
  /// the host itself. A structure's carried line names the member that points to the host, which
  /// may be on an element other than the one asking.
  private Optional<Name> road(Problem problem) {
    if (!(request.deck() instanceof TypeDeck.Carried)) {
      return Optional.empty();
    }
    var source = request.line().source();
    if (!source.member().equals(StructureMembers.CARRIES.name())) {
      return Optional.of(source.element());
    }
    var target = problem.element();
    if (source.element().equals(target.name())) {
      return Optional.of(target.element(source.member()));
    }
    return named(problem, source.element())
        ? Optional.of(problem.named(source.element()).element(source.member()))
        : Optional.empty();
  }

  /// The return follows the named crossings, before the bridges beside this one.
  private List<Supports.Below> returns(Optional<Name> host) {
    var returns = new ArrayList<Supports.Below>();
    if (host.isPresent() && request.deck() instanceof TypeDeck.Carried deck) {
      BridgeDesign.addReturn(
          returns, request, host.get(), CarriedDeck.stretch(request.line(), deck.width()));
    }
    return returns;
  }

  /// Only the layout can see whether an abutment finds bearing and whether the lowered deck climbs
  /// too fast beside a bend. Use the same ground, forms and checks as the bridge.
  private Settled checked(
      Problem problem, Placement placement, Optional<Name> host, BridgeTrialWorld trial) {
    SupportRounds.Outcome outcome = placement.outcome();
    Supports.Question question = outcome.question();
    var placed = (Supports.Answer.Placed) outcome.answer();
    Ground ground = Supports.ground(question, placed);
    try {
      TypeRequest over =
          request.over(ground).keeping(question.keepOut()).against(placement.underground().walls());
      TypeLayout layout = TypeLayout.lay(type, over);
      var lowering = problem.lower(layout.forms());
      if (lowering instanceof LoweringRefused refused) {
        return refused(question, String.join(", ", refused.causes()), problem.bounds());
      }
      var lowered = (Lowered) lowering;
      trial.include(lowered.cells().keySet());
      var step = request.line().deckStep(layout.deck(lowered), request.choices().maxStep());
      if (step.isPresent()) {
        var failure = step.get();
        var stop = failure.refusal().stopped().stops().getFirst();
        var rejection =
            new Supports.Rejection(stop.reason(), stop.box(), failure.station(), Optional.empty());
        return new Settled(question, new Supports.Answer.Refused(List.of(rejection)));
      }
      var met = BridgeCheck.builtStop(outcome, placement.underground(), lowered);
      if (met.isPresent()) {
        return new Settled(question, new Supports.Answer.Refused(List.of(met.get().rejection())));
      }
      var crossing =
          BridgeCheck.abutmentStop(
                  request.line(),
                  question.below(),
                  question.clearOverRoad(),
                  question.keepOut().structure(),
                  name -> host.filter(name::equals).isPresent(),
                  lowered)
              .or(() -> BridgeCheck.structureStop(question, lowered));
      if (crossing.isPresent()) {
        return new Settled(
            question, new Supports.Answer.Refused(List.of(crossing.get().rejection())));
      }
      var wet = turned(trial, lowered);
      if (wet.isPresent()) {
        var water = wet.get().water();
        return refused(question, "turns_water", new Box(water, water));
      }
      return new Settled(question, placed);
    } catch (Refusal refusal) {
      var stop = refusal.stopped().stops().getFirst();
      return refused(question, stop.reason(), stop.box());
    }
  }

  /// The water that the laid blocks would turn onto dry ground, which the solve of a bridge
  /// refuses. The supports are asked already, so this finds what the deck and the abutments do.
  private static Optional<StructureWater.Turned> turned(BridgeTrialWorld trial, Lowered lowered) {
    var written = new TreeSet<Position>(SupportJudge.FIRST);
    written.addAll(lowered.cells().keySet());
    return StructureWater.turned(
        trial::around,
        at -> {
          var cell = lowered.cells().get(at);
          return cell == null
              ? trial.around(at)
              : Optional.of(cell.part().map(Part::content).orElse(StructureWater.AIR));
        },
        written,
        _ -> false);
  }

  private static Settled refused(Supports.Question question, String reason, Box box) {
    int station = question.first() + SupportPlacement.station(question, box.min());
    var rejection = new Supports.Rejection(reason, box, station, Optional.empty());
    return new Settled(question, new Supports.Answer.Refused(List.of(rejection)));
  }

  /// The bridge also needs the ground rule for checking the blocks it lays.
  record Placement(SupportRounds.Outcome outcome, SupportPlacement.Underground underground) {}

  /// An existing bridge uses its own protections and the rows drawn when its design was read.
  static Placement place(BridgeDesign design) {
    var supports = new TypeSupports(design.type(), design.request(), design.asked());
    return supports.place(
        Optional.empty(),
        design.problem(),
        design.world(),
        design.hostSet(),
        new StructureCrossings.TrialCrossings(
            design.crossed(), design.theirs(), design.walls(), Optional.empty(), Optional.empty()),
        design.keepOut(),
        design.inWater(),
        design.ground(),
        design.clearOverRoad(),
        design.clearOverWater());
  }

  /// Both bridges ask again with the rows changed by each move that affects a guide.
  private Placement place(
      Optional<BridgeTrialWorld> trial,
      Problem problem,
      SnapshotWorld before,
      Set<Position> carriedCells,
      StructureCrossings.TrialCrossings crossings,
      KeepOut keep,
      boolean inWater,
      NaturalGround natural,
      long clearOverRoad,
      long clearOverWater) {
    Supports.Walked walk = Supports.walked(request.line(), request.lower(), request.roles());
    SnapshotWorld snapshot = trial.<SnapshotWorld>map(world -> world).orElse(before);
    List<Supports.Below> below = crossings.below();
    Predicate<Position> unrecorded = at -> trial.filter(view -> view.owned(at)).isPresent();
    Set<Position> crossedBuilt = StructureCrossings.built(below);
    SupportWorld base =
        BridgeDesign.supportWorld(
            request,
            snapshot,
            natural,
            at -> carriedCells.contains(at) || unrecorded.test(at),
            crossedBuilt);
    SupportWorld world = trial.map(view -> view.survey(base)).orElse(base);

    // The candidate's own block cannot hold the deck or cover an obstruction when the site
    // cannot say what stood there before. A full solve already reads its recorded ground.
    Function<Position, Optional<BlockState>> ground =
        at ->
            StructureBlocks.block(snapshot, at)
                .filter(_ -> !unrecorded.test(at) && !crossedBuilt.contains(at))
                .filter(_ -> trial.filter(view -> view.built(at)).isEmpty());
    Contact contact = contact(walk, at -> BridgeStructure.soilOrRock(natural, ground.apply(at)));
    Function<Map<Integer, Integer>, Supports.Question> questions =
        moves ->
            question(
                walk,
                asked.rows(moves),
                world,
                below,
                keep,
                inWater,
                clearOverRoad,
                clearOverWater,
                contact);
    if (crossings.missing().isPresent()) {
      var unknown = new Supports.Answer.Unknown(crossings.missing().get(), Optional.empty());
      return new Placement(
          SupportRounds.unplaced(questions.apply(Map.of()), unknown),
          SupportPlacement.Underground.UNKNOWN);
    }
    if (crossings.stop().isPresent()) {
      var stop = crossings.stop().get();
      var first = questions.apply(Map.of());
      int station = first.first() + SupportPlacement.station(first, stop.box().min());
      var rejection =
          new Supports.Rejection(stop.reason(), stop.box(), station, Optional.of(stop.name()));
      return new Placement(
          SupportRounds.refused(first, rejection), SupportPlacement.Underground.UNKNOWN);
    }
    var underground = underground(trial, problem, walk, crossings, natural, ground);

    if (trial.isPresent()) {
      StructureLine line = request.line();
      LaidLine drawn = LaidLine.of(line.corners(), line.radii());
      var steep = drawn.tooSteep(line.first(), line.last(), request.choices().maxGrade());
      if (steep.isPresent()) {
        var leg = steep.get();
        String reason =
            StructureLine.gradeReason(
                "The line of " + line.source().element().text(), leg, request.choices().maxGrade());
        // The grade is drawn, but a carried host may have stepped the stations of this stretch.
        var box = StructureBlocks.around(line.stations().subList(leg.enters(), leg.leaves() + 1));
        var rejection = new Supports.Rejection(reason, box, leg.enters(), Optional.empty());
        return new Placement(
            SupportRounds.refused(questions.apply(Map.of()), rejection), underground);
      }
    }
    SupportRounds.Outcome outcome =
        SupportRounds.place(questions, asked::felt, underground, trial.isPresent());
    return new Placement(outcome, underground);
  }

  /// What the supports are judged against under the deck. A trial answers for what it was given,
  /// and a solve reads its problem.
  private SupportPlacement.Underground underground(
      Optional<BridgeTrialWorld> trial,
      Problem problem,
      Supports.Walked walk,
      StructureCrossings.TrialCrossings crossings,
      NaturalGround natural,
      Function<Position, Optional<BlockState>> ground) {
    List<Supports.Below> below = crossings.below();
    return new SupportPlacement.Underground(
        at -> buries(natural, ground.apply(at)),
        abutted(walk),
        below.stream()
            .filter(crossing -> crossing.kind() == Supports.Below.Kind.BUILT)
            .map(Supports.Below::name)
            .collect(Collectors.toSet()),
        cells ->
            trial.isPresent()
                ? trial.get().otherBridges(cells)
                : BridgeDesign.passable(problem, cells, crossings.shown(), ground),
        crossings.walls(),
        cells ->
            trial.isPresent()
                ? trial.get().atCrossing(below, cells)
                : BridgeDesign.passedUnder(problem, below, cells, crossings.shown(), ground));
  }

  /// Rock, soil and bedrock can bury something built under the deck.
  private static boolean buries(NaturalGround natural, Optional<BlockState> block) {
    return BridgeStructure.soilOrRock(natural, block)
        || block.filter(state -> state.block().equals(SupportBlocks.BEDROCK)).isPresent();
  }

  /// The columns, at height 0, that the abutments stand in: those of the deck at the stations of
  /// each abutment that the type gives.
  private Set<Position> abutted(Supports.Walked walk) {
    StructureLine line = request.line();
    int thick = Math.min(BridgeStructure.ABUTMENT, line.last() - line.first() + 1);
    var stations = new ArrayList<Integer>();
    for (int k = 0; k < thick; k++) {
      if (startAbutment > 0) {
        stations.add(line.first() + k);
      }
      if (endAbutment > 0) {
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

  /// Where the deck rests on natural ground, independent of the moves of the supports.
  private record Contact(Set<Integer> lying, Set<Position> resting) {}

  private Contact contact(Supports.Walked walk, Predicate<Position> ground) {
    Map<Position, Long> ungapped = asked.ungapped();
    Set<Position> resting = BridgeStructure.resting(ungapped, ground);
    return new Contact(
        BridgeStructure.lying(request.line(), asked, walk, ungapped, resting), resting);
  }

  /// The same question, with the rows as the current round takes them.
  private Supports.Question question(
      Supports.Walked walk,
      List<Supports.Row> rows,
      SupportWorld world,
      List<Supports.Below> below,
      KeepOut keep,
      boolean inWater,
      long clearOverRoad,
      long clearOverWater,
      Contact contact) {
    StructureLine line = request.line();
    return new Supports.Question(
        walk,
        line.first(),
        line.last(),
        rows,
        asked.deck(),
        maxSpan,
        request.choices().span(),
        startAbutment,
        endAbutment,
        lowest,
        highest,
        clearOverRoad,
        clearOverWater,
        inWater,
        below,
        keep,
        world,
        contact.lying(),
        contact.resting());
  }

  /// One row for each record of the type's `supports`, in the type's order.
  public List<Supports.Row> rows() {
    return rows;
  }

  /// The deck as a question takes it: the offsets of its columns and the height of its surface at a
  /// station of the request's line.
  public Supports.Deck deck() {
    return asked.deck();
  }

  /// The type's `max_span`, or empty.
  public OptionalLong maxSpan() {
    return maxSpan;
  }

  /// How many stations long the abutment at the first station is, 0 where the type has none there.
  public int startAbutment() {
    return startAbutment;
  }

  /// How many stations long the abutment at the last station is, 0 where the type has none there.
  public int endAbutment() {
    return endAbutment;
  }

  /// The height of the lowest block of the deck, of what hangs from it or of the deck it carries,
  /// in each column under it, by the column at height 0. Supports, caps and abutments are not
  /// counted.
  public Map<Position, Long> lowest() {
    return lowest;
  }

  /// The height of the highest block of the structure, or of the deck it carries, in each column of
  /// [#lowest].
  public Map<Position, Long> highest() {
    return highest;
  }
}
