package urban_infrastructure.studio;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import org.assemblyengine.studio.api.SiteFiles;

/// What the Inspector reads of the kit that a structure uses now.
///
/// @param digest the SHA-256 of the file's bytes, in hexadecimal, as a solved file records it
/// @param sections the names of its sections, in the order it writes them
record KitFacts(String digest, List<String> sections) {
  /// The most that is read of a kit's file.
  private static final int MAX_BYTES = 8 << 20;

  /// The kit that a design names, such as `kits/stone.aekit` or `library:kits/stone.aekit`.
  static KitFacts read(SiteFiles files, String named) throws Exception {
    String file = LockedLibraries.dataFile(files, named).orElseThrow();
    return of(files.readBytes(file, MAX_BYTES));
  }

  static KitFacts of(byte[] bytes) {
    var sections =
        DesignText.elements(new String(bytes, StandardCharsets.UTF_8)).stream()
            .filter(element -> element.kind().equals("section"))
            .map(DesignText.Element::name)
            .toList();
    try {
      var sha = MessageDigest.getInstance("SHA-256");
      return new KitFacts(HexFormat.of().formatHex(sha.digest(bytes)), sections);
    } catch (NoSuchAlgorithmException missing) {
      throw new IllegalStateException("every JDK has SHA-256", missing);
    }
  }
}
