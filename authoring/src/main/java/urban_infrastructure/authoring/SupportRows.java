package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.IntToLongFunction;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.space.Position;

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

  /// The answer of [#lowest], which walks every station, once it is asked.
  private Map<Position, Long> lowest;

  private SupportRows(Frame frame) {
    this.frame = frame;
    this.deck = DeckLayout.of(frame);
    this.guides = new GuideLayout(frame, frame::line, deck::soffit, (_, _, _) -> false);
    // The built guides join the deck in the frame's columns, with the cells that join a climb. A
    // guide over the spans is not known before the supports are.
    guides.claimBuilt();
  }

  /// Lays the deck of a request, which the rows are measured from.
  ///
  /// @throws Refusal when the deck cannot be drawn, as `TypeLayout` throws it
  static SupportRows of(StructureType type, TypeRequest request) {
    return new SupportRows(new Frame(type.spec(), request));
  }

  List<Supports.Row> rows() {
    return frame.spec.supports().stream().map(this::row).toList();
  }

  /// The offset of the leftmost column of the deck, 0 or below.
  long left() {
    return frame.left;
  }

  /// The offset of the rightmost column of the deck, 0 or above.
  long right() {
    return frame.right;
  }

  /// How far from the line, in blocks across it, the deck, a built guide, a leg with its footing or
  /// a cap reaches.
  long reach() {
    long reach = Math.max(-frame.left, frame.right);
    for (TypeSpec.Guide guide : frame.spec.guides()) {
      if (guide.part().isPresent()) {
        for (int sign : Frame.signs(guide.side())) {
          for (long across : frame.across(sign, guide.across(), guide.wide())) {
            reach = Math.max(reach, Math.abs(across));
          }
        }
      }
    }
    for (Supports.Row row : rows()) {
      for (Supports.Across leg : row.legs()) {
        reach = Math.max(reach, Math.max(-leg.from(), leg.to()) + row.footingOut());
      }
      if (row.cap().isPresent()) {
        Supports.Across cap = row.cap().get().columns();
        reach = Math.max(reach, Math.max(-cap.from(), cap.to()));
      }
    }
    return reach;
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

  /// The world height of the lowest block of the deck at a line station, joining cells aside.
  long soffit(int station) {
    return frame.world(deck.soffit(station));
  }

  /// The world height of the lowest block of the deck, of the guides that are built and of a
  /// carried deck in each column, by the column at height 0, the cells that join a climb among
  /// them. Supports, caps and abutments are not counted. Of a carried deck, only the columns that
  /// the structure claims are here, and those of the stations where its abutments stand.
  Map<Position, Long> lowest() {
    if (lowest == null) {
      lowest = Collections.unmodifiableMap(hanging());
    }
    return lowest;
  }

  private Map<Position, Long> hanging() {
    var lowest = new HashMap<Position, Long>();
    if (!(frame.request.deck() instanceof TypeDeck.Carried(long width, long deep))) {
      for (int station = frame.first; station <= frame.last(); station++) {
        for (long across = frame.left; across <= frame.right; across++) {
          hangs(lowest, across, station, deck.soffit(station));
        }
      }
    } else {
      for (Position at : carried(width)) {
        lowest.put(new Position(at.x(), 0, at.z()), at.y() - deep + 1);
      }
      // On a bend an abutment stands in columns that are nearest to a station past the stretch, and
      // it needs their ground.
      for (int station : new int[] {frame.first, frame.last()}) {
        for (long across = frame.left; across <= frame.right; across++) {
          hangs(lowest, across, station, deck.soffit(station));
        }
      }
    }
    for (long across : frame.columns.offsets()) {
      for (int station = frame.first; station <= frame.last(); station++) {
        List<Columns.Span> spans = frame.columns.at(across, station);
        if (!spans.isEmpty()) {
          hangs(lowest, across, station, spans.getFirst().bottom());
        }
      }
    }
    return lowest;
  }

  /// The world height of the highest block in each column of [#lowest], of the same things: the
  /// deck with its parapets, the guides that are built and a carried deck.
  Map<Position, Long> highest() {
    Map<Position, Long> highest = new HashMap<>(lowest());
    for (long across : frame.columns.offsets()) {
      for (int station = frame.first; station <= frame.last(); station++) {
        Optional<Columns.Span> top = frame.columns.highest(across, station);
        if (top.isPresent()) {
          rises(highest, across, station, top.get().top());
        }
      }
    }
    if (frame.request.deck() instanceof TypeDeck.Carried(long width, _)) {
      for (Position at : carried(width)) {
        highest.merge(new Position(at.x(), 0, at.z()), at.y(), Math::max);
      }
    }
    return highest;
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

  private void rises(Map<Position, Long> highest, long across, int station, long height) {
    for (Position at : frame.walk.stretch(across, station)) {
      highest.merge(new Position(at.x(), 0, at.z()), frame.world(height), Math::max);
    }
  }

  private Supports.Row row(TypeSpec.Support support) {
    var legs = new ArrayList<Supports.Across>();
    for (int sign : Frame.signs(support.side())) {
      List<Long> columns = frame.across(sign, support.across(), support.wide());
      legs.add(new Supports.Across(columns.getFirst(), columns.getLast()));
    }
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
    return new Supports.Row(
        legs,
        footed ? support.footingOut() : 0,
        footed ? support.footingDeep() : 0,
        Math.toIntExact(support.thick()),
        spacing(support),
        top(support),
        cap);
  }

  private static Supports.Spacing spacing(TypeSpec.Support support) {
    Ratio at = support.at();
    if (at == null) {
      return new Supports.Every(support.every(), support.least());
    }
    var fraction = new Rational(at.num().longValueExact(), at.den().longValueExact());
    return new Supports.At(fraction, support.within());
  }

  /// The world height of the highest block of a support's legs when its middle is at a station. The
  /// legs of a support are level with each other, so one side speaks for all. A leg whose guide
  /// does not reach the station is left out by `TypeLayout`, and is asked here as if it stood under
  /// the deck.
  private IntToLongFunction top(TypeSpec.Support support) {
    int sign = Frame.signs(support.side()).getFirst();
    return station -> {
      OptionalLong top =
          SupportLayout.top(frame, support, sign, station, deck::soffit, held(support, station));
      return frame.world(top.orElse(deck.soffit(station) - 1));
    };
  }

  /// The runs of the guide that a support holds up, as they are once the built guides have moved
  /// with the support to this station. Another support's move is not known here. It changes no
  /// height at the end of a guide, which is where a support at 0 or 1 stands.
  private List<GuideRun> held(TypeSpec.Support support, int station) {
    if (support.to().isEmpty()) {
      return List.of();
    }
    Map<Ratio, Integer> moved = Map.of();
    if (support.at() != null) {
      int thick = Math.toIntExact(support.thick());
      int from = (int) Places.block(support.at().times(frame.length), frame.length, thick);
      int wanted = frame.first + Places.middle(from, thick, frame.length);
      moved = Map.of(support.at(), station - wanted);
    }
    var runs = new ArrayList<GuideRun>();
    for (int i = 0; i < frame.spec.guides().size(); i++) {
      if (frame.spec.guides().get(i).name().equals(support.to().get())) {
        runs.addAll(guides.runs(i, moved));
      }
    }
    return runs;
  }
}
