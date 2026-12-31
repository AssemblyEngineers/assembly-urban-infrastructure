package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntToLongFunction;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.Lowered;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.SpatialClass;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Path;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.SolvedCell;
import urban_infrastructure.SolvedLine;
import urban_infrastructure.SolvedSlotPoint;
import urban_infrastructure.StructureForms;
import urban_infrastructure.authoring.check.CheckMembers;

/// A structure type laid along a line: the forms that stand for it, and the clear space of a
/// tunnel. The forms are one walked sweep and, where the sweep had to give up part of a stretch,
/// cells set one by one.
///
/// This is the one implementation of `docs/types.md`, for bridges, walls and tunnels alike. A
/// solver reads the type, lays it out, checks the cells and saves the line; the lowerer of the same
/// component gives the forms with `StructureForms`.
///
/// ```java
/// try {
///   StructureType type = StructureType.read(problem, typeName, StructureType.Kind.BRIDGE);
///   TypeLayout layout = TypeLayout.lay(type, request);
///   if (problem.lower(layout.forms()) instanceof Lowered lowered) {
///     line.requireDeckSteps(layout.deck(lowered));
///     ...
///   }
///   ByteBuffer file =
///       SolvedWriter.write(1, inputs, null, layout.line(), layout.cells(), layout.carried());
/// } catch (Refusal refused) {
///   return refused.stopped();
/// }
/// ```
public final class TypeLayout {
  private final SolvedLine line;
  private final List<SolvedCell> cells;
  private final Set<String> deckTags;
  private final List<Position> clear;
  private final List<BraceLine> braceLines;
  private final List<SolvedCell> lineCells;
  private final List<SolvedCell> joins;
  private final List<Box> carried;
  private final List<Placement> supports;
  private final CheckMembers members;
  private final List<Long> wallTops;
  private final List<Position> wallToes;
  private final List<Position> wallSteps;
  private final List<Position> wallReturns;
  private final List<Position> wallColumns;
  private final long wallWidth;
  private final List<Position> grounded;
  private final Map<Position, Long> leftToRock;
  private final long surfaceReach;

  /// What a bridge closes the steps of a carried deck with, null where there is none.
  private final @Nullable Part steps;

  /// The block that each step block of the bridge's own deck stands in place of.
  private final Map<Position, BlockState> unstepped;

  /// The portals of a tunnel.
  private final List<TunnelMouth> mouths;

  private final Set<Position> sides;

  private TypeLayout(
      SolvedLine line,
      List<SolvedCell> cells,
      Set<String> deckTags,
      List<Position> clear,
      BraceLayout braces,
      List<SolvedCell> joins,
      List<Box> carried,
      @Nullable SupportLayout supports,
      CheckMembers members,
      List<Long> wallTops,
      @Nullable WallLayout wall,
      long surfaceReach,
      @Nullable Part steps,
      Map<Position, BlockState> unstepped,
      List<TunnelMouth> mouths,
      Set<Position> sides,
      Map<Position, Long> leftToRock) {
    this.line = line;
    this.cells = List.copyOf(cells);
    this.deckTags = Collections.unmodifiableSet(new TreeSet<>(deckTags));
    this.clear = List.copyOf(clear);
    this.braceLines = List.copyOf(braces.lines());
    this.lineCells = List.copyOf(braces.saved());
    this.joins = List.copyOf(joins);
    this.carried = List.copyOf(carried);
    this.supports = supports == null ? List.of() : List.copyOf(supports.placements());
    this.members = members;
    this.wallTops = List.copyOf(wallTops);
    this.wallToes = wall == null ? List.of() : List.copyOf(wall.toes());
    this.wallSteps = wall == null ? List.of() : List.copyOf(wall.steps());
    this.wallReturns = wall == null ? List.of() : List.copyOf(wall.returnColumns());
    this.wallColumns = wall == null ? List.of() : List.copyOf(wall.columns());
    this.wallWidth = wall == null ? 0 : wall.width();
    this.surfaceReach = surfaceReach;
    this.steps = steps;
    this.unstepped = unstepped;
    this.mouths = List.copyOf(mouths);
    this.sides = Collections.unmodifiableSet(new LinkedHashSet<>(sides));
    this.grounded = supports == null ? List.of() : List.copyOf(supports.grounded());
    var byColumn = new TreeMap<Position, Long>(DeckGaps.ORDER);
    byColumn.putAll(leftToRock);
    this.leftToRock = Collections.unmodifiableMap(byColumn);
  }

  /// A layout of cells alone, for a structure that no type lays along a line.
  static TypeLayout of(SolvedLine line, List<SolvedCell> cells, CheckMembers members) {
    return new TypeLayout(line, cells, members);
  }

  private TypeLayout(SolvedLine line, List<SolvedCell> cells, CheckMembers members) {
    this.line = line;
    this.cells = List.copyOf(cells);
    this.deckTags = Set.of();
    this.clear = List.of();
    this.braceLines = List.of();
    this.lineCells = List.of();
    this.joins = List.of();
    this.carried = List.of();
    this.supports = List.of();
    this.members = members;
    this.wallTops = List.of();
    this.wallToes = List.of();
    this.wallSteps = List.of();
    this.wallReturns = List.of();
    this.wallColumns = List.of();
    this.wallWidth = 0;
    this.grounded = List.of();
    this.leftToRock = Map.of();
    this.surfaceReach = 0;
    this.steps = null;
    this.unstepped = Map.of();
    this.mouths = List.of();
    this.sides = Set.of();
  }

  private TypeLayout(SolvedLine line, List<SolvedCell> cells, List<Position> clear) {
    this.line = line;
    this.cells = List.copyOf(cells);
    this.deckTags = Set.of();
    this.clear = List.copyOf(clear);
    this.braceLines = List.of();
    this.lineCells = List.of();
    this.joins = List.of();
    this.carried = List.of();
    this.supports = List.of();
    this.members = CheckMembers.none();
    this.wallTops = List.of();
    this.wallToes = List.of();
    this.wallSteps = List.of();
    this.wallReturns = List.of();
    this.wallColumns = List.of();
    this.wallWidth = 0;
    this.grounded = List.of();
    this.leftToRock = Map.of();
    this.surfaceReach = -1;
    this.steps = null;
    this.unstepped = Map.of();
    this.mouths = List.of();
    this.sides = Set.of();
  }

  /// The layout of a structure whose blocks are all set one by one, along a line whose sweep sets
  /// none.
  static TypeLayout ofCells(SolvedLine line, List<SolvedCell> cells, List<Position> clear) {
    return new TypeLayout(line, cells, clear);
  }

  private TypeLayout(TypeLayout from, List<SolvedCell> cells) {
    this.line = from.line;
    this.cells = List.copyOf(cells);
    this.deckTags = from.deckTags;
    this.clear = from.clear;
    this.braceLines = from.braceLines;
    this.lineCells = from.lineCells;
    this.joins = from.joins;
    this.carried = from.carried;
    this.supports = from.supports;
    this.members = from.members;
    this.wallTops = from.wallTops;
    this.wallToes = from.wallToes;
    this.wallSteps = from.wallSteps;
    this.wallReturns = from.wallReturns;
    this.wallColumns = from.wallColumns;
    this.wallWidth = from.wallWidth;
    this.grounded = from.grounded;
    this.leftToRock = from.leftToRock;
    this.surfaceReach = from.surfaceReach;
    this.steps = from.steps;
    this.unstepped = from.unstepped;
    this.mouths = from.mouths;
    this.sides = from.sides;
  }

  /// The block that each step block of the bridge's own deck stands in place of.
  Map<Position, BlockState> unstepped() {
    return unstepped;
  }

  /// Whether there is a block for under the steps of a carried deck. A type without a support, a
  /// built guide or an abutment has none.
  boolean closes() {
    return steps != null;
  }

  /// This layout with a block more at each place, under the steps of the deck that a bridge
  /// carries.
  TypeLayout closing(List<Position> places) {
    if (places.isEmpty()) {
      return this;
    }
    var more = new ArrayList<>(cells);
    places.forEach(at -> more.add(new SolvedCell(at, null, steps)));
    return new TypeLayout(this, more);
  }

  /// Lays a type along the line of a request.
  ///
  /// @throws Refusal when the type cannot be built there as it is written: a name that the kit
  ///   lacks, a span longer than `max_span`, a support longer than the structure, a brace with
  ///   nothing to be placed from, ground that bears nothing where the structure has to stand, and
  ///   the other stops that `docs/types.md` lists
  public static TypeLayout lay(StructureType type, TypeRequest request) {
    return lay(type, request, TunnelEnds.BOTH);
  }

  /// As [#lay(StructureType, TypeRequest)], with the ends of a tunnel that get its portal.
  static TypeLayout lay(StructureType type, TypeRequest request, TunnelEnds ends) {
    return lay(type, request, ends, TunnelRoom.OPEN);
  }

  /// As [#lay(StructureType, TypeRequest, TunnelEnds)] on a site, with what stands round the mouths
  /// of a tunnel.
  static TypeLayout lay(StructureType type, TypeRequest request, TunnelEnds ends, TunnelRoom room) {
    var frame = new Frame(type.spec(), request);
    KitNames.require(frame);
    return switch (type.kind()) {
      case BRIDGE -> supportedDeck(frame);
      case WALL -> wall(frame);
      case TUNNEL -> tunnel(frame, ends, room);
    };
  }

  /// The columns past an end of a tunnel that carries a road which are still its sides.
  Set<Position> sides() {
    return sides;
  }

  /// The portals of a tunnel, none for any other structure.
  List<TunnelMouth> mouths() {
    return mouths;
  }

  /// As [#lay(StructureType, TypeRequest)] for a wall that leaves some blocks out, such as the
  /// opening of its spillway.
  static TypeLayout lay(StructureType type, TypeRequest request, Set<Position> left) {
    var frame = new Frame(type.spec(), request);
    KitNames.require(frame);
    frame.reserved.addAll(left);
    return wall(frame);
  }

  /// The line, with its one sweep, the points of its slots and what became of its supports.
  public SolvedLine line() {
    return line;
  }

  /// The cells to save beside the line, with `SolvedWriter.write`.
  public List<SolvedCell> cells() {
    return cells;
  }

  /// The boxes in which the structure holds up the deck it carries, to save with
  /// `SolvedWriter.write`: the columns of the host's deck along the structure's stretch, at their
  /// heights. Empty unless the request's deck is [TypeDeck#carried].
  public List<Box> carried() {
    return carried;
  }

  /// What the layout built and joined, for a `CheckRequest`. Only a bridge and a wall have any.
  public CheckMembers members() {
    return members;
  }

  /// The height of a wall's highest block, its coping not counted, at each station from the first.
  /// Empty for a bridge and a tunnel.
  List<Long> wallTops() {
    return wallTops;
  }

  /// The columns, at height 0, past a wall's front that only its footing stands in.
  List<Position> wallToes() {
    return wallToes;
  }

  /// The columns, at height 0, past a wall's front that only the steps of its batter are in, which
  /// the ground buries.
  List<Position> wallSteps() {
    return wallSteps;
  }

  /// The columns, at height 0, of a wall's returns.
  List<Position> wallReturns() {
    return wallReturns;
  }

  /// The columns, at height 0, that a wall itself stands in, its footing and returns included.
  List<Position> wallColumns() {
    return wallColumns;
  }

  /// The most offsets that a wall with its footing and coping covers side by side.
  long wallWidth() {
    return wallWidth;
  }

  /// How far to either side of the line a bridge's own deck has a surface in every column, -1 where
  /// it has none on the line.
  long surfaceReach() {
    return surfaceReach;
  }

  /// Where the ground stands for a column of a support, at the height that the column would reach.
  List<Position> grounded() {
    return grounded;
  }

  /// Where the underside leaves its place to rock: the height of the highest such block in each
  /// column, by the column at height 0.
  Map<Position, Long> leftToRock() {
    return leftToRock;
  }

  /// The forms that set the line's and the cells' blocks, as `StructureForms` gives them. The
  /// carriers of [#carried] set none, so they are not among them.
  public List<Form> forms() {
    return StructureForms.forms(line.sweep(), cells);
  }

  /// Where each support was placed or left out, in the structure's stations.
  List<Placement> placements() {
    return supports;
  }

  /// The lines of the braces where they are laid, in the order the Engine gets them.
  List<BraceLine> braceLines() {
    return braceLines;
  }

  /// The cells among [#cells] that are blocks of lines the sweep does not lay.
  List<SolvedCell> lineCells() {
    return lineCells;
  }

  /// The cells among [#cells] that join loose ends of lines.
  List<SolvedCell> joins() {
    return joins;
  }

  /// The walked surface of a bridge's own deck among the cells that [#forms] lower to, for
  /// [StructureLine#requireDeckSteps]. What the deck's section draws above or below its surface is
  /// left out, as is everything else, since a parapet would read as a step there. Empty for a
  /// carried deck, a wall and a tunnel.
  ///
  /// The Engine fills the holes beside a bend between sections side by side, so these are read from
  /// its lowering.
  ///
  /// @param lowered what `Problem.lower` gives for [#forms]
  public List<Position> deck(Lowered lowered) {
    return surface(lowered, deckTags);
  }

  /// The cells of a walked surface among those lowered, of the parts with one of the tags.
  static List<Position> surface(Lowered lowered, Set<String> tags) {
    return lowered.cells().entrySet().stream()
        .filter(cell -> cell.getValue().part().filter(part -> walked(part, tags)).isPresent())
        .map(Map.Entry::getKey)
        .toList();
  }

  private static boolean walked(Part part, Set<String> tags) {
    return part.role().spatialClass() == SpatialClass.SURFACE && tags.contains(part.tag());
  }

  /// The tags that a bridge's own deck is laid under.
  static Set<String> ownDeckTags() {
    String tag = PartClasses.tag(PartClasses.DECK);
    return Collections.unmodifiableSet(new TreeSet<>(List.of(tag, Emitter.odd(tag))));
  }

  /// The blocks of a tunnel's clear space, which the solver records as ground it removes. Empty for
  /// a bridge and a wall.
  public List<Position> clear() {
    return clear;
  }

  /// Closes the deck over the supports of the finished bridge, after steps, gaps and sections have
  /// settled. The unbroken deck used to lay out a gap has its own supports.
  private static TypeLayout supportedDeck(Frame frame) {
    TypeLayout layout = bridge(frame);
    if (!(frame.request.deck() instanceof TypeDeck.Own) && frame.spec.underside().isEmpty()) {
      return layout;
    }
    List<SolvedCell> doubled = DeckSlabs.overSupports(frame, layout);
    return doubled.isEmpty()
        ? layout
        : new TypeLayout(layout, StructureWater.with(layout.cells(), doubled));
  }

  private static TypeLayout bridge(Frame frame) {
    DeckLayout deck = DeckLayout.of(frame);
    var layout = new GuideLayout(frame, frame::line, deck::soffit, (_, _, _) -> false);
    SupportPlaces places = SupportPlaces.of(frame, layout, deck::soffit);
    var guides = layout.lay(places.spans(), places.moved());
    new SectionLayout(frame, guides, null, Set.of()).lay();
    var supports = new SupportLayout(frame, places, guides, deck::soffit);
    supports.lay();
    new AbutmentLayout(frame, deck::soffit).lay(supports.standing(), supports.fell());
    return finish(frame, guides, supports.legs(), supports, null, null, List.of(), layout.drawn());
  }

  private static TypeLayout wall(Frame frame) {
    WallLayout wall = WallLayout.of(frame);
    IntToLongFunction top = wall::top;
    var layout = new GuideLayout(frame, top, wall::foot, (_, _, _) -> false);
    SupportPlaces places = SupportPlaces.of(frame, layout, top);
    var guides = layout.lay(places.spans(), places.moved());
    wall.build();
    new SectionLayout(frame, guides, null, Set.of()).lay();
    var supports = new SupportLayout(frame, places, guides, top);
    supports.lay();
    return finish(frame, guides, supports.legs(), supports, wall, null, List.of(), Map.of());
  }

  private static TypeLayout tunnel(Frame frame, TunnelEnds ends, TunnelRoom room) {
    TunnelLayout tunnel = TunnelLayout.of(frame, ends, room);
    var guides =
        new GuideLayout(frame, tunnel::floor, tunnel::crown, tunnel::clear)
            .lay(List.of(), Map.of());
    tunnel.build();
    List<Position> clear = tunnel.withTheFronts(withTheDeck(frame, tunnel.space()));
    leaveTheRoad(frame, tunnel, room.road(), clear);
    tunnel.leaveTheWayIn(clear);
    new SectionLayout(frame, guides, tunnel, new TreeSet<>(clear)).lay();
    return finish(frame, guides, List.of(), null, null, tunnel, clear, Map.of());
  }

  /// The height of a wall's highest block at each station, its coping not counted, and nothing for
  /// a structure that is no wall.
  private static List<Long> tops(Frame frame, @Nullable WallLayout wall) {
    var tops = new ArrayList<Long>();
    if (wall != null) {
      for (int station = frame.first; station <= frame.last(); station++) {
        tops.add(frame.world(wall.top(station)));
      }
    }
    return tops;
  }

  /// The clear space, with the air over every block of a carried deck along the stretch. The deck
  /// takes its columns station by station, and at a slanted or curved end some lie past the width.
  private static List<Position> withTheDeck(Frame frame, List<Position> space) {
    if (!(frame.request.deck() instanceof TypeDeck.Carried deck)) {
      return space;
    }
    StructureLine line = frame.request.line();
    var all = new LinkedHashSet<>(space);
    for (Position at :
        CarriedDeck.surface(
            line.stations(), line.line().cells(deck.width()), frame.first, frame.last())) {
      for (long y = at.y() + 1; y <= at.y() + frame.spec.requiredTunnel().clearHeight(); y++) {
        all.add(new Position(at.x(), y, at.z()));
      }
    }
    return List.copyOf(all);
  }

  /// Leaves a carried road its own past each end of a tunnel: what stands over its deck there, as
  /// high as the clear space, is none of the tunnel's, so that a road that turns at an end gets
  /// out. A block of the deck is past an end when the station of the road nearest to it is, no
  /// further along the road than a mouth reaches. A column of the clear space stays the tunnel's,
  /// and so does a side of it beside a front, whose wall stands over what the road holds there.
  private static void leaveTheRoad(
      Frame frame, TunnelLayout tunnel, Set<Position> road, List<Position> clear) {
    if (!(frame.request.deck() instanceof TypeDeck.Carried deck)) {
      return;
    }
    StructureLine line = frame.request.line();
    int reach = Closing.reach(frame.right - frame.left + 1);
    List<Path.BandCell> band = DeckLayout.band(frame, line, deck.width());
    var past =
        new ArrayList<>(
            CarriedDeck.surface(
                line.stations(), band, Math.max(0, frame.first - reach), frame.first - 1));
    past.addAll(CarriedDeck.surface(line.stations(), band, frame.last() + 1, frame.last() + reach));

    Set<Position> sides = tunnel.sides(past);
    road.stream()
        .filter(at -> sides.contains(new Position(at.x(), 0, at.z())))
        .forEach(frame.reserved::add);
    var cleared = new HashSet<Position>(sides);
    clear.forEach(at -> cleared.add(new Position(at.x(), 0, at.z())));
    for (Position at : past) {
      if (cleared.contains(new Position(at.x(), 0, at.z()))) {
        continue;
      }
      for (long y = at.y() + 1; y <= at.y() + frame.spec.requiredTunnel().clearHeight(); y++) {
        frame.reserved.add(new Position(at.x(), y, at.z()));
      }
    }
  }

  /// What follows once everything built from stations is in place: the cells of others are given
  /// up, then the braces and slots are placed from what is left.
  private static TypeLayout finish(
      Frame frame,
      List<GuideRun> guides,
      List<Leg> legs,
      @Nullable SupportLayout supports,
      @Nullable WallLayout wall,
      @Nullable TunnelLayout tunnel,
      List<Position> clear,
      Map<GuideRun, GuideLayout.Built> drawn) {
    if (tunnel != null) {
      clear = frame.joined.clear(frame, tunnel, clear);
    }
    frame.reserved.addAll(clear);
    frame.joined.takeUp(frame);
    frame.joined.strand(drawn.values().stream().map(GuideLayout.Built::cells));
    Form.Sweep whole = beforeGivingUp(frame);
    var spare = new Spare(frame);
    release(frame, spare);
    List<SolvedCell> besideGaps = DeckGaps.cut(frame, spare);

    var braces = new BraceLayout(frame, guides, legs);
    braces.lay();
    var slots = new SlotLayout(frame, guides, legs);
    slots.lay();
    SolvedLine line = emit(frame, slots, braces, supports);
    Set<String> deck = deckTags(frame);
    var cells = new ArrayList<>(besideGaps);
    addLineCells(cells, spare.cells(braces.cells()));
    List<SolvedCell> joins = List.of();
    var closing = new Closing(frame, braces.cells(), braces.joints(), cells);
    boolean lowered =
        (!frame.reserved.isEmpty()
                || !frame.shared.isEmpty()
                || !spare.isEmpty()
                || !besideGaps.isEmpty())
            && closing.fills(line.sweep(), spare.isEmpty() ? null : whole);
    if (lowered && tunnel != null) {
      closing.clearSpace(clear, tunnel);
      tunnel.closeFace(closing);
    }
    // Only beside a host's deck, a clear space or the rim of a gap is anything saved that a joint
    // could take.
    if (braces.yieldJoints(closing::swept, cells)) {
      line = emit(frame, slots, braces, supports);
    }
    braces.save(closing::swept, cells);
    // A joint stands where air was saved, so the file has the one there and not both.
    cells.removeIf(
        cell -> Closing.air(requireNonNull(cell.part())) && braces.jointAlone(cell.at()));
    if (lowered) {
      joins = joins(frame, braces.lines(), closing, clear, slots);
      cells.addAll(joins);
    }
    addLineCells(cells, braces.saved());
    Map<Position, BlockState> unstepped = settleDeck(frame, line, braces, cells);
    DeckShares.take(frame, line.sweep(), cells);
    if (tunnel != null) {
      tunnel.finishRibs(line.sweep(), cells, clear);
    }
    cells.removeIf(frame.joined::leaves);
    joins = joins.stream().filter(cell -> !frame.joined.leaves(cell)).toList();
    CheckMembers members =
        switch (frame.spec.kind()) {
          case BRIDGE -> Members.of(frame, drawn, requireNonNull(supports), braces);
          case WALL -> WallMembers.of(frame, requireNonNull(wall), requireNonNull(supports));
          case TUNNEL -> CheckMembers.none();
        };
    return new TypeLayout(
        line,
        cells,
        deck,
        clear,
        braces,
        joins,
        carriedBoxes(frame),
        supports,
        members,
        tops(frame, wall),
        wall,
        frame.surfaceReach(),
        stepPart(frame),
        unstepped,
        tunnel == null ? List.of() : tunnel.mouths(),
        sidesOf(tunnel),
        frame.leftToRock);
  }

  private static Set<Position> sidesOf(@Nullable TunnelLayout tunnel) {
    return tunnel == null ? Set.of() : tunnel.sides();
  }

  /// Settles the blocks of the deck beside its gaps and at its steps. A deck with gaps takes each
  /// block of the deck without them, its step blocks among those, so none is placed on the cut
  /// deck. That is done only where no deck without gaps can be laid.
  ///
  /// @param cells the cells saved so far, in which this replaces and adds
  /// @return the block that each step block placed here stands in place of
  private static Map<Position, BlockState> settleDeck(
      Frame frame, SolvedLine line, BraceLayout braces, List<SolvedCell> cells) {
    Optional<TypeLayout> ungapped =
        frame.request.choices().gaps().isEmpty() ? Optional.empty() : unbroken(frame);
    if (ungapped.isPresent()) {
      DeckGaps.settle(frame, ungapped.get(), line.sweep(), braces.cells(), cells);
    } else if (frame.spec.kind() == StructureType.Kind.BRIDGE
        && frame.request.deck() instanceof TypeDeck.Own own) {
      return StepBlocks.set(frame, own, line.sweep(), cells);
    }
    return Map.of();
  }

  /// The block of a bridge under the steps of a carried deck: that of the first support with a cap,
  /// of its cap, or else of the first support, or else of the first built guide, or else of its
  /// abutments. It ranks as the deck's own blocks do, so the check takes it for no support.
  private static @Nullable Part stepPart(Frame frame) {
    if (frame.spec.kind() != StructureType.Kind.BRIDGE
        || !(frame.request.deck() instanceof TypeDeck.Carried)) {
      return null;
    }
    List<TypeSpec.Support> supports = frame.spec.supports();
    for (int i = 0; i < supports.size(); i++) {
      Optional<Name> cap = supports.get(i).cap();
      if (cap.isPresent()) {
        return frame.structural(cap.get(), PartClasses.DECK, "supports", i, "cap");
      }
    }
    if (!supports.isEmpty()) {
      return frame.structural(supports.getFirst().part(), PartClasses.DECK, "supports", 0, "part");
    }
    List<TypeSpec.Guide> guides = frame.spec.guides();
    for (int i = 0; i < guides.size(); i++) {
      Optional<Name> part = guides.get(i).part();
      if (part.isPresent()) {
        return frame.structural(part.get(), PartClasses.DECK, "guides", i, "part");
      }
    }
    if (frame.spec.abutments() != TypeSpec.Ends.NONE) {
      Name abutment = frame.spec.abutment().orElseThrow();
      return frame.structural(abutment, PartClasses.DECK, "abutment", -1, "abutment");
    }
    return null;
  }

  /// The same bridge laid out with no gap, or nothing where that stops. A gap may be what keeps the
  /// deck out of something built, and then the deck stays as it was cut.
  private static Optional<TypeLayout> unbroken(Frame frame) {
    try {
      return Optional.of(bridge(new Frame(frame.spec, frame.request.withoutGaps())));
    } catch (Refusal unlaid) {
      return Optional.empty();
    }
  }

  /// What the columns lower to before anything is given up, which only a bend can make less of, or
  /// null where nothing is given up.
  private static Form.@Nullable Sweep beforeGivingUp(Frame frame) {
    boolean givesUp =
        !frame.reserved.isEmpty()
            || !frame.shared.isEmpty()
            || !frame.loose.isEmpty()
            || !frame.joined.isEmpty()
            || !frame.request.choices().gaps().isEmpty();
    return givesUp ? Emitter.sweep(frame, frame.columns, List.of(), List.of()) : null;
  }

  /// The tags of the cells of a deck that the bridge builds itself, none for any other.
  private static Set<String> deckTags(Frame frame) {
    boolean own =
        frame.spec.kind() == StructureType.Kind.BRIDGE
            && frame.request.deck() instanceof TypeDeck.Own;
    return own ? ownDeckTags() : Set.of();
  }

  /// The boxes of the host's deck along the stretch, none where no deck is carried.
  private static List<Box> carriedBoxes(Frame frame) {
    if (!(frame.request.deck() instanceof TypeDeck.Carried deck)) {
      return List.of();
    }
    StructureLine line = frame.request.line();
    return CarriedDeck.boxes(line, DeckLayout.band(frame, line, deck.width()), deck.deep());
  }

  private static SolvedLine emit(
      Frame frame, SlotLayout slots, BraceLayout braces, @Nullable SupportLayout supports) {
    return Emitter.emit(
        frame,
        slots.slots(),
        slots.points(),
        braces.braces(),
        supports == null ? List.of() : supports.report());
  }

  /// The blocks that join loose ends beside a host's deck. A place of a slot is where something
  /// else stands, so no join takes one, nor a block of a box that the structure may not touch.
  private static List<SolvedCell> joins(
      Frame frame, List<BraceLine> lines, Closing closing, List<Position> clear, SlotLayout slots) {
    if (frame.hostDeck.isEmpty()) {
      return List.of();
    }
    Set<Position> space = new HashSet<>(clear);
    Set<Position> places =
        slots.points().stream()
            .flatMap(List::stream)
            .map(SolvedSlotPoint::at)
            .collect(Collectors.toSet());
    Predicate<Position> kept =
        at -> frame.request.keepOut().flatMap(boxes -> boxes.met(List.of(at))).isPresent();
    return LineJoins.of(
        frame,
        lines,
        at -> !places.contains(at) && closing.free(at, space) && !kept.test(at),
        closing::unlined);
  }

  /// Adds the blocks of the saved lines, or others, where no cell is yet. A block given up by a
  /// stretch of a higher rank than a brace is among the cells already, and keeps it.
  private static void addLineCells(List<SolvedCell> cells, List<SolvedCell> saved) {
    Set<Position> taken = new HashSet<>();
    cells.forEach(cell -> taken.add(cell.at()));
    saved.stream().filter(cell -> !taken.contains(cell.at())).forEach(cells::add);
  }

  private static void release(Frame frame, Spare spare) {
    if (frame.reserved.isEmpty()
        && frame.shared.isEmpty()
        && frame.loose.isEmpty()
        && frame.joined.isEmpty()) {
      return;
    }
    for (long across : frame.columns.offsets()) {
      for (int station = frame.first; station <= frame.last(); station++) {
        int at = station;
        List<Columns.Span> given =
            frame.columns.release(across, station, height -> givenUp(frame, across, at, height));
        lend(frame, across, station, given);
        spare.add(across, station, given);
        yielded(frame, across, station, given);
      }
    }
  }

  /// Whether a stretch reaches a block that is not the structure's to set, one that an end leaves
  /// to a bridge beside, one in a column of a structure it meets, or one that a single block of a
  /// higher rank is set in by itself.
  private static boolean givenUp(Frame frame, long across, int station, int height) {
    int rank = frame.columns.rank(across, station, height);
    return frame.blocks(across, station, height).stream()
        .anyMatch(block ->
            frame.reserved.contains(block)
                || frame.sharedAt(block, rank)
                || frame.joined.theirs(block)
                || frame.loose.containsKey(block) && frame.loose.get(block).rank() > rank);
  }

  /// Tells the columns which of the cells they gave up only single blocks took.
  private static void lend(Frame frame, long across, int station, List<Columns.Span> given) {
    for (Columns.Span cell : given) {
      if (frame.blocks(across, station, cell.bottom()).stream()
          .noneMatch(frame.reserved::contains)) {
        frame.columns.lend(across, station, cell.bottom());
      }
    }
  }

  /// Tells the columns what a host's deck took, so that a brace can still be placed where it was.
  private static void yielded(Frame frame, long across, int station, List<Columns.Span> given) {
    boolean toDeck =
        given.stream()
            .anyMatch(cell ->
                frame.blocks(across, station, cell.bottom()).stream()
                    .anyMatch(frame.hostDeck::contains));
    if (toDeck) {
      int top = given.stream().mapToInt(Columns.Span::top).max().orElseThrow();
      frame.columns.yielded(across, station, top);
    }
  }
}
