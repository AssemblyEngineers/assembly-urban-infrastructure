package urban_infrastructure.studio;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.assemblyengine.studio.api.SiteFiles;

/// The libraries that the world's lock names, by id, with the folder that holds each one's files. A
/// library's types and kits are read there, as Studio reads them.
final class LockedLibraries {
  /// The lock's object of libraries, whose values are fingerprints and no objects.
  private static final Pattern LIBRARIES = Pattern.compile("\"libraries\"\\s*:\\s*\\{([^{}]*)\\}");

  private static final Pattern ENTRY =
      Pattern.compile("\"([a-z][a-z0-9_.]*+)\"\\s*:\\s*\"sha256:([0-9a-f]{64})\"");

  private LockedLibraries() {}

  /// Each library's folder, relative to the assembly. None when the lock can't be read.
  static Map<String, String> folders(SiteFiles files) {
    var folders = new LinkedHashMap<String, String>();
    String lock;
    try {
      lock = files.readText("ae.lock");
    } catch (Exception unlocked) {
      return folders;
    }
    var libraries = LIBRARIES.matcher(lock);
    if (!libraries.find()) return folders;
    var entry = ENTRY.matcher(libraries.group(1));
    while (entry.find()) {
      folders.put(entry.group(1), ".ae/libraries/" + entry.group(2));
    }
    return folders;
  }

  /// The design files of a library's folder, or none while it is not fetched.
  static List<String> designs(SiteFiles files, String folder) {
    try {
      return files.list(folder).stream().filter(file -> file.endsWith(".ae")).toList();
    } catch (Exception unfetched) {
      return List.of();
    }
  }

  /// Where the data file that a design names is: `library:path` under a locked library's `data`,
  /// and otherwise a path under the assembly's own. Empty for a library that the world does not
  /// lock.
  static Optional<String> dataFile(SiteFiles files, String named) {
    int colon = named.indexOf(':');
    if (colon < 0) return Optional.of("data/" + named);
    return Optional.ofNullable(folders(files).get(named.substring(0, colon)))
        .map(folder -> folder + "/data/" + named.substring(colon + 1));
  }
}
