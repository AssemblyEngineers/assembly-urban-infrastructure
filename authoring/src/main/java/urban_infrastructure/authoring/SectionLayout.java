package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.List;
import java.util.Set;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.Position;
import org.jspecify.annotations.Nullable;

/// What the records of `sections` draw along the guides of a type: kit sections and single blocks.
final class SectionLayout {
  private final Frame frame;
  private final List<GuideRun> runs;
  private final @Nullable TunnelLayout tunnel;

  /// The blocks of a tunnel's clear space, empty for a bridge and a wall.
  private final Set<Position> space;

  SectionLayout(
      Frame frame, List<GuideRun> runs, @Nullable TunnelLayout tunnel, Set<Position> space) {
    this.frame = frame;
    this.runs = runs;
    this.tunnel = tunnel;
    this.space = space;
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
      // The grid as it is on the right and mirrored on the left.
      int mirror = sign < 0 ? -1 : 1;
      for (GuideRun run : runs) {
        if (run.spec() != guide || run.sign() != sign) {
          continue;
        }
        for (int s = run.from(); s <= run.to(); s++) {
          if (drawn[s - frame.first]) {
            long height = run.height(s) + record.up();
            // The at cell's column, which follows the guide.
            long at = run.across(s) + mirror * record.across();
            List<Section> grid = grid(frame, record, row, s);
            add(shape, grid, at, mirror, s, height, row);
          }
        }
      }
      // A single block is one block at each station, so only a drawn section has climbs to join.
      if (record.section().isPresent()) {
        shape.join();
      }
      if (record.intoDeck()) {
        takeFromDeck(shape);
      }
      shape.claim(frame.columns, rank, null, 0);
      if (record.intoDeck()) {
        reach(shape, rank);
      }
    }
  }

  /// Gives up the deck's cells below its surface that a record with `into_deck` reaches, so that
  /// the record gets them when it claims its own. The surface row and what stands on it stay the
  /// deck's.
  private void takeFromDeck(Shape shape) {
    shape.forEach((across, station, run) -> {
      long under = frame.line(station) - 1;
      List<Columns.Span> given =
          frame.columns.release(
              across,
              station,
              height ->
                  height >= run.bottom()
                      && height <= Math.min(run.top(), under)
                      && frame.columns.rank(across, station, height) == PartClasses.DECK);
      given.forEach(cell -> frame.intoDeck.addAll(frame.blocks(across, station, cell.bottom())));
    });
  }

  /// Notes the cells that a record with `into_deck` got, for [DeckShares].
  private void reach(Shape shape, int rank) {
    shape.forEach((across, station, _) -> {
      for (Columns.Span span : frame.columns.at(across, station)) {
        if (span.rank() == rank) {
          frame.reaching.claim(across, station, span.bottom(), span.top(), span.part(), rank, null);
        }
      }
    });
  }

  /// What a record draws at a station, from its `at` cell: the section of the kit it names, or one
  /// block of the role it names, which is of the class of a section of one block.
  ///
  /// @param row the record's place in `sections`, which ranks its cells
  static List<Section> grid(Frame frame, TypeSpec.Drawn record, int row, int station) {
    int rank = PartClasses.SECTION - row;
    if (record.section().isPresent()) {
      return frame.drawn(record.section().get(), station, rank, "sections", row, "section");
    }
    Name part = record.part().orElseThrow();
    return List.of(new Section(0, 0, frame.structural(part, rank, "sections", row, "part")));
  }

  private void add(
      Shape shape, List<Section> grid, long at, int mirror, int station, long height, int row) {
    for (Section cell : grid) {
      long across = at + mirror * cell.across();
      long bottom = height + cell.up();
      long top = height + cell.toUp();
      for (long h = bottom; h <= top; h++) {
        if (tunnel != null && tunnel.clear(across, station, h)) {
          String field = frame.spec.sections().get(row).section().isPresent() ? "section" : "part";
          throw frame.stop(
              "sections",
              row,
              field,
              "it would take a cell of the clear space at station " + station);
        }
      }
      if (tunnel != null && !tunnel.inside(station)) {
        continue;
      }
      if (frame.spec.sections().get(row).part().isPresent()
          && meetsTaken(across, station, bottom)) {
        beside(across, station, bottom, new Spare.Held(PartClasses.SECTION - row, at, cell.part()));
      } else if (tunnel == null || !tunnel.hasRim()) {
        shape.add(across, station, bottom, top, cell.part());
      } else {
        for (long h = bottom; h <= top; h++) {
          if (!tunnel.shared(across, station, h, cell.part(), PartClasses.SECTION - row)) {
            shape.add(across, station, h, h, cell.part());
          }
        }
      }
    }
  }

  /// Whether a block of a column's stretch is one that a single block may not have, by way of this
  /// or another station or offset, as happens on slants and bends.
  private boolean meetsTaken(long across, int station, long height) {
    return !space.isEmpty()
        && frame.blocks(across, station, height).stream().anyMatch(block -> taken(block, across));
  }

  /// Whether a single block at an offset may not have a block: one of a tunnel's clear space, or
  /// for an offset beside it one of a host's deck. A deck is no wider than the clear space, so it
  /// has a block of such an offset only where two offsets share one.
  private boolean taken(Position block, long across) {
    boolean aside = across < frame.left || across > frame.right;
    return space.contains(block) || aside && frame.hostDeck.contains(block);
  }

  /// Sets a single block one by one where the sweep would lose it: in the blocks of its stretch
  /// that are free, or where none is, in the free ones next to them outward from the line. Outward
  /// is straight across from the line's heading for a block beside the clear space, so that it
  /// stands face to face with it, and up or down for one over or under it. It takes one step only,
  /// so that it never goes on through the clear space to another leg of the line: a block that is
  /// not free either is left out with everything else that is not the structure's to set.
  private void beside(long across, int station, long height, Spare.Held light) {
    List<Position> own = frame.blocks(across, station, height);
    List<Position> blocks = own.stream().filter(block -> !taken(block, across)).toList();
    if (blocks.isEmpty()) {
      blocks = own.stream().map(block -> outward(block, across, station, height)).toList();
    }
    // Only a tunnel has a clear space, and only its blocks bring a single block here.
    TunnelLayout bore = requireNonNull(tunnel);
    blocks.stream()
        .filter(block -> !bore.onRim(block))
        .forEach(block -> frame.loose.merge(block, light, Spare::winner));
  }

  /// The block next to another, away from the line.
  private Position outward(Position from, long across, int station, long height) {
    if (across < frame.left || across > frame.right) {
      Position cell = frame.walk.cell(across, station);
      Position next = frame.walk.beside(across, across < frame.left ? -1 : 1, station);
      return new Position(from.x() + next.x() - cell.x(), from.y(), from.z() + next.z() - cell.z());
    }
    return new Position(from.x(), from.y() + (height > frame.line(station) ? 1 : -1), from.z());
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
    List<Long> places =
        Places.spaced(frame.length, record.every(), record.fixed(), record.start(), thick);
    for (long from : places) {
      for (long k = from; k < from + thick; k++) {
        drawn[(int) k] = true;
      }
    }
    return drawn;
  }
}
