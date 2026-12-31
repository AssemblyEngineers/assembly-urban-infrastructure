package urban_infrastructure.authoring;

import org.assemblyengine.extension.api.Role;

/// The one table of which class each thing a type builds takes, and of the order in which a cell
/// that two of them reach goes to one.
///
/// The order is that of "Which cell wins" in `docs/types.md`. A greater rank wins. The rank is also
/// the tag of the part, since the Engine gives a cell that two parts of one class reach to the
/// later tag. The Engine looks at the class first, so a layout settles the cells of one station and
/// column itself.
final class PartClasses {
  static final int DECK = 900;
  static final int WALL = 900;
  static final int GUIDE = 800;
  static final int SECTION = 700;
  static final int SUPPORT = 600;
  static final int ABUTMENT = 500;

  /// What the steps of a support's head set beside its column: the steps of the first entry of the
  /// type's supports, each later entry one lower. Below every column, cap, footing and abutment, so
  /// that a step never takes a block of one, whichever is written first.
  static final int STEP = ABUTMENT - 1;

  static final int BRACE = 400;
  static final int RIB = 290;
  static final int LINING = 280;
  static final int PORTAL = 200;

  /// The blocks that join a wall's footing to its foot and close its slots, below everything else
  /// that its type builds, so that they never take a cell of it. This rank decides cells alone:
  /// their parts are tagged as the wall's body is.
  static final int CLOSING = 100;

  /// The joints of the braces. The Engine gives a joint way to every other block of its sweep,
  /// whatever their ranks, and ranks it against air alone, so it is above any part that a section
  /// of the kit could clear space with.
  static final int JOINT = 999;

  private PartClasses() {}

  /// What the cells of a thing are, for the class of their parts.
  enum Kind {
    /// The surface block of a bridge's own deck.
    DECK_SURFACE,
    /// What a deck's section draws above its surface.
    DECK_EDGE,
    /// Everything that carries or encloses: the deck below its surface, guides, kit sections,
    /// supports, abutments, braces, walls with their courses, coping and footing, linings, ribs and
    /// portals.
    STRUCTURE
  }

  static Role role(TypeRoles roles, Kind kind) {
    return switch (kind) {
      case DECK_SURFACE -> roles.surface();
      case DECK_EDGE -> roles.edge();
      case STRUCTURE -> roles.body();
    };
  }

  static String tag(int rank) {
    return "t" + rank;
  }

  /// The tag of a support's cap: its support's, followed by `c`. It tells the finished cells of a
  /// cap from those of a column, which have to reach bearing.
  static String capTag(int rank) {
    return tag(rank) + "c";
  }
}
