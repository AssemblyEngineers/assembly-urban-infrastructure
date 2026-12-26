package urban_infrastructure.authoring.copy;

/// Where a cell lies along and about a line: its station, the offset to the right of the line and
/// the height over the deck's surface at that station.
record At(int t, int o, int dy) implements Comparable<At> {
  @Override
  public int compareTo(At other) {
    int station = Integer.compare(t, other.t);
    if (station != 0) {
      return station;
    }
    int across = Integer.compare(o, other.o);
    return across != 0 ? across : Integer.compare(dy, other.dy);
  }
}
