package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import urban_infrastructure.words.ReasonWords;

/// Every reason that a solve can give has words, so that nobody is shown a token.
final class ReasonWordsTest {
  /// The reasons of a support that no list of the judge holds.
  private static final List<String> OTHER_REASONS =
      List.of("unnamed", "spacing", "max_span", "no_guide", "long", "uncaptured", "joint");

  @Test
  void hasWordsForEveryReasonOfASupport() {
    Stream.of(SupportJudge.BARS, SupportJudge.FAULTS, OTHER_REASONS)
        .flatMap(List::stream)
        .forEach(reason -> assertNotEquals(reason, ReasonWords.support(reason), reason));
  }

  @Test
  void hasWordsForEveryReasonOfAPlaceOfFixtures() {
    for (FixtureSkip skip : FixtureSkip.values()) {
      assertNotEquals(skip.token(), ReasonWords.place(skip.token()), skip.token());
    }
  }

  /// `docs/formats.md` asks that a reason of a later solver is shown as it is.
  @Test
  void tellsAReasonWithoutWordsAsItIs() {
    assertEquals("later_reason", ReasonWords.support("later_reason"));
    assertEquals("later_reason", ReasonWords.place("later_reason"));
  }
}
