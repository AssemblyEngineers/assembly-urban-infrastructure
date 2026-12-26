package urban_infrastructure.authoring;

/// Which ends of a tunnel get its type's portal: the near one, at its first station, and the far
/// one.
record TunnelEnds(boolean near, boolean far) {
  static final TunnelEnds BOTH = new TunnelEnds(true, true);

  static final TunnelEnds NEITHER = new TunnelEnds(false, false);
}
