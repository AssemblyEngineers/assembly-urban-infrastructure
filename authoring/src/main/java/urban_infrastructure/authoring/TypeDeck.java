package urban_infrastructure.authoring;

import org.assemblyengine.extension.api.Name;

/// The deck a type is laid around, which the type itself does not give.
///
/// A bridge on its own path draws a section of its kit ([#section]). One that carries another
/// element has that element's deck ([#carried]), whose cells stay the host's. A wall and a tunnel
/// with a path of their own have none ([#none]).
///
/// ```java
/// TypeDeck own = TypeDeck.section(new Name("roadway"));
/// TypeDeck road = TypeDeck.carried(5, 1);
/// ```
public sealed interface TypeDeck {
  /// A section of the kit, drawn at every station. The row of its `at` cell is the deck's surface.
  static TypeDeck section(Name section) {
    return new Own(section);
  }

  /// The deck of the carried element: an odd number of columns centered on the line, `deep` blocks
  /// thick with its surface at the line's height.
  static TypeDeck carried(long width, long deep) {
    if (width < 1 || width % 2 == 0 || deep < 1) {
      throw new IllegalArgumentException(
          "a carried deck has an odd width and a depth of 1 or more");
    }
    return new Carried(width, deep);
  }

  /// No deck.
  static TypeDeck none() {
    return new Bare();
  }

  /// @param section the section of the kit that draws the deck
  record Own(Name section) implements TypeDeck {}

  /// @param width the columns of the host's deck
  /// @param deep how many blocks thick it is
  record Carried(long width, long deep) implements TypeDeck {}

  /// No deck.
  record Bare() implements TypeDeck {}
}
