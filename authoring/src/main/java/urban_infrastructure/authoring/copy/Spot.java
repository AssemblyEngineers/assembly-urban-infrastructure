package urban_infrastructure.authoring.copy;

/// A place in a cross-section: the offset to the right of the line and the height over the deck's
/// surface.
record Spot(int o, int dy) implements Comparable<Spot> {
  static Spot of(At at) {
    return new Spot(at.o(), at.dy());
  }

  @Override
  public int compareTo(Spot other) {
    int across = Integer.compare(o, other.o);
    return across != 0 ? across : Integer.compare(dy, other.dy);
  }
}
