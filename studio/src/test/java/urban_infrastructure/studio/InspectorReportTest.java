package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.studio.api.Workspace;
import org.junit.jupiter.api.Test;

/// The sentences of the Inspector for legs that fared apart and alike, for fixtures on two sides,
/// for what a bridge carries and for a solve that can't be used.
final class InspectorReportTest {
  /// One leg of a support, as both a solved file's record and its mark have it.
  private record Leg(int planned, int station, int side, int outcome) {
    String reason() {
      return outcome == 0 ? "" : "no_bearing";
    }

    Drawing.Mark mark() {
      int z = side == Drawing.Mark.LEFT ? -3 : 3;
      return new Drawing.Mark(station, planned, station, z, side, outcome, reason(), 50, 63);
    }

    SolvedRecords.Support record() {
      boolean stands = outcome != SolvedRecords.LEFT_OUT;
      return new SolvedRecords.Support(
          0, planned, side, outcome, reason(), stands ? station : 0, stands ? 2 : 0);
    }
  }

  private static InspectorReport report(Workspace.SolveState state, Leg... legs) {
    var marks = List.of(legs).stream().map(Leg::mark).toList();
    var drawing = new Drawing(0, List.of(), Map.of(), marks, List.of(), List.of());
    var line =
        new SolvedRecords.Line(
            0, 40, List.of(legs).stream().map(Leg::record).toList(), List.of(), List.of());
    var records = new SolvedRecords(Optional.empty(), Optional.of(line));
    return of("bridge", Optional.empty(), state, SolvedFacts.of("arch", drawing, records));
  }

  private static InspectorReport of(
      String kind, Optional<String> carries, Workspace.SolveState state, SolvedFacts facts) {
    return InspectorReport.of(new InspectorReport.Subject(kind, carries, true, state, facts, null));
  }

  private static List<String> sentences(List<InspectorReport.Finding> findings) {
    return findings.stream().map(InspectorReport.Finding::text).toList();
  }

  @Test
  void tellsWhetherALockHasGatesOfItsOwn() {
    var open =
        InspectorReport.of(
            new InspectorReport.Subject(
                "lock",
                Optional.empty(),
                true,
                Workspace.SolveState.CURRENT,
                null,
                null,
                Optional.of("none")));
    var solid = of("lock", Optional.empty(), Workspace.SolveState.CURRENT, null);

    assertEquals(
        List.of(
            "The lock has no gates of its own. The upper water runs toward the lower unless parts"
                + " in its gate slots close them."),
        sentences(open.findings()));
    assertEquals(List.of("A solid gate at each end."), sentences(solid.result()));
  }

  @Test
  void tellsBothLegsOfASupportInOneSentenceWhereTheyFaredAlike() {
    var report =
        report(
            Workspace.SolveState.CURRENT,
            new Leg(16, 12, Drawing.Mark.LEFT, Drawing.Mark.MOVED),
            new Leg(16, 12, Drawing.Mark.RIGHT, Drawing.Mark.MOVED));

    assertEquals(
        List.of(
            "The support wanted at station 16 stands at station 12: nothing under a support bears"
                + " it."),
        sentences(report.findings()));
    assertEquals(List.of("A support at station 12."), sentences(report.result()));
    // Between the two legs.
    assertEquals(0.5, report.findings().getFirst().place().orElseThrow().point().z());
  }

  @Test
  void namesTheLegThatFaredAlone() {
    var left =
        report(
            Workspace.SolveState.CURRENT,
            new Leg(16, 12, Drawing.Mark.LEFT, Drawing.Mark.MOVED),
            new Leg(16, 16, Drawing.Mark.RIGHT, 0));
    var right =
        report(
            Workspace.SolveState.CURRENT,
            new Leg(16, 16, Drawing.Mark.LEFT, 0),
            new Leg(16, 12, Drawing.Mark.RIGHT, Drawing.Mark.MOVED));

    assertEquals(
        List.of(
            "The left leg wanted at station 16 stands at station 12: nothing under a support bears"
                + " it."),
        sentences(left.findings()));
    assertEquals(
        List.of(
            "The right leg wanted at station 16 stands at station 12: nothing under a support bears"
                + " it."),
        sentences(right.findings()));
    assertEquals(List.of("Supports at stations 12 and 16."), sentences(left.result()));
  }

  @Test
  void saysNothingOfSupportsForAKindThatHasNone() {
    var drawing = new Drawing(0, List.of(), Map.of(), List.of(), List.of(), List.of());
    var records = new SolvedRecords(Optional.empty(), Optional.empty());
    SolvedFacts facts = SolvedFacts.of("arch", drawing, records);

    for (String kind : List.of("tunnel", "conduit", "wall", "culvert")) {
      var report = of(kind, Optional.empty(), Workspace.SolveState.CURRENT, facts);

      assertEquals(List.of(), sentences(report.result()), kind);
    }
  }

  @Test
  void saysThatNoSupportStands() {
    var report = report(Workspace.SolveState.CURRENT, new Leg(9, 9, 0, Drawing.Mark.SKIPPED));

    assertEquals(List.of("No support stands."), sentences(report.result()));
  }

  /// A support that stands on stations 14 and 15, and one wanted at 26 whose legs the ground takes,
  /// on a line with the given stretches of their cap.
  private static List<String> besideASupportThatStands(SolvedRecords.Cap... caps) {
    var marks =
        List.of(
            new Drawing.Mark(14, 14, 14, 0, 0, 0, "", 50, 63),
            new Drawing.Mark(26, 26, 26, 0, 0, Drawing.Mark.SKIPPED, "on_ground", 0, 0));
    var drawing = new Drawing(0, List.of(), Map.of(), marks, List.of(), List.of());
    var supports =
        List.of(
            new SolvedRecords.Support(0, 14, 0, SolvedRecords.STANDS, "", 14, 2),
            new SolvedRecords.Support(0, 26, 0, SolvedRecords.LEFT_OUT, "on_ground", 0, 0));
    var line = new SolvedRecords.Line(0, 40, supports, List.of(caps), List.of());
    var facts =
        SolvedFacts.of("arch", drawing, new SolvedRecords(Optional.empty(), Optional.of(line)));
    return sentences(
        of("bridge", Optional.empty(), Workspace.SolveState.CURRENT, facts).findings());
  }

  @Test
  void givesASupportWithNoCapOfItsOwnNoneThatAStandingSupportIsUnder() {
    assertEquals(
        List.of("The support wanted at station 26 is left out: the ground takes every leg."),
        besideASupportThatStands(new SolvedRecords.Cap(0, 14, 15)));
  }

  @Test
  void tellsOfACapThatRunsOnFromTheCapOfAStandingSupport() {
    assertEquals(
        List.of(
            "The support wanted at station 26 stands at station 16. It rests on rock, which takes"
                + " every leg."),
        besideASupportThatStands(new SolvedRecords.Cap(0, 14, 17)));
  }

  @Test
  void foldsAwayTheStationsOfManySupports() {
    var legs = new ArrayList<Leg>();
    for (int station = 1; station <= 14; station++) {
      legs.add(new Leg(station, station, 0, 0));
    }

    var standing = report(Workspace.SolveState.CURRENT, legs.toArray(Leg[]::new)).result();

    assertEquals(
        List.of("Supports at stations 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12 and 2 more."),
        sentences(standing));
    assertEquals(
        "Supports at stations 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13 and 14.",
        standing.getFirst().whole());
  }

  @Test
  void listsEachStationOfFixturesOnceAndNamesTheSideThatFaredAlone() {
    var records =
        List.of(
            place(8, Drawing.Mark.LEFT, ""),
            place(8, Drawing.Mark.RIGHT, ""),
            place(16, Drawing.Mark.LEFT, "keep_box"),
            place(16, Drawing.Mark.RIGHT, "keep_box"),
            place(24, Drawing.Mark.LEFT, "keep_box"),
            place(24, Drawing.Mark.RIGHT, ""),
            place(32, Drawing.Mark.LEFT, "in_water"),
            place(32, Drawing.Mark.RIGHT, "keep_box"),
            // A station with one side, which needs no naming.
            place(40, Drawing.Mark.RIGHT, "in_water"));
    var line = new SolvedRecords.Line(0, 40, records, List.of(), List.of());
    var facts =
        SolvedFacts.of("lamps", null, new SolvedRecords(Optional.empty(), Optional.of(line)));

    var report = of("fixtures", Optional.empty(), Workspace.SolveState.CURRENT, facts);

    assertEquals(
        List.of(
            "Places left out at stations 16, 24 on the left and 32 on the right: it would lie in a"
                + " keep box.",
            "Places left out at stations 32 on the left and 40: it would stand in water, or on"
                + " it."),
        sentences(report.findings()));
  }

  @Test
  void saysThatAPlaceOfFixturesHasNoRoadOnTheSidesThatItsPartFaces() {
    var records =
        List.of(place(8, Drawing.Mark.LEFT, "no_roadway_there"), place(8, Drawing.Mark.RIGHT, ""));
    var line = new SolvedRecords.Line(0, 40, records, List.of(), List.of());
    var facts =
        SolvedFacts.of("lamps", null, new SolvedRecords(Optional.empty(), Optional.of(line)));

    var report = of("fixtures", Optional.empty(), Workspace.SolveState.CURRENT, facts);

    assertEquals(
        List.of(
            "Place left out at station 8 on the left: there is no road on each side that it"
                + " faces."),
        sentences(report.findings()));
  }

  private static SolvedRecords.Support place(int station, int side, String reason) {
    int outcome = reason.isEmpty() ? SolvedRecords.STANDS : SolvedRecords.LEFT_OUT;
    return new SolvedRecords.Support(
        0, station, side, outcome, reason, station, reason.isEmpty() ? 1 : 0);
  }

  @Test
  void tellsTheStationsOfWhatItCarriesOnlyWhileTheSolveIsOfTheDesignAsItIs() {
    var line = new SolvedRecords.Line(4, 34, List.of(), List.of(), List.of());
    var facts =
        SolvedFacts.of("arch", null, new SolvedRecords(Optional.empty(), Optional.of(line)));
    var road = Optional.of("road");

    assertEquals(
        List.of("Carries road from station 4 to station 34."),
        sentences(of("bridge", road, Workspace.SolveState.CURRENT, facts).result()));
    assertEquals(
        List.of("Carries road."),
        sentences(of("bridge", road, Workspace.SolveState.STALE, facts).result()));
  }

  @Test
  void saysWhichDamAWeirIsTheSpillwayOf() {
    var between = of("weir", Optional.empty(), Workspace.SolveState.CURRENT, null);
    var dammed =
        InspectorReport.of(
            new InspectorReport.Subject(
                "weir",
                Optional.empty(),
                true,
                Workspace.SolveState.CURRENT,
                null,
                null,
                Optional.empty(),
                Optional.of("dyke")));

    assertEquals(List.of("Water falls from one water to the next."), sentences(between.result()));
    assertEquals(
        List.of("The spillway of dyke. Apply the two together."), sentences(dammed.result()));
  }

  @Test
  void saysThatASavedSolveCannotBeUsed() {
    assertEquals(
        Optional.of("The saved solve can’t be used."),
        report(Workspace.SolveState.INVALID).changed());
    assertEquals(Optional.empty(), report(Workspace.SolveState.CURRENT).changed());
  }
}
