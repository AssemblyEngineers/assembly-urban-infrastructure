package fixture.road.authoring;

import fixture.road.SolvedFrom;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// The stretches of a road that stand on nothing, each with the boxes of its deck. A column of the
/// deck belongs to the station nearest to it in plan, the earlier one when two are as near, so a
/// column either has a row in the formation or lies in a box of one stretch, and a structure that
/// claims the same stations claims the same columns.
final class Spans {
  private static final Comparator<Position> ALONG_X =
      Comparator.comparingLong(Position::y)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::x);

  private static final Comparator<Box> BESIDE_ALONG_Z =
      Comparator.comparingLong((Box box) -> box.min().y())
          .thenComparingLong(box -> box.min().x())
          .thenComparingLong(box -> box.max().x())
          .thenComparingLong(box -> box.min().z());

  private Spans() {}

  /// One unbroken stretch of stations that do not stand on the ground.
  record Stretch(int first, int last, List<Box> boxes) {}

  /// The stretches of a course in station order. One whose every column belongs to an earlier
  /// station, where the line comes over itself, has nothing to carry and is left out.
  ///
  /// @param stands whether each station stands on the ground
  static List<Stretch> of(Course course, boolean[] stands) {
    var columns = new ArrayList<List<Position>>();
    for (int station = 0; station < stands.length; station++) {
      columns.add(new ArrayList<>());
    }
    var firstStations = course.firstStations();
    for (Position column : course.columns()) {
      int station = course.stationOf(column, firstStations);
      long height = course.stations().get(station).y();
      columns.get(station).add(new Position(column.x(), height, column.z()));
    }

    var stretches = new ArrayList<Stretch>();
    var cells = new ArrayList<Position>();
    int first = 0;
    for (int station = 0; station < stands.length; station++) {
      if (stands[station]) {
        first = station + 1;
        continue;
      }

      cells.addAll(columns.get(station));
      boolean ends = station + 1 == stands.length || stands[station + 1];
      if (ends && !cells.isEmpty()) {
        stretches.add(new Stretch(first, station, joinedAlongZ(runsAlongX(cells))));
        cells.clear();
      }
    }
    return stretches;
  }

  /// The number of stretches and each of them, as [SolvedFrom] reads them.
  static byte[] bytes(List<Stretch> stretches) {
    var bytes = new ByteArrayOutputStream();
    try (var data = new DataOutputStream(bytes)) {
      data.writeInt(stretches.size());
      for (Stretch stretch : stretches) {
        data.writeInt(stretch.first());
        data.writeInt(stretch.last());
        data.writeInt(stretch.boxes().size());
        for (Box box : stretch.boxes()) {
          write(data, box.min());
          write(data, box.max());
        }
      }
    } catch (IOException impossible) {
      throw new UncheckedIOException("Unable to encode the road's spans", impossible);
    }
    return bytes.toByteArray();
  }

  private static void write(DataOutputStream data, Position at) throws IOException {
    data.writeInt(Math.toIntExact(at.x()));
    data.writeInt(Math.toIntExact(at.y()));
    data.writeInt(Math.toIntExact(at.z()));
  }

  /// The cells that follow each other toward +x, as one box each.
  private static List<Box> runsAlongX(List<Position> cells) {
    var runs = new ArrayList<Box>();
    for (Position at : cells.stream().sorted(ALONG_X).toList()) {
      Box last = runs.isEmpty() ? null : runs.getLast();
      if (last != null
          && last.max().y() == at.y()
          && last.max().z() == at.z()
          && last.max().x() + 1 == at.x()) {
        runs.set(runs.size() - 1, new Box(last.min(), at));
      } else {
        runs.add(new Box(at, at));
      }
    }
    return runs;
  }

  /// Joins runs of one height and extent that lie beside each other along z.
  private static List<Box> joinedAlongZ(List<Box> runs) {
    var boxes = new ArrayList<Box>();
    for (Box run : runs.stream().sorted(BESIDE_ALONG_Z).toList()) {
      Box last = boxes.isEmpty() ? null : boxes.getLast();
      if (last != null
          && last.min().y() == run.min().y()
          && last.min().x() == run.min().x()
          && last.max().x() == run.max().x()
          && last.max().z() + 1 == run.min().z()) {
        boxes.set(boxes.size() - 1, new Box(last.min(), run.max()));
      } else {
        boxes.add(run);
      }
    }
    return boxes;
  }
}
