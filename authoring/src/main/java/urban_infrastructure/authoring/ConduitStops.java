package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// What a conduit that cannot be built beside another says.
final class ConduitStops {
  private ConduitStops() {}

  /// The stop for a clash that the solve's conduit is one side of.
  ///
  /// @param own the solve's conduit
  /// @param height the clear height of the other conduit
  /// @param ownHeight that of the solve's conduit
  static Refusal of(ConduitNetwork.Clash clash, ConduitDesign own, long ownHeight, long height) {
    boolean first = clash.one().equals(own.name());
    Name other = first ? clash.other() : clash.one();
    long mine = first ? clash.floor() : clash.otherFloor();
    long theirs = first ? clash.otherFloor() : clash.floor();
    String reason =
        switch (clash.fault()) {
          case CROSSING -> crossing(own.name(), other, clash.at(), mine, theirs, ownHeight, height);
          case SHAFT -> shaft(clash.one(), clash.other(), clash.at(), own.name());
          case DRAIN ->
              drain(clash.one(), clash.other(), clash.at(), clash.floor(), clash.otherFloor());
        };
    return new Refusal(reason, new Box(clash.at(), clash.at())).at(own.line().source());
  }

  /// The stop for two conduits that run into each other on a climb.
  static Refusal beside(ConduitDesign own, Name other, Position at, long mine, long theirs) {
    String reason =
        "The conduits "
            + own.name().text()
            + " and "
            + other.text()
            + " run into each other on a climb: at "
            + StructureBlocks.told(at)
            + " the floor of "
            + own.name().text()
            + " is at Y "
            + mine
            + " and that of "
            + other.text()
            + " beside it at Y "
            + theirs
            + ", more than a block apart. Move them apart, or give one the other's grade.";
    return new Refusal(reason, new Box(at, at)).at(own.line().source());
  }

  private static String crossing(
      Name own, Name other, Position at, long mine, long theirs, long ownHeight, long height) {
    boolean above = mine > theirs;
    // A block of lining or ground lies between them once one floor is over the other's clear space.
    long apart = (above ? theirs + height : mine + ownHeight) + 1;
    long part = apart - (above ? mine : theirs);
    long join = Math.abs(mine - theirs) - 1;
    return "The conduit "
        + own.text()
        + " crosses the conduit "
        + other.text()
        + " at "
        + StructureBlocks.told(at)
        + " with no layer of ground or lining between them: its floor there is at Y "
        + mine
        + " and that of "
        + other.text()
        + " at Y "
        + theirs
        + ". "
        + (above ? "Raise " : "Lower ")
        + own.text()
        + " by "
        + blocks(part)
        + " to pass "
        + (above ? "over " : "under ")
        + other.text()
        + ", or "
        + (above ? "lower it by " : "raise it by ")
        + blocks(join)
        + " to join it.";
  }

  private static String shaft(Name of, Name into, Position at, Name own) {
    String shaft =
        own.equals(of)
            ? "A shaft of the conduit " + of.text() + " runs into the conduit " + into.text()
            : "A shaft of the conduit "
                + of.text()
                + " runs into the conduit "
                + into.text()
                + ", above "
                + of.text();
    return shaft
        + ", at "
        + StructureBlocks.told(at)
        + ". Move the shaft to another station, or move one of the two.";
  }

  private static String drain(Name drain, Name into, Position at, long floor, long other) {
    return "The drain "
        + drain.text()
        + " meets the conduit "
        + into.text()
        + " at "
        + StructureBlocks.told(at)
        + " from below: its floor there is at Y "
        + floor
        + " and that of "
        + into.text()
        + " at Y "
        + other
        + ", and water does not run up. Raise "
        + drain.text()
        + " or lower "
        + into.text()
        + ".";
  }

  private static String blocks(long count) {
    return count + (count == 1 ? " block" : " blocks");
  }
}
