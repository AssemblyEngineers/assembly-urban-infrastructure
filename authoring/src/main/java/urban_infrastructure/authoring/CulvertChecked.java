package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.Predicate;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.authoring.check.CheckCulvert;

/// What the check is told of a laid culvert.
final class CulvertChecked {
  private CulvertChecked() {}

  static CheckCulvert of(CulvertDesign design, CulvertPlan plan) {
    List<Position> stations = design.course().line().stations();
    int last = stations.size() - 1;
    var floor = new HashSet<Position>();
    var start = new HashSet<Position>();
    var end = new HashSet<Position>();
    for (CulvertColumn column : plan.columns().values()) {
      floor.add(column.at(plan.floor(column)));
    }
    for (Position at : plan.open()) {
      int station = requireNonNull(plan.columns().get(new Position(at.x(), 0, at.z()))).station();
      if (station == 0) {
        start.add(at);
      }
      if (station == last) {
        end.add(at);
      }
    }
    var floors = new ArrayList<Position>();
    for (int i = 0; i <= last; i++) {
      Position at = stations.get(i);
      floors.add(new Position(at.x(), plan.water().floors().get(i), at.z()));
    }
    var past = new CulvertEnds(design.course());
    var beyond = new HashSet<Position>();
    for (Position at : plan.wet()) {
      for (Position beside :
          List.of(
              new Position(at.x() - 1, at.y(), at.z()),
              new Position(at.x() + 1, at.y(), at.z()),
              new Position(at.x(), at.y(), at.z() - 1),
              new Position(at.x(), at.y(), at.z() + 1))) {
        if (past.past(new Position(beside.x(), 0, beside.z()))) {
          beyond.add(beside);
        }
      }
    }
    Predicate<Position> planned =
        at ->
            design
                .channel()
                .map(body ->
                    body.water().covers(new Position(at.x(), 0, at.z()))
                        && at.y() > body.water().bed()
                        && at.y() <= body.water().level())
                .orElse(false);
    return new CheckCulvert(
        new HashSet<>(plan.open()),
        new HashSet<>(plan.wet()),
        floor,
        floors,
        start,
        end,
        beyond,
        planned);
  }
}
