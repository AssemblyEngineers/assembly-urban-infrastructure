package urban_infrastructure.authoring;

import java.util.Locale;

/// Why a place gets no part, or a run is left out. Where several hold, the first here is given. The
/// token is what the solved file saves.
enum FixtureSkip {
  /// The line of the offset cannot be laid at the station, past a bend that is too tight for it.
  TIGHT_BEND,
  OUTSIDE_SITE,
  KEEP_BOX,
  PROTECTED,
  IN_ROADWAY,
  /// With `faces = road`, no part of the element's chain fits the sides of the place that have
  /// roadway.
  NO_ROADWAY_THERE,
  /// The host's blocks fill the place and the three cells over it.
  NO_ROOM,
  /// The part that stands there has no blocks, so the place is left empty.
  NO_BLOCKS,
  IN_WATER,
  /// Its block, or a block of the run, would be a new source of water that could run out.
  WOULD_POUR,
  OVERLAPS_BUILT,
  IN_TREE,
  /// A block that is no plant stands on, hangs from or is held by what the part would take.
  HOLDS_BLOCK,
  OVERLAPS_PART,
  NO_BEARING,
  /// A run would pass through something.
  MEETS_BLOCK,
  /// The tops that a run would join are side by side at two heights, with no column between them
  /// for it.
  NO_GAP;

  String token() {
    return name().toLowerCase(Locale.ROOT);
  }
}
