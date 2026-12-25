package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.studio.api.Workspace;
import org.junit.jupiter.api.Test;

/// The sentences of the Inspector for legs that fared apart and alike, and for a solve that can't
/// be used.
final class InspectorReportTest {
  private static Drawing.Mark mark(int station, int planned, int z, int side, int outcome) {
    String reason = outcome == 0 ? "" : "no_bearing";
    return new Drawing.Mark(station, planned, station, z, side, outcome, reason, 50, 63);
  }

  private static InspectorReport report(Workspace.SolveState state, Drawing.Mark... marks) {
    var drawing = new Drawing(0, List.of(), Map.of(), List.of(marks), List.of(), List.of());
    var records = new SolvedRecords(Optional.empty(), Optional.empty());
    var facts = new SolvedFacts("arch", drawing, records);
    return InspectorReport.of(
        new InspectorReport.Subject("bridge", Optional.empty(), state, facts, null));
  }

  private static List<String> sentences(InspectorReport report) {
    return report.findings().stream().map(InspectorReport.Finding::text).toList();
  }

  @Test
  void tellsBothLegsOfASupportInOneSentenceWhereTheyFaredAlike() {
    var report =
        report(
            Workspace.SolveState.CURRENT,
            mark(12, 16, -3, Drawing.Mark.LEFT, Drawing.Mark.MOVED),
            mark(12, 16, 3, Drawing.Mark.RIGHT, Drawing.Mark.MOVED));

    assertEquals(
        List.of("Support moved from station 16 to station 12: nothing under a support bears it."),
        sentences(report));
    assertEquals(List.of("A support at station 12."), report.result());
    // Between the two legs.
    assertEquals(0.5, report.findings().getFirst().place().orElseThrow().point().z());
  }

  @Test
  void namesTheLegThatFaredAlone() {
    var report =
        report(
            Workspace.SolveState.CURRENT,
            mark(12, 16, -3, Drawing.Mark.LEFT, Drawing.Mark.MOVED),
            mark(16, 16, 3, Drawing.Mark.RIGHT, 0));

    assertEquals(
        List.of("Left leg moved from station 16 to station 12: nothing under a support bears it."),
        sentences(report));
    assertEquals(List.of("Supports at stations 12 and 16."), report.result());
  }

  @Test
  void saysThatNoSupportStands() {
    var report = report(Workspace.SolveState.CURRENT, mark(9, 9, 0, 0, Drawing.Mark.SKIPPED));

    assertEquals(List.of("No support stands."), report.result());
  }

  @Test
  void saysThatASavedSolveCannotBeUsed() {
    assertEquals(
        Optional.of("The saved solve can’t be used."),
        report(Workspace.SolveState.INVALID).changed());
    assertEquals(Optional.empty(), report(Workspace.SolveState.CURRENT).changed());
  }
}
