package urban_infrastructure.authoring;

import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;

/// What a solve gives Studio to draw, which `docs/formats.md` calls the drawing section of a solved
/// file. Nothing is built from it.
///
/// The writer sorts the tracks and the entries, so their order here leaves no trace. A kind is a
/// word such as `ground` or `road`, which a reader that does not know it passes over.
///
/// @param first the structure's first station, 0 without stations
/// @param stations the structure's stations from the first to the last, of which only x and z are
///   saved. Empty for a structure without a line
/// @param tracks heights along the stations
/// @param marks things that stand at one place
/// @param bands things that run below some of the stations
/// @param lines lines in the world
public record SolvedDrawing(
    int first,
    List<Position> stations,
    List<Track> tracks,
    List<Mark> marks,
    List<Band> bands,
    List<Line> lines) {
  /// The drawing of a structure that has nothing to draw.
  public static final SolvedDrawing NONE =
      new SolvedDrawing(0, List.of(), List.of(), List.of(), List.of(), List.of());

  /// Copies the lists.
  public SolvedDrawing {
    stations = List.copyOf(stations);
    tracks = List.copyOf(tracks);
    marks = List.copyOf(marks);
    bands = List.copyOf(bands);
    lines = List.copyOf(lines);
  }

  /// @return whether there is nothing to draw, which the file says with a section of no bytes
  public boolean empty() {
    return stations.isEmpty()
        && tracks.isEmpty()
        && marks.isEmpty()
        && bands.isEmpty()
        && lines.isEmpty();
  }

  /// Heights along the stations.
  ///
  /// @param kind what the heights are of
  /// @param heights a world height for each station, empty where it is not known
  public record Track(String kind, List<OptionalLong> heights) {
    /// Copies the heights.
    public Track {
      heights = List.copyOf(heights);
    }
  }

  /// A thing that stands at one place. The one kind is `support`, one for each leg.
  ///
  /// @param kind what it is
  /// @param station the station of its middle, the planned one when it was left out
  /// @param planned the station that the type wants its middle at
  /// @param x the x of the column in the middle of it
  /// @param z the z of that column
  /// @param side `SolvedSupport.CENTER`, `LEFT` or `RIGHT`
  /// @param outcome `SolvedSupport.PLACED`, `MOVED` or `SKIPPED`
  /// @param reason why it was moved or left out, empty when it was neither
  /// @param lowest the height of its lowest block. Not saved for one that was left out
  /// @param highest the height of its highest block. Not saved for one that was left out
  public record Mark(
      String kind,
      int station,
      int planned,
      long x,
      long z,
      int side,
      int outcome,
      String reason,
      long lowest,
      long highest) {}

  /// Something that runs below some of the stations: a `road` or `water`.
  ///
  /// @param kind what it is
  /// @param name its element, empty for what has none
  /// @param first the first station it lies under
  /// @param last the last one
  /// @param surface the height of its surface block where the clear height is least
  /// @param asked the clear height over it that the solve asked for
  /// @param found the clear height that the solve found
  public record Band(
      String kind,
      Optional<Name> name,
      int first,
      int last,
      long surface,
      long asked,
      long found) {}

  /// A line in the world, such as a `face` that an earthwork slopes away from.
  ///
  /// @param kind what it is
  /// @param positions corners of blocks, which are joined by straight segments, at least two
  public record Line(String kind, List<Position> positions) {
    /// Copies the positions.
    public Line {
      positions = List.copyOf(positions);
    }
  }
}
