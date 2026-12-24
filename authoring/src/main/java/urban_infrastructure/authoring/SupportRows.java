package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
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
  private final long carriedDeep;

  private SupportRows(Frame frame) {
    this.frame = frame;
    this.deck = DeckLayout.of(frame);
    this.guides = new GuideLayout(frame, frame::line, deck::soffit, (_, _, _) -> false);
    this.carriedDeep = frame.request.deck() instanceof TypeDeck.Carried(_, long deep) ? deep : 0;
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

  /// The world height of the lowest block of the deck at a line station, joining cells aside.
  long soffit(int station) {
    return frame.world(deck.soffit(station));
  }

  /// The world height of the lowest block of the deck, of the guides that are built and of a
  /// carried deck in each column, by the column at height 0. Supports, caps and abutments are not
  /// counted.
  Map<Position, Long> lowest() {
    var lowest = new HashMap<Position, Long>();
    for (int station = frame.first; station <= frame.last(); station++) {
      for (long across = frame.left; across <= frame.right; across++) {
        hangs(lowest, across, station, deck.soffit(station));
      }
    }
    for (int i = 0; i < frame.spec.guides().size(); i++) {
      TypeSpec.Guide guide = frame.spec.guides().get(i);
      if (guide.part().isPresent()) {
        for (GuideRun run : guides.runs(i, Map.of())) {
          hanging(lowest, run, guide);
        }
      }
    }
    // A host's deck can be wider than the columns that the walk of its stations gives on a bend.
    frame.hostColumns.forEach((column, surface) ->
        lowest.merge(column, frame.world(surface) - carriedDeep + 1, Math::min));
    return lowest;
  }

  /// The world height of the highest block in each column of [#lowest], of the same things: the
  /// deck with its parapets, the guides that are built and a carried deck.
  Map<Position, Long> highest() {
    Map<Position, Long> highest = new HashMap<>(lowest());
    // Laying the deck claimed its cells, and nothing else is claimed here.
    for (long across : frame.columns.offsets()) {
      for (int station = frame.first; station <= frame.last(); station++) {
        Optional<Columns.Span> top = frame.columns.highest(across, station);
        if (top.isPresent()) {
          rises(highest, across, station, top.get().top());
        }
      }
    }
    for (int i = 0; i < frame.spec.guides().size(); i++) {
      TypeSpec.Guide guide = frame.spec.guides().get(i);
      if (guide.part().isPresent()) {
        for (GuideRun run : guides.runs(i, Map.of())) {
          for (long across : frame.across(run.sign(), guide.across(), guide.wide())) {
            for (int station = run.from(); station <= run.to(); station++) {
              rises(highest, across, station, run.height(station));
            }
          }
        }
      }
    }
    frame.hostColumns.forEach(
        (column, surface) -> highest.merge(column, frame.world(surface), Math::max));
    return highest;
  }

  private void hanging(Map<Position, Long> lowest, GuideRun run, TypeSpec.Guide guide) {
    for (long across : frame.across(run.sign(), guide.across(), guide.wide())) {
      for (int station = run.from(); station <= run.to(); station++) {
        hangs(lowest, across, station, run.height(station) - guide.deep() + 1);
      }
    }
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
