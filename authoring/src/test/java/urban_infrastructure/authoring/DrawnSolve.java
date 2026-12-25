package urban_infrastructure.authoring;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedSupport;

/// Reads the drawing section of a solved file back into what the writer was given, for a test to
/// look at. It trusts the file, which the engine part has checked when it was written.
final class DrawnSolve {
  private final ByteBuffer data;
  private final List<String> strings = new ArrayList<>();

  private DrawnSolve(ByteBuffer data) {
    this.data = data;
  }

  static SolvedDrawing of(ByteBuffer file) {
    int end = file.limit() - 2 * Integer.BYTES;
    int length = file.getInt(end);
    return length == 0
        ? SolvedDrawing.NONE
        : new DrawnSolve(file.slice(end - length, length)).read();
  }

  private SolvedDrawing read() {
    for (int i = data.getInt(); i > 0; i--) {
      var text = new byte[data.get() & 255];
      data.get(text);
      strings.add(new String(text, StandardCharsets.US_ASCII));
    }
    int first = data.getInt();
    var stations = new ArrayList<Position>();
    for (int i = data.getInt(); i > 0; i--) {
      stations.add(new Position(data.getInt(), 0, data.getInt()));
    }
    return new SolvedDrawing(first, stations, tracks(stations.size()), marks(), bands(), lines());
  }

  private List<SolvedDrawing.Track> tracks(int stations) {
    var tracks = new ArrayList<SolvedDrawing.Track>();
    for (int i = data.getInt(); i > 0; i--) {
      String kind = entry();
      var heights = new ArrayList<OptionalLong>();
      for (int station = 0; station < stations; station++) {
        int height = data.getInt();
        heights.add(
            height == Solved.UNKNOWN_HEIGHT ? OptionalLong.empty() : OptionalLong.of(height));
      }
      tracks.add(new SolvedDrawing.Track(kind, heights));
    }
    return tracks;
  }

  private List<SolvedDrawing.Mark> marks() {
    var marks = new ArrayList<SolvedDrawing.Mark>();
    for (int i = data.getInt(); i > 0; i--) {
      String kind = entry();
      int station = data.getInt();
      int planned = data.getInt();
      int x = data.getInt();
      int z = data.getInt();
      int side = data.get();
      int outcome = data.get();
      int reason = data.getInt();
      boolean stands = outcome != SolvedSupport.SKIPPED;
      marks.add(
          new SolvedDrawing.Mark(
              kind,
              station,
              planned,
              x,
              z,
              side,
              outcome,
              reason < 0 ? "" : strings.get(reason),
              stands ? data.getInt() : 0,
              stands ? data.getInt() : 0));
    }
    return marks;
  }

  private List<SolvedDrawing.Band> bands() {
    var bands = new ArrayList<SolvedDrawing.Band>();
    for (int i = data.getInt(); i > 0; i--) {
      String kind = entry();
      int name = data.getInt();
      Optional<Name> named = name < 0 ? Optional.empty() : Optional.of(new Name(strings.get(name)));
      bands.add(
          new SolvedDrawing.Band(
              kind,
              named,
              data.getInt(),
              data.getInt(),
              data.getInt(),
              data.getInt(),
              data.getInt()));
    }
    return bands;
  }

  private List<SolvedDrawing.Line> lines() {
    var lines = new ArrayList<SolvedDrawing.Line>();
    for (int i = data.getInt(); i > 0; i--) {
      String kind = entry();
      var positions = new ArrayList<Position>();
      for (int at = data.getInt(); at > 0; at--) {
        int x = data.getInt();
        int z = data.getInt();
        positions.add(new Position(x, data.getInt(), z));
      }
      lines.add(new SolvedDrawing.Line(kind, positions));
    }
    return lines;
  }

  /// The kind of an entry, whose length is passed over.
  private String entry() {
    String kind = strings.get(data.getInt());
    data.getInt();
    return kind;
  }
}
