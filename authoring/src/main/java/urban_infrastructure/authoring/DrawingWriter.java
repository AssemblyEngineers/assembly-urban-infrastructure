package urban_infrastructure.authoring;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Solved;
import urban_infrastructure.SolvedSupport;

/// Encodes the drawing section of a solved file, as `docs/formats.md` lays it out.
///
/// The section has a table of its own for its words, filled in the order the section first uses
/// them, so that Studio can read it without the rest of the file.
final class DrawingWriter {
  private static final int NONE = -1;

  /// The most characters that a string of the table has.
  private static final int LONGEST = 255;

  private static final Comparator<SolvedDrawing.Mark> MARK_ORDER =
      Comparator.comparing(SolvedDrawing.Mark::kind)
          .thenComparingInt(SolvedDrawing.Mark::station)
          .thenComparingInt(SolvedDrawing.Mark::planned)
          .thenComparingInt(SolvedDrawing.Mark::side);

  private static final Comparator<SolvedDrawing.Band> BAND_ORDER =
      Comparator.comparing(SolvedDrawing.Band::kind)
          .thenComparingInt(SolvedDrawing.Band::first)
          .thenComparingInt(SolvedDrawing.Band::last)
          .thenComparing(band -> band.name().map(Name::text).orElse(""));

  private static final Comparator<Position> POSITION_ORDER =
      Comparator.comparingLong(Position::x)
          .thenComparingLong(Position::z)
          .thenComparingLong(Position::y);

  private static final Comparator<SolvedDrawing.Line> LINE_ORDER =
      Comparator.comparing(SolvedDrawing.Line::kind)
          .thenComparing(SolvedDrawing.Line::positions, DrawingWriter::compare);

  /// The kinds of line by how much they tell, the least first. Where there are too many lines, a
  /// kind that stands later here stays longer, and one that is not here is left out first.
  private static final List<String> LINES_KEPT =
      List.of("fixture", "rib", "opening", "face", "junction", "shaft", "portal", "protection");

  /// The bands with the least room to spare come first.
  private static final Comparator<SolvedDrawing.Band> BANDS_KEPT =
      Comparator.<SolvedDrawing.Band>comparingLong(band -> band.found() - band.asked())
          .thenComparing(BAND_ORDER);

  /// The supports that were moved or left out come first.
  private static final Comparator<SolvedDrawing.Mark> MARKS_KEPT =
      Comparator.<SolvedDrawing.Mark, Boolean>comparing(
              mark -> mark.outcome() == SolvedSupport.PLACED)
          .thenComparing(MARK_ORDER);

  private final Map<String, Integer> strings = new LinkedHashMap<>();

  private DrawingWriter() {}

  /// The bytes of the section, none for a drawing with nothing in it. The drawing never stops a
  /// solve: where a list would pass its limit, the entries that matter most are kept.
  ///
  /// @throws IllegalArgumentException when the drawing holds something the format cannot
  static byte[] section(SolvedDrawing drawing) {
    if (drawing.empty()) {
      return new byte[0];
    }
    var writer = new DrawingWriter();
    try {
      // The lists are written first, since they fill the table that the file has before them.
      byte[] lists = writer.lists(drawing);

      var section = new ByteArrayOutputStream();
      var data = new DataOutputStream(section);
      data.writeInt(writer.strings.size());
      for (String text : writer.strings.keySet()) {
        token(data, text);
      }
      data.writeInt(drawing.first());
      data.writeInt(drawing.stations().size());
      for (Position station : drawing.stations()) {
        integer(data, station.x());
        integer(data, station.z());
      }
      data.write(lists);
      return section.toByteArray();
    } catch (IOException e) {
      throw new UncheckedIOException("writing to memory failed", e);
    }
  }

  private byte[] lists(SolvedDrawing drawing) throws IOException {
    var lists = new ByteArrayOutputStream();
    var data = new DataOutputStream(lists);
    tracks(data, drawing);
    marks(data, kept(drawing.marks(), MARKS_KEPT, Solved.MAX_MARKS, MARK_ORDER));
    // A name may be longer than a string of the table, and a cut one would name something else.
    var named =
        drawing.bands().stream()
            .filter(band -> band.name().map(name -> name.text().length()).orElse(0) <= LONGEST)
            .toList();
    bands(data, kept(named, BANDS_KEPT, Solved.MAX_BANDS, BAND_ORDER));
    var held =
        drawing.lines().stream()
            .filter(line -> line.positions().size() <= Solved.MAX_POSITIONS)
            .toList();
    Comparator<SolvedDrawing.Line> telling =
        Comparator.<SolvedDrawing.Line>comparingInt(line -> LINES_KEPT.indexOf(line.kind()))
            .reversed()
            .thenComparing(LINE_ORDER);
    lines(data, kept(held, telling, Solved.MAX_LINES, LINE_ORDER));
    return lists.toByteArray();
  }

  /// As many of the entries as a list holds, in the order the file has them in.
  private static <T> List<T> kept(
      List<T> entries, Comparator<T> mattering, int most, Comparator<T> order) {
    return entries.stream().sorted(mattering).limit(most).sorted(order).toList();
  }

  private void tracks(DataOutputStream data, SolvedDrawing drawing) throws IOException {
    Comparator<SolvedDrawing.Track> order = Comparator.comparing(SolvedDrawing.Track::kind);
    var tracks = kept(drawing.tracks(), order, Solved.MAX_TRACKS, order);
    data.writeInt(tracks.size());
    for (var track : tracks) {
      if (track.heights().size() != drawing.stations().size()) {
        throw new IllegalArgumentException(
            "This cannot be saved: a track has a height for each station.");
      }
      var body = new ByteArrayOutputStream();
      var heights = new DataOutputStream(body);
      for (var height : track.heights()) {
        if (height.isPresent()) {
          integer(heights, height.getAsLong());
        } else {
          heights.writeInt(Solved.UNKNOWN_HEIGHT);
        }
      }
      entry(data, track.kind(), body);
    }
  }

  private void marks(DataOutputStream data, List<SolvedDrawing.Mark> marks) throws IOException {
    data.writeInt(marks.size());
    for (var mark : marks) {
      int kind = word(mark.kind());
      var body = new ByteArrayOutputStream();
      var fields = new DataOutputStream(body);
      fields.writeInt(mark.station());
      fields.writeInt(mark.planned());
      integer(fields, mark.x());
      integer(fields, mark.z());
      fields.writeByte(mark.side());
      fields.writeByte(mark.outcome());
      fields.writeInt(mark.reason().isEmpty() ? NONE : word(mark.reason()));
      if (mark.outcome() != SolvedSupport.SKIPPED) {
        integer(fields, mark.lowest());
        integer(fields, mark.highest());
      }
      entry(data, kind, body);
    }
  }

  private void bands(DataOutputStream data, List<SolvedDrawing.Band> bands) throws IOException {
    data.writeInt(bands.size());
    for (var band : bands) {
      int kind = word(band.kind());
      var body = new ByteArrayOutputStream();
      var fields = new DataOutputStream(body);
      fields.writeInt(band.name().isEmpty() ? NONE : word(band.name().get().text()));
      fields.writeInt(band.first());
      fields.writeInt(band.last());
      integer(fields, band.surface());
      integer(fields, band.asked());
      integer(fields, band.found());
      entry(data, kind, body);
    }
  }

  private void lines(DataOutputStream data, List<SolvedDrawing.Line> lines) throws IOException {
    data.writeInt(lines.size());
    for (var line : lines) {
      int kind = word(line.kind());
      var body = new ByteArrayOutputStream();
      var fields = new DataOutputStream(body);
      fields.writeInt(line.positions().size());
      for (Position at : line.positions()) {
        integer(fields, at.x());
        integer(fields, at.z());
        integer(fields, at.y());
      }
      entry(data, kind, body);
    }
  }

  private void entry(DataOutputStream data, String kind, ByteArrayOutputStream body)
      throws IOException {
    entry(data, word(kind), body);
  }

  private static void entry(DataOutputStream data, int kind, ByteArrayOutputStream body)
      throws IOException {
    data.writeInt(kind);
    data.writeInt(body.size());
    body.writeTo(data);
  }

  /// The place of a word in the table, which takes it in when it is new.
  private int word(String text) {
    return strings.computeIfAbsent(text, _ -> strings.size());
  }

  private static void integer(DataOutputStream data, long value) throws IOException {
    if (value != (int) value) {
      throw new IllegalArgumentException(
          "This cannot be saved: the number " + value + " takes more than four bytes.");
    }
    data.writeInt((int) value);
  }

  private static void token(DataOutputStream data, String text) throws IOException {
    if (!text.matches("[a-z0-9_:./-]{1," + LONGEST + "}")) {
      throw new IllegalArgumentException(
          "This cannot be saved: \""
              + text
              + "\" is not 1 to "
              + LONGEST
              + " characters from a to z, 0 to 9 and _ : . / -.");
    }
    data.writeByte(text.length());
    data.writeBytes(text);
  }

  private static int compare(List<Position> first, List<Position> second) {
    for (int i = 0; i < Math.min(first.size(), second.size()); i++) {
      int order = POSITION_ORDER.compare(first.get(i), second.get(i));
      if (order != 0) return order;
    }
    return Integer.compare(first.size(), second.size());
  }
}
