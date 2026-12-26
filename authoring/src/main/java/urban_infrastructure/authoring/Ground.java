package urban_infrastructure.authoring;

import java.util.OptionalLong;
import org.assemblyengine.extension.api.space.Position;

/// What a layout asks about the ground. The library decides no depth and moves no support by
/// itself: its caller answers, from the terrain or from a plan of its own.
///
/// Stations count from the start of the line, as in a saved solution.
///
/// ```java
/// Ground bed = Ground.level(62);
/// var request =
///     new TypeRequest(line, problem::lower, kit, bed, roles, TypeDeck.section(deck));
/// ```
public interface Ground {
  /// The height of the highest block that bears in a column, empty when nothing in the column
  /// bears. A support with a column over such a place is left out, and an abutment with no other
  /// place and a wall with a column over one stop the solve.
  OptionalLong bearing(long x, long z);

  /// The height of the highest block in a column that holds a support with some bearing. Ground
  /// that does not say is rock all through.
  default OptionalLong bearing(long x, long z, Supports.Bearing bearing) {
    return bearing(x, z);
  }

  /// The height of the highest block at or under a height that a wall with some bearing stands on,
  /// empty when there is none. Ground that does not say answers as for any height, and a wall goes
  /// no higher than it asked, so it goes into such ground where it has to.
  default OptionalLong bearing(long x, long z, Supports.Bearing bearing, long height) {
    return bearing(x, z, bearing);
  }

  /// Whether the deck lies directly on natural ground at a station of the line, which bears it
  /// there as a support does.
  default boolean liesUnder(int station) {
    return false;
  }

  /// The height of the highest natural ground in a column, which a wall's crest follows.
  long surface(long x, long z);

  /// Where a support goes. It is asked once for each place of each support of the type.
  ///
  /// @return how many stations to move it, or why it is left out
  Stand stand(SupportPlace place);

  /// How many stations long the abutment at one end of a bridge is, at least 1. It is asked only of
  /// an end that the type gives an abutment.
  int abutment(boolean atStart);

  /// Whether the ground behind a wall's end falls away, so that the wall has to turn back.
  ///
  /// @param x the column behind the wall at that end
  /// @param z the column behind the wall at that end
  /// @param top the height of the wall's highest block there
  boolean fallsAway(long x, long z, long top);

  /// A level bed: every column bears at one height, supports stand where the type wants them,
  /// abutments are one station long and no wall turns back.
  static Ground level(long height) {
    return new LevelBed(height);
  }

  /// One place where a type wants a support.
  ///
  /// @param entry the place of the support's record in the type, from 0
  /// @param part the role its column is built of
  /// @param station the station of the line at its middle
  /// @param thick how many stations it covers
  /// @param middle the cell of the line at that station
  /// @param within how many stations it may move either way, for a support written with `at`
  /// @param least the closest two repeated supports may come, 0 for a support written with `at`
  record SupportPlace(
      int entry, String part, int station, int thick, Position middle, long within, long least) {}

  /// The answer for one place of a support.
  ///
  /// @param move how many stations to move it, 0 to leave it where the type wants it
  /// @param reason why it moved or was left out, as a word such as `over_road`, empty when it
  ///   stands where the type wants it
  /// @param leftOut whether it is left out
  record Stand(int move, String reason, boolean leftOut) {
    /// Where the type wants it.
    public static Stand here() {
      return new Stand(0, "", false);
    }

    /// Moved along the line.
    public static Stand moved(int stations, String reason) {
      return new Stand(stations, reason, false);
    }

    /// Not built.
    public static Stand out(String reason) {
      return new Stand(0, reason, true);
    }
  }

  /// The plain answer that [#level] gives.
  ///
  /// @param height the height of the bed
  record LevelBed(long height) implements Ground {
    @Override
    public OptionalLong bearing(long x, long z) {
      return OptionalLong.of(height);
    }

    @Override
    public long surface(long x, long z) {
      return height;
    }

    @Override
    public Stand stand(SupportPlace place) {
      return Stand.here();
    }

    @Override
    public int abutment(boolean atStart) {
      return 1;
    }

    @Override
    public boolean fallsAway(long x, long z, long top) {
      return false;
    }
  }
}
