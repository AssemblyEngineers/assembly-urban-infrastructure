package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;

/// What the records of `sections` draw along the guides of a type: kit sections and single blocks.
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
            List<Section> grid = grid(frame, record, row, s);
            add(shape, grid, at, mirror, s, height, row);
          }
        }
      }
      // A single block is one block at each station, so only a drawn section has climbs to join.
      if (record.section().isPresent()) {
        shape.join();
      }
      shape.claim(frame.columns, rank, null, 0);
    }
  }

  /// What a record draws at a station, from its `at` cell: the section of the kit it names, or one
  /// block of the role it names, which is a fixture as a light is.
  ///
  /// @param row the record's place in `sections`, which ranks its cells
  static List<Section> grid(Frame frame, TypeSpec.Drawn record, int row, int station) {
    int rank = PartClasses.SECTION - row;
    if (record.section().isPresent()) {
      return frame.drawn(record.section().get(), station, rank, "sections", row, "section");
    }
    BlockState block = frame.role(record.part().orElseThrow(), "sections", row, "part");
    return List.of(new Section(0, 0, frame.part(PartClasses.Kind.FIXTURE, rank, block)));
  }

  private void add(
      Shape shape, List<Section> grid, long at, int mirror, int station, long height, int row) {
    for (Section cell : grid) {
      long across = at + mirror * cell.across();
      long bottom = height + cell.up();
      long top = height + cell.toUp();
      for (long h = bottom; h <= top; h++) {
        if (clear.at(across, station, h)) {
          String field = frame.spec.sections().get(row).section().isPresent() ? "section" : "part";
          throw frame.stop(
              "sections",
              row,
              field,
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
