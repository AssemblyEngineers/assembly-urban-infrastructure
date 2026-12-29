package org.assemblyengine.studio.view3d;

import java.awt.Component;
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

  /// The labels of the lines that the profile draws.
  public static List<String> lines(View3dPane pane) {
    return profile(pane).shown().stream()
        .flatMap(data -> data.series().stream())
        .map(ProfileView.Series::label)
        .toList();
  }

  /// Whether nothing that the 3D view shows is older than the last change or still on its way. In
  /// the Scene view the frame on screen also has to be drawn for the present camera and size.
  public static boolean current(View3dPane pane) throws ReflectiveOperationException {
    var loading = ((PreviewNotices) field(pane, "previewNotices")).loading();
    return !(boolean) field(pane, "updating")
        && !((Component) field(pane, "checkedBar")).isVisible()
        && !loading.hasWorldProgress()
        && (pane.mode() != ViewMode.SCENE || pane.hasCurrentSceneFrame());
  }

  private static Object field(View3dPane pane, String name) throws ReflectiveOperationException {
    Field field = View3dPane.class.getDeclaredField(name);
    field.setAccessible(true);
    return field.get(pane);
  }

  /// Waits until the renderer has drawn and delivered all that it was told of. Not on the event
  /// thread, which puts the delivered frame on screen.
  public static boolean awaitRest(View3dPane pane, long millis) throws InterruptedException {
    return pane.awaitRest(millis);
  }

  /// How many frames the renderer has delivered.
  public static long framesDrawn(View3dPane pane) {
    return pane.framesDrawn();
  }

  /// Whether the last paint drew the key: a view with no room for it leaves it out.
  public static boolean keyDrawn(View3dPane pane) throws ReflectiveOperationException {
    return ((ExtensionOverlayLayer) field(pane, "extensionOverlays")).paintedKeyBounds() != null;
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
