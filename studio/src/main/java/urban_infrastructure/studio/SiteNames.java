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
import java.util.stream.Collectors;
import org.assemblyengine.studio.api.SiteFiles;
import org.assemblyengine.studio.api.Workspace;

/// What Copy style reads of the assembly before it asks for a name. Studio's API names only what is
/// selected, so the module reads the rest from the files.
///
/// @param kinds the kind of each element of the assembly and of its locked libraries, by name
/// @param kits the names of the assembly's own kit files, without `.aekit`
/// @param designs the assembly's own design files
/// @param solved the names of the elements that have a solved file
record SiteNames(
    Map<String, String> kinds, Set<String> kits, List<String> designs, Set<String> solved) {
  /// What the Engine takes for a name.
  private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]*");

  private static final String KITS = "data/kits/";
  private static final String KIT = ".aekit";
  private static final String SOLVES = "data/solved/";
  private static final String SOLVE = ".solved";

  /// The file for new elements on an assembly that has no design file to take them.
  private static final String NEW_FILE = "styles.ae";

  /// The header as Studio offers it to a module. Studio's survey adds no elements to it.
  private static final String SITE_FILE = "site.ae";

  /// Reads the assembly. A file that can't be read adds nothing: the survey stops on a name that is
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
    return new SiteNames(kinds, named(files, KITS, KIT), designs, named(files, SOLVES, SOLVE));
  }

  private static List<String> designs(SiteFiles files) {
    try {
      return DesignFiles.list(files);
    } catch (Exception unlisted) {
      return List.of();
    }
  }

  /// What stands before `ending` in the names of the files of a folder.
  private static Set<String> named(SiteFiles files, String folder, String ending) {
    var names = new LinkedHashSet<String>();
    try {
      for (String entry : files.list(folder.substring(0, folder.length() - 1))) {
        if (entry.startsWith(folder) && entry.endsWith(ending)) {
          names.add(entry.substring(folder.length(), entry.length() - ending.length()));
        }
      }
    } catch (Exception none) {
      // An assembly with no file of this sort has no such folder.
    }
    return names;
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
    // The Engine takes a file that differs only in case for the same one.
    return kits.stream()
        .filter(name::equalsIgnoreCase)
        .findFirst()
        .map(kit -> "The assembly already has the kit file " + KITS + kit + KIT + ".");
  }

  /// Whether a survey can be asked to cover these elements: there are some, and none is a type,
  /// which has no place in the world. Studio says so itself of any other that has none.
  boolean placed(List<Workspace.Element> elements) {
    return !elements.isEmpty()
        && elements.stream()
            .noneMatch(element -> kinds.getOrDefault(element.id(), "").endsWith("_type"));
  }

  /// The structures among these elements that have no solved file. Studio learns where a structure
  /// is from its solve, so a survey can't be asked to cover one of them.
  List<String> unsolved(List<Workspace.Element> elements) {
    var structures =
        StructureTool.ALL.stream().map(StructureTool::kind).collect(Collectors.toSet());
    return elements.stream()
        .map(Workspace.Element::id)
        .filter(id -> structures.contains(kinds.get(id)) && !solved.contains(id))
        .toList();
  }

  /// The design file for the type that a survey proposes: that of the first selected element that
  /// is in one of the assembly's own, or else the assembly's first. Studio's API does not say which
  /// file is open, which is where the drawing tools put what they draw.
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
