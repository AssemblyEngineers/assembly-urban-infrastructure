package urban_infrastructure.authoring.copy;

/// What an end of a brace is on.
sealed interface Anchor {
  /// A member, by its place in the list of them.
  record OnMember(int member) implements Anchor {}

  /// A support, by its place in the list of them.
  record OnSupport(int support) implements Anchor {}

  /// A line beside or on the deck that builds nothing and is only there to be braced to.
  ///
  /// @param column the column, as an offset to the right of the line
  /// @param height the height over the deck's surface
  record OnDeck(int column, int height) implements Anchor {}
}
