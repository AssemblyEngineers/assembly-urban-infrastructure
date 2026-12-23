package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.lowering.Section;

/// The kit sections that a type draws along its guides.
final class SectionLayout {
  private final Frame frame;
  private final List<GuideRun> runs;
  private final GuideLayout.Clear clear;

  SectionLayout(Frame frame, List<GuideRun> runs, GuideLayout.Clear clear) {
    this.frame = frame;
    this.runs = runs;
    this.clear = clear;
  }

  void lay() {
    for (int i = 0; i < frame.spec.sections().size(); i++) {
      lay(i, frame.spec.sections().get(i));
    }
  }

  private void lay(int row, TypeSpec.Drawn record) {
    TypeSpec.Guide guide =
        frame
            .spec
            .guide(record.follows())
            .orElseThrow(() ->
                frame.stop(
                    "sections",
                    row,
                    "follows",
                    "it follows " + record.follows().text() + ", which is not a guide"));
    int rank = PartClasses.SECTION - row;
    boolean[] drawn = drawn(record);

    for (int sign : Frame.signs(guide.side())) {
      var shape = new Shape();
      // The at cell's column, and the grid as it is on the right and mirrored on the left.
      long at = frame.outward(sign, guide.across() + record.across());
      int mirror = sign < 0 ? -1 : 1;
      for (GuideRun run : runs) {
        if (run.spec() != guide || run.sign() != sign) {
          continue;
        }
        for (int s = run.from(); s <= run.to(); s++) {
          if (drawn[s - frame.first]) {
            long height = run.height(s) + record.up();
            List<Section> grid = frame.drawn(record.section(), s, rank, "sections", row, "section");
            add(shape, grid, at, mirror, s, height, row);
          }
        }
      }
      shape.join();
      shape.claim(frame.columns, rank, null, 0);
    }
  }

  private void add(
      Shape shape, List<Section> grid, long at, int mirror, int station, long height, int row) {
    for (Section cell : grid) {
      long across = at + mirror * cell.across();
      long bottom = height + cell.up();
      long top = height + cell.toUp();
      for (long h = bottom; h <= top; h++) {
        if (clear.at(across, station, h)) {
          throw frame.stop(
              "sections",
              row,
              "section",
              "it would take a cell of the clear space at station " + station);
        }
      }
      shape.add(across, station, bottom, top, cell.part());
    }
  }

  /// Which structure stations the record draws at.
  private boolean[] drawn(TypeSpec.Drawn record) {
    var drawn = new boolean[frame.length + 1];
    if (record.every() == 0) {
      java.util.Arrays.fill(drawn, true);
      return drawn;
    }
    long thick = record.thick();
    if (thick > frame.length + 1) {
      throw frame.stop(
          "sections",
          frame.spec.sections().indexOf(record),
          "long",
          "long is " + thick + ", more than the structure is long");
    }
    List<Long> places = new ArrayList<>(Places.even(frame.length, record.every(), thick));
    for (long from : places) {
      for (long k = from; k < from + thick; k++) {
        drawn[(int) k] = true;
      }
    }
    return drawn;
  }
}
