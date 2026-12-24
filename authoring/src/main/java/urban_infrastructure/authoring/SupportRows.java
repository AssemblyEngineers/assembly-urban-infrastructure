package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.IntToLongFunction;
import org.assemblyengine.extension.api.Rational;

/// The rows that a bridge type's `supports` ask [Supports] for, one for each record in the type's
/// order, with every leg and cap where [TypeLayout] lays it.
///
/// ```java
/// List<Supports.Row> rows = SupportRows.of(type, request);
/// ```
///
/// The request gives the line, the kit and the deck that the bridge builds or carries. Its ground
/// is not read. The structure's `span` is not applied here: it goes in the question.
final class SupportRows {
  private final Frame frame;
  private final DeckLayout deck;
  private final GuideLayout guides;

  private SupportRows(Frame frame) {
    this.frame = frame;
    this.deck = DeckLayout.of(frame);
    this.guides = new GuideLayout(frame, frame::line, deck::soffit, (_, _, _) -> false);
  }

  /// The rows of a type.
  ///
  /// @throws Refusal when the deck cannot be drawn, as `TypeLayout` throws it
  static List<Supports.Row> of(StructureType type, TypeRequest request) {
    var rows = new SupportRows(new Frame(type.spec(), request));
    return type.spec().supports().stream().map(rows::row).toList();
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
