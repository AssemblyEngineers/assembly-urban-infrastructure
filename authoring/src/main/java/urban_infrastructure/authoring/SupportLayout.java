package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.IntToLongFunction;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.SolvedSupport;
import urban_infrastructure.authoring.check.CheckMembers;

/// The columns, caps and footings of the supports, from what each holds down to bearing.
final class SupportLayout {
  private final Frame frame;
  private final SupportPlaces places;
  private final List<GuideRun> guides;

  /// The soffit of a bridge's deck, or the top of a wall, by line station.
  private final IntToLongFunction under;

  private final List<Leg> legs = new ArrayList<>();
  private final List<SolvedSupport> report = new ArrayList<>();

  /// What the check is told of each leg.
  private final List<CheckMembers.Support> members = new ArrayList<>();

  /// The blocks at the top of each column of a leg, footing or cap that the ground takes the whole
  /// of, so that nothing is set there.
  private final List<Position> grounded = new ArrayList<>();

  /// The supports that fell away, all of whose columns go to a structure that this one meets.
  private final Set<Placement> fallen = new HashSet<>();

  SupportLayout(Frame frame, SupportPlaces places, List<GuideRun> guides, IntToLongFunction under) {
    this.frame = frame;
    this.places = places;
    this.guides = guides;
    this.under = under;
  }

  List<Leg> legs() {
    return legs;
  }

  /// Where each support was placed or left out, in the structure's stations.
  List<Placement> placements() {
    return places.all();
  }

  /// The placements that did not fall away at a joint.
  List<Placement> standing() {
    return places.all().stream().filter(place -> !fallen.contains(place)).toList();
  }

  /// Whether some support fell away at a joint.
  boolean fell() {
    return !fallen.isEmpty();
  }

  /// Every leg as the check is told of it, those that set no block among them.
  List<CheckMembers.Support> members() {
    return members;
  }

  /// Where the ground stands for a column of a support, at the height that the column would reach.
  List<Position> grounded() {
    return grounded;
  }

  /// What became of each support, for the solved file.
  List<SolvedSupport> report() {
    return report;
  }

  void lay() {
    Map<Placement, List<LegShapes.Shape>> shapes = shapes();
    for (Placement place : places.all()) {
      TypeSpec.Support support = frame.spec.supports().get(place.entry());
      if (place.leftOut()) {
        for (int sign : Frame.signs(support.side())) {
          skip(place, sign, place.reason());
          tell(place, sign, Set.of(), Set.of(), List.of(), OptionalLong.empty(), Optional.empty());
        }
      } else {
        keep(place, support, requireNonNull(shapes.get(place)));
      }
    }
  }

  /// Builds what a joint leaves of a support. It needs half of its columns to stand, and one with
  /// none left falls away.
  private void keep(Placement place, TypeSpec.Support support, List<LegShapes.Shape> legs) {
    List<LegShapes.Shape> own = frame.joined.cut(legs);
    int all = stems(legs);
    int kept = stems(own);
    if (kept == 0 && all > 0) {
      fallen.add(place);
      for (int sign : Frame.signs(support.side())) {
        skip(place, sign, "joint");
      }
    } else if (2 * kept < all) {
      throw frame.stop(
          "supports",
          place.entry(),
          "part",
          "at station "
              + (frame.first + place.planned())
              + " only "
              + kept
              + " of its "
              + all
              + " columns stand clear of the structure that it meets");
    } else {
      build(place, support, own);
    }
  }

  private static int stems(List<LegShapes.Shape> legs) {
    return (int)
        legs.stream()
            .flatMap(leg -> leg.pieces().stream())
            .filter(LegShapes.Piece::stem)
            .flatMap(piece -> piece.columns().stream())
            .map(at -> new Position(at.x(), 0, at.z()))
            .distinct()
            .count();
  }

  private void skip(Placement place, int sign, String reason) {
    TypeSpec.Support support = frame.spec.supports().get(place.entry());
    report.add(
        SolvedSupport.skipped(
            place.entry(),
            support.part().text(),
            frame.first + place.planned(),
            side(sign),
            reason));
  }

  private static int side(int sign) {
    return sign == 0 ? SolvedSupport.CENTER : (sign < 0 ? SolvedSupport.LEFT : SolvedSupport.RIGHT);
  }

  /// The height of the highest cell of a leg's column when the support's middle is at a line
  /// station, or empty when the guide it holds up is not there.
  ///
  /// @param under the soffit of a bridge's deck, or the top of a wall, by line station
  /// @param guides the runs of the guides
  static OptionalLong top(
      Frame frame,
      TypeSpec.Support support,
      int sign,
      int middle,
      IntToLongFunction under,
      List<GuideRun> guides) {
    long rise = Ratio.of(support.rise()).plus(support.shareRise().times(frame.length)).halfUp();
    if (support.to().isPresent()) {
      var name = support.to().get();
      var run =
          guides.stream()
              .filter(g -> g.spec().name().equals(name))
              .filter(g -> g.sign() == sign || g.spec().side() != TypeSpec.Aside.BOTH)
              .filter(g -> g.runsAt(middle))
              .findFirst()
              .or(() ->
                  guides.stream()
                      .filter(g -> g.spec().name().equals(name) && g.runsAt(middle))
                      .findFirst());
      if (run.isEmpty()) {
        return OptionalLong.empty();
      }
      long height = run.get().height(middle);
      // With no rise it ends directly under the guide's lowest cell.
      return OptionalLong.of(support.hasRise() ? height + rise : height - run.get().spec().deep());
    }
    if (frame.spec.kind() == StructureType.Kind.WALL) {
      return OptionalLong.of(under.applyAsLong(middle) + rise);
    }
    if (support.hasRise()) {
      return OptionalLong.of(frame.line(middle) + rise);
    }
    long cap = support.cap().isPresent() ? support.capDeep() : 0;
    return OptionalLong.of(under.applyAsLong(middle) - 1 - cap);
  }

  /// The offsets of each leg of a support, with what each side's `across` takes on.
  static List<Supports.Across> offsets(
      Frame frame, TypeSpec.Support support, IntToLongFunction under) {
    var legs = new ArrayList<Supports.Across>();
    for (int sign : Frame.signs(support.side())) {
      long across = support.across() + under.applyAsLong(sign);
      List<Long> columns = frame.across(sign, across, support.wide());
      legs.add(new Supports.Across(columns.getFirst(), columns.getLast()));
    }
    return legs;
  }

  /// The offset at which each leg of a support holds up its guide, the one that its `across` names,
  /// or nothing for a support that holds the deck.
  static List<Long> holds(Frame frame, TypeSpec.Support support, IntToLongFunction under) {
    if (support.to().isEmpty()) {
      return List.of();
    }
    return Frame.signs(support.side()).stream()
        .map(sign -> frame.outward(sign, support.across() + under.applyAsLong(sign)))
        .toList();
  }

  /// The world height of the highest block of a support's legs when its middle is at a line
  /// station. The legs of a support are level with each other, so one side speaks for all. A leg
  /// whose guide does not reach the station is left out, and counts as if it stood under the deck.
  ///
  /// @param runs the runs of the guides that go along the whole structure
  static long reached(
      Frame frame,
      TypeSpec.Support support,
      int middle,
      IntToLongFunction under,
      List<GuideRun> runs) {
    int sign = Frame.signs(support.side()).getFirst();
    OptionalLong top = top(frame, support, sign, middle, under, runs);
    return frame.world(top.orElse(under.applyAsLong(middle) - 1));
  }

  private void build(Placement place, TypeSpec.Support support, List<LegShapes.Shape> shapes) {
    int rank = PartClasses.SUPPORT - place.entry();
    Part column = frame.structural(support.part(), rank, "supports", place.entry(), "part");
    Part footing =
        support.footing().isEmpty()
            ? null
            : frame.structural(support.footing().get(), rank, "supports", place.entry(), "footing");

    List<Integer> signs = Frame.signs(support.side());
    for (int i = 0; i < signs.size(); i++) {
      int sign = signs.get(i);
      if (shapes.get(i).pieces().stream().noneMatch(LegShapes.Piece::stem)) {
        skip(place, sign, "joint");
        continue;
      }
      OptionalLong top = top(frame, support, sign, places.middleOf(place), under, guides);
      if (top.isEmpty()) {
        requireGuide(place, support);
        skip(place, sign, "no_guide");
        continue;
      }
      leg(place, support, sign, shapes.get(i), top.getAsLong(), column, footing);
    }
    if (support.cap().isPresent()) {
      cap(place, support, shapes, rank);
    }
  }

  /// The shapes of the legs of every support that stands: as the search chose them, but for a fixed
  /// support whose rectangle would take a column of another fixed support as that one finally
  /// stands. Its legs follow the line, and so on until nothing changes. Where they would find no
  /// bearing along the line, they stay as they are.
  private Map<Placement, List<LegShapes.Shape>> shapes() {
    var shapes = new LinkedHashMap<Placement, List<LegShapes.Shape>>();
    for (Placement place : places.all()) {
      if (!place.leftOut()) {
        shapes.put(place, shapes(place, frame.spec.supports().get(place.entry())));
      }
    }
    List<Placement> fixed =
        shapes.keySet().stream()
            .filter(place -> frame.spec.supports().get(place.entry()).at() != null)
            .toList();
    var follow = new LinkedHashMap<Placement, List<LegShapes.Shape>>();
    do {
      shapes.putAll(follow);
      follow.clear();
      for (Placement place : fixed) {
        List<LegShapes.Shape> legs = requireNonNull(shapes.get(place));
        boolean meets =
            LegShapes.turned(legs)
                && fixed.stream()
                    .anyMatch(other ->
                        !other.equals(place)
                            && LegShapes.reaches(legs, requireNonNull(shapes.get(other))));
        if (meets) {
          TypeSpec.Support support = frame.spec.supports().get(place.entry());
          List<LegShapes.Shape> along = along(place, support);
          if (bears(support, along)) {
            follow.put(place, along);
          }
        }
      }
    } while (!follow.isEmpty());
    return shapes;
  }

  private boolean bears(TypeSpec.Support support, List<LegShapes.Shape> legs) {
    return legs.stream()
        .flatMap(leg -> leg.pieces().stream())
        .allMatch(piece -> bearing(support, piece.columns(), 0).length != 0);
  }

  /// The shapes of the legs of a support at its place, as the search chose them.
  private List<LegShapes.Shape> shapes(Placement place, TypeSpec.Support support) {
    IntToLongFunction moved = sign -> shift(place, support, sign);
    List<GuideRun> whole = guides.stream().filter(run -> !run.spec().overSpan()).toList();
    return frame
        .shapes()
        .of(
            offsets(frame, support, moved),
            holds(frame, support, moved),
            placed(place, support),
            () -> reached(frame, support, places.middleOf(place), under, whole));
  }

  /// The legs of a support at its place, all following the line.
  private List<LegShapes.Shape> along(Placement place, TypeSpec.Support support) {
    IntToLongFunction moved = sign -> shift(place, support, sign);
    return frame.shapes().along(offsets(frame, support, moved), placed(place, support));
  }

  private static LegShapes.Placed placed(Placement place, TypeSpec.Support support) {
    long out = support.footing().isPresent() ? support.footingOut() : 0;
    return new LegShapes.Placed(place.from(), place.thick(), out);
  }

  /// Refuses a support of a bridge at a fixed place whose guide does not run there, which would
  /// leave the bridge without it.
  private void requireGuide(Placement place, TypeSpec.Support support) {
    if (support.at() != null && frame.spec.kind() == StructureType.Kind.BRIDGE) {
      throw frame.stop(
          "supports",
          place.entry(),
          "to",
          "it holds up "
              + support.to().orElseThrow().text()
              + ", which does not run at station "
              + (frame.first + place.planned()));
    }
  }

  /// Tells the check of one leg.
  ///
  /// @param foot the height a leg that ends in the air reaches down to, or empty
  /// @param rectangle where its column has to be whole, or empty
  private void tell(
      Placement place,
      int sign,
      Set<Position> blocks,
      Set<Position> stems,
      List<Position> heads,
      OptionalLong foot,
      Optional<CheckMembers.Rectangle> rectangle) {
    TypeSpec.Support support = frame.spec.supports().get(place.entry());
    Position at = frame.request.line().stations().get(frame.first + place.planned());
    CheckMembers.Bearing bearing = CheckMembers.Bearing.valueOf(support.bearing().name());
    boolean beside = sign != 0 && acrossUnder(place, support, sign) - support.wide() + 1 >= 1;
    members.add(
        new CheckMembers.Support(
            blocks,
            stems,
            heads,
            at,
            frame.first + place.from(),
            frame.first + place.to(),
            support.at() != null,
            beside,
            support.part().text(),
            place.entry(),
            bearing,
            foot,
            rectangle));
  }

  /// The rectangle of a leg that stands as one, whose highest block is at `top`.
  private CheckMembers.Rectangle rectangle(
      TypeSpec.Support support, LegShapes.Shape shape, long top) {
    return new CheckMembers.Rectangle(
        (int) support.wide(), Math.toIntExact(support.thick()), shape.stems(), frame.world(top));
  }

  /// A support's `across` where it stands, which a guide that changes across moves it from.
  private long acrossUnder(Placement place, TypeSpec.Support support, int sign) {
    return support.across() + shift(place, support, sign);
  }

  /// What a support's `across` takes on where it stands.
  private long shift(Placement place, TypeSpec.Support support, int sign) {
    int middle = places.middleOf(place) - frame.first;
    return GuideLayout.under(frame, support, sign, middle, places.moved());
  }

  /// The heights that what a support sets stands on, under some blocks, or empty when some block
  /// has none. A support with no bearing ends at `floor` or on the ground above it.
  private long[] bearing(TypeSpec.Support support, List<Position> blocks, long floor) {
    var heights = new long[blocks.size()];
    boolean hangs = support.bearing() == Supports.Bearing.NONE;
    for (int i = 0; i < heights.length; i++) {
      Position at = blocks.get(i);
      OptionalLong found = frame.request.ground().bearing(at.x(), at.z(), support.bearing());
      if (found.isEmpty() && !hangs) {
        return new long[0];
      }
      long height = found.isPresent() ? found.getAsLong() - frame.base : floor;
      heights[i] = hangs ? Math.max(height, floor) : height;
    }
    return heights;
  }

  private static long lowest(long[] heights) {
    return Arrays.stream(heights).min().orElseThrow();
  }

  /// The blocks of some columns at a height.
  private List<Position> at(List<Position> columns, long height) {
    return columns.stream().map(at -> new Position(at.x(), frame.world(height), at.z())).toList();
  }

  private void leg(
      Placement place,
      TypeSpec.Support support,
      int sign,
      LegShapes.Shape shape,
      long top,
      Part column,
      @Nullable Part footing) {
    long deep = footing == null ? 0 : support.footingDeep();
    long floor = top - support.down();

    ground(support, shape.pieces(), top, floor);
    if (taken(support, shape, top)) {
      leaveToGround(place, sign, shape, top);
      return;
    }
    long highest = highestUnder(support, shape.pieces(), top, floor);

    var blocks = new LinkedHashSet<Position>();
    var stems = new LinkedHashSet<Position>();
    var inRock = new ArrayList<Position>();
    var columns = new ArrayList<Position>();
    long lowest = top;
    long legFoot = top;
    long start = headStart(place, support, top);
    for (LegShapes.Piece piece : shape.pieces()) {
      long bottom = lowest(bearing(support, piece.columns(), floor)) + 1;
      lowest = Math.min(lowest, bottom);
      if (piece.stem()) {
        columns.addAll(piece.columns());
        if (bottom > top) {
          inRock.addAll(at(piece.columns(), top));
        }
      }
      if (footing != null) {
        long footed = Math.min(highest + deep, top);
        if (!piece.stem()) {
          footed = Math.min(footed, underDeck(piece.columns()));
        }
        set(shape, piece, bottom, footed, footing, place.entry());
        take(blocks, piece.columns(), bottom, footed);
      }
      if (piece.stem()) {
        long foot = footing == null ? bottom : Math.max(bottom, highest + deep + 1);
        legFoot = Math.min(legFoot, foot);
        column(support, shape, piece, foot, start, column, place.entry());
        set(shape, piece, Math.max(start + 1, foot), top, column, place.entry());
        take(stems, piece.columns(), foot, top);
      }
    }
    blocks.addAll(stems);
    head(place, support, sign, shape, legFoot, start, blocks);
    if (atEnd(support)) {
      frame.share(blocks);
    }
    long named = frame.outward(sign, acrossUnder(place, support, sign)) + shape.move();
    legs.add(new Leg(place, sign, named, top, blocks, inRock, columns, shape.turn()));
    Optional<CheckMembers.Rectangle> rectangle =
        shape.rectangle() ? Optional.of(rectangle(support, shape, top)) : Optional.empty();
    OptionalLong foot =
        support.bearing() == Supports.Bearing.NONE
            ? OptionalLong.of(frame.world(top - support.down() + 1))
            : OptionalLong.empty();
    tell(place, sign, blocks, stems, inRock, foot, rectangle);
    stand(place, support, sign, shape.offsets(), lowest, top);
  }

  /// The height of the highest block of a head: the top of the leg, or what is left of it under the
  /// cap.
  private long headStart(Placement place, TypeSpec.Support support, long top) {
    if (support.cap().isEmpty()) {
      return top;
    }
    long soffit = under.applyAsLong(places.middleOf(place));
    return Math.min(top, soffit - support.capDeep() - 1);
  }

  /// Sets one column of a leg: the steps of its head from the top down, and the leg's own part
  /// under them.
  private void column(
      TypeSpec.Support support,
      LegShapes.Shape shape,
      LegShapes.Piece piece,
      long foot,
      long top,
      Part column,
      int entry) {
    long high = top;
    for (TypeSpec.Head head : support.heads()) {
      long low = high - head.deep() + 1;
      Part part = headPart(head, LegShapes.Look.PART, 0, entry);
      set(shape, piece, Math.max(low, foot), high, part, entry);
      high = low - 1;
    }
    set(shape, piece, foot, high, column, entry);
  }

  /// Sets what the steps of a leg's head take beside its column, from `top` down. None of it goes
  /// into the ground or under the foot of the leg.
  private void head(
      Placement place,
      TypeSpec.Support support,
      int sign,
      LegShapes.Shape shape,
      long foot,
      long top,
      Set<Position> blocks) {
    List<Supports.Step> steps = steps(support, sign);
    long high = top;
    for (int i = 0; i < steps.size(); i++) {
      TypeSpec.Head head = support.heads().get(i);
      long low = high - head.deep() + 1;
      for (LegShapes.Ringed ringed :
          frame.shapes().ring(shape, placed(place, support), steps.get(i))) {
        LegShapes.Piece piece = ringed.piece();
        long[] ground = bearing(support, piece.columns(), foot - 1);
        long bottom = Math.max(low, ground.length == 0 ? foot : Math.max(foot, lowest(ground) + 1));
        long[] kept = frame.shapes().kept(piece, bottom, high, this::deckFloor, frame.base);
        Part part = headPart(head, ringed.look(), ringed.turns(), place.entry());
        // Tagged as a cap is: the column beside it holds it, so it has no bearing of its own.
        String held = PartClasses.capTag(PartClasses.SUPPORT - place.entry());
        set(
            shape,
            piece,
            kept[0],
            kept[1],
            Part.of(part.role(), held, part.content()),
            place.entry());
        take(blocks, piece.columns(), kept[0], kept[1]);
      }
      high = low - 1;
    }
  }

  /// What a block of a step is built as: its `edge` or `corner` turned to the side it is on, and
  /// its `part`, as the kit writes it, where it is on neither or the name is left out.
  private Part headPart(TypeSpec.Head head, LegShapes.Look look, int turns, int entry) {
    int rank = PartClasses.SUPPORT - entry;
    Optional<Name> rim =
        switch (look) {
          case PART -> Optional.empty();
          case EDGE -> head.edge();
          case CORNER -> head.corner();
        };
    if (rim.isEmpty()) {
      return frame.structural(head.part(), rank, "heads", head.row(), "part");
    }
    String field = look == LegShapes.Look.EDGE ? "edge" : "corner";
    BlockState state = frame.role(rim.get(), "heads", head.row(), field);
    return frame.part(PartClasses.Kind.STRUCTURE, rank, Turns.of(state, turns));
  }

  /// The steps of the leg of one side.
  private static List<Supports.Step> steps(TypeSpec.Support support, int sign) {
    return support.heads().stream()
        .map(head ->
            new Supports.Step(
                head.deep(),
                head.along(),
                sign < 0 ? head.outward() : head.inward(),
                sign < 0 ? head.inward() : head.outward()))
        .toList();
  }

  /// The steps of every leg of a support, or nothing for one without a head.
  static List<List<Supports.Step>> heads(TypeSpec.Support support) {
    if (support.heads().isEmpty()) {
      return List.of();
    }
    return Frame.signs(support.side()).stream().map(sign -> steps(support, sign)).toList();
  }

  /// The lowest block of the deck in a column of it.
  private long deckFloor(Position column) {
    return frame.deckFloors.getOrDefault(column, Long.MAX_VALUE);
  }

  /// The highest height that a footing may take beside its column. In a column of the deck that is
  /// under the deck, so that no footing reaches over what runs on it.
  private long underDeck(List<Position> columns) {
    return columns.stream()
        .mapToLong(at ->
            frame.deckFloors.getOrDefault(new Position(at.x(), 0, at.z()), Long.MAX_VALUE) - 1)
        .min()
        .orElseThrow();
  }

  /// Whether the ground reaches the top of a leg under all of its own columns, so that the leg has
  /// nothing to set. SupportPlaces left out any support with a block under it that does not bear.
  private boolean taken(TypeSpec.Support support, LegShapes.Shape shape, long top) {
    for (LegShapes.Piece piece : shape.pieces()) {
      if (piece.stem() && lowest(bearing(support, piece.columns(), top - support.down())) < top) {
        return false;
      }
    }
    return true;
  }

  /// Leaves out a leg whose columns are all in the ground, and tells the check where their tops
  /// are.
  private void leaveToGround(Placement place, int sign, LegShapes.Shape shape, long top) {
    skip(place, sign, "on_ground");
    var heads = new ArrayList<Position>();
    for (LegShapes.Piece piece : shape.pieces()) {
      if (piece.stem()) {
        heads.addAll(at(piece.columns(), top));
      }
    }
    tell(place, sign, Set.of(), Set.of(), heads, OptionalLong.empty(), Optional.empty());
  }

  /// Notes the columns of some pieces where the ground reaches `top`, so that nothing of a support
  /// is set there.
  private void ground(
      TypeSpec.Support support, List<LegShapes.Piece> pieces, long top, long floor) {
    for (LegShapes.Piece piece : pieces) {
      groundAt(support, piece.columns(), top, floor);
    }
  }

  private void groundAt(TypeSpec.Support support, List<Position> columns, long top, long floor) {
    long[] found = bearing(support, columns, floor);
    // A leg that ends in the air asks no earthwork to keep the ground that takes it.
    if (found.length != 0 && lowest(found) >= top && support.bearing() != Supports.Bearing.NONE) {
      grounded.addAll(at(columns, top));
    }
  }

  /// The highest bearing under the top within a footing, at which the footing is level. Where the
  /// ground reaches the top, nothing is set, and that height does not count.
  private long highestUnder(
      TypeSpec.Support support, List<LegShapes.Piece> pieces, long top, long floor) {
    long highest = Long.MIN_VALUE;
    for (LegShapes.Piece piece : pieces) {
      for (long height : bearing(support, piece.columns(), floor)) {
        highest = height < top ? Math.max(highest, height) : highest;
      }
    }
    return highest;
  }

  private void take(Set<Position> blocks, List<Position> columns, long bottom, long top) {
    for (long height = bottom; height <= top; height++) {
      blocks.addAll(at(columns, height));
    }
  }

  /// Sets the heights of one piece of a leg or its footing: as cells of the sweep's column where
  /// the piece is the walk's own stretch, and one by one where it is a block of a rectangle, which
  /// no sweep can set. Either way the first of one rank keeps a block, and a higher rank takes it.
  private void set(
      LegShapes.Shape shape, LegShapes.Piece piece, long bottom, long top, Part part, int entry) {
    int rank = PartClasses.SUPPORT - entry;
    if (!shape.oneByOne()) {
      claim(piece.across(), frame.first + piece.station(), bottom, top, part, rank);
      return;
    }
    single(piece, bottom, top, part, rank);
  }

  /// Sets the heights of one piece block by block, where the first of one rank keeps a block and a
  /// higher rank takes it.
  private void single(LegShapes.Piece piece, long bottom, long top, Part part, int rank) {
    var mine = new Spare.Held(rank, piece.across(), part);
    for (long height = bottom; height <= top; height++) {
      for (Position block : at(piece.columns(), height)) {
        Spare.Held old = frame.loose.get(block);
        if (old == null || old.rank() < rank) {
          frame.loose.put(block, mine);
        }
      }
    }
  }

  private void claim(long across, int station, long bottom, long top, Part part, int rank) {
    if (bottom <= top) {
      frame.columns.claim(
          across, station, Math.toIntExact(bottom), Math.toIntExact(top), part, rank, null);
    }
  }

  private static boolean atEnd(TypeSpec.Support support) {
    return support.at() != null && Places.atEnd(support.at());
  }

  private void stand(
      Placement place,
      TypeSpec.Support support,
      int sign,
      Supports.Across columns,
      long bottom,
      long top) {
    long capped = top + (support.cap().isPresent() ? support.capDeep() : 0);
    report.add(
        SolvedSupport.standing(
            place.entry(),
            support.part().text(),
            frame.first + place.planned(),
            side(sign),
            place.reason(),
            new int[] {frame.first + place.from(), frame.first + place.to()},
            new int[] {Math.toIntExact(columns.from()), Math.toIntExact(columns.to())},
            new int[] {
              Math.toIntExact(frame.world(bottom)), Math.toIntExact(frame.world(capped))
            }));
  }

  /// A beam across the whole deck, directly under the soffit. It also covers every column of a leg
  /// that stands as no sweep can set it, where that is not in the deck or over it.
  private void cap(
      Placement place, TypeSpec.Support support, List<LegShapes.Shape> legs, int rank) {
    Part column =
        frame.structural(support.cap().orElseThrow(), rank, "supports", place.entry(), "cap");
    Part part = Part.of(column.role(), PartClasses.capTag(rank), column.content());
    long under = this.under.applyAsLong(places.middleOf(place));
    long first = frame.left - support.capOut();
    long last = frame.right + support.capOut();
    // A cap over a leg that ends in the air is not cut short where the leg ends.
    long floor = under - support.capDeep() - 1;
    for (long across = first; across <= last; across++) {
      for (int k = place.from(); k <= place.to(); k++) {
        groundAt(support, frame.walk.stretch(across, frame.first + k), under - 1, floor);
      }
    }
    for (long across = first; across <= last; across++) {
      for (int k = place.from(); k <= place.to(); k++) {
        int station = frame.first + k;
        long[] found = bearing(support, frame.walk.stretch(across, station), floor);
        if (found.length != 0) {
          long bottom = Math.max(under - support.capDeep(), lowest(found) + 1);
          claim(across, station, bottom, under - 1, part, PartClasses.SUPPORT - place.entry());
          if (atEnd(support)) {
            frame.share(across, station, bottom, under - 1);
          }
        }
      }
    }
    for (LegShapes.Piece piece : LegShapes.capped(legs, new Supports.Across(first, last))) {
      groundAt(support, piece.columns(), under - 1, floor);
      long[] found = bearing(support, piece.columns(), floor);
      if (found.length != 0) {
        long bottom = Math.max(under - support.capDeep(), lowest(found) + 1);
        long top = Math.min(under - 1, underDeck(piece.columns()));
        single(piece, bottom, top, part, PartClasses.SUPPORT - place.entry());
        if (atEnd(support)) {
          for (long height = bottom; height <= top; height++) {
            frame.share(at(piece.columns(), height));
          }
        }
      }
    }
  }
}
