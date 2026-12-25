package org.assemblyengine.studio.view3d;

import java.lang.reflect.Field;
import java.util.List;
import java.util.OptionalDouble;
import org.assemblyengine.studio.api.ProfileSource;
import org.assemblyengine.studio.api.Viewport;

/// What Studio's preview holds of the modules' layers and profile, for a host test. Every method is
/// called on the event thread.
public final class DrawnViews {
  private DrawnViews() {}

  private static ExtensionOverlayLayer overlays(View3dPane pane)
      throws ReflectiveOperationException {
    Field field = View3dPane.class.getDeclaredField("extensionOverlays");
    field.setAccessible(true);
    return (ExtensionOverlayLayer) field.get(pane);
  }

  /// The ids of the modules' layers, such as `urban_infrastructure/clearance`.
  public static List<String> layers(View3dPane pane) throws ReflectiveOperationException {
    return overlays(pane).layers().stream().map(ExtensionOverlayLayer.Layer::id).toList();
  }

  /// What a layer draws, or null before Studio has read it.
  public static Viewport.Overlay layer(View3dPane pane, String id)
      throws ReflectiveOperationException {
    return overlays(pane).snapshot(id);
  }

  private static ProfileView profile(View3dPane pane) {
    return (ProfileView) pane.profilePanel();
  }

  /// The markers that the profile draws.
  public static List<ProfileSource.Marker> markers(View3dPane pane) {
    return profile(pane).shown().stream().flatMap(data -> data.markers().stream()).toList();
  }

  /// The labels of the bands that the profile draws.
  public static List<String> bands(View3dPane pane) {
    return profile(pane).shown().stream()
        .flatMap(data -> data.bands().stream())
        .map(ProfileSource.Band::label)
        .toList();
  }

  /// The distance that the profile marks, of the first source that marks one.
  public static OptionalDouble selectedAt(View3dPane pane) {
    return profile(pane).shown().stream()
        .map(ProfileData::selectedAt)
        .filter(OptionalDouble::isPresent)
        .findFirst()
        .orElse(OptionalDouble.empty());
  }

  /// Puts the Top view (or the Side view) on the layer (or the section) through a block, with
  /// `half` blocks of room on each side of it.
  public static void cut(View3dPane pane, boolean top, int x, int y, int z, int half) {
    pane.setMode(top ? ViewMode.PLAN : ViewMode.ELEVATION);
    pane.slicePane().showPlaceWhenSized(new PlaceHandoff.Place(x, y, z), half);
  }

  /// Picks a marker of the profile, as a click on it does.
  public static void pickMarker(View3dPane pane, String id) {
    for (var data : profile(pane).shown()) {
      for (var marker : data.markers()) {
        if (marker.id().equals(id)) {
          profile(pane).pickMarker(data, marker);
          return;
        }
      }
    }
    throw new AssertionError("The profile has no marker " + id);
  }
}
