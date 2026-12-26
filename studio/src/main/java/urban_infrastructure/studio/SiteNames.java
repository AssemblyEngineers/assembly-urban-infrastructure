package urban_infrastructure.studio;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.assemblyengine.studio.api.SiteFiles;
import org.assemblyengine.studio.api.Workspace;

/// What Copy style reads of the site before it asks for a name. Studio's API names only what is
/// selected, so the module reads the rest from the files.
///
/// @param kinds the kind of each element of the site and of its locked libraries, by name
/// @param kits the names of the site's own kit files, without `.aekit`
/// @param designs the site's own design files
record SiteNames(Map<String, String> kinds, Set<String> kits, List<String> designs) {
  /// What the Engine takes for a name.
  private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]*");

  private static final String KITS = "data/kits/";
  private static final String KIT = ".aekit";

  /// The file for new elements on a site that has no design file to take them.
  private static final String NEW_FILE = "styles.ae";

  /// The one file whose elements Studio's survey does not add to.
  private static final String SITE_FILE = "site.ae";

  /// Reads the site. A file that can't be read adds nothing: the survey stops on a name that is
  /// taken, so nothing is overwritten for want of it here.
  static SiteNames read(SiteFiles files) {
    var kinds = new LinkedHashMap<String, String>();
    var designs = designs(files);
    for (String file : designs) {
      try {
        elements(files.readDesignText(file), kinds);
      } catch (Exception unread) {
        // See above.
      }
    }
    for (String folder : LockedLibraries.folders(files).values()) {
      for (String file : LockedLibraries.designs(files, folder)) {
        try {
          elements(files.readText(file), kinds);
        } catch (Exception unread) {
          // See above.
        }
      }
    }
    return new SiteNames(kinds, kits(files), designs);
  }

  private static List<String> designs(SiteFiles files) {
    try {
      return DesignFiles.list(files);
    } catch (Exception unlisted) {
      return List.of();
    }
  }

  private static Set<String> kits(SiteFiles files) {
    var kits = new LinkedHashSet<String>();
    try {
      for (String entry : files.list("data/kits")) {
        if (entry.startsWith(KITS) && entry.endsWith(KIT)) {
          kits.add(entry.substring(KITS.length(), entry.length() - KIT.length()));
        }
      }
    } catch (Exception none) {
      // A site with no kit of its own has no such folder.
    }
    return kits;
  }

  /// Adds the elements that a design's top level names. A settings block is no element.
  private static void elements(String text, Map<String, String> kinds) {
    var tokens = new ArrayList<String>();
    SelectedStructure.tokenize(text, tokens);
    int depth = 0;
    for (int i = 0; i < tokens.size(); i++) {
      if (depth == 0
          && i + 2 < tokens.size()
          && tokens.get(i + 2).equals("{")
          && !tokens.get(i).equals("settings")) {
        kinds.putIfAbsent(tokens.get(i + 1), tokens.get(i));
      }
      depth += SelectedStructure.nesting(tokens.get(i));
    }
  }

  /// The first of `style_1`, `style_2` and on that neither an element nor a kit file has.
  String freeName() {
    int number = 1;
    while (problem("style_" + number).isPresent()) number++;
    return "style_" + number;
  }

  /// Why a style can't have a name, as a sentence, or empty when it can.
  Optional<String> problem(String name) {
    if (name.isBlank()) return Optional.of("Type a name for the style.");
    if (!NAME.matcher(name).matches()) {
      return Optional.of(
          "A name starts with a lowercase letter and holds only lowercase letters, digits and"
              + " underscores.");
    }
    if (kinds.containsKey(name)) {
      return Optional.of("An element is already named " + name + ".");
    }
    if (kits.contains(name)) {
      return Optional.of("The site already has the kit file " + KITS + name + KIT + ".");
    }
    return Optional.empty();
  }

  /// Whether a survey can be asked to cover these elements: there are some, and none is a type,
  /// which has no place in the world. Studio says so itself of any other that has none.
  boolean placed(List<Workspace.Element> elements) {
    return !elements.isEmpty()
        && elements.stream()
            .noneMatch(element -> kinds.getOrDefault(element.id(), "").endsWith("_type"));
  }

  /// The design file for the type that a survey proposes: that of the first selected element that
  /// is in one of the site's own, or else the site's first. Studio's API does not say which file is
  /// open, which is where the drawing tools put what they draw.
  String designFile(List<Workspace.Element> selected) {
    return selected.stream()
        .map(element -> element.file().orElse(null))
        .filter(Objects::nonNull)
        .filter(file -> designs.contains(file) && !file.equals(SITE_FILE))
        .findFirst()
        .or(() -> designs.stream().filter(file -> !file.equals(SITE_FILE)).findFirst())
        .orElse(NEW_FILE);
  }
}
