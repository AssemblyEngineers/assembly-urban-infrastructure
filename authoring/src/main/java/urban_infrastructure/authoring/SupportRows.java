package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.IntFunction;
import java.util.function.IntToLongFunction;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// What [Supports] is asked for a bridge type: one row for each record of its `supports`, in the
/// type's order, with every leg and cap where [TypeLayout] lays it, and the lowest and highest
/// block in each column of the deck.
///
/// ```java
/// SupportRows asked = SupportRows.of(type, request);
/// List<Supports.Row> rows = asked.rows();
/// ```
///
/// The request gives the line, the kit and the deck that the bridge builds or carries. Its ground
/// is not read. The structure's `span` is not applied here: it goes in the question.
final class SupportRows {
  private final Frame frame;
  private final DeckLayout deck;
  private final GuideLayout guides;

  /// The built guides that go along the whole structure, where no support has moved.
  private final List<GuideRun> built = new ArrayList<>();

  /// The answer of [#lowest], which walks every station, once it is asked.
  private @Nullable Map<Position, Long> lowest;

  /// The runs of a guide that a support holds up, by the moves that took them there. A repeated
  /// support asks for them at every station.
  private final Map<Held, List<GuideRun>> runs = new HashMap<>();

  private record Held(Name guide, Map<Ratio, Integer> moved) {}

  private SupportRows(Frame frame) {
    this.frame = frame;
    this.deck = DeckLayout.of(frame);
    // Before any line beside the path is walked, so that a deck too wide for a bend is refused at
    // that bend and at the member that gives the line.
    frame.request.line().requireSteps(frame.left, frame.right, frame.request.choices().maxStep());
    this.guides = new GuideLayout(frame, frame::line, deck::soffit, (_, _, _) -> false);
    // The built guides join the deck in the frame's columns, with the cells that join a climb. A
    // guide over the spans is not known before the supports are.
    guides.claimBuilt();
    for (int i = 0; i < frame.spec.guides().size(); i++) {
      built.addAll(guides.runs(i, Map.of()));
    }
    new SectionLayout(frame, built, null, Set.of()).lay();
  }

  /// Lays the deck of a request, which the rows are measured from.
  ///
  /// @throws Refusal when the kit lacks a name of the type or the deck cannot be drawn, as
  ///   `TypeLayout` throws it
  static SupportRows of(StructureType type, TypeRequest request) {
    var frame = new Frame(type.spec(), request);
    // The rows draw the type's sections, and a kit throws for a section it lacks.
    KitNames.require(frame);
    return new SupportRows(frame);
  }

  List<Supports.Row> rows() {
    return rows(Map.of());
  }

  /// The rows with the guides where the supports that moved have taken them.
  ///
  /// @param moves how many stations each support with `at` and `to` was moved, by its record, as
  ///   far as that is known
  List<Supports.Row> rows(Map<Integer, Integer> moves) {
    return IntStream.range(0, frame.spec.supports().size())
        .mapToObj(row -> row(row, moves))
        .toList();
  }

  /// What `moves` does to the guides that the supports are judged by: the ends of the built guides
  /// that supports hold up, where one of those changes across. Where none does, a move takes no
  /// other support anywhere else, and this is empty.
  Map<Ratio, Integer> felt(Map<Integer, Integer> moves) {
    List<TypeSpec.Guide> held =
        frame.spec.supports().stream()
            .flatMap(support -> support.to().flatMap(frame.spec::guide).stream())
            .filter(guide -> guide.part().isPresent() && !guide.overSpan())
            .toList();
    if (held.stream().noneMatch(TypeSpec.Guide::swings)) {
      return Map.of();
    }
    Map<Ratio, Integer> felt = moved(-1, 0, moves);
    felt.keySet()
        .retainAll(held.stream().flatMap(g -> Stream.of(g.from(), g.to())).distinct().toList());
    return felt;
  }

  /// The offset of the leftmost column of the deck, 0 or below.
  long left() {
    return frame.left;
  }

  /// The offset of the rightmost column of the deck, 0 or above.
  long right() {
    return frame.right;
  }

  /// How far from the line, in blocks across it, the deck, a built guide, a section, an end of a
  /// brace, a leg with its footing or a cap reaches.
  long reach() {
    long reach = Math.max(-frame.left, frame.right);
    for (long across : frame.columns.offsets()) {
      reach = Math.max(reach, Math.abs(across));
    }
    for (TypeSpec.Guide guide : frame.spec.guides()) {
      if (guide.part().isPresent()) {
        for (int sign : Frame.signs(guide.side())) {
          for (long written : swing(guide)) {
            for (long across : frame.across(sign, written, guide.wide())) {
              reach = Math.max(reach, Math.abs(across));
            }
          }
        }
      }
    }
    for (TypeSpec.Support support : frame.spec.supports()) {
      reach = Math.max(reach, guided(support));
    }
    for (TypeSpec.Bracing brace : frame.spec.braces()) {
      reach = Math.max(reach, braced(brace.from(), brace.fromAcross()));
      reach = Math.max(reach, braced(brace.to(), brace.toAcross()));
    }
    for (TypeSpec.Drawn record : frame.spec.sections()) {
      reach = Math.max(reach, drawn(record));
    }
    for (Supports.Row row : rows()) {
      for (int from = 0; from <= frame.length + 1 - row.thick(); from++) {
        Supports.Row at = row.at(from);
        long out = beside(at, from);
        for (Supports.Across leg : at.legs()) {
          reach = Math.max(reach, Math.max(-leg.from(), leg.to()) + out);
        }
      }
      if (row.cap().isPresent()) {
        Supports.Across cap = row.cap().get().columns();
        reach = Math.max(reach, Math.max(-cap.from(), cap.to()));
      }
    }
    return reach;
  }

  /// How far beside a leg of a support something of it can be laid, with its first station `from`
  /// stations from the start. A step counts only where one can stand above the road, as beside a
  /// tower, since the deck cuts off what stays under it.
  private long beside(Supports.Row row, int from) {
    if (row.heads().isEmpty()) {
      return row.footingOut();
    }
    int middle = frame.first + Places.middle(from, row.thick(), frame.length);
    long top = row.top().applyAsLong(middle);
    if (row.cap().isPresent()) {
      Supports.Cap cap = row.cap().get();
      top = Math.min(top, cap.top().applyAsLong(middle) - cap.deep());
    }
    long along = 0;
    for (List<Supports.Step> steps : row.heads()) {
      for (Supports.Step step : steps) {
        along = Math.max(along, step.along());
      }
    }
    IntToLongFunction surface = frame.deck().surface();
    long end = Math.min(frame.length, from + row.thick() - 1 + along);
    for (long k = Math.max(0, from - along); k <= end; k++) {
      if (top > surface.applyAsLong(frame.first + (int) k)) {
        return row.spread();
      }
    }
    return row.footingOut();
  }

  /// How far out a leg or its footing can be where a guide that changes across holds it.
  private long guided(TypeSpec.Support support) {
    long out = support.footing().isPresent() ? support.footingOut() : 0;
    long reach = 0;
    for (long across : taken(support)) {
      for (int sign : Frame.signs(support.side())) {
        for (long column : frame.across(sign, across, support.wide())) {
          reach = Math.max(reach, Math.abs(column) + out);
        }
      }
    }
    return reach;
  }

  /// The `across` that a guide that changes across can take a support to, none for another. The
  /// moves of other supports take the guide's points to other stations than the rows ask at, but
  /// never farther out than the outermost of them.
  private long[] taken(TypeSpec.Support support) {
    Optional<TypeSpec.Guide> held =
        support
            .to()
            .flatMap(frame.spec::guide)
            .filter(guide -> guide.swings() && !guide.overSpan());
    if (held.isEmpty()) {
      return new long[0];
    }
    return Arrays.stream(swing(held.get()))
        .map(written -> written - held.get().across())
        .flatMap(shift -> LongStream.of(support.across() + shift, support.across() - shift))
        .toArray();
  }

  /// The cells of the structure's stations on the outermost line of each side, as far out as
  /// [#reach] that a line can be laid. On the inside of a bend sharper than a right angle they lie
  /// well past the columns square to those stations.
  List<Position> outermost() {
    var cells = new ArrayList<Position>();
    for (int sign : new int[] {-1, 1}) {
      for (long across = reach(); across > 0; across--) {
        try {
          for (int station = frame.first; station <= frame.last(); station++) {
            cells.addAll(frame.walk.stretch(sign * across, station));
          }
          break;
        } catch (Refusal unlaid) {
          // Nothing is built on a line that cannot be laid, so the next one in is the outermost.
        }
      }
    }
    return cells;
  }

  /// The blocks that the rectangle of a leg or its footing can take, wherever its support stands.
  /// Where the line slants or bends a rectangle lies along x or z, so at an end of the stretch it
  /// reaches past the first or last station, which [#reach] across the line does not count.
  List<Position> rectangles() {
    var blocks = new ArrayList<Position>();
    for (Supports.Row row : rows()) {
      for (int from = 0; from <= frame.length + 1 - row.thick(); from++) {
        var place = new LegShapes.Placed(from, row.thick(), row.spread());
        for (Supports.Across leg : row.at(from).legs()) {
          try {
            blocks.addAll(frame.shapes().rectangleBlocks(leg, place));
          } catch (Refusal unlaid) {
            // Nothing is built beside a line that cannot be laid.
          }
        }
      }
    }
    return blocks;
  }

  /// The least and the most that a guide's `across` comes to, its points counted.
  private long[] swing(TypeSpec.Guide guide) {
    if (guide.points().isEmpty()) {
      return new long[] {guide.across()};
    }
    GuideCurve aside = GuideCurve.across(guide);
    return new long[] {
      guide.across() + aside.lowest().halfUp(), guide.across() + aside.highest().halfUp()
    };
  }

  /// How far out an end of a brace can be: its guide's column or its support's, moved by the
  /// record, and farther where it may be moved off the deck of a host.
  private long braced(Name on, long more) {
    TypeSpec.Aside side;
    long[] across;
    if (frame.spec.guide(on).isPresent()) {
      side = frame.spec.guide(on).orElseThrow().side();
      across = swing(frame.spec.guide(on).orElseThrow());
    } else {
      TypeSpec.Support support = frame.spec.support(on).orElseThrow();
      side = support.side();
      across =
          LongStream.concat(LongStream.of(support.across()), Arrays.stream(taken(support)))
              .toArray();
    }
    long reach = 0;
    for (int sign : Frame.signs(side)) {
      for (long written : across) {
        long column = frame.outward(sign, written);
        long end = sign == 0 ? Math.abs(column) + Math.abs(more) : Math.abs(column + sign * more);
        reach = Math.max(reach, end);
      }
    }
    return frame.request.deck() instanceof TypeDeck.Carried
        ? reach + BraceLayout.MOST_MOVED
        : reach;
  }

  /// How far out a section along a guide over the spans can be. One along any other guide is drawn
  /// by now, so it is among the frame's columns.
  private long drawn(TypeSpec.Drawn record) {
    Optional<TypeSpec.Guide> follows =
        frame.spec.guide(record.follows()).filter(TypeSpec.Guide::overSpan);
    if (follows.isEmpty()) {
      return 0;
    }
    long reach = 0;
    for (int sign : Frame.signs(follows.get().side())) {
      for (long written : swing(follows.get())) {
        long column = frame.outward(sign, written + record.across());
        for (Section cell : grid(record)) {
          reach = Math.max(reach, Math.abs(column + (sign < 0 ? -1 : 1) * cell.across()));
        }
      }
    }
    return reach;
  }

  private List<Section> grid(TypeSpec.Drawn record) {
    return SectionLayout.grid(frame, record, frame.spec.sections().indexOf(record), frame.first);
  }

  /// A world height that nothing laid once the supports are placed is above: a leg, a guide over
  /// the spans, a section along one, or the end of a brace. Each guide is worked out once, from the
  /// highest of its base and the highest of its curve.
  long unlaidTop() {
    var peaks = new HashMap<Name, Long>();
    for (TypeSpec.Guide guide : frame.spec.guides()) {
      peaks.put(guide.name(), peak(guide));
    }
    long top = Long.MIN_VALUE;
    for (TypeSpec.Support support : frame.spec.supports()) {
      top = Math.max(top, legsTop(support, peaks));
    }
    long legs = top;
    for (TypeSpec.Guide guide : frame.spec.guides()) {
      if (guide.overSpan() && guide.part().isPresent()) {
        top = Math.max(top, requireNonNull(peaks.get(guide.name())));
      }
    }
    for (TypeSpec.Drawn record : frame.spec.sections()) {
      if (frame.spec.guide(record.follows()).filter(TypeSpec.Guide::overSpan).isPresent()) {
        long up = grid(record).stream().mapToLong(Section::toUp).max().orElse(0);
        top = Math.max(top, requireNonNull(peaks.get(record.follows())) + record.up() + up);
      }
    }
    for (TypeSpec.Bracing brace : frame.spec.braces()) {
      top = Math.max(top, peaks.getOrDefault(brace.from(), legs) + brace.fromUp());
      top = Math.max(top, peaks.getOrDefault(brace.to(), legs) + brace.toUp());
    }
    return top;
  }

  /// A world height that a guide is nowhere above, over any of its spans.
  private long peak(TypeSpec.Guide guide) {
    long base = Long.MIN_VALUE;
    for (int station = frame.first; station <= frame.last(); station++) {
      base =
          Math.max(
              base,
              guide.base() == TypeSpec.Base.FIRST ? frame.line(station) : deck.soffit(station));
    }
    // A share of a span is of at most the whole length, and the height over its base is highest at
    // the shortest span or the longest.
    long shape = GuideLayout.peak(guide, frame.length);
    if (guide.overSpan()) {
      shape = Math.max(shape, GuideLayout.peak(guide, 0));
    }
    return frame.world(base + shape);
  }

  /// The world height that no leg of a support is above.
  private long legsTop(TypeSpec.Support support, Map<Name, Long> peaks) {
    if (support.to().isPresent()) {
      // Where the guide does not run, a support is asked about under the deck, which is drawn.
      long rise = Ratio.of(support.rise()).plus(support.shareRise().times(frame.length)).halfUp();
      return requireNonNull(peaks.get(support.to().get())) + (support.hasRise() ? rise : 0);
    }
    long top = Long.MIN_VALUE;
    int sign = Frame.signs(support.side()).getFirst();
    for (int station = frame.first; station <= frame.last(); station++) {
      long under =
          SupportLayout.top(frame, support, sign, station, deck::soffit, List.of()).orElseThrow();
      top = Math.max(top, frame.world(under));
    }
    return top;
  }

  /// The world height of the lowest block of the deck at a line station, joining cells aside.
  long soffit(int station) {
    return frame.world(deck.soffit(station));
  }

  /// The world height of the lowest block of the deck, of the guides that are built, of the
  /// sections drawn along guides, of the braces between guides and of a carried deck in each
  /// column, by the column at height 0, the cells that join a climb among them. Supports, their
  /// braces, caps and abutments are not counted, and nor is what a guide over the spans holds. Of a
  /// carried deck, only the columns that the structure claims are here, and those of the stations
  /// where its abutments stand.
  Map<Position, Long> lowest() {
    if (lowest == null) {
      lowest = Collections.unmodifiableMap(hanging());
    }
    return lowest;
  }

  /// [#lowest] with a bridge's own deck drawn without its gaps, which is what says where the deck
  /// lies on the ground.
  Map<Position, Long> ungapped() {
    var ungapped = new HashMap<>(lowest());
    if (!frame.request.choices().gaps().isEmpty()) {
      for (int station = frame.first; station <= frame.last(); station++) {
        for (long across = frame.left; across <= frame.right; across++) {
          for (Position at : frame.walk.stretch(across, station)) {
            ungapped.merge(
                new Position(at.x(), 0, at.z()), frame.world(deck.soffit(station)), Math::min);
          }
        }
      }
    }
    return ungapped;
  }

  /// Whether a gap takes the deck away in the column of a block.
  boolean gapped(Position at) {
    return frame.gapped(at);
  }

  /// The bottom of the deck, the bridge's own or a carried one, in each of its columns.
  private void underDeck(Map<Position, Long> lowest) {
    if (!(frame.request.deck() instanceof TypeDeck.Carried(long width, long deep))) {
      TypeSpec.Ends ends = frame.spec.abutments();
      for (int station = frame.first; station <= frame.last(); station++) {
        // An abutment stands whole under a gap over its end, and needs its ground there as
        // without one.
        boolean abutted =
            station == frame.first && ends.atStart() || station == frame.last() && ends.atEnd();
        for (long across = frame.left; across <= frame.right; across++) {
          for (Position at : frame.walk.stretch(across, station)) {
            if (abutted || !frame.gapped(at)) {
              lowest.merge(
                  new Position(at.x(), 0, at.z()), frame.world(deck.soffit(station)), Math::min);
            }
          }
        }
      }
    } else {
      for (Position at : carried(width)) {
        lowest.put(new Position(at.x(), 0, at.z()), at.y() - deep + 1);
      }
      frame.underside.forEach((column, height) -> lowest.merge(column, height, Math::min));
      // On a bend an abutment stands in columns that are nearest to a station past the stretch, and
      // it needs their ground.
      for (int station : new int[] {frame.first, frame.last()}) {
        for (long across = frame.left; across <= frame.right; across++) {
          hangs(lowest, across, station, deck.soffit(station));
        }
      }
    }
  }

  private Map<Position, Long> hanging() {
    var lowest = new HashMap<Position, Long>();
    underDeck(lowest);
    for (long across : frame.columns.offsets()) {
      for (int station = frame.first; station <= frame.last(); station++) {
        List<Columns.Span> spans = frame.columns.at(across, station);
        if (!spans.isEmpty()) {
          Columns.Span low = spans.getFirst();
          for (Position at : built(across, station, low)) {
            lowest.merge(new Position(at.x(), 0, at.z()), frame.world(low.bottom()), Math::min);
          }
        }
      }
    }
    for (Position at : braced()) {
      lowest.merge(new Position(at.x(), 0, at.z()), at.y(), Math::min);
    }
    return lowest;
  }

  /// The world height of the highest block in each column of [#lowest], of the same things: the
  /// deck with its parapets, the guides that are built, sections, braces between guides and a
  /// carried deck.
  Map<Position, Long> highest() {
    Map<Position, Long> highest = new HashMap<>(lowest());
    for (long across : frame.columns.offsets()) {
      for (int station = frame.first; station <= frame.last(); station++) {
        Optional<Columns.Span> top = frame.columns.highest(across, station);
        if (top.isPresent()) {
          for (Position at : built(across, station, top.get())) {
            highest.merge(new Position(at.x(), 0, at.z()), frame.world(top.get().top()), Math::max);
          }
        }
      }
    }
    for (Position at : braced()) {
      highest.merge(new Position(at.x(), 0, at.z()), at.y(), Math::max);
    }
    if (frame.request.deck() instanceof TypeDeck.Carried(long width, _)) {
      for (Position at : carried(width)) {
        highest.merge(new Position(at.x(), 0, at.z()), at.y(), Math::max);
      }
    }
    return highest;
  }

  /// The blocks of the lines of the braces whose ends are both on guides.
  private List<Position> braced() {
    return new BraceLayout(frame, built, List.of())
        .betweenGuides().stream().flatMap(List::stream).toList();
  }

  /// The surface of the carried deck along the structure's stretch.
  private List<Position> carried(long width) {
    StructureLine line = frame.request.line();
    return CarriedDeck.surface(
        line.stations(), DeckLayout.band(frame, line, width), line.first(), line.last());
  }

  private void hangs(Map<Position, Long> lowest, long across, int station, long height) {
    for (Position at : frame.walk.stretch(across, station)) {
      lowest.merge(new Position(at.x(), 0, at.z()), frame.world(height), Math::min);
    }
  }

  /// The blocks of a cell that a run of it is built in: a deck's run has none in a gap.
  private List<Position> built(long across, int station, Columns.Span run) {
    List<Position> stretch = frame.walk.stretch(across, station);
    return run.rank() == PartClasses.DECK
        ? stretch.stream().filter(at -> !frame.gapped(at)).toList()
        : stretch;
  }

  /// The deck as a question takes it.
  Supports.Deck deck() {
    return frame.deck();
  }

  private Supports.Row row(int row, Map<Integer, Integer> moves) {
    TypeSpec.Support support = frame.spec.supports().get(row);
    List<Supports.Across> legs = SupportLayout.offsets(frame, support, _ -> 0);
    boolean footed = support.footing().isPresent();
    Optional<Supports.Cap> cap =
        support.cap().isPresent()
            ? Optional.of(
                new Supports.Cap(
                    new Supports.Across(
                        frame.left - support.capOut(), frame.right + support.capOut()),
                    support.capDeep(),
                    station -> frame.world(deck.soffit(station) - 1)))
            : Optional.empty();
    // Where no guide has points, the support's own move is taken from the middle stations.
    var same =
        new Supports.Row(
                legs,
                footed ? support.footingOut() : 0,
                footed ? support.footingDeep() : 0,
                Math.toIntExact(support.thick()),
                spacing(support),
                top(row, station -> moved(row, fromMiddle(support, station), moves)),
                cap,
                support.bearing(),
                support.down())
            .holding(SupportLayout.holds(frame, support, _ -> 0))
            .headed(SupportLayout.heads(support));
    if (support.to().isEmpty()
        || frame.spec.guides().stream().allMatch(guide -> guide.points().isEmpty())) {
      return same;
    }
    return new Supports.Row(
        same.legs(),
        same.footingOut(),
        same.footingDeep(),
        same.thick(),
        same.spacing(),
        same.top(),
        same.cap(),
        same.bearing(),
        same.down(),
        Optional.of(from -> standing(row, same, from, moves)),
        same.holds(),
        same.heads());
  }

  /// The row of the support of record `row` with its first station `from` stations from the start,
  /// its legs and their height where the guides are once it has moved there. A guide that points
  /// move can be somewhere else for one station more or less, so the move counts from the first
  /// station, as [Supports.Place#move] does.
  private Supports.Row standing(int row, Supports.Row same, int from, Map<Integer, Integer> moves) {
    TypeSpec.Support support = frame.spec.supports().get(row);
    int own = support.at() == null ? 0 : from - (int) SupportPlaces.fixed(support, frame.length);
    Map<Ratio, Integer> moved = moved(row, own, moves);
    int middle = Places.middle(from, same.thick(), frame.length);
    IntToLongFunction under = sign -> GuideLayout.under(frame, support, sign, middle, moved);
    return new Supports.Row(
            SupportLayout.offsets(frame, support, under),
            same.footingOut(),
            same.footingDeep(),
            same.thick(),
            same.spacing(),
            top(row, _ -> moved),
            same.cap(),
            same.bearing(),
            same.down())
        .holding(SupportLayout.holds(frame, support, under))
        .headed(same.heads());
  }

  private static Supports.Spacing spacing(TypeSpec.Support support) {
    Ratio at = support.at();
    if (at == null) {
      OptionalLong start =
          support.fixed() ? OptionalLong.of(support.start()) : OptionalLong.empty();
      return new Supports.Every(support.every(), support.least(), start);
    }
    var fraction = new Rational(at.num().longValueExact(), at.den().longValueExact());
    return new Supports.At(fraction, support.within());
  }

  /// The world height of the highest block of a support's legs when its middle is at a station. The
  /// legs of a support are level with each other, so one side speaks for all. A leg whose guide
  /// does not reach the station is left out by `TypeLayout`, and is asked here as if it stood under
  /// the deck.
  private IntToLongFunction top(int row, IntFunction<Map<Ratio, Integer>> moved) {
    TypeSpec.Support support = frame.spec.supports().get(row);
    return station ->
        SupportLayout.reached(
            frame, support, station, deck::soffit, held(row, moved.apply(station)));
  }

  /// The moves that the ends of guides have made when the support of record `row` has moved `own`
  /// stations: that one, and those of the others as `moves` knows them. Where two supports of one
  /// `at` move, the later record's move counts, as `SupportPlaces` has it.
  private Map<Ratio, Integer> moved(int row, int own, Map<Integer, Integer> moves) {
    var moved = new TreeMap<Ratio, Integer>();
    for (int i = 0; i < frame.spec.supports().size(); i++) {
      TypeSpec.Support support = frame.spec.supports().get(i);
      if (support.at() != null && support.to().isPresent()) {
        int move = i == row ? own : moves.getOrDefault(i, 0);
        if (move != 0) {
          moved.put(support.at(), move);
        }
      }
    }
    return moved;
  }

  /// How many stations the middle of a support with `at` is from where the type wants it when it is
  /// at a station of the line, 0 for a repeated support.
  private int fromMiddle(TypeSpec.Support support, int station) {
    if (support.at() == null) {
      return 0;
    }
    int from = (int) SupportPlaces.fixed(support, frame.length);
    return station
        - frame.first
        - Places.middle(from, Math.toIntExact(support.thick()), frame.length);
  }

  /// The runs of the guide that a support holds up, as they are once the built guides have moved
  /// with the supports.
  private List<GuideRun> held(int row, Map<Ratio, Integer> moved) {
    Optional<Name> to = frame.spec.supports().get(row).to();
    if (to.isEmpty()) {
      return List.of();
    }
    var held = new Held(to.get(), moved);
    return runs.computeIfAbsent(held, this::runs);
  }

  private List<GuideRun> runs(Held held) {
    var found = new ArrayList<GuideRun>();
    for (int i = 0; i < frame.spec.guides().size(); i++) {
      if (frame.spec.guides().get(i).name().equals(held.guide())) {
        found.addAll(guides.runs(i, held.moved()));
      }
    }
    return found;
  }
}
