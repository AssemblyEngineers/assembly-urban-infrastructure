package urban_infrastructure.authoring.copy;

/// The slope of a brace's line, which picks the block the kit gives it.
enum Band {
  FLAT,
  GENTLE,
  DIAGONAL,
  STEEP;

  /// The band of a line that climbs `rise` blocks while it runs `run`.
  static Band of(long rise, long run) {
    long up = Math.abs(rise);
    long along = Math.abs(run);
    if (up == 0) {
      return FLAT;
    }
    if (2 * up < along) {
      return GENTLE;
    }
    return up <= 2 * along ? DIAGONAL : STEEP;
  }

  String key() {
    return name().toLowerCase(java.util.Locale.ROOT);
  }
}
