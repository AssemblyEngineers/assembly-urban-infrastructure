package urban_infrastructure.authoring;

import static java.util.Objects.requireNonNull;

import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.extension.api.Name;
import org.jspecify.annotations.Nullable;

/// A type as it was read and checked, with every default filled in.
///
/// @param name the type element's name
/// @param maxSpan the longest span a bridge type allows
/// @param abutment the role of a bridge's abutments, the first support's when none is written.
///   Empty for a type without abutments
/// @param abutments which ends of a bridge have one
/// @param abutmentBearing what a bridge's abutments stand on
/// @param floating whether a bridge's cells need no path to the ground
/// @param clearOverDeck the blocks over a bridge's deck that nothing beside it may take
/// @param underside the role that covers a bridge's deck from below, or empty
/// @param undersideDeep how many blocks deep the underside is
/// @param wall what only a wall type says, or null
/// @param tunnel what only a tunnel type says, or null
record TypeSpec(
    Name name,
    StructureType.Kind kind,
    List<Support> supports,
    List<Guide> guides,
    List<Drawn> sections,
    List<Bracing> braces,
    List<Row> slots,
    OptionalLong maxSpan,
    Optional<Name> abutment,
    Ends abutments,
    Supports.Bearing abutmentBearing,
    boolean floating,
    long clearOverDeck,
    Optional<Name> underside,
    long undersideDeep,
    @Nullable Wall wall,
    @Nullable Tunnel tunnel) {
  TypeSpec {
    supports = List.copyOf(supports);
    guides = List.copyOf(guides);
    sections = List.copyOf(sections);
    braces = List.copyOf(braces);
    slots = List.copyOf(slots);
  }

  /// The wall fields, for code that only a wall type reaches.
  Wall requiredWall() {
    return requireNonNull(wall);
  }

  /// The tunnel fields, for code that only a tunnel type reaches.
  Tunnel requiredTunnel() {
    return requireNonNull(tunnel);
  }

  /// Which ends of a bridge have an abutment. The order is that of the `abutments` words.
  enum Ends {
    BOTH,
    START,
    END,
    NONE;

    boolean atStart() {
      return this == BOTH || this == START;
    }

    boolean atEnd() {
      return this == BOTH || this == END;
    }
  }

  /// Which side a guide or a support is on. The order is that of the `side` words.
  enum Aside {
    CENTER,
    LEFT,
    RIGHT,
    BOTH
  }

  /// A record of `supports`.
  ///
  /// @param every the spacing of repeated supports, 0 for one written with `at`
  /// @param fixed whether repeated ones stand exactly `every` apart from `start`, not evenly
  /// @param start the station of the first one's middle when `fixed`, 0 otherwise
  /// @param at the place of a single support, or null
  /// @param hasRise whether `rise` or `share_rise` is not 0
  /// @param bearing what its legs stand on, rock where its kind does not say
  /// @param down how far a leg with no bearing reaches from its top, 0 otherwise
  record Support(
      Optional<Name> name,
      Name part,
      long every,
      boolean fixed,
      long start,
      @Nullable Ratio at,
      long least,
      long within,
      long thick,
      long wide,
      Aside side,
      long across,
      Optional<Name> to,
      long rise,
      Ratio shareRise,
      boolean hasRise,
      Optional<Name> cap,
      long capDeep,
      long capOut,
      Optional<Name> footing,
      long footingOut,
      long footingDeep,
      Supports.Bearing bearing,
      long down,
      List<Head> heads) {}

  /// A record of `heads`: one step of the top of a support.
  ///
  /// @param row where the record stands in `heads`
  /// @param along how far it reaches past the column along the line
  /// @param outward how far it reaches across the line, on the side that `across` counts for a leg
  /// @param inward how far it reaches across the line, on the other side
  record Head(
      int row,
      Name part,
      Optional<Name> edge,
      Optional<Name> corner,
      long deep,
      long along,
      long outward,
      long inward) {}

  /// What a guide's heights count from: the first word of its kind's `base`, or the second, which
  /// is `soffit`, `foot` or `crown`.
  enum Base {
    FIRST,
    SECOND
  }

  /// How the points of a guide are joined. The order is that of the `join` words.
  enum Join {
    STRAIGHT,
    STEPS,
    SMOOTH
  }

  /// A record of `points`.
  ///
  /// @param at its share of the guide's own stretch
  /// @param across how far it moves the guide across, outward on a side
  record Point(Ratio at, long up, Ratio share, long across) {}

  /// A record of `guides`.
  ///
  /// @param upMiddle the written height in the middle, or empty
  /// @param shareMiddle the written share of the middle, or null
  /// @param points the records of `points` that name it, with `at` strictly rising, or none
  record Guide(
      Name name,
      Aside side,
      long across,
      Base base,
      boolean overSpan,
      Ratio from,
      Ratio to,
      long up,
      OptionalLong upMiddle,
      long upEnd,
      Ratio share,
      @Nullable Ratio shareMiddle,
      Ratio shareEnd,
      Optional<Name> part,
      long wide,
      long deep,
      List<Point> points,
      Join join) {
    Guide {
      points = List.copyOf(points);
    }

    /// Whether a point moves it across.
    boolean swings() {
      return points.stream().anyMatch(point -> point.across() != 0);
    }
  }

  /// A record of `sections`, which has one of a section and a part.
  ///
  /// @param section the kit section it draws, or empty
  /// @param part the role of the one block it draws, or empty
  /// @param every the spacing, 0 for every station
  /// @param fixed whether the places stand exactly `every` apart from `start`, not evenly
  /// @param start the station of the first one's middle when `fixed`, 0 otherwise
  /// @param intoDeck whether it takes a bridge's own deck's cells below the surface
  record Drawn(
      Optional<Name> section,
      Optional<Name> part,
      Name follows,
      long across,
      long up,
      long every,
      boolean fixed,
      long start,
      long thick,
      boolean intoDeck) {}

  /// When a brace is laid, by the heights of its ends.
  enum Where {
    ANY,
    ABOVE,
    BELOW
  }

  /// A record of `braces`.
  ///
  /// @param every the spacing, 0 when it has none
  /// @param joint the kit's brace entry whose blocks close its lines, or empty to leave them as
  ///   they are
  /// @param at the place of a single brace, or null
  /// @param clearOverDeck how many clear blocks a line has to leave above a bridge's deck to be
  ///   laid, or empty to lay every line
  record Bracing(
      Name brace,
      Optional<Name> joint,
      Name from,
      Name to,
      long fromAcross,
      long toAcross,
      long fromUp,
      long toUp,
      boolean opposite,
      long every,
      boolean fixed,
      long start,
      Ratio step,
      @Nullable Ratio at,
      Ratio reach,
      Where where,
      OptionalLong clearOverDeck) {}

  /// A record of `slots`.
  ///
  /// @param spaced whether `every` is laid out over the structure, not counted from the start of
  ///   the line
  /// @param fixed whether the places then stand exactly `every` apart from `start`, not evenly
  record Row(
      Name name,
      Name follows,
      long across,
      long up,
      long every,
      boolean spaced,
      boolean fixed,
      long start) {
    /// The same slot with a place at every station that it is given.
    Row atEach() {
      return new Row(name, follows, across, up, 1, false, false, 0);
    }
  }

  /// What only a wall type says.
  record Wall(
      Name part,
      long thick,
      Ratio batter,
      Ratio batterBack,
      List<Course> courses,
      Optional<Name> coping,
      long copingOut,
      Optional<Name> footing,
      long footingOut,
      long footingDeep,
      long returns,
      boolean topLine,
      long topUp,
      OptionalLong topHeight,
      boolean facesBack,
      boolean holdsWater,
      Supports.Bearing bearing,
      long leastCourses) {
    Wall {
      courses = List.copyOf(courses);
    }
  }

  /// A record of `courses`.
  ///
  /// @param every the spacing of the bands, 0 for one band
  record Course(Name part, long deep, boolean fromFoot, long offset, long every) {}

  /// Which sides of the clear space a layer of lining covers.
  enum Sides {
    ALL,
    ROOF,
    WALLS,
    FLOOR
  }

  /// A record of `lining`.
  record Layer(Name part, Sides where) {}

  /// The shape of a portal.
  enum Portal {
    HEADWALL,
    COLLAR,
    FLUSH
  }

  /// What only a tunnel type says.
  ///
  /// @param portalSection the kit section that draws each portal, or empty for one of a form
  /// @param portalLong how many stations a drawn portal covers at each mouth
  record Tunnel(
      String method,
      OptionalLong clearWidth,
      long clearHeight,
      long minCover,
      List<Layer> lining,
      Optional<Name> rib,
      long ribEvery,
      long ribLong,
      Optional<Name> portal,
      Portal portalForm,
      long portalUp,
      long portalOut,
      Optional<Name> portalSection,
      long portalLong,
      long maxVoid) {
    Tunnel {
      lining = List.copyOf(lining);
    }

    /// The same with another clear width where one is given.
    Tunnel wide(OptionalLong width) {
      return new Tunnel(
          method,
          width.isPresent() ? width : clearWidth,
          clearHeight,
          minCover,
          lining,
          rib,
          ribEvery,
          ribLong,
          portal,
          portalForm,
          portalUp,
          portalOut,
          portalSection,
          portalLong,
          maxVoid);
    }

    /// The same without portals.
    Tunnel flush() {
      return new Tunnel(
          method,
          clearWidth,
          clearHeight,
          minCover,
          lining,
          rib,
          ribEvery,
          ribLong,
          Optional.empty(),
          Portal.FLUSH,
          portalUp,
          portalOut,
          Optional.empty(),
          portalLong,
          maxVoid);
    }

    /// Whether the type builds anything at an end beside the lining.
    boolean portals() {
      return portalSection.isPresent() || portalForm != Portal.FLUSH;
    }

    /// Whether the portal is a collar, which stands a block out of the ground.
    boolean collar() {
      return portalSection.isEmpty() && portalForm == Portal.COLLAR;
    }
  }

  /// The same with another tunnel's part.
  TypeSpec withTunnel(Tunnel other) {
    return new TypeSpec(
        name,
        kind,
        supports,
        guides,
        sections,
        braces,
        slots,
        maxSpan,
        abutment,
        abutments,
        abutmentBearing,
        floating,
        clearOverDeck,
        underside,
        undersideDeep,
        wall,
        other);
  }

  /// The support that a name belongs to, or empty.
  Optional<Support> support(Name wanted) {
    return supports.stream()
        .filter(support -> support.name().filter(wanted::equals).isPresent())
        .findFirst();
  }

  /// The guide of a name, or empty.
  Optional<Guide> guide(Name wanted) {
    return guides.stream().filter(guide -> guide.name().equals(wanted)).findFirst();
  }

  /// The side of the guide or support of a name.
  Aside sideOf(Name wanted) {
    return guide(wanted)
        .map(Guide::side)
        .or(() -> support(wanted).map(Support::side))
        .orElseThrow(() -> new IllegalStateException("no guide or support " + wanted.text()));
  }
}
