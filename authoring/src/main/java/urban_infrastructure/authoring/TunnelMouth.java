package urban_infrastructure.authoring;

import java.util.Collections;
import java.util.LinkedHashSet;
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
/// @param top the world height of the highest block of the portal
/// @param wall the columns of a headwall that are founded as a wall's are, at height 0, none for
///   another portal
/// @param mouth the cells of the clear space at the station and a block out of it, none of which
///   the portal may take
record TunnelMouth(
    int station,
    int sign,
    long left,
    long right,
    long portalLeft,
    long portalRight,
    long roof,
    long top,
    Set<Position> wall,
    Set<Position> mouth) {
  TunnelMouth {
    wall = Collections.unmodifiableSet(new LinkedHashSet<>(wall));
    mouth = Collections.unmodifiableSet(new LinkedHashSet<>(mouth));
  }
}
