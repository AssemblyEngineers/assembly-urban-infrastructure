package urban_infrastructure.studio;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.assemblyengine.studio.api.Contributions;
import org.assemblyengine.studio.api.Registration;
import org.assemblyengine.studio.api.SiteFiles;
import org.assemblyengine.studio.api.StudioContext;

/// The picture of each bridge type, which Studio shows as tiles where a bridge picks its `type`:
/// the site's own types and those of its locked libraries. They are drawn off the event thread and
/// registered when they change, since Studio asks for one while it builds the form. Used on the
/// event thread.
final class TypePictures implements Registration {
  private static final String TYPE = "bridge_type";

  private final StudioContext context;
  private Map<String, Contributions.Picture> drawn = Map.of();
  private Registration registered = () -> {};
  private Registration read = () -> {};

  TypePictures(StudioContext context) {
    this.context = context;
  }

  /// Draws the types again, after the design changed.
  void refresh() {
    read.close();
    SiteFiles files = context.siteFiles();
    read = context.background().submit(() -> draw(files), this::publish, _ -> {});
  }

  /// The picture of every type, or null when the site's files can't be listed or read. Studio tells
  /// the person of every background task that throws, and this one runs at each design change, also
  /// while files are being written, so it throws nothing and the last pictures stand.
  private static Map<String, Contributions.Picture> draw(SiteFiles files) {
    var pictures = new LinkedHashMap<String, Contributions.Picture>();
    try {
      for (String file : DesignFiles.list(files)) {
        draw(files.readDesignText(file), pictures);
      }
      for (String folder : LockedLibraries.folders(files).values()) {
        for (String file : libraryDesigns(files, folder)) {
          draw(files.readText(file), pictures);
        }
      }
    } catch (Exception unread) {
      return null;
    }
    return pictures;
  }

  private static List<String> libraryDesigns(SiteFiles files, String folder) {
    try {
      return files.list(folder).stream().filter(file -> file.endsWith(".ae")).toList();
    } catch (Exception unfetched) {
      return List.of();
    }
  }

  private static void draw(String text, Map<String, Contributions.Picture> pictures) {
    for (DesignText.Element element : DesignText.elements(text)) {
      if (element.kind().equals(TYPE)) {
        TypePicture.of(element.fields())
            .ifPresent(picture -> pictures.putIfAbsent(element.name(), picture));
      }
    }
  }

  private void publish(Map<String, Contributions.Picture> next) {
    if (next == null || next.equals(drawn)) return;
    drawn = next;
    Registration previous = registered;
    registered = context.pictures(provider(next));
    previous.close();
  }

  private static Contributions.ElementPictures provider(
      Map<String, Contributions.Picture> pictures) {
    return new Contributions.ElementPictures() {
      @Override
      public boolean pictures(String kind, String member) {
        return kind.equals("bridge") && member.equals("type");
      }

      @Override
      public Optional<Contributions.Picture> picture(String element) {
        return Optional.ofNullable(pictures.get(element));
      }
    };
  }

  @Override
  public void close() {
    read.close();
    read = () -> {};
    registered.close();
  }
}
