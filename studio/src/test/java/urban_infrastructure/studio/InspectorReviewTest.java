package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.assemblyengine.studio.api.Workspace;
import org.junit.jupiter.api.Test;
import urban_infrastructure.authoring.UnevenBridges;

/// Solves bridges over uneven ground and holds the Inspector's sentences, which are also those of
/// the marks, to what the review of each solve says of its supports.
final class InspectorReviewTest {
  /// One sentence of a review about a support, up to what follows it.
  private static final Pattern SUPPORT =
      Pattern.compile(
          "The (support|left leg|right leg) wanted at station .*?"
              + "(?=\\.(?: The | Checked: | Felled | [0-9])| *$)\\.");

  private static List<String> review(String summary) {
    return SUPPORT.matcher(summary).results().map(found -> found.group()).sorted().toList();
  }

  /// A sentence of the review with only what a solved file holds: it has no reason for a support on
  /// its cap that was moved, and no name or number of what was in the way.
  private static String known(String sentence) {
    return sentence
        .replaceFirst(": [^.]*\\. It rests on", ". It rests on")
        .replaceFirst(
            "within max_span, [0-9]+, of the type [a-z0-9_]+", "within the type’s max_span");
  }

  private static SolvedFacts facts(UnevenBridges.Solve solve) throws Exception {
    byte[] saved = SolvedFiles.saved(solve.solved());
    return SolvedFacts.of("arch", DrawingFile.read(saved).orElseThrow(), SolvedRecords.read(saved));
  }

  private static InspectorReport report(UnevenBridges.Solve solve) throws Exception {
    return InspectorReport.of(
        new InspectorReport.Subject(
            "bridge", Optional.empty(), true, Workspace.SolveState.CURRENT, facts(solve), null));
  }

  private static List<String> findings(InspectorReport report) {
    return report.findings().stream().map(InspectorReport.Finding::text).sorted().toList();
  }

  @Test
  void tellsASupportOnRockAsTheReviewDoes() throws Exception {
    var ridges = UnevenBridges.ridges();

    var onRock = report(ridges.get(0));
    assertEquals(
        List.of("The support wanted at station 26 rests on rock, which takes every leg."),
        findings(onRock));
    assertEquals(review(ridges.get(0).review()), findings(onRock));
    assertEquals("Supports at stations 14 and 26.", onRock.result().getFirst().text());
    // Its marks are drawn as of a support that stands.
    assertTrue(facts(ridges.get(0)).drawing().marks().stream().noneMatch(Drawing.Mark::skipped));

    var oneLeg = report(ridges.get(1));
    assertEquals(
        List.of("The left leg wanted at station 26 is left out: the ground takes it."),
        findings(oneLeg));
    assertEquals(review(ridges.get(1).review()), findings(oneLeg));
    assertEquals("Supports at stations 14 and 26.", oneLeg.result().getFirst().text());

    // The solved file does not say why a support on its cap was moved.
    var moved = report(ridges.get(2));
    assertEquals(
        List.of(
            "The support wanted at station 26 stands at station 24. It rests on rock, which takes"
                + " every leg."),
        findings(moved));
    assertEquals(
        List.of(
            "The support wanted at station 26 stands at station 24: a keep box is in the way. It"
                + " rests on rock, which takes every leg."),
        review(ridges.get(2).review()));
    assertEquals("Supports at stations 14 and 24.", moved.result().getFirst().text());
  }

  @Test
  void movesTheMarksOfASupportToWhereItsCapStands() throws Exception {
    var ridges = UnevenBridges.ridges();
    var wanted = facts(ridges.get(0)).drawing().marks().stream().filter(m -> m.planned() == 26);
    var moved = facts(ridges.get(2)).drawing().marks().stream().filter(m -> m.planned() == 26);

    // The line is straight along x, so two stations back is two columns back.
    assertEquals(
        wanted.map(mark -> List.of(mark.x() - 2, mark.z())).toList(),
        moved.map(mark -> List.of(mark.x(), mark.z())).toList());
  }

  @Test
  void tellsEachOfTwoSupportsFromItsOwnCap() throws Exception {
    var solve = UnevenBridges.twoCaps();

    assertEquals(
        List.of(
            "The support wanted at station 14 rests on rock, which takes every leg.",
            "The support wanted at station 26 rests on rock, which takes every leg."),
        findings(report(solve)));
    assertEquals(review(solve.review()), findings(report(solve)));
  }

  @Test
  void tellsASupportAtTheMiddleOfAnOddLengthWhereItStands() throws Exception {
    for (UnevenBridges.Solve solve : UnevenBridges.oddMiddles()) {
      var said = review(solve.review());

      assertTrue(
          said.stream().anyMatch(sentence -> sentence.contains("rests on rock")), said::toString);
      assertEquals(said, findings(report(solve)), solve.name());
      assertTrue(facts(solve).drawing().marks().stream().noneMatch(Drawing.Mark::moved));
    }

    // One that did move from there, either way, is still told as moved.
    var stations = new ArrayList<String>();
    for (UnevenBridges.Solve solve : UnevenBridges.movedFromAnOddMiddle()) {
      var said = review(solve.review()).stream().map(InspectorReviewTest::known).toList();
      assertEquals(said, findings(report(solve)), solve.name());
      stations.addAll(said);
    }
    assertEquals(
        List.of(
            "The support wanted at station 11 stands at station 12. It rests on rock, which takes"
                + " every leg.",
            "The support wanted at station 11 stands at station 10. It rests on rock, which takes"
                + " every leg."),
        stations);
  }

  @Test
  void saysWhereASupportFromAStartWasMovedToAsTheReviewDoes() throws Exception {
    var told = new ArrayList<String>();
    for (UnevenBridges.Solve solve : UnevenBridges.fromAStart()) {
      var said = review(solve.review()).stream().map(InspectorReviewTest::known).toList();

      assertEquals(said, findings(report(solve)), solve.name());
      told.addAll(said);
    }

    assertEquals(
        List.of(
            "The support wanted at station 18 stands at station 20: a keep box is in the way.",
            "The support wanted at station 29 rests on rock, which takes every leg.",
            "The support wanted at station 29 stands at station 28. It rests on rock, which takes"
                + " every leg."),
        told);
  }

  @Test
  void tellsASupportOnItsCapAtTheLastStationAsTheReviewDoes() throws Exception {
    for (UnevenBridges.Solve solve : UnevenBridges.atTheLastStation()) {
      var said = review(solve.review());

      assertEquals(
          List.of("The support wanted at station 48 rests on rock, which takes every leg."),
          said,
          solve.name());
      assertEquals(said, findings(report(solve)), solve.name());
      assertTrue(facts(solve).drawing().marks().stream().noneMatch(Drawing.Mark::skipped));
    }
  }

  @Test
  void tellsTwoSupportsWantedAtOneStationWhereEachStands() throws Exception {
    var solve = UnevenBridges.twoAtOneStation();

    var said = review(solve.review());
    assertTrue(
        said.containsAll(
            List.of(
                "The support wanted at station 31 stands at station 29: a keep box is in the way.",
                "The support wanted at station 31 stands at station 30: a keep box is in the way.")),
        said::toString);
    assertEquals(said, findings(report(solve)));
  }

  @Test
  void saysOfEveryTypeOverUnevenGroundWhatTheReviewSays() throws Exception {
    var solves = UnevenBridges.everyType();
    var told = new ArrayList<String>();
    for (UnevenBridges.Solve solve : solves) {
      var report = report(solve);
      var said = review(solve.review()).stream().map(InspectorReviewTest::known).sorted().toList();

      assertEquals(said, findings(report), solve.name() + ": " + solve.review());
      told.addAll(said);
    }
    // The grounds are to keep reaching each way that a support can fare.
    for (String way :
        List.of(
            "rests on rock",
            "The left leg",
            "The right leg",
            "is left out",
            "no cap rests on rock",
            "a keep box is in the way")) {
      assertTrue(told.stream().anyMatch(sentence -> sentence.contains(way)), way);
    }
  }
}
