package urban_infrastructure.authoring.copy;

import java.util.List;

/// A bridge as it was read.
///
/// @param reading the line, the deck and the blocks in the line's coordinates
/// @param points the stations of the simplest path that follows the deck
/// @param members what runs along the line
/// @param aside the blocks of what stands on the road and is not of the bridge
/// @param abutments the walls under the ends
/// @param supports what stands on the ground
/// @param others the blocks of the supports that are not the block their leg is written with
/// @param braces the straight members between the others
/// @param ornaments what repeats besides
record Shape(
    DeckReader.Reading reading,
    List<Integer> points,
    List<Cell> aside,
    List<Member> members,
    List<Standing.Abutment> abutments,
    List<Support> supports,
    List<Cell> others,
    List<Bracing> braces,
    Ornaments.Found ornaments) {
  Deck deck() {
    return reading.deck();
  }

  /// The number of the last station.
  int length() {
    return reading.grid().length();
  }

  /// Reads a bridge out of a scene: the deck and the line in its middle first, then what runs along
  /// the line, what stands on the ground, the braces between them and what repeats besides.
  ///
  /// @param watch run between the readers and within the long ones, and throws to end the survey
  static Shape of(Scene scene, Runnable watch) {
    var reading = DeckReader.read(scene);
    watch.run();
    Grid grid = reading.grid();
    var points = DeckPath.of(reading, watch);
    if (points.size() > 2) {
      takeJoins(grid, reading.deck());
    }
    var aside = Aside.read(grid, reading.deck());
    var members = Members.read(grid);
    var standing = Standing.read(grid, reading.deck(), scene);
    var supports = Support.of(standing.legs(), reading.deck());
    watch.run();
    var braces =
        Braces.read(grid, new Anchors(members, supports, reading.deck(), grid.length()), watch);
    var ornaments = Ornaments.read(grid, supports);
    return new Shape(
        reading,
        points,
        aside,
        members,
        standing.abutments(),
        supports,
        standing.others(),
        braces,
        ornaments);
  }

  /// A climb joins each unbroken run of a section down to the lower station with a block of its
  /// lowest row. Claim the matching blocks before looking for braces or small parts. The trial
  /// draws the joins itself. Keep the reading of a single grade as before.
  private static void takeJoins(Grid grid, Deck deck) {
    for (int station = 0; station <= grid.length(); station++) {
      int height = grid.surface(station);
      boolean higher =
          station > 0 && grid.surface(station - 1) < height
              || station < grid.length() && grid.surface(station + 1) < height;
      if (!higher) {
        continue;
      }
      for (var entry : deck.section().entrySet()) {
        Spot spot = entry.getKey();
        Cell join = grid.open(station, spot.o(), spot.dy() - 1);
        if (join != null && join.state().equals(entry.getValue())) {
          grid.claim(join.at());
        }
      }
    }
  }
}
