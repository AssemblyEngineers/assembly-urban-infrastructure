package urban_infrastructure.authoring.copy;

import java.util.List;

/// A bridge as it was read.
///
/// @param reading the line, the deck and the blocks in the line's coordinates
/// @param members what runs along the line
/// @param aside the blocks of what stands on the road and is not of the bridge
/// @param abutments the walls under the ends
/// @param supports what stands on the ground
/// @param others the blocks of the supports that are not the block their leg is written with
/// @param braces the straight members between the others
/// @param ornaments what repeats besides
record Shape(
    DeckReader.Reading reading,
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
        aside,
        members,
        standing.abutments(),
        supports,
        standing.others(),
        braces,
        ornaments);
  }
}
