package urban_infrastructure.words;

import java.util.ArrayList;
import java.util.List;

/// The sentences for what became of a support, from its legs and its cap read together. The review
/// of a bridge's solve says them, and so do Studio's Inspector and the marks in its views.
public final class SupportWords {
  /// The side of a leg to the left of the line, as a solved file writes it.
  private static final int LEFT = 1;

  private SupportWords() {}

  /// What became of one leg.
  public enum Fate {
    /// It stands where the type wants it.
    STANDS,
    /// It stands at another station.
    MOVED,
    /// It is not there, for the reason that goes with it.
    LEFT_OUT,
    /// The ground takes all of it, so that it sets no block.
    TAKEN
  }

  /// @param side 0 under the line, 1 to its left, 2 to its right
  /// @param why the reason in words, for a leg that was moved or left out
  public record Leg(int side, Fate fate, String why) {}

  /// One support, or one with a leg on each side.
  ///
  /// @param wanted the station that the type wants it at
  /// @param station where it stands, `wanted` when it did not move
  /// @param onCap whether it stands although the ground takes every leg
  /// @param why why a support on its cap was moved, empty when it was not or that is not known
  public record Support(int wanted, int station, List<Leg> legs, boolean onCap, String why) {}

  /// @param side the side of the leg that the sentence is about, 0 for the whole support
  public record Told(int side, String sentence) {}

  /// A sentence for each leg that moved or was left out, one for them all where they fared alike,
  /// and none for a support that stands where the type wants it.
  public static List<Told> tell(Support support) {
    List<Leg> legs = support.legs();
    if (legs.stream().allMatch(leg -> leg.fate() == Fate.TAKEN)) {
      return List.of(new Told(0, inTheGround(support)));
    }
    boolean alike = legs.stream().map(leg -> leg.fate() + " " + leg.why()).distinct().count() == 1;

    var told = new ArrayList<Told>();
    for (Leg leg : alike ? legs.subList(0, 1) : legs) {
      if (leg.fate() == Fate.STANDS) {
        continue;
      }
      String subject =
          alike ? "The support" : "The " + (leg.side() == LEFT ? "left" : "right") + " leg";
      String fate =
          leg.fate() == Fate.MOVED ? " stands at station " + support.station() : " is left out";
      String why = leg.fate() == Fate.TAKEN ? "the ground takes it" : leg.why();
      told.add(
          new Told(
              alike ? 0 : leg.side(),
              subject + " wanted at station " + support.wanted() + fate + ": " + why + "."));
    }
    return told;
  }

  /// A support none of whose legs has a block to set: it stands on its cap, which lies on rock, or
  /// it is not there.
  private static String inTheGround(Support support) {
    String text = "The support wanted at station " + support.wanted();
    if (!support.onCap()) {
      return text + " is left out: the ground takes every leg.";
    }
    if (support.station() != support.wanted()) {
      String why = support.why().isEmpty() ? "" : ": " + support.why();
      text += " stands at station " + support.station() + why + ". It";
    }
    return text + " rests on rock, which takes every leg.";
  }
}
