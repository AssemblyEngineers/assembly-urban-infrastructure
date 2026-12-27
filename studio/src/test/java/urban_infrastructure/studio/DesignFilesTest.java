package urban_infrastructure.studio;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.assemblyengine.studio.api.SiteFiles;
import org.junit.jupiter.api.Test;

/// Which entries of a site are listed on the way to its design files.
class DesignFilesTest {
  @Test
  void findsDesignsBelowFoldersWithoutListingTheFilesBesideThem() throws Exception {
    var asked = new ArrayList<String>();
    var folders =
        Map.of(
            "", List.of(".ae", "README.md", "ae.lock", "data", "map.png", "site.ae", "v1.2"),
            "v1.2", List.of("v1.2/bridges.ae", "v1.2/notes.txt"));

    var found = DesignFiles.list(site(folders, asked));

    assertEquals(List.of("site.ae", "v1.2/bridges.ae"), found);
    assertEquals(List.of("", "v1.2", "v1.2"), asked);
  }

  @Test
  void aFileOfAnUnknownKindIsNoFolder() throws Exception {
    var folders = Map.of("", List.of("LICENSE", "site.ae"));

    assertEquals(List.of("site.ae"), DesignFiles.list(site(folders, new ArrayList<>())));
  }

  /// A site that lists its folders, notes what it is asked for and refuses everything else.
  private static SiteFiles site(Map<String, List<String>> folders, List<String> asked) {
    return (SiteFiles)
        Proxy.newProxyInstance(
            SiteFiles.class.getClassLoader(),
            new Class<?>[] {SiteFiles.class},
            (_, method, arguments) -> {
              assertEquals("list", method.getName());
              asked.add((String) arguments[0]);
              List<String> entries = folders.get(arguments[0]);
              if (entries == null) throw new Exception("not a folder");
              return entries;
            });
  }
}
