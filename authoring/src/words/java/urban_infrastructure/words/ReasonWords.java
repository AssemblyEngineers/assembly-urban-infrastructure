package urban_infrastructure.words;

/// The words for why a support, or a place of fixtures, was moved or left out, by the token that
/// the solved file saves. A bridge's review says those of its supports and so does Studio's
/// Inspector. Those of fixtures are the Inspector's alone: their review counts the tokens. The
/// loaders of the two parts give neither one the other's classes, and the authoring part's gives no
/// resource, so this one source is compiled into both jars.
///
/// Each is the rest of a sentence that begins with what was moved or left out and ends before the
/// full stop. A token without words is told as it is, as `docs/formats.md` asks.
public final class ReasonWords {
  private ReasonWords() {}

  /// Why a support was moved or left out, for a reader who knows nothing more of its bridge.
  public static String support(String reason) {
    return switch (reason) {
      case "over_road" -> overRoad("a road");
      case "over_water" -> overWater("a support");
      case "in_water" -> "a support would stand in water, and in_water is not yes";
      case "keep" -> "a keep box is in the way";
      case "protected" -> "a box the assembly protects is in the way";
      case "built" -> built("something built");
      case "no_bearing" -> "nothing under a support bears it";
      // A guide that changes across takes a support with it as the others move.
      case "unsettled" ->
          "a support finds no place that lasts as the guide above it moves with the other supports";
      case "on_ground" -> onGround(false);
      case "no_guide" -> "the guide that it holds up does not run there";
      case "joint" -> "its columns go to the structure that this one meets there";
      case "loose_cap" -> "part of a cap would be held by nothing";
      case "turns_water" -> "a support would send water onto dry ground";
      // Also a natural block that the tables do not know, such as ice.
      case "unnamed" -> "a block there is neither known natural ground nor named in crosses";
      case "spacing" -> "no layout keeps the least distance between supports";
      case "max_span" -> "no layout keeps every span within the type’s max_span";
      case "long" -> "a support is longer than the bridge";
      // A column is read downward, so this is mostly the bottom of the assembly.
      case "uncaptured" -> "the assembly ends before any rock bears the bridge";
      default -> reason;
    };
  }

  /// Why a place of fixtures takes no part, or why a run between two parts is left out.
  public static String place(String reason) {
    return switch (reason) {
      case "tight_bend" -> "the line can’t be laid at the offset past a bend that tight";
      case "outside_site" -> "a block of the part would lie outside the assembly";
      case "keep_box" -> "it would lie in a keep box";
      case "protected" -> "it would lie in a box the assembly protects";
      case "in_roadway" -> "it would lie on the road, or in the clear height over it";
      case "no_roadway_there" -> "there is no road on each side that it faces";
      case "no_room" -> "what it stands on fills the place and the three blocks over it";
      case "no_blocks" -> "the part that stands there has no blocks";
      case "in_water" -> "it would stand in water, or on it";
      case "would_pour" -> "a block of it would be a new source of water that could pour out";
      case "overlaps_built" -> "it would replace a built block, or use a cell of what it stands on";
      case "in_tree" -> "it would replace a log or leaves of a tree";
      case "holds_block" -> "it would take a block that another stands on or hangs from";
      case "overlaps_part" -> "it would overlap a part placed before it";
      case "no_bearing" -> "a foot of it would stand on nothing that can carry it";
      case "meets_block" -> "it would meet a block or a part";
      case "no_gap" -> "the two tops are side by side at two heights, with no column between them";
      default -> reason;
    };
  }

  /// The words for `over_road` where the road is known.
  public static String overRoad(String road) {
    return road + " is in the way, with the clear height over it";
  }

  /// The words for `over_water` where it is known what of a support would be too low.
  public static String overWater(String low) {
    return low + " would be too low over water";
  }

  /// The words for `built` where what is built is known.
  public static String built(String thing) {
    return thing + " is in the way";
  }

  /// The words for `on_ground`.
  ///
  /// @param capped whether a support of the type has a cap, which could have rested on rock
  public static String onGround(boolean capped) {
    return capped
        ? "the ground takes every leg and no cap rests on rock"
        : "the ground takes every leg";
  }

  /// The words for `max_span` where the type and its number are known.
  public static String maxSpan(long longest, String type) {
    return "no layout keeps every span within max_span, " + longest + ", of the type " + type;
  }
}
