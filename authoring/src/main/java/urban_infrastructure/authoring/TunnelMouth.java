package urban_infrastructure.authoring;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.extension.api.space.Position;

/// One portal as it was built.
///
/// @param station the station of the line it stands at
/// @param sign -1 at the near end of the tunnel and 1 at the far one
/// @param left the lowest offset of the lining across the line
/// @param right the highest offset of the lining
/// @param portalLeft the lowest offset that the portal reaches
/// @param portalRight the highest offset that the portal reaches
/// @param roof the height of the highest block of the lining, from the line's
/// @param mouth the cells of the clear space at the station and a block out of it, none of which
///   the portal may take
/// @param entrance the stations and clear space just past the portal, absent at an end of the line
/// @param slant what a headwall or collar does at a mouth on a slant, absent at one along x or z
record TunnelMouth(
    int station,
    int sign,
    long left,
    long right,
    long portalLeft,
    long portalRight,
    long roof,
    Set<Position> mouth,
    Optional<Way> entrance,
    Optional<Slant> slant) {
  TunnelMouth {
    mouth = Collections.unmodifiableSet(new LinkedHashSet<>(mouth));
  }

  /// The exact inclusive interval laid by the sweep, with the cells it reaches outside the bore.
  record Way(StretchEnds.Stations stations, Set<Position> cells) {
    Way {
      cells = Collections.unmodifiableSet(new LinkedHashSet<>(cells));
    }
  }

  /// The front of a mouth on a slant.
  ///
  /// @param front the shape it has, none where it follows the walked stations in steps
  /// @param lack why it has not the shape that its slant asks for, as what that would reach
  /// @param bent whether the line bends at the mouth, which a frame of even width does not follow
  record Slant(Optional<TunnelFront> front, Optional<String> lack, boolean bent) {}

  /// The clear cells on the line just past the portal that nothing of the tunnel takes.
  Set<Position> way() {
    return entrance.map(Way::cells).orElse(Set.of());
  }
}
