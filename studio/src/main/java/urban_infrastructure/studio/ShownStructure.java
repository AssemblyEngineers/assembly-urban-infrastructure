package urban_infrastructure.studio;

/// The drawing of the selected structure and what the assembly says of it now.
///
/// @param name the structure's element
/// @param drawing what its last solve drew
/// @param stale whether the structure has changed since that solve
/// @param heights the clear heights that the design writes now
record ShownStructure(String name, Drawing drawing, boolean stale, ClearHeights heights) {
  /// The clear height that a road or water is to have: the design's, else the one the solve used.
  int asked(Drawing.Band band) {
    var written = band.water() ? heights.water() : heights.road();
    return written.orElse(band.asked());
  }

  boolean tooLow(Drawing.Band band) {
    return band.found() < asked(band);
  }

  /// The figure of a clear height, such as `main_street: 3 clear, 4 needed`.
  String clearance(Drawing.Band band) {
    String over = band.water() ? "Water" : band.name();
    String figure = over + ": " + band.found() + " clear";
    return tooLow(band) ? figure + ", " + asked(band) + " needed" : figure;
  }

  /// The color of something drawn: its own, or muted when the drawing is of an earlier design.
  String color(String token) {
    return stale ? "text-muted" : token;
  }
}
