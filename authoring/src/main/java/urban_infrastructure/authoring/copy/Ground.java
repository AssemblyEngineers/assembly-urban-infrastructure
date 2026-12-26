package urban_infrastructure.authoring.copy;

/// What a cell of the world is to a survey.
enum Ground {
  /// Air, or a fluid.
  OPEN,
  /// Natural rock or bedrock, which bears.
  ROCK,
  /// Natural soil.
  SOIL,
  /// Another block of Earthworks' tables: what grows on the ground.
  PLANT,
  /// A block that somebody built.
  BUILT
}
