package urban_infrastructure.authoring;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import org.assemblyengine.extension.api.space.Position;

/// The ground of [Supports#ground].
///
/// @param stands what each support does, by its row and the station of its wanted middle
record AnsweredGround(
    Map<List<Integer>, Ground.Stand> stands,
    Map<Position, Long> bearings,
    int startAbutment,
    int endAbutment)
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
        Map.copyOf(stands), answer.bearings(), question.startAbutment(), question.endAbutment());
  }

  @Override
  public OptionalLong bearing(long x, long z) {
    Long height = bearings.get(new Position(x, 0, z));
    return height == null ? OptionalLong.empty() : OptionalLong.of(height);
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
    return atStart ? startAbutment : endAbutment;
  }

  @Override
  public boolean fallsAway(long x, long z, long top) {
    return false;
  }
}
