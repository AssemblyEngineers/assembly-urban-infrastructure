package urban_infrastructure.authoring;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;

/// The ground of [Supports#ground].
///
/// @param stands what each support does, by its row and the station of its wanted middle
/// @param rested as in [Supports.Answer.Placed]
record AnsweredGround(
    Map<List<Integer>, Ground.Stand> stands,
    Map<Position, Long> bearings,
    Map<Position, Long> firm,
    Set<Integer> rested,
    Supports.Question question,
    SupportColumns columns,
    SupportColumns rock)
    implements Ground {
  static AnsweredGround of(Supports.Question question, Supports.Answer.Placed answer) {
    var stands = new HashMap<List<Integer>, Ground.Stand>();
    for (Supports.Place place : answer.places()) {
      Ground.Stand stand =
          place.leftOut()
              ? Ground.Stand.out(place.reason())
              : new Ground.Stand(place.move(), place.reason(), false);
      stands.put(List.of(place.row(), place.wanted()), stand);
    }
    return new AnsweredGround(
        Collections.unmodifiableMap(stands),
        answer.bearings(),
        answer.ground(),
        answer.rested(),
        question,
        new SupportColumns(question.world(), true),
        new SupportColumns(question.world()));
  }

  @Override
  public OptionalLong bearing(long x, long z) {
    Long height = bearings.get(new Position(x, 0, z));
    return height == null ? OptionalLong.empty() : OptionalLong.of(height);
  }

  /// Firm ground as the supports were judged on it, or else as the column under the structure has
  /// it, as for an abutment.
  @Override
  public OptionalLong bearing(long x, long z, Supports.Bearing bearing) {
    if (bearing == Supports.Bearing.ROCK) {
      return bearing(x, z);
    }
    var column = new Position(x, 0, z);
    Long height = firm.get(column);
    if (height != null) {
      return OptionalLong.of(height);
    }
    Long from = question.lowest().get(column);
    if (from == null) {
      return OptionalLong.empty();
    }
    try {
      return columns.below(x, z, from).bearing();
    } catch (SupportColumns.Uncaptured uncaptured) {
      return OptionalLong.empty();
    }
  }

  /// Rock at or under a height. The columns that the supports were judged on are read from the
  /// lowest block of the structure down, so they do not show rock that stands higher.
  @Override
  public OptionalLong bearing(long x, long z, Supports.Bearing bearing, long height) {
    if (bearing != Supports.Bearing.ROCK) {
      return bearing(x, z, bearing);
    }
    try {
      return rock.below(x, z, height).bearing();
    } catch (SupportColumns.Uncaptured uncaptured) {
      return OptionalLong.empty();
    }
  }

  @Override
  public boolean liesUnder(int station) {
    int counted = station - question.first();
    return question.grounded().contains(counted) || rested.contains(counted);
  }

  /// A bridge asks for no surface, so this is the bearing.
  @Override
  public long surface(long x, long z) {
    return bearing(x, z).orElse(Long.MIN_VALUE);
  }

  @Override
  public Stand stand(SupportPlace place) {
    Stand stand = stands.get(List.of(place.entry(), place.station()));
    if (stand == null) {
      throw new IllegalArgumentException(
          "the question has no support of record "
              + place.entry()
              + " wanted at station "
              + place.station());
    }
    return stand;
  }

  @Override
  public int abutment(boolean atStart) {
    return atStart ? question.startAbutment() : question.endAbutment();
  }

  @Override
  public boolean fallsAway(long x, long z, long top) {
    return false;
  }
}
