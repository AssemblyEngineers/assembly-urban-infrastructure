package urban_infrastructure.authoring.copy;

import java.util.List;

/// A bridge as it was read.
///
/// @param reading the line, the deck and the blocks in the line's coordinates
/// @param members what runs along the line
/// @param abutments the walls under the ends
/// @param supports what stands on the ground
/// @param braces the straight members between the others
/// @param ornaments what repeats besides
record Shape(
    DeckReader.Reading reading,
    List<Member> members,
    List<Standing.Abutment> abutments,
    List<Support> supports,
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
  static Shape of(Scene scene) {
    var reading = DeckReader.read(scene);
    Grid grid = reading.grid();
    var members = Members.read(grid);
    var standing = Standing.read(grid, reading.deck(), scene);
    var supports = Support.of(standing.legs(), reading.deck());
    var braces = Braces.read(grid, new Anchors(members, supports, reading.deck()));
    var ornaments = Ornaments.read(grid, supports);
    return new Shape(reading, members, standing.abutments(), supports, braces, ornaments);
  }
}
