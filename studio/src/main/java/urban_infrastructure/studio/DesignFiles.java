package urban_infrastructure.studio;

import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.studio.api.SiteFiles;

/// The design files of the site, which the module reads for what Studio's API does not say.
final class DesignFiles {
  /// How far below the site's root design files are looked for.
  private static final int DEPTH = 8;

  private DesignFiles() {}

  /// The site's own design files. A library's are not among them.
  static List<String> list(SiteFiles files) throws Exception {
    var found = new ArrayList<String>();
    // The root is asked for as "", which Studio reads as it does "." and the testkit's context
    // lists too.
    var directories = new ArrayList<String>(List.of(""));
    for (int depth = 0; depth < DEPTH && !directories.isEmpty(); depth++) {
      var below = new ArrayList<String>();
      for (String directory : directories) {
        for (String entry : files.list(directory)) {
          if (outsideTheDesign(entry)) continue;
          if (entry.endsWith(".ae")) {
            found.add(entry);
          } else if (isDirectory(files, entry)) {
            below.add(entry);
          }
        }
      }
      directories = below;
    }
    return found;
  }

  /// The Engine's design files are those outside `data` and outside hidden folders. The whole path
  /// is looked at, since the testkit's context lists everything below a directory where Studio
  /// lists its immediate children.
  private static boolean outsideTheDesign(String entry) {
    return entry.startsWith(".")
        || entry.contains("/.")
        || entry.equals("data")
        || entry.startsWith("data/");
  }

  private static boolean isDirectory(SiteFiles files, String entry) {
    try {
      files.list(entry);
      return true;
    } catch (Exception notListed) {
      return false;
    }
  }
}
