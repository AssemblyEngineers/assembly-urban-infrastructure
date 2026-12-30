package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Function;
import org.assemblyengine.extension.api.space.Position;

/// Places the supports of a bridge, as many times as it takes for each to be judged where it is
/// built. A support that moves takes the ends of guides with it, and a guide that changes across
/// then holds other supports somewhere else. Where no move does that, one answer is enough.
final class SupportRounds {
  /// The most times that the supports are placed.
  static final int MOST = 8;

  /// What the last answer came to.
  ///
  /// @param question what it answered
  /// @param stops why the bridge stops, none when `answer` is to be built
  /// @param widest as [SupportPlacement#widest] gives it
  record Outcome(
      Supports.Question question,
      Supports.Answer answer,
      List<SupportPlacement.Stopping> stops,
      OptionalLong widest,
      List<Position> taken,
      Set<Position> unnamed,
      Set<Position> passedOver) {}

  private SupportRounds() {}

  /// Asks for places, first with nothing moved and then with the moves of the answer before, until
  /// they are the moves that were asked with. After [#MOST] answers a question that was refused
  /// stops as it was, and one that was not stops at the first support that still moved.
  ///
  /// @param question the question to ask where each support with `at` has moved so far, by row
  /// @param felt what of those moves changes what is asked, as [SupportRows#felt] gives it
  static Outcome place(
      Function<Map<Integer, Integer>, Supports.Question> question,
      Function<Map<Integer, Integer>, Map<Ratio, Integer>> felt) {
    return place(question, felt, SupportPlacement.Underground.UNKNOWN);
  }

  /// The same for a bridge, which knows what lets something buried below it be.
  static Outcome place(
      Function<Map<Integer, Integer>, Supports.Question> question,
      Function<Map<Integer, Integer>, Map<Ratio, Integer>> felt,
      SupportPlacement.Underground underground) {
    return place(question, felt, underground, false);
  }

  /// A trial keeps the current question even when the walk cannot lay a leg. The full solve
  /// propagates the original refusal with its source.
  static Outcome place(
      Function<Map<Integer, Integer>, Supports.Question> question,
      Function<Map<Integer, Integer>, Map<Ratio, Integer>> felt,
      SupportPlacement.Underground underground,
      boolean trial) {
    Map<Integer, Integer> known = Map.of();
    for (int round = 1; ; round++) {
      Supports.Question asked = question.apply(known);
      var placement = new SupportPlacement(asked, underground);
      Supports.Answer answer;
      try {
        answer = placement.answer();
      } catch (Refusal refusal) {
        if (!trial) {
          throw refusal;
        }
        var stop = refusal.stopped().stops().getFirst();
        int station = asked.first() + SupportPlacement.station(asked, stop.box().min());
        return refused(
            asked, new Supports.Rejection(stop.reason(), stop.box(), station, Optional.empty()));
      }
      Map<Integer, Integer> found = placement.moves();
      boolean settled = felt.apply(found).equals(felt.apply(known));
      if (!settled && round < MOST) {
        known = found;
        continue;
      }
      List<SupportPlacement.Stopping> stops = placement.stops();
      if (!settled && stops.isEmpty()) {
        stops = List.of(placement.unsettled(moving(asked, known, found)));
      }
      return new Outcome(
          asked,
          answer,
          stops,
          placement.widest(),
          placement.taken(),
          placement.unnamed(),
          placement.passedOver());
    }
  }

  /// A stop before the placement can give its own answer.
  static Outcome refused(Supports.Question question, Supports.Rejection rejection) {
    return unplaced(question, new Supports.Answer.Refused(List.of(rejection)));
  }

  /// A trial can also stop before placing any support because it cannot see an element.
  static Outcome unplaced(Supports.Question question, Supports.Answer answer) {
    return new Outcome(
        question, answer, List.of(), OptionalLong.empty(), List.of(), Set.of(), Set.of());
  }

  /// The first row whose support did not stay where it was taken to be.
  private static int moving(
      Supports.Question asked, Map<Integer, Integer> known, Map<Integer, Integer> found) {
    for (int row = 0; row < asked.rows().size(); row++) {
      if (!found.getOrDefault(row, 0).equals(known.getOrDefault(row, 0))) {
        return row;
      }
    }
    throw new IllegalStateException("no support moved between two answers that differ");
  }
}
